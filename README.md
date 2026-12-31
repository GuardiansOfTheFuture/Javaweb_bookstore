# Folio Bookstore 纸间书店

[![CI](https://github.com/GuardiansOfTheFuture/folio-bookstore/actions/workflows/ci.yml/badge.svg)](https://github.com/GuardiansOfTheFuture/folio-bookstore/actions/workflows/ci.yml)

Folio Bookstore（纸间书店）是一个前后端分离的在线书店系统，覆盖图书浏览与检索、购物车、下单与订单流转、会员中心、读者评价、收藏、收货地址、站内通知和缺货到货提醒，同时提供基于本店知识库的 AI 荐书助手、JWT 登录与刷新、优惠券发放与核销、Redis + MQ 高并发秒杀以及后台运营管理。

当前版本由 `backend/` 与 `frontend/` 组成；`BookStore/` 为旧 Servlet/JSP 工程，仅保留兼容。

> 演示账号：`demo / demo123456`（仅用于本地演示；H2 演示库重启后恢复初始数据）

## 界面预览

以下截图来自当前版本的本地运行实例（视口 1440 × 900）：

| 首页 · 主题轮播与精选书目 | 图书详情 · 库存、试读与相关推荐 |
| :---: | :---: |
| [![首页](docs/screenshots/01-home.png)](docs/screenshots/01-home.png) | [![图书详情](docs/screenshots/02-book-detail.png)](docs/screenshots/02-book-detail.png) |
| **AI 问书 · 大对话工作台（SSE 流式 + 来源出处）** | **AI 荐书小窗 · 保留右下角快捷形态** |
| [![AI 问书](docs/screenshots/07-ai-chat.png)](docs/screenshots/07-ai-chat.png) | [![AI 荐书小窗](docs/screenshots/03-ai-assistant.png)](docs/screenshots/03-ai-assistant.png) |
| **限时秒杀 · 实时库存与倒计时** | **领券中心 · 领券与我的券包** |
| [![限时秒杀](docs/screenshots/05-seckill.png)](docs/screenshots/05-seckill.png) | [![领券中心](docs/screenshots/06-coupons.png)](docs/screenshots/06-coupons.png) |
| **后台运营台 · 真实数据聚合** | **营销中心 · 秒杀活动与优惠券发放** |
| [![后台运营台](docs/screenshots/04-admin.png)](docs/screenshots/04-admin.png) | [![营销中心](docs/screenshots/08-admin-marketing.png)](docs/screenshots/08-admin-marketing.png) |

## 核心功能

- **书店前台**：图书浏览、分类与关键词检索、价格/评分排序、试读、购物车、下单、订单查询与状态流转、本人订单 CSV 导出。
- **会员中心**：JWT 登录注册与静默续期、收藏、读者评价、收货地址、站内通知、缺货到货提醒（后台补货与取消订单回补库存使图书由缺货变有货时均会触发）。
- **限时秒杀**：运营台创建活动并预占图书库存；Redis Lua 原子完成库存预扣、一人限购与 requestId 去重；RabbitMQ 异步落单，前端轮询排队结果，MQ 重复投递也只会生成一笔订单。
- **优惠券**：运营台发放满减券/折扣券，用户领券中心领取；数据库行锁 + 条件更新防超发、防超领；购物车结算自动选最优券并重算应付金额，取消订单自动回退优惠券。
- **AI 问书**：保留右下角小窗，新增全屏网页式大对话（会话侧栏、历史记录、Markdown、停止生成、来源书目/FAQ/试读卡片）；基于本店知识库 RAG，SSE 流式输出，未配置 API Key 时退回本地知识库分块流式回答。
- **AI 荐书助手（兼容旧入口）**：以本店书目、启用的 FAQ 与公开 10% 试读内容为知识库，支持语义召回；同步接口 `/api/ai/chat` 保留。
- **运营后台**：图书/分类/FAQ 管理、订单发货、库存预警与补货、操作审计、订单/图书 CSV 导出，以及营销中心（秒杀活动、优惠券发放）。

## 技术栈

| 层次 | 技术 |
| --- | --- |
| 前端 | Vue 3、Vite、TypeScript、Vue Router、Pinia、Tailwind CSS、fetch-stream SSE 解析 |
| 后端 | Spring Boot 3.3、Java 17、Maven、Spring MVC、Bean Validation |
| 数据 | MySQL 8（生产）、H2 MySQL 模式（演示/测试）、Spring Data JPA、HikariCP |
| 安全 | JWT HS256（jjwt 0.12）、一次性刷新令牌轮换、会话表撤销、PBKDF2、登录限流、CORS/CSP 安全响应头 |
| 高并发 | Redis 7（Lua 原子预扣、刷新令牌、内容缓存）、RabbitMQ 3（异步下单、持久化队列）、Caffeine 本地缓存兜底、数据库条件更新/悲观锁 |
| AI | 阿里云百炼 MaaS、DeepSeek v4.1 Flash、Qwen Embedding、RAG、SSE 流式输出 |
| 测试与构建 | JUnit 5、Mockito、MockMvc（含 SSE 异步派发）、vue-tsc、Vite、Docker Compose、GitHub Actions |

## 一键全栈启动（Docker Compose）

需要 Docker Desktop / Docker Engine，并确保 15173（前端）、18080（后端）、3307（MySQL）、6379（Redis）、5672/15672（RabbitMQ）未被占用；端口均可通过环境变量覆盖。

```bash
docker compose up -d --build
```

- 前端：<http://localhost:15173>（Nginx 托管 SPA，并将 `/api` 反向代理到后端；SSE 已关闭代理缓冲）
- 后端健康检查：<http://localhost:18080/api/health>
- RabbitMQ 管理台：<http://localhost:15672>（默认 `bookstore / bookstore`）

Compose 会初始化 MySQL 表结构、导入演示书目与演示优惠券，并启用 Redis 预扣、RabbitMQ 异步下单和 Redis 缓存。生产部署前必须替换 `FOLIO_MYSQL_PASSWORD`、`FOLIO_RABBIT_PASSWORD`、`BOOKSTORE_JWT_SECRET` 等默认值。停止：`docker compose down`（保留数据卷）或 `docker compose down -v`（连同数据一起清理）。

## 本地开发

### 环境要求

- JDK 17+
- Maven 3.9+
- Node.js 18+ 与 npm
- MySQL 8 / Redis 7 / RabbitMQ 3（仅生产或完整体验秒杀高并发链路时需要；H2 演示可不装）

### 方式一：H2 演示（无需 MySQL / Redis / RabbitMQ）

```bash
# 终端 1：启动后端，默认监听 8080
cd backend
mvn spring-boot:run -Dspring-boot.run.profiles=h2

# 终端 2：启动前端开发服务器，默认监听 5173
cd frontend
npm install
npm run dev
```

访问 <http://127.0.0.1:5173>。H2 profile 会自动建表并写入演示书目、FAQ、试读内容、演示账号与 3 张演示优惠券。此时秒杀自动使用「数据库条件扣减 + 进程内异步队列」通道，前端交互与高并发语义一致（响应里的 `channel` 会如实返回 `db+local`）。

> 若本机 8080/5173 被其他项目占用，可改用其他端口；例如后端 `--server.port=18080`，前端 `npm run dev -- --port 15173`，并设置 `VITE_API_TARGET=http://127.0.0.1:18080`、后端 `--bookstore.cors-origins=http://127.0.0.1:15173`（开发代理会保留浏览器 Origin，需显式允许该来源）。

### 方式二：H2 + 真实 Redis / RabbitMQ（完整体验高并发秒杀）

先启动基础设施（也可以只启动 `redis rabbitmq` 两个服务）：

```bash
docker compose up -d redis rabbitmq
```

再启动后端并显式开启三处开关（H2 profile 默认关闭它们，方便零依赖演示与自动化测试）：

```bash
cd backend
mvn spring-boot:run -Dspring-boot.run.profiles=h2 \
  -Dspring-boot.run.arguments="--bookstore.seckill.redis-enabled=true --bookstore.mq.enabled=true --bookstore.cache.redis-enabled=true"
```

此时 `/api/seckill/activities` 的 `channel` 将返回 `redis+rabbitmq`，`cacheBackend` 返回 `redis`。AI 大对话、JWT 刷新令牌和优惠券无需额外配置即可使用（优惠券列表也会自动使用 Redis 缓存）。

### 方式三：MySQL 生产部署

**1. 初始化数据库**

```bash
mysql -u root -p < sql/bookstore.sql

# 可选：导入演示数据（演示账号 demo / demo123456 与 3 张演示优惠券）
mysql -u root -p bookstore < sql/demo-seed.sql
mysql -u root -p bookstore < sql/demo-marketing-seed.sql

# 已有旧库升级（幂等）：新增秒杀/优惠券/AI 对话表与 orders 优惠字段
mysql -u root -p bookstore < sql/migration-2026-12-31-jwt-marketing-ai.sql
```

**2. 配置环境变量**

```powershell
# PowerShell 示例
$env:BOOKSTORE_DB_URL = "jdbc:mysql://127.0.0.1:3306/bookstore?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Shanghai&characterEncoding=utf8"
$env:BOOKSTORE_DB_USER = "root"
$env:BOOKSTORE_DB_PASSWORD = "your-password"
$env:BOOKSTORE_ADMIN_USERS = "demo"
$env:BOOKSTORE_JWT_SECRET = "replace-with-a-long-random-secret"
$env:BOOKSTORE_REDIS_HOST = "127.0.0.1"
$env:BOOKSTORE_RABBIT_HOST = "127.0.0.1"
$env:BOOKSTORE_MQ_ENABLED = "true"
```

常用配置：

| 变量 | 默认值 | 说明 |
| --- | --- | --- |
| `BOOKSTORE_DB_URL` | 本机 MySQL `bookstore` | MySQL JDBC 连接地址 |
| `BOOKSTORE_DB_USER` / `BOOKSTORE_DB_PASSWORD` | `root` / 空 | 数据库账号与口令 |
| `BOOKSTORE_ADMIN_USERS` | 空（H2 演示为 `demo`） | 管理员用户名，多个用逗号分隔 |
| `BOOKSTORE_JWT_SECRET` | 空（启动时生成进程级随机值） | JWT HS256 密钥；生产必须显式配置，留空重启后需重新登录 |
| `BOOKSTORE_AUTH_TTL_HOURS` | `12` | 访问令牌与会话有效期（小时，最少 1） |
| `BOOKSTORE_REFRESH_TOKEN_DAYS` | `7` | 刷新令牌有效期（天，1–90 钳制；按会话可整体撤销） |
| `BOOKSTORE_REDIS_HOST` / `BOOKSTORE_REDIS_PORT` / `BOOKSTORE_REDIS_PASSWORD` | `127.0.0.1` / `6379` / 空 | Redis 连接配置 |
| `BOOKSTORE_RABBIT_HOST` / `BOOKSTORE_RABBIT_PORT` | `127.0.0.1` / `5672` | RabbitMQ 连接配置 |
| `BOOKSTORE_RABBIT_USER` / `BOOKSTORE_RABBIT_PASSWORD` | `bookstore` / `bookstore` | RabbitMQ 账号（与 Compose 默认一致） |
| `BOOKSTORE_MQ_ENABLED`（映射 `bookstore.mq.enabled`） | `false`（H2 为 `false`） | 是否启用 RabbitMQ 监听与异步下单通道；监听容器 `auto-startup` 直接跟随该属性，用命令行覆盖同样生效 |
| `BOOKSTORE_SECKILL_REDIS_ENABLED` | `true`（H2 为 `false`） | 启动时是否探测并使用 Redis 秒杀预扣 |
| `BOOKSTORE_CACHE_REDIS_ENABLED` | `true`（H2 为 `false`） | 营销内容缓存是否使用 Redis（失败时自动降级 Caffeine） |
| `BOOKSTORE_CORS_ORIGINS` | `http://localhost:5173,http://127.0.0.1:5173` | 允许的前端来源，多个逗号分隔 |
| `BOOKSTORE_AI_MODEL` | `deepseek-v4.1-flash` | 对话模型 |
| `BOOKSTORE_AI_REASONING_EFFORT` | `minimal` | 思考档位 |
| `BOOKSTORE_AI_BASE_URL` | 阿里云百炼 MaaS 兼容地址 | AI 接口地址 |
| `SERVER_PORT` | `8080` | 后端端口 |

**3. 构建并启动**

```bash
cd frontend
npm install
npm run build
cd ../backend
mvn -B package -DskipTests
java -jar target/bookstore-backend-1.0.0.jar
```

访问 <http://127.0.0.1:8080>。后端会直接托管前端构建产物；如果从其他目录启动，可通过 `BOOKSTORE_FRONTEND_DIR` 指定 `frontend/dist` 的绝对路径。

## 新增能力说明

### JWT 登录与刷新

- 登录/注册返回 `token`（HS256 JWT）、`refreshToken`、`expiresIn`、`tokenType: "Bearer"` 与用户信息。
- JWT 的 `jti` 关联 `auth_session.id`，数据库仍只存令牌 SHA-256 摘要；退出登录、改密踢其他设备、会话数上限淘汰都会立即让对应会话失效。
- 刷新令牌是独立随机串，Redis 只存摘要，按会话可整体撤销；`POST /api/auth/refresh` 一次性消费旧刷新令牌并轮换 JWT + 新刷新令牌，旧访问令牌随即失效。Redis 不可用时退回进程内 TTL 存储（单机演示可用，多实例必须 Redis）。
- 前端在任意接口返回 401 时自动单飞刷新 JWT 并重放一次请求，多个并发 401 不会触发连续轮换。
- 旧版不透明随机令牌在有效期内继续兼容读取，便于滚动升级。

### 秒杀链路与降级

| 启动探测结果 | 库存扣减 | 异步下单 | 返回通道示例 |
| --- | --- | --- | --- |
| Redis 可用 + RabbitMQ 可用且启用 | Redis Lua 原子预扣（库存/限购/requestId 去重/状态写入） | RabbitMQ 持久化队列 | `redis+rabbitmq` |
| Redis 可用 + RabbitMQ 不可用 | Redis Lua 原子预扣 | 进程内单消费线程队列 | `redis+local` |
| Redis 不可用/未启用 + RabbitMQ 可用 | 数据库事务锁活动行 + 条件 UPDATE | RabbitMQ 持久化队列 | `db+rabbitmq` |
| Redis 不可用/未启用 + RabbitMQ 不可用 | 数据库事务锁活动行 + 条件 UPDATE | 进程内单消费线程队列 | `db+local` |

- 创建活动时从 `book.stock` 一次性预占 `totalStock`；未开始的活动可关停归还全部预占，进行中不中途关停，活动结束后后台可关停结算把未售库存归还图书库存（有排队未落单请求时需等落单完成，重复关停不重复归还）。
- 抢购先返回 `QUEUED`，客户端用 `requestId` 轮询 `/api/seckill/requests/{id}`；消费事务完成后才置 `SUCCESS` 并返回 `orderId`。
- 消费失败会补偿库存与限购额度并写 `FAILED`；`requestId` 主键 + `orders.seckill_request_id` 唯一约束保证 MQ 重复投递幂等。
- Redis 模式运行中若 Redis 故障，秒杀接口返回 503，不会静默切换到数据库扣减，避免两套库存口径混用。缓存层仍可独立降级到 Caffeine。
- 秒杀订单按活动价独立结算，不叠加优惠券；取消秒杀订单时，活动进行中库存与每人限购额度归还活动池（可再次抢购、请求置 `CANCELLED`），活动已结束/已停用则回补图书在售库存，重复取消不重复归还。

### 优惠券

- 后台创建满减券（`FIXED`）或折扣券（`PERCENT`，`value=0.85` 即 8.5 折），并发领券通过锁券模板行 + 条件递增 `issued_count` 保证不超发、不超领。
- 结算时可选券（前端自动预选最优可用券），后端按券模板重算门槛与优惠金额；券核销与订单写入同一事务，条件 UPDATE 防并发重复核销。
- 取消待发货订单自动把券从 `USED` 回退为 `UNUSED`（已过期则 `EXPIRED`）。
- 同 `Idempotency-Key` 重放下单时优惠券须与首次一致（同券返回首单且不二次核销）；换券、去券或首单未用券而重放带券均返回 409，需使用新幂等键重新下单。
- 可领取列表走 Redis 缓存（Caffeine 兜底），领券/核销/取消后立即驱逐；所有可用性判断以数据库事务内数据为准。

### AI 大对话与流式输出

- 页面 `/ai` 为独立全屏对话工作台；保留右下角 `AI 荐书` 小窗（同样使用流式输出），并在小窗头部提供「大页面」入口。
- 同步接口 `POST /api/ai/chat` 行为不变；新增 `POST /api/ai/chat/stream`（`text/event-stream`，事件 `meta` → 多个 `delta` → `done` 或 `error`）。
- 匿名访客使用前端生成的 `guestId` 归属会话，登录用户以 JWT 用户 id 归属；会话列表/详情/删除都按归属隔离，不能越权读写。
- 配置了 API Key 时调用上游 `stream: true` 并逐步解析 `data:` 增量；无 Key 或上游未产生任何增量时，将知识库兜底回答按块缓慢输出。上游在已输出内容后中断会返回可读错误，不会拼接两个模型的半截回答。
- 大对话支持多轮上下文（最近 8 条消息）、Markdown 渲染（前端先转义后按白名单生成标签）、停止生成；原同步知识库检索逻辑保持不变。

更完整的架构时序、Redis key、Lua 返回码、故障补偿说明与验证记录见 [docs/architecture-security-marketing-ai.md](docs/architecture-security-marketing-ai.md)。

### AI 配置

AI 默认接入阿里云百炼 MaaS：

- 对话主模型：`deepseek-v4.1-flash`
- 降级模型：`deepseek-v4.1-flash-1214`
- Embedding 模型：`qwen3.7-text-embedding-flash`
- 思考档位：`reasoning_effort = minimal`（最低档）

API Key 只从环境变量读取，优先使用系统用户环境变量 `ALI-KEY`，兼容 `ALI_KEY` 与旧名 `BOOKSTORE_AI_API_KEY`。未配置 Key 时，AI 对话自动退回本地知识库回答，不发起任何外部模型请求。

## 新增接口索引

| 模块 | 方法与路径 | 说明 |
| --- | --- | --- |
| 登录 | `POST /api/auth/refresh` | 刷新令牌轮换 JWT 与刷新令牌 |
| 秒杀 | `GET /api/seckill/activities` | 公开活动列表（实时库存/状态/实际通道） |
| 秒杀 | `POST /api/seckill/activities/{id}/purchase` | 登录后抢购，返回排队 `requestId` |
| 秒杀 | `GET /api/seckill/requests/{requestId}` | 查询排队/成功/失败状态与订单号 |
| 优惠券 | `GET /api/coupons/available` | 可领券列表（含阶段与余量） |
| 优惠券 | `POST /api/coupons/{id}/claim` / `GET /api/coupons/mine` / `GET /api/coupons/usable` | 领券 / 我的券包 / 结算可用券 |
| AI | `POST /api/ai/chat/stream` | SSE 流式问答 |
| AI | `GET /api/ai/conversations` / `GET /api/ai/conversations/{id}` / `DELETE /api/ai/conversations/{id}` | 会话列表 / 详情 / 删除 |
| 后台营销 | `GET/POST /api/admin/seckill/activities`、`POST /api/admin/seckill/activities/{id}/close` | 秒杀活动管理与关停 |
| 后台营销 | `GET/POST /api/admin/coupons` | 优惠券模板管理与发放 |

## 测试

```bash
cd backend && mvn -B test
cd frontend && npm run build
```

当前后端共 97 个测试类、544 个测试（含新增 JWT 刷新轮换、秒杀本地异步全链路、优惠券领取/核销/回退、AI SSE 流式与会话隔离），前端通过 `vue-tsc --noEmit` 与 Vite 生产构建。此外已使用真实 Redis 7 + RabbitMQ 3 对 10 个用户并发抢 3 本库存进行联调：仅 3 个请求被受理且生成 3 笔唯一订单，其余 7 个请求返回售罄，Redis 库存归零、RabbitMQ 队列无积压；详见架构文档。

## 文档

- [DESIGN.md](DESIGN.md)：设计系统与本次新增页面规范
- [docs/architecture-security-marketing-ai.md](docs/architecture-security-marketing-ai.md)：JWT / Redis / RabbitMQ / 优惠券 / AI SSE 架构与验证
- [sql/migration-2026-12-31-jwt-marketing-ai.sql](sql/migration-2026-12-31-jwt-marketing-ai.sql)：已有 MySQL 库的幂等升级脚本

## 许可证

[MIT](LICENSE) © 2026 陈浩
