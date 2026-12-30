# 架构说明：JWT、Redis + MQ 秒杀、优惠券与 AI 流式对话

本文记录 2026-12-31 这一轮新增能力的设计边界、关键一致性约束与验证结果。所有代码路径都在
`backend/src/main/java/com/bookstore` 与 `frontend/src` 内，不依赖旧 Servlet/JSP 工程。

## 1. 总览

```mermaid
flowchart LR
    B[Vue 3 前台 / 运营台] -->|REST + SSE| W[Spring Boot 3]
    W -->|JPA / 条件更新| DB[(MySQL 8 或 H2)]
    W -->|Lua 预扣 / 缓存 / 刷新令牌| R[(Redis 7)]
    W -->|秒杀订单消息| Q[[RabbitMQ 队列]]
    Q --> C[SeckillOrderProcessor]
    C -->|订单 + 活动库存 + 请求状态| DB
    C -->|状态同步 / 失败补偿| R
    W -->|stream=true| AI[DeepSeek / OpenAI 兼容网关]
    AI -->|data: 增量| W
```

核心原则：

1. **缓存不参与写决策**：Redis 只加速展示数据、保存刷新令牌和秒杀预扣；优惠券领取/核销、
   订单落库、库存最终确认仍然以数据库事务与条件更新为准。
2. **通道在启动时固定**：秒杀在启动探测时决定使用 Redis Lua 还是数据库条件扣减，运行中不
   在两条链路之间动态切换，避免同一活动出现两套库存口径。
3. **至少一次投递 + 幂等消费**：MQ 重复消费由 `seckill_request.id` 主键与
   `orders.seckill_request_id` 唯一约束兜底，不会生成重复订单。

## 2. JWT 登录与刷新令牌

### 2.1 访问令牌

- 算法：HS256（jjwt 0.12.6），密钥来自 `BOOKSTORE_JWT_SECRET`；未配置时启动生成进程级随机密钥并警告。
- Claims：`sub=用户 id`、`jti=会话 id`、`username`、`admin`、`iat`、`exp`、`nonce`。
  `nonce` 保证同一秒内刷新/重登录签出的 JWT 也不相同，避免“刷新后新旧访问令牌完全一样”。
- 数据库仍保存 `auth_session`：`token_hash = SHA-256(JWT)`，仅 64 位摘要，不存明文。
  验签通过后还要求 `jti` 对应的会话行存在且 `userId` 一致，因此：
  - 退出登录删除会话行即撤销；
  - 改密时保留当前会话、删除其它设备会话；
  - 每用户会话超过上限时淘汰最旧会话。
- 过期的合法 JWT 在认证时直接返回 401、不立刻删会话行，给刷新令牌留出换发窗口；
  登录时机会式全局清理过期会话行。

### 2.2 刷新令牌

- 刷新令牌是独立 256-bit 随机串，不放进 JWT；`AuthResult` 返回 `token`、`refreshToken`、
  `expiresIn`、`tokenType`。
- 存储：`RefreshTokenStore`，Redis 优先、进程内 TTL 映射兜底。Redis 中只存 SHA-256 摘要：
  - `bookstore:auth:refresh:<hash>` → `sessionId`，TTL 默认 7 天；
  - `bookstore:auth:refresh-session:<sessionId>` 集合保存该会话所有刷新令牌摘要，退出/改密/淘汰时整体撤销。
- `POST /api/auth/refresh` 用 `GETDEL`/`getAndDelete` 消费旧刷新令牌，再校验会话未过期，
  以同一会话 id 签发新 JWT（写入新 `token_hash`，旧访问令牌立即失效）并保存新刷新令牌。
  旧刷新令牌不能重放。
- 前端任意请求收到 401 时先刷新并重放一次；模块级单飞 Promise 与“本地已是更新 token 则直接复用”
  避免并发 401 造成连续轮换。
- 旧版不透明随机令牌继续兼容读取，已有会话不必在升级瞬间全部失效。

### 2.3 边界与已知限制

- 刷新令牌校验仍要求会话行存在且未过期；H2 演示与单机开发在 Redis 不可用时退化为进程内存储，
  重启或多实例部署会丢失，生产必须使用 Redis。
- 刷新令牌不绑定 IP/User-Agent，适合当前无在线支付的书店演示规模；如上线真实支付，建议追加设备指纹与重放检测。

## 3. Redis 内容缓存

`ContentCache` 封装 StringRedisTemplate + Caffeine：

- 写路径：同时写 Redis（带 TTL）与本地；读路径：Redis 命中回填本地，Redis 失败回退本地。
- 连接失败后退避 30 秒再探测，不让缓存故障拖垮读接口；管理台与领券/核销操作写后立即驱逐对应 key。
- 当前缓存 key：
  - `bookstore:cache:coupons:available`：可领券模板列表，TTL 默认 30 秒；
  - `bookstore:cache:seckill:activities`：活动元数据（标题/图书/时间/价格等），库存与状态每次由
    数据库/Redis 实时叠加，绝不使用缓存里的库存做展示或扣减依据。
- 测试可通过 `bookstore.cache.redis-enabled=false` 关闭 Redis 探测，H2 profile 默认关闭。

## 4. 秒杀：Redis Lua + RabbitMQ

### 4.1 通道判定

`SeckillInfraMode` 在启动时探测：

- `bookstore.seckill.redis-enabled` 且 Redis PING 成功 → Redis 预扣；
- `bookstore.mq.enabled` 且 RabbitMQ 连接成功 → RabbitMQ 队列；否则本地队列。
- `/api/seckill/activities` 与抢购/状态接口响应会返回实际 `channel`（如 `redis+rabbitmq`），
  运营与排障无需猜当前链路。

### 4.2 Redis 预扣

所有 key 使用同一个 hash tag `bookstore:{seckill}:`，便于 Redis Cluster 下多 key Lua 落在同一 slot：

| Key | 类型 | 内容 |
| --- | --- | --- |
| `bookstore:{seckill}:stock:<activityId>` | Hash | `stock` 剩余库存、`status` |
| `bookstore:{seckill}:user:<activityId>` | Hash | `userId → 已占用数量` |
| `bookstore:{seckill}:req:<requestId>` | String | 占位值 `userId`，TTL 至活动结束 + 1 天 |
| `bookstore:{seckill}:status:<requestId>` | Hash | `status`、`activityId`、`userId`、`orderId`、`message` |

`RESERVE_SCRIPT` 在单个 Lua 中原子完成：

1. 若 `req:<requestId>` 已存在 → 返回 2（重复请求，幂等查询现有状态）；
2. 用 Redis `TIME` 判断未开始/已结束 → 4/5；
3. 库存不足 → 1；用户已购 + 本次数量超过限购 → 3；
4. 否则 `HINCRBY` 扣库存、累加用户占用、写入请求占位与 `QUEUED` 状态、设置 TTL，返回 0。

初始化使用 `WARMUP_SCRIPT`（仅当库存 key 不存在时写入），启动时根据数据库活动库存与
`QUEUED/SUCCESS` 请求聚合重建限购计数，可应对 Redis 重启/首次抢购。初始化脚本自身幂等，多实例并发预热不会互相覆盖。

### 4.3 消息与消费事务

`SeckillQueuePublisher` 在启动时 RabbitMQ 可用时只投 RabbitMQ；运行中发送异常直接抛 503，
由 API 回滚预扣，不把不确定是否到达 Broker 的消息再投本地队列（避免双投递与回滚竞态）。
仅在启动时 RabbitMQ 不可用/未启用时使用本地有界队列。

`SeckillOrderProcessor` 在同一数据库事务中：

1. 读取或创建 `seckill_request`（主键 `requestId`）；已 `SUCCESS/FAILED` 直接返回；
2. 锁定并读取活动（Redis 模式还需 `UPDATE ... SET available_stock=available_stock-qty WHERE available_stock>=qty`）；
3. 调用 `OrderService.createSeckillOrder` 创建订单与明细（`orders.source=SECKILL`，
   `seckill_request_id` 唯一，价格用消息里的秒杀单价，不再扣 `book.stock`）；
4. 把请求置为 `SUCCESS`、写 `orderId`。

事务提交后才更新 Redis 状态为 `SUCCESS` 并发送 `ORDER_CREATED` 站内通知。

### 4.4 失败补偿

- MQ 发布前 Redis 预扣成功但发布失败：`ROLLBACK_PUBLISH_SCRIPT` 仅当状态仍为 `QUEUED` 时
  归还库存与限购额度并删除占位；若消费者已经推进为 `SUCCESS/FAILED`（脚本返回 -1），API
  回读真实状态返回，绝不把已成功请求回滚。
- 消费事务失败：`RELEASE_AND_FAIL_SCRIPT` 归还 Redis 库存/限购额度并把状态写为 `FAILED`；
  数据库事务整体回滚，`seckill_request` 记录失败原因供前端轮询。
- 本地模式受理时已在事务内扣数据库库存并写 `QUEUED` 请求；消费失败/本地队列拒绝时，
  仅当请求仍是 `QUEUED` 才归还库存并置 `FAILED`，避免重复回补。
- Redis 模式运行中 Redis 故障：抢购返回 503，不回退数据库扣减；前端可提示稍后重试。

### 4.5 限购与库存预占

- 活动创建要求秒杀价 < 图书原价、库存已维护且充足、每人限购 ≤ 总库存、结束时间晚于当前时间。
- 创建事务中一次性从 `book.stock` 扣减 `totalStock` 作为活动专属库存（`availableStock`）；
  未售库存不会继续按原价出售。
- 只允许关停尚未开始的活动：事务内将剩余预占库存归还 `book.stock` 并置 `INACTIVE`；
  进行中的活动不支持中途关停，避免与在途 MQ 消息竞态。
- 秒杀订单与优惠券不叠加；取消秒杀订单走普通订单取消逻辑，把数量回补到图书在售库存。

### 4.6 本地模式（H2 演示 / 自动化测试）

- 受理：`TransactionTemplate` 内 `PESSIMISTIC_WRITE` 锁活动行，校验时间/限购/重复 requestId，
  `UPDATE ... available_stock = available_stock - qty WHERE available_stock >= qty`，保存 `QUEUED` 请求后提交；
  提交后投本地队列。
- 消费：同一 `SeckillOrderProcessor`，只是不再二次扣数据库库存，事务边界与 Redis 模式一致。
- 这两个模式共享同一套控制器、DTO、状态机、幂等键与前端轮询协议。

## 5. 优惠券

### 5.1 数据模型

- `coupon`：券模板（满减 `FIXED` / 折扣 `PERCENT`，折扣券 `discount_value` 为折后比例 0.85=8.5 折）。
- `user_coupon`：用户券，`UNUSED → USED → UNUSED（取消订单回退）/ EXPIRED`。
- `orders.coupon_id / coupon_name / discount_amount`：订单侧快照，历史订单默认 0/空。

### 5.2 发放与领取

- 创建券模板（后台）校验：时间、类型、门槛、面值、每人限领 ≤ 总量；满减金额须小于门槛（门槛为 0 时除外规则允许）。
- 领券事务先 `PESSIMISTIC_WRITE` 锁 `coupon` 行，统计该用户已领张数，校验有效期/总量/限领，
  条件 `issued_count = issued_count + 1 WHERE issued_count < total_count` 后插入 `user_coupon`。
  同一张券的并发领取被行锁串行化，多实例下也不会超发/超领。

### 5.3 核销与回退

- 下单在 `OrderService` 同一数据库事务中调用 `CouponService.applyToOrder`：校验归属、状态、有效期、
  券模板可用性、订单门槛，按模板重算优惠金额；`markUsed` 用条件 UPDATE
  （`status='UNUSED' AND expires_at>now`）防并发重复核销，随后写订单 `price=原价-优惠`。
- 取消 `PENDING` 订单时同事务把仍绑定该订单的 `USED` 券回退为 `UNUSED`；已过期则置 `EXPIRED`。
- 券缓存：`coupons:available` 列表缓存 30 秒，领券/核销/取消后立即驱逐；我的券包每次读数据库。

## 6. AI 大对话与 SSE

### 6.1 数据与归属

- `ai_conversation(owner_key, title, timestamps)`，`ai_message(role, content, mode, metadata_json)`。
- `owner_key`：登录用户 `user:<userId>`（只从 JWT 解析，忽略前端 guestId）；匿名访客
  `guest:<guestId>`（前端随机生成，服务端按 `[A-Za-z0-9_-]{8,64}` 校验）。
- 列表/详情/删除都必须命中 `id + ownerKey`，否则统一 404，避免越权探测。

### 6.2 流式流程

1. `POST /api/ai/chat/stream` 先做 AI 限流，再解析归属、找到/新建会话、读取最近 8 条历史、
   追加用户消息；
2. 创建 `SseEmitter`，立即发送 `event: meta`（conversationId、title）；
3. 专用 `aiStreamExecutor` 线程池执行 `AiChatService.streamChat`，逐块回调发送 `event: delta`；
4. 完成时保存助手消息（含来源书目/FAQ/推荐/试读 metadata）并发送 `event: done`；
   异常发送 `event: error` 并结束；
5. 前端 `fetch + ReadableStream` 解析 `event:`/`data:` 帧，支持 AbortController 停止生成；
   大页面与右下角小窗共用同一个流式客户端函数。

### 6.3 上游与降级

- 有 API Key：调用 OpenAI 兼容 `chat/completions`，`stream: true`，解析 `choices[0].delta.content`；
  若网关忽略 `stream` 返回整段 JSON，也按字符块补发，保持前端流式体验。
- 无 Key、首模型无任何增量、或未输出内容前失败：继续尝试降级模型，最终把知识库兜底文案按块缓慢输出。
- 已输出部分内容后上游中断：抛 502 业务错误，由 SSE 发 `error` 事件；不会拼接另一模型的半截回答。
- 多轮上下文随请求发给上游（最多最近 8 条、单条截断 1200 字符）；知识库检索仍只依据当前问题。
- 旧同步接口 `/api/ai/chat` 与旧小窗逻辑保留；小窗新增「大页面」入口，且升级为流式回答。

## 7. 数据库与迁移

- H2 profile：`ddl-auto=create-drop` 自动生成 6 张新表与 `orders` 新列；`db/h2/marketing-seed.sql` 幂等写入 3 张演示优惠券，
  不预置秒杀活动（避免改变既有图书库存测试基线）。
- MySQL：`sql/bookstore.sql` 已更新完整建表；已有库执行
  `sql/migration-2026-12-31-jwt-marketing-ai.sql`（按 information_schema 判断列/索引，重复执行安全）。
- 新增表：`seckill_activity`、`seckill_request`、`coupon`、`user_coupon`、`ai_conversation`、`ai_message`；
  `orders` 新增 `coupon_id`、`coupon_name`、`discount_amount`、`source`、`seckill_request_id` 与唯一约束。
- `sql/demo-marketing-seed.sql` 可重复导入 3 张演示券，不重置已发数量。

## 8. 配置开关

| 配置 | 环境变量 | H2 默认 | 生产默认 | 说明 |
| --- | --- | --- | --- | --- |
| `bookstore.auth.jwt-secret` | `BOOKSTORE_JWT_SECRET` | 演示固定值 | 空（启动随机并警告） | 生产必须配置 |
| `bookstore.auth.token-ttl-hours` | `BOOKSTORE_AUTH_TTL_HOURS` | 12 | 12 | JWT/会话 TTL |
| `bookstore.auth.refresh-token-days` | `BOOKSTORE_REFRESH_TOKEN_DAYS` | 7 | 7 | 刷新令牌 TTL（1–90） |
| `bookstore.seckill.redis-enabled` | `BOOKSTORE_SECKILL_REDIS_ENABLED` | false | true | 启动探测 Redis 预扣 |
| `bookstore.mq.enabled` | `BOOKSTORE_MQ_ENABLED` | false | false | RabbitMQ 监听/通道开关 |
| `spring.rabbitmq.listener.simple.auto-startup` | 引用 `bookstore.mq.enabled` | false | false | 与业务开关严格同源，避免命令行开启 MQ 但监听未启动或未启用时重连刷日志 |
| `bookstore.cache.redis-enabled` | `BOOKSTORE_CACHE_REDIS_ENABLED` | false | true | 营销缓存 Redis 开关 |
| `bookstore.cache.marketing-ttl-seconds` | `BOOKSTORE_MARKETING_CACHE_TTL_SECONDS` | 30 | 30 | 营销缓存 TTL |

Redis/RabbitMQ 地址与超时见 `application.yml`；H2 演示下 Redis 探测关闭，因此自动化测试不依赖任何外部服务。

## 9. 验证记录（2026-12-31）

### 9.1 自动化测试

- `backend`: `mvn -B test` → **96 个测试类 / 537 个测试，0 失败 0 错误**。
  新增覆盖：
  - `JwtAuthFlowApiTest`：JWT 结构/算法/claims、签名篡改 401、刷新令牌轮换、旧访问令牌与旧刷新令牌失效、退出后撤销；
  - `SeckillApiTest`：H2 本地模式下活动预占图书库存、实时库存列表、排队→成功、requestId 幂等、
    每人限购、售罄、订单秒杀价与 `source=SECKILL`；
  - `CouponCheckoutApiTest`：券有限库存、限领、售罄、下单核销与抵扣、取消回退、可用列表同步；
  - `AiStreamConversationApiTest`：SSE `meta/delta/done`、多块增量、会话/消息与来源元数据持久化、
    访客归属隔离与删除。
- `frontend`: `npm run build` → `vue-tsc --noEmit` 与 Vite 构建通过。

### 9.2 真实 Redis 7 + RabbitMQ 3 联调

环境：Docker 容器 `redis:7-alpine` 与 `rabbitmq:3-management-alpine`；后端 H2 profile 上覆盖
`--bookstore.seckill.redis-enabled=true --bookstore.mq.enabled=true --spring.rabbitmq.listener.simple.auto-startup=true --bookstore.cache.redis-enabled=true`。

验证结果：

- 登录：`bookstore:auth:refresh:*` 与 `refresh-session:*` 键写入 Redis；访问令牌为三段式 JWT。
- 缓存：`/api/seckill/activities` 返回 `channel=redis+rabbitmq`、`cacheBackend=redis`；
  `bookstore:cache:seckill:activities` 键存在。
- 单笔：抢购返回 `QUEUED`，RabbitMQ 消费后轮询为 `SUCCESS`；Redis 秒杀库存 Hash 由 2 扣为 1，
  RabbitMQ 队列 `bookstore.seckill.orders` 消息数 0、消费者 1，订单来源为秒杀。
- 并发（10 个用户同时抢 3 本，`Promise.all` 同时发 10 个抢购请求）：
  - 受理 3 个，拒绝 7 个（统一提示「手慢了，秒杀库存已被抢完」）；
  - 最终 3 个 `SUCCESS`、3 个唯一订单号；
  - 公开列表 `stockLeft=0`、`sold=3`、`status=SOLD_OUT`、`channel=redis+rabbitmq`。

## 10. 已知限制

- MySQL 生产路径使用完整 schema/迁移脚本，但本轮本地自动化使用 H2；Docker Compose 可一键建库，建议部署前在预发环境再跑一次迁移。
- RabbitMQ 发布未启用 Publisher Confirm，用“启动探测 + 运行期异常回滚 + 消费幂等”保一致性；对账要求极高的场景可追加本地消息表/Outbox。
- 进行中的秒杀活动不支持中途关停；活动结束后的未售库存不会自动归还图书可售库存（可后续加结算任务）。
- 优惠券不适用于秒杀订单，也不支持叠加；订单取消回退仅针对 `PENDING` 状态。
- AI 大对话的会话标题取首条问题前 32 字，暂不支持重命名、导出、分享；流式回答依赖专用线程池与浏览器 fetch-stream。
