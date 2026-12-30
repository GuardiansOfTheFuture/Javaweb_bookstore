# Folio Bookstore 纸间书店（前后端重构版）

[![CI](https://github.com/GuardiansOfTheFuture/folio-bookstore/actions/workflows/ci.yml/badge.svg)](https://github.com/GuardiansOfTheFuture/folio-bookstore/actions/workflows/ci.yml)

现代电商书店：Vue 3 + Vite + TypeScript + Tailwind CSS 前端 SPA，Spring Boot 3 + JDK 17 + Maven + Spring Data JPA 后端 JSON API。旧 Servlet/JSP 工程 `BookStore/` 完整保留、保持可编译，按文末「退役路线」逐步下线。

## 核心能力

- **完整购书链路**：书目浏览、分类与关键词检索、价格/评分排序、购物车、下单、订单查询、发货与确认收货、取消订单库存回补。
- **会员与社区功能**：登录会话持久化、图书收藏、读者评分与评价、收货地址簿、站内通知、缺货到货提醒。
- **AI 荐书助手**：以本店书目、启用的 FAQ 与公开 10% 试读内容为知识库，接入阿里云百炼 DeepSeek v4.1 Flash（OpenAI 兼容协议）；支持 RAG 问答、语义召回，并在未配置 API Key 时自动退回本地知识库回答。
- **后台运营台**：图书与分类管理、订单状态流转、FAQ 维护、低库存预警与一键补货、操作审计、订单 CSV 导出。

> **演示数据声明**：`sql/demo-seed.sql` 与 H2 profile 的 `data.sql` 均为明确标注的 `demo` 假数据（id 全 `demo-` 前缀，账号 `demo / demo123456`，8 条 `demo-faq-01..08` FAQ 中 01..07 为旧版代码内种子的原样迁入、08 为试读说明），不含真实个人信息或密钥。演示库存同样是 `demo` 假数据：`book.stock` 可空整数（NULL=未维护/未知，0=缺货，>0=在售库存），12 本演示书中多数 >0、`demo-book-06`（三体）=0 缺货、`demo-book-10`（穷查理宝典）=NULL 未知；系统绝不编造库存、价格、运费或退换货期限。
>
> **演示账号改密说明**：`demo` 账号也可在「个人中心 / 账号设置」自助修改资料与密码，改密后须用新密码登录（口令仍为 PBKDF2 哈希，不明文落库）。H2 演示库是内存库，进程重启后恢复到 `demo123456`；若把 `sql/demo-seed.sql` 导进 MySQL 并修改了 `demo` 口令，该改动会落库持续生效，重新导入演示数据可恢复初始口令。以上均为 `demo` 演示数据，不含真实账号。

## 界面预览

以下截图来自当前版本的本地运行实例（H2 演示 profile，视口 1440 × 900），展示主要业务入口与真实交互结果：

| 首页 · 主题轮播与精选书目 | 图书详情 · 库存、试读与相关推荐 |
| :---: | :---: |
| [![首页](docs/screenshots/01-home.png)](docs/screenshots/01-home.png) | [![图书详情](docs/screenshots/02-book-detail.png)](docs/screenshots/02-book-detail.png) |
| **AI 荐书助手 · 基于本店知识库的问答** | **后台运营台 · 数据概览与库存预警** |
| [![AI 荐书助手](docs/screenshots/03-ai-assistant.png)](docs/screenshots/03-ai-assistant.png) | [![后台运营台](docs/screenshots/04-admin.png)](docs/screenshots/04-admin.png) |

## 架构总览

```text
┌──────────────────────────────────────────────────────────────────────┐
│  Browser (SPA)                                                       │
│  Vue 3 + Vue Router + Pinia + Tailwind CSS + TS                      │
│  ├─ 书目/分类/详情/购物车/收藏/评价/收货地址/登录注册/账号设置/订单/消息通知/后台/AI │
│  └─ localStorage: Bearer Token + X-Cart-Token（仅消费 JSON API）      │
└───────────────┬──────────────────────────────────────────────────────┘
                │  dev: Vite /api 代理 → :8080
                │  prod: 后端单端口托管 frontend/dist
                ▼
┌──────────────────────────────────────────────────────────────────────┐
│  Spring Boot 3 (backend/, JDK 17, Maven, HikariCP)                   │
│  Controller → Service → Repository → MySQL 8 / H2(demo)              │
│  ├─ AuthInterceptor (@RequireAuth / @RequireAdmin)                   │
│  ├─ auth_session 落库 Bearer 会话（仅存 SHA-256 哈希，重启/多实例共享）│
│  ├─ cart_item 落库购物车（X-Cart-Token，价格/库存实时查库）          │
│  ├─ user_favorite 登录用户收藏（幂等，失效行读取时过滤清理）          │
│  ├─ book_review 读者评价/评分（一人一书一条，列表批量汇总卡片徽标）    │
│  ├─ user_address 收货地址簿（增删改/设默认，同事务至多一个默认）      │
│  ├─ user_notification 站内通知（订单流转触发，失败只 warn 不拖垮主流程）│
│  │    + orders 收货快照三列（下单时纯文本拷贝，历史订单 null）          │
│  ├─ PBKDF2-HmacSHA256 (兼容旧 pbkdf2$ 格式 + 明文登录自动升级)        │
│  ├─ ApiResponse 统一响应 + GlobalExceptionHandler 统一异常            │
│  ├─ faq 表(enabled=true) + KnowledgeBase + KnowledgeSearchService     │
│  │    + AiChatService (DeepSeek v4.1 Flash RAG+快照降级+Embedding语义召回，思考档位默认 minimal，Key 仅读 ALI-KEY，无 Key 兜底)│
│  ├─ admin_audit_log 只追加审计（独立事务写，失败只 warn 不拖垮后台）  │
│  ├─ login_attempt 登录失败限流（按用户名落库，重启不丢/多实例共享）   │
│  └─ GET /api/health 公开探活（select 1 探库，库不通 503 人话提示）   │
└──────────────────────────────────────────────────────────────────────┘

BookStore/  ── 旧 Servlet + JSP + c3p0 + DBUtils（保留兼容，已标记退役）
```

### 目录结构

```text
folio-bookstore/
├── README.md
├── LICENSE
├── .github/workflows/ci.yml       # 旧工程编译 + 后端 mvn test + 前端 npm run build
├── sql/
│   ├── bookstore.sql              # MySQL 8 建库建表（17 张表 + orders 收货快照三列与 idempotency_key，生产结构基准）
│   ├── migration-2026-12-28-stock-cart.sql  # 旧库幂等迁移（book.stock + cart_item）
│   ├── migration-2026-12-28-session-faq.sql # 旧库幂等迁移（auth_session + faq）
│   ├── migration-2026-12-28-admin-audit.sql # 旧库幂等迁移（admin_audit_log，第 9 张表）
│   ├── migration-2026-12-28-login-throttle.sql # 旧库幂等迁移（login_attempt，第 10 张表）
│   ├── migration-2026-12-28-favorites.sql   # 旧库幂等迁移（user_favorite，第 11 张表）
│   ├── migration-2026-12-28-reviews.sql     # 旧库幂等迁移（book_review，第 12 张表）
│   ├── migration-2026-12-28-addresses.sql   # 旧库幂等迁移（user_address 第 13 张表 + orders 三列）
│   ├── migration-2026-12-28-order-status.sql # 旧库幂等迁移（orders status + 三个流转时间戳，回填并同步 state）
│   ├── migration-2026-12-28-notifications.sql # 旧库幂等迁移（user_notification，第 14 张表）
│   ├── migration-2026-12-28-order-idempotency.sql # 旧库幂等迁移（orders.idempotency_key + (user_id, idempotency_key) 唯一约束）
│   ├── migration-2026-12-28-search-log.sql # 旧库幂等迁移（search_log 搜索日志，第 15 张表，不存个人信息）
│   ├── migration-2026-12-29-category-sort.sql # 旧库幂等迁移（category.sort_order 展示排序列，默认 0）
│   ├── migration-2026-12-29-book-preview.sql # 旧库幂等迁移（book_preview_chapter，第 16 张表，外键 ON DELETE CASCADE）
│   ├── migration-2026-12-29-stock-alert.sql # 旧库幂等迁移（stock_alert_subscription，第 17 张表，缺货到货提醒订阅）
│   ├── migration-2026-12-30-hot-path-indexes.sql # 旧库幂等迁移（orders/cart_item/search_log 热路径四索引）
│   ├── migration-2026-12-31-order-remark.sql # 旧库幂等迁移（orders.buyer_remark 买家下单备注列）
│   ├── demo-seed.sql              # MySQL 幂等演示数据（demo- 前缀，含演示库存、8 条 FAQ 与 12 本×4 章演示试读导读；不含假地址/假通知）
│   └── demo-cleanup.sql           # 一键清理 demo 数据
├── backend/                       # 新后端（Spring Boot 3）
│   ├── pom.xml
│   └── src/main/
│       ├── java/com/bookstore/
│       │   ├── common/            # ApiResponse / BusinessException / GlobalExceptionHandler / Money
│       │   ├── config/            # AuthInterceptor / RequireAuth / RequireAdmin / WebConfig / SpaController
│       │   ├── domain/            # JPA 实体，严格映射 sql/bookstore.sql（含 AuthSessionEntity / FaqEntity / AdminAuditLogEntity / LoginAttemptEntity / UserFavoriteEntity / BookReviewEntity / UserAddressEntity / UserNotificationEntity）
│       │   ├── repository/        # Spring Data JPA Repository + Specification（含 UserAddressRepository / UserNotificationRepository）
│       │   ├── dto/               # 请求与响应 DTO（Bean Validation，含 FavoriteDto / BookReviewDto / AddressDto / ShippingSnapshot / NotificationDto）
│       │   ├── security/          # PasswordHasher / AuthService / AuthSession / LoginThrottleService（令牌仅哈希落库）
│       │   ├── service/           # Catalog / Cart / Order / Admin / Faq / AdminAudit / Favorite / BookReview / Address / Notification / KnowledgeBase / KnowledgeSearch / AiChat
│       │   └── controller/        # /api/** REST Controller
│       └── resources/
│           ├── application.yml        # MySQL 生产默认配置（环境变量外置）
│           ├── application-h2.yml     # H2 演示/test profile
│           └── db/h2/data.sql         # 与 demo-seed.sql 等价的 H2 演示数据
├── frontend/                      # 新前端（Vue 3 SPA）
│   ├── package.json / vite.config.ts / tailwind.config.js / tsconfig.json
│   └── src/
│       ├── api/                   # 类型化 fetch 客户端与 TS 类型
│       ├── stores/                # Pinia: auth / cart / favorites / notifications / preview / theme / toast
│       ├── router/                # Vue Router（history 模式）
│       ├── components/            # 冷白半透明细线导航（含通知铃铛未读徽标）、自研首页轮播 HeroCarousel、封面墙卡片、收藏心形按钮、星级、评价区、骨架屏、空态、AI 聊天窗等
│       └── views/                 # 首页/分类/详情/购物车/登录/注册/账号设置/我的收藏/收货地址/消息通知/订单/明细/后台/404
└── BookStore/                     # 旧工程（Servlet 3.0 / JSP / GBK，退役中）
```

### 持久层选型说明：Spring Data JPA（而非 MyBatis-Plus）

- 库表共 17 张且关系清晰（`orders → orderitem → book`、`user`、`category`、落库购物车 `cart_item`、落库会话 `auth_session`、登录用户收藏 `user_favorite`、读者评价 `book_review`、收货地址簿 `user_address`、站内通知 `user_notification`、知识库 `faq`、后台审计 `admin_audit_log`、登录失败限流 `login_attempt`、搜索日志 `search_log`、图书试读 `book_preview_chapter`、到货提醒订阅 `stock_alert_subscription`），JPA 实体映射 + 动态查询即可，无需维护 Mapper XML；仅列表排序用到一条 `LEFT JOIN` 聚合子查询的原生 SQL（`BookSearchCustomImpl`，见「列表排序与筛选（数据库层）」），目的是让 `ORDER BY` 与分页都在数据库层完成且 H2/MySQL 通用。
- 连携 HikariCP 与 `ddl-auto: none`（生产）/`create-drop`（H2 demo），MySQL 8 与 H2 之间切换只改 profile。
- 关键词 LIKE 通配符统一用 `escapeLike` + `escape '!'`，避免 `%`/`_` 注入匹配语义。

## 快速启动（H2 演示，无需 MySQL，约 1 分钟）

演示 profile 使用内存 H2（MySQL 兼容模式）并自动灌入 `demo-seed.sql` 等价数据：4 分类、12 本演示书、`demo / demo123456`、2 笔订单、8 条 `demo-faq-01..08` FAQ，以及 12 本演示书 × 4 章共 48 条固定 id（`demo-preview-XX-YY`）的「演示试读」导读种子。此 profile 下 `demo` 账号被授予后台管理权限，方便演示。**审计表、登录限流表、收藏表、评价表与收货地址簿均不灌任何假数据**（空状态是真实空状态），后台执行一次写操作后才会产生审计行，连续登录失败达阈值后才会产生 `login_attempt` 行，用户登录后点收藏才会产生 `user_favorite` 行，登录后发表评价才会产生 `book_review` 行，登录后在「收货地址」页新增才会产生 `user_address` 行；**站内通知表 `user_notification` 同样不灌任何假通知**（空列表与未读 0 是真实空状态），下单或订单状态真正流转后才会自动产生通知行；**到货提醒订阅表 `stock_alert_subscription` 也不灌任何假订阅行**，缺货图书被登录用户点击「到货提醒我」后才会产生行。演示中把 `demo` 账号锁住后，重启 H2 演示进程即可恢复（内存库，口令仍是 `demo123456`）。

```bash
# 终端 1：后端（JDK 17 + Maven）
cd backend
mvn spring-boot:run -Dspring-boot.run.profiles=h2
# 启动后：http://127.0.0.1:8080/api/books

# 终端 2：前端（Node 18+/20 + npm）
cd frontend
npm install
npm run dev
# 打开：http://127.0.0.1:5173
```

演示动线：**首页浏览 → 分类/搜索 → 按评分排序/仅看有货筛选（也可按价格排序、限定价格区间）→ 图书详情 → 加购物车（无需登录）→ 登录 demo/demo123456 → 提交订单 → 我的订单/明细 → 右下角 AI 荐书助手问答**；订单生命周期演示可接着走两条分支：**下单→取消订单看库存回补**（待发货详情点「取消订单」二次确认，库存回补、状态变已取消，重复取消库存不再变；后台对已取消订单发货被服务端 409 拒绝），以及 **后台发货→用户确认收货**（运营台对 PENDING 点「确认发货」→ 用户订单详情看时间线出现发货时间并点「确认收货」二次确认 → 状态变已完成）。订单文案只说明库存回补，本店未接入支付，不承诺退款或到账时效；登录后用户菜单可进入「账号设置」自助修改本人资料与密码（改密后其他设备会话失效、当前设备保持登录，demo 改密后按新密码登录）；`demo` 账号还可进入「运营台」体验图书/分类/订单发货管理、库存维护、**低库存预警与一键补货**（「库存预警」标签按阈值列出缺货/低库存图书，可逐本填写数量一键补货并写入审计）与「FAQ 管理」（增删改查/启停，保存后 AI 聊天窗与知识库检索立即生效），并在「操作审计」区只读查看每次后台写操作的留痕（时间/管理员/动作/对象/摘要，按时间倒序分页，无删除按钮）；图书详情页下滑的「读者评价」区可打分写评价、修改或删除本人评价（详见下方「评价体验路径」）；给一本书评价后回首页卡片可见星级徽标。收货地址动线：**收货地址簿增删改/设默认 → 购物车选地址下单 → 订单详情看收货快照**（地址之后改了/删了，历史订单快照不变）。

低库存预警体验路径：**登录 demo → 运营台（右侧/顶部「库存预警」标签，带预警数徽标）→ 默认阈值 5 下列出《三体》缺货 0 本、《数据密集型应用系统设计》3 本、《被讨厌的勇气》4 本、《算法导论》5 本，库存未知的《穷查理宝典》单列「库存未知 1」不计入预警 → 给《三体》填数量 10 点「一键补货」二次确认 → 提示已补货且库存变 10、该行从预警列表消失、图书管理页同步更新 → 「操作审计」出现「图书补货」记录**；`GET /api/admin/books/low-stock?threshold=3` 可临时改阈值（0 只留缺货；非法值 400 人话），对库存未知图书补货返回 409 拒绝、不编造库存。预警列表服务端分页（每页 10 本）+ 关键词搜索（书名/作者/分类，回车/按钮触发、清除回第 1 页，URL 同步 `lsQ/lsPage`、带参数进页自动切库存预警页签），统计徽标仍为全量口径、分页条按命中数 `filteredTotal`；无匹配显示「没有匹配的低库存图书」、无预警显示「暂无低库存图书」。

封面检查体验路径：**登录 demo → 运营台「图书管理」→ 点「封面健康检查」区的「封面检查」→ 查看汇总（共 N 本 / 正常 / 未设置 / 文件缺失 / 文件名不合法）与问题明细 → 有问题时逐条点「编辑补图」把该书载入左侧编辑表单上传封面并保存，然后点「重新检查」复查**；演示 12 本书封面均为 `demo-book-XX.jpg` 且文件真实存在，结果为全部正常（`okCount=12`、三类问题均为 0、「全部图书封面正常」）。该检查为纯只读报告，绝不自动修改 `book.image`、不删改文件、不自动生成或下载封面，也不写审计。

通知体验路径：**登录 demo 下单 → 导航栏铃铛未读徽标 +1 → 运营台对该订单点「确认发货」→ 铃铛未读再 +1 并出现「订单已发货」通知 → 进入「消息通知」点击该条：标记已读并直达 `/orders/{id}` 订单详情 → 在订单详情点「确认收货」→ 收到「订单已完成」通知 → 在消息通知页点「全部已读」→ 未读徽标消失（未读为 0）**；另可验证「下单 → 取消订单」产生「订单已取消，库存已回补」通知，且连续重复取消/重复发货/重复确认收货不会重复发通知。

下单幂等体验路径：前端在购物车结算页进入时自动生成 UUID v4 幂等键随 `Idempotency-Key` 头发送（下单失败保留同键供重试、成功后自动换新键）；也可用接口实测——`POST /api/orders` 带同一 `Idempotency-Key` 连发两次返回同一订单号，订单列表只 +1、库存只扣一次、未读通知只 +1，再换一个新 `Idempotency-Key` 下单则生成新订单；同键改收货地址或改非空购物车内容重发则返回 409 人话冲突。购物车结算区可填订单备注（选填、最多 200 字、trim 后存，超长 400 不静默截断），备注随订单在买家订单详情、后台订单列表与订单 CSV 导出（末列「订单备注」）可见；同键重放返回首单原备注、不被新请求改写，未填与历史订单为 null 不占位。

订单一键复购体验路径：**登录 demo/demo123456 → 「我的订单」列表任一笔订单卡片或订单详情页操作区点「再次购买」（待发货/已发货/已完成/已取消均可点，请求中按钮禁用防连点）→ 商品按当前售价与库存/99 上限规则合并进当前购物车 → 页面出现 toast 汇总与「再次购买结果」明细卡片（封顶/跳过原因逐条列出，不藏在 console）→ 点卡片「去购物车」按钮（或按钮旁「去购物车 →」链接）跳 `/cart` 核对数量、实时价格与导航徽标**。演示两笔订单（`demo-order-01` 含《深入理解计算机系统》《算法导论》各 1 本、`demo-order-02` 含《代码整洁之道》1 本）商品均有货可直接体验全量加入与重复点击累加；若订单中含缺货《三体》或已下架图书会自动跳过并在明细中说明，不阻塞其余图书加入（详见下方「订单一键复购契约」）。

我的订单分页/筛选/搜索体验路径：**登录 demo/demo123456 → 「我的订单」→ 顶部状态胶囊（全部/待发货/已发货/已完成/已取消）切换筛选 → 搜索框输入书名（如「算法」）或订单号片段回车/点「搜索」→ 订单多时用底部上一页/下一页翻页（每页 10 笔）**；筛选、关键词与页码同步在 URL query（`status`/`q`/`page`），刷新或从订单详情返回不丢；无订单时显示「还没有订单」，筛选/搜索无结果时显示「没有符合条件的订单」并可一键清除筛选。

运营台订单分页/筛选/搜索体验路径：**登录 demo/demo123456 → 「运营台」→「订单管理」→ 状态胶囊（全部/待发货/已发货/已完成/已取消）切换筛选 → 搜索框输入订单号、书名或用户名片段（如「demo」或「算法」）回车/点「搜索」→ 订单多时用底部上一页/下一页翻页（每页 10 笔，「共 N 笔」为服务端真实总数）**；切换筛选/搜索回第 1 页并清空批量发货已选，「全选本页待发货」只勾选当前页待发货单；无订单时显示「还没有订单」，筛选/搜索无结果时显示「没有符合条件的订单」并可一键清除筛选；「导出 CSV」按当前状态 + 关键词导出全部命中单（不分页、最多前 5000 单）。运营台顶部数据概览（今日/累计订单、状态分布等）走独立全量聚合接口，不受订单列表分页影响、数字不会因分页变小。

收货地址与快照体验路径：**用户菜单进入「收货地址」→ 新增两条地址（第二条设默认）→ 列表默认在前且只有一个默认 → 购物车结算区选第一条地址下单 → 订单详情看收货快照 → 回头修改/删除该地址，历史订单快照不变 → 删默认地址后另一条自动升默认**。地址簿最多 10 条，空地址簿是真实空状态；没有地址时仍可按旧流程下单，后端回退用注册时的 `user.address` 字符串快照（收货人用用户名、电话可空），不编造收货信息。忘记录入收货信息的历史订单显示「历史订单未记录收货信息」。

收藏体验路径：**登录 demo → 在首页卡片封面右上角或图书详情页点心形「收藏」→ 用户菜单 / 导航进入「我的收藏」→ 取消收藏或一键加入购物车**（《三体》缺货时按钮禁用并人话提示）；收藏落库，刷新页面或换设备登录后仍在，空收藏是真实空状态（演示数据不含假收藏行）。

到货提醒体验路径：**打开缺货的《三体》（`demo-book-06`，库存 0）详情页 → 购买区显示「到货提醒我」（未登录点击提示并跳登录页，登录回跳后显示该按钮）→ 点击订阅后变为「已订阅到货提醒（点击取消）」，个人中心「账号设置」下方「到货提醒」区出现《三体》（状态「等待中」）→ 用另一浏览器/退出后登录 demo 进入运营台把《三体》库存改为 10（保存或一键补货）→ 原订阅账号铃铛未读 +1、「消息通知」出现「订阅图书已到货」且正文含「三体」「已到货」→ 点击该通知标记已读并跳回 `/books/demo-book-06` → 个人中心「到货提醒」状态变「已通知」**；有货后详情页不再显示订阅按钮（直接订阅有货书返回 409「这本书现在有货，可以直接购买」）。再次缺货且想继续接收提醒时，需重新点击订阅（重置为等待中）。

收藏降价提醒体验路径：**登录用户收藏一本书 → 后台单本编辑把该书价格调低保存 → 收藏者铃铛未读 +1、「消息通知」出现「收藏图书已降价」且正文含真实旧价→新价 → 点击标记已读并跳回图书详情**；涨价/同价不发，批量导入改价不触发（防通知轰炸），未收藏者收不到。

评价体验路径：**登录 demo → 图书详情页下滑到「读者评价」→ 点 5 星、写下感受并提交 → 平均分与列表即时刷新 → 改成 4 星（仍只有一条，平均分变 4.0）→ 删除我的评价后回到「还没有评价，来写第一条吧」**；未登录时该区显示引导登录提示，不白屏、不吞错。**给一本书评价后回首页，卡片上即可看到星级徽标**（首页 / 分类 / 搜索结果 / 我的收藏共用 `BookCard`，显示真实平均分一位小数与评价条数；无评价显示弱化的「暂无评分」，不编造 0 分）。演示数据不含假评价行，无评价时 `averageRating=null`、`reviewCount=0` 是真实空状态。

库存三种状态演示（均为 demo 假数据）：在首页/详情/AI 检索结果卡查看《深入理解计算机系统》「库存 12」、《三体》「缺货」（加入购物车按钮禁用）、《穷查理宝典》「库存未知」；在 AI 聊天窗输入书名可看到兜底回答分别报实际数字 / 缺货 / 未知。下单成功会实时扣减已知库存；库存不足时整单失败并指出书名。

> **H2 与生产 MySQL 的区别**：H2 数据仅存于内存，进程退出即清空；H2 的 MySQL 兼容模式在字符集排序、全文检索、JSON 函数和事务隔离细节上与 MySQL 8 不完全一致；生产必须使用默认 MySQL profile + `sql/bookstore.sql`。

## 生产启动（MySQL 8）

```bash
# 1. 新装库：建库建表并导入演示数据（可选）
mysql -u <用户> -p < sql/bookstore.sql
mysql -u <用户> -p bookstore < sql/demo-seed.sql

# 已有旧库（无 book.stock / cart_item）：执行幂等迁移脚本，可重复执行不报错
mysql -u <用户> -p bookstore < sql/migration-2026-12-28-stock-cart.sql
# 已有旧库（无 auth_session / faq）：执行幂等迁移脚本，可重复执行不报错
mysql -u <用户> -p bookstore < sql/migration-2026-12-28-session-faq.sql
# 已有旧库（无 admin_audit_log）：执行幂等迁移脚本，可重复执行不报错
mysql -u <用户> -p bookstore < sql/migration-2026-12-28-admin-audit.sql
# 已有旧库（无 login_attempt）：执行幂等迁移脚本，可重复执行不报错
mysql -u <用户> -p bookstore < sql/migration-2026-12-28-login-throttle.sql
# 已有旧库（无 user_favorite）：执行幂等迁移脚本，可重复执行不报错
mysql -u <用户> -p bookstore < sql/migration-2026-12-28-favorites.sql
# 已有旧库（无 book_review）：执行幂等迁移脚本，可重复执行不报错
mysql -u <用户> -p bookstore < sql/migration-2026-12-28-reviews.sql
# 已有旧库（无 user_address / orders 收货快照三列）：执行幂等迁移脚本，可重复执行不报错
mysql -u <用户> -p bookstore < sql/migration-2026-12-28-addresses.sql
# 已有旧库（无 orders.status / 流转时间戳）：执行幂等迁移脚本，按 state 回填并同步布尔列，可重复执行不报错
mysql -u <用户> -p bookstore < sql/migration-2026-12-28-order-status.sql
# 已有旧库（无 user_notification 表）：执行幂等迁移脚本，可重复执行不报错
mysql -u <用户> -p bookstore < sql/migration-2026-12-28-notifications.sql
# 已有旧库（无 orders.idempotency_key / 下单唯一约束）：执行幂等迁移脚本，可重复执行不报错
mysql -u <用户> -p bookstore < sql/migration-2026-12-28-order-idempotency.sql
# 已有旧库（无 search_log 搜索日志表）：执行幂等迁移脚本，可重复执行不报错
mysql -u <用户> -p bookstore < sql/migration-2026-12-28-search-log.sql
# 已有旧库（无 category.sort_order）：执行幂等迁移脚本，可重复执行不报错（存量默认 0，按名称升序兜底）
mysql -u <用户> -p bookstore < sql/migration-2026-12-29-category-sort.sql
# 已有旧库（无 book_preview_chapter 图书试读章节表）：执行幂等迁移脚本，可重复执行不报错（不灌演示正文）
mysql -u <用户> -p bookstore < sql/migration-2026-12-29-book-preview.sql
# 已有旧库（无 stock_alert_subscription 到货提醒订阅表）：执行幂等迁移脚本，可重复执行不报错（不灌假订阅行）
mysql -u <用户> -p bookstore < sql/migration-2026-12-29-stock-alert.sql

# 2. 配置环境变量（切勿写入仓库）
export BOOKSTORE_DB_URL="jdbc:mysql://127.0.0.1:3306/bookstore?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Shanghai&characterEncoding=utf8"
export BOOKSTORE_DB_USER="<你的用户名>"
export BOOKSTORE_DB_PASSWORD="<你的口令>"
export BOOKSTORE_ADMIN_USERS="<管理员用户名,逗号分隔>"
# 可选 AI（阿里云百炼 MaaS · DeepSeek v4.1 Flash，OpenAI 兼容）：
# Key 只从环境变量读取；不设置则走知识库检索兜底、不发任何外部请求。
# Windows 用户环境变量名为 ALI-KEY（可用系统“环境变量”界面或
# [Environment]::SetEnvironmentVariable('ALI-KEY','<你的阿里云 MaaS API Key>','User') 设置）；
# Linux/macOS 用 ALI_KEY 传入（application.yml 兼容旧名 BOOKSTORE_AI_API_KEY）。
export ALI_KEY="<你的阿里云 MaaS API Key>"
# export BOOKSTORE_AI_BASE_URL="https://ws-02w9ry89tsm6g0t7.cn-beijing.maas.aliyuncs.com/compatible-mode/v1"  # 默认值可不设
# export BOOKSTORE_AI_MODEL="deepseek-v4.1-flash"  # 默认值可不设
# export BOOKSTORE_AI_FALLBACK_MODEL="deepseek-v4.1-flash-1214"  # 降级模型快照，默认可不设
# export BOOKSTORE_AI_REASONING_EFFORT="minimal"  # 思考档位，minimal 为最低（可选 low/medium/high/xhigh/max）

# 3. 构建前端并由后端单端口托管（也可分开部署）
cd frontend && npm install && npm run build && cd ..
cd backend && mvn -B package -DskipTests
java -jar target/bookstore-backend-1.0.0.jar
# 访问 http://127.0.0.1:8080/
```

- **开发代理**：`frontend/vite.config.ts` 将 `/api` 代理到 `http://127.0.0.1:8080`（可用 `VITE_API_TARGET` 覆盖），SPA 不直接写后端域名。
- **生产部署方式 A（推荐单端口）**：把 `frontend/dist/` 内容复制到 `backend/src/main/resources/static/` 后重新打包，或设置 `BOOKSTORE_FRONTEND_DIR=/abs/path/frontend/dist`；`SpaController` 将非 `/api` 的前端路由转发至 `index.html`。
- **生产部署方式 B（前后端分离）**：Nginx 托管 `frontend/dist` 并 `proxy_pass /api/ → 后端`，同时 `BOOKSTORE_CORS_ORIGINS` 配置前端来源。

## 环境变量

| 变量 | 默认值 | 说明 |
| --- | --- | --- |
| `BOOKSTORE_DB_URL` | `jdbc:mysql://127.0.0.1:3306/bookstore?...` | JDBC URL（生产 MySQL 8） |
| `BOOKSTORE_DB_USER` / `BOOKSTORE_DB_PASSWORD` | `root` / 空 | 数据库账号口令，**只放环境变量** |
| `BOOKSTORE_DB_DRIVER` | `com.mysql.cj.jdbc.Driver` | JDBC 驱动类 |
| `BOOKSTORE_DB_POOL_SIZE` | `10` | HikariCP 最大连接数 |
| `BOOKSTORE_ADMIN_USERS` | 空（H2 profile 默认 `demo`） | 逗号分隔的管理员用户名，后台接口鉴权依据 |
| `BOOKSTORE_TIME_ZONE` | `Asia/Shanghai` | 业务时钟时区（配置项 `bookstore.time-zone`，IANA 时区名）：落库 `LocalDateTime` 与接口裸时间均取此时区墙钟；默认契约下前后端统一按 `Asia/Shanghai` 解析显示，不受服务器/浏览器系统时区影响。**非法时区名启动即报错，不静默回退** |
| `BOOKSTORE_LOW_STOCK_THRESHOLD` | `5` | 后台低库存预警默认阈值：`stock` 非 null 且 `≤` 阈值即预警（`0` 仅缺货预警）；`stock=null` 库存未知不计入预警，查询参数 `threshold` 可临时覆盖（0~100） |
| `BOOKSTORE_AUTH_TTL_HOURS` | `12` | Bearer 会话令牌有效期（落库 `auth_session`，仅存 SHA-256 哈希；剩余有效期不足一半时滑动续期） |
| `BOOKSTORE_AUTH_MAX_SESSIONS_PER_USER` | `10` | 每用户并发会话上限：登录/注册发新会话后若该用户会话总数超限，按创建时间淘汰最旧的超额会话（刚登录的会话不会被淘汰），防多次登录/多设备无限累积有效令牌；≤0 钳制为 1，没有关闭档 |
| `BOOKSTORE_LOGIN_MAX_FAILURES` | `5` | 登录失败限流阈值：同一用户名连续失败达此次数后锁定（落库 `login_attempt`，成功登录清零） |
| `BOOKSTORE_LOGIN_LOCK_MINUTES` | `15` | 登录失败锁定时长（分钟）；锁定期内即使口令正确也拒绝并提示大约还需等待的分钟数 |
| `BOOKSTORE_LOGIN_FAILURE_WINDOW_MINUTES` | `30` | 登录失败计数窗口（分钟）：计数只在窗口内累积，距上次失败超过窗口的旧计数作废、过期行机会式清理（锁定中的行不删）；≤0 钳制为 1 |
| `BOOKSTORE_NOTIFICATION_READ_RETENTION_DAYS` | `180` | 已读站内通知保留天数：发新通知成功后机会式清理接收人自己超期的已读行（按 `coalesce(read_at, created_at)` 严格早于截止时间判定，未读永不删、他人行不动），防 `user_notification` 只增不减；≤0 钳制为 1，没有关闭档 |
| `BOOKSTORE_ADMIN_AUDIT_RETENTION_DAYS` | `365` | 后台审计日志保留天数：写新审计成功后机会式清理 `created_at` 严格早于截止时间的超期行，防 `admin_audit_log` 只增不减；小于 30 钳制为 30（审计下限保护），没有关闭档，清理失败只 warn 不影响已写入的审计行 |
| `BOOKSTORE_REGISTER_RATE_LIMIT_PER_WINDOW` / `BOOKSTORE_REGISTER_RATE_LIMIT_WINDOW_MINUTES` | `10` / `10`（H2 演示/测试 profile 默认放宽为 `100000`，可用同一环境变量收紧） | 注册限流（公开接口防批量刷号）：单 IP 滑动窗口默认 10 次/10 分钟，全部进入业务层的尝试都计数，超限 429「注册太频繁了，请约 N 分钟后再试」且不创建用户；≤0 钳制为 1，想放宽调大、没有关闭档。内存计数、重启清零，多实例各实例独立计数 |
| `BOOKSTORE_LOGIN_IP_FAILURE_LIMIT` / `BOOKSTORE_LOGIN_IP_FAILURE_WINDOW_MINUTES` | `30` / `10`（H2 演示/测试 profile 默认放宽上限为 `100000`，可用同一环境变量收紧） | 登录失败 IP 限流（与按用户名锁定互补，挡换用户名密码喷洒）：单 IP 滑动窗口默认 30 次失败/10 分钟，只统计失败、成功不计数不清零，超限 429「登录失败次数过多，请约 N 分钟后再试」且不给用户名计数；≤0 钳制为 1，想放宽调大、没有关闭档。内存计数、重启清零，多实例各实例独立计数 |
| `BOOKSTORE_SECURITY_HSTS_ENABLED` | `false` | 是否发送 HSTS 头（`Strict-Transport-Security`）；默认关，演示/本地 HTTP 无条件发会锁死浏览器，确认全站 HTTPS 后再开启 |
| `BOOKSTORE_HEALTH_CACHE_SECONDS` | `2` | 健康探针探库结果缓存秒数：公开 `GET /api/health` 防高频刷探活占满连接池，TTL 内只探库一次（并发单飞、成功/失败都缓存、恢复最多延迟一个 TTL）；钳制 0–60，`0`=不缓存每次真探（排障看实时状态） |
| `BOOKSTORE_COMPRESSION_ENABLED` | `true` | 服务端 gzip 压缩开关：只压文本类响应（HTML/CSS/JS/JSON/SVG、≥1KB），图片已压缩不重复压；前置反向代理已压缩时可设 `false` 避免双重压缩 |
| `BOOKSTORE_SHUTDOWN_TIMEOUT` | `30s` | 优雅停机（`server.shutdown=graceful`）时等在途请求完成的最长等待，超时强停 |
| `BOOKSTORE_TOMCAT_MAX_THREADS` / `BOOKSTORE_TOMCAT_ACCEPT_COUNT` / `BOOKSTORE_TOMCAT_CONNECTION_TIMEOUT` / `BOOKSTORE_TOMCAT_MAX_HEADER_SIZE` | `200` / `100` / `20s` / `16KB` | Tomcat 线程/排队/连接超时/请求头大小上限（默认值贴近框架默认、显式化可调） |
| `BOOKSTORE_DB_VALIDATION_TIMEOUT` / `BOOKSTORE_DB_MAX_LIFETIME` | `5000` / `1800000`（毫秒） | Hikari 连接存活校验超时（须小于 `connection-timeout`）与连接最长寿命（到期回收重建） |
| `ALI-KEY`（优先）/ `ALI_KEY` / `BOOKSTORE_AI_API_KEY`（兼容旧名） | 空 | 阿里云百炼 MaaS API Key，**只从环境变量读取，绝不写入仓库/日志**；默认空为「知识库模式」，不发任何外部模型/Embedding 请求、只查本店书目与 FAQ，配了 Key 才走 DeepSeek 且仍只依据检索结果 |
| `BOOKSTORE_AI_BASE_URL` | `https://ws-02w9ry89tsm6g0t7.cn-beijing.maas.aliyuncs.com/compatible-mode/v1` | 阿里云百炼 MaaS 兼容 OpenAI 的接口地址（Bearer API Key） |
| `BOOKSTORE_AI_MODEL` | `deepseek-v4.1-flash` | 对话主模型（DeepSeek v4.1 Flash） |
| `BOOKSTORE_AI_FALLBACK_MODEL` | `deepseek-v4.1-flash-1214` | 主模型失败/空答自动降级的同系列快照模型，再失败回知识库兜底 |
| `BOOKSTORE_AI_REASONING_EFFORT` | `minimal` | 思考档位（OpenAI 兼容字段 `reasoning_effort`）：`minimal` 最低，可选 `low` / `medium` / `high` / `xhigh` / `max` |
| `BOOKSTORE_AI_EMBEDDING_MODEL` / `BOOKSTORE_AI_EMBEDDING_ENABLED` | `qwen3.7-text-embedding-flash` / `true` | Qwen 文本 Embedding 语义召回补充（关键词命中排前、余弦阈值 0.35、向量按内容哈希缓存）；无 Key 时自动关闭 |
| `BOOKSTORE_AI_TIMEOUT` | `30` | 模型/Embedding 请求超时秒数 |
| `BOOKSTORE_AI_RATE_LIMIT_PER_MINUTE` / `BOOKSTORE_AI_RATE_LIMIT_GLOBAL_PER_MINUTE` | `20` / `120` | AI 对话限流（公开接口防刷额度）：60 秒滑动窗口单 IP 与全局双层上限，超限 429「提问太频繁了，请约 N 秒后再试」且不调用大模型；≤0 钳制为 1，想放宽调大、没有关闭档。内存计数、重启清零，多实例各实例独立计数 |
| `BOOKSTORE_TRUST_PROXY_HEADERS` | `false` | 是否信任 `X-Forwarded-For` 解析客户端 IP（AI/注册限流共用 `ClientIpResolver`）；仅部署在可信反向代理之后才开启，默认只认 remoteAddr 防伪造绕过 |
| `BOOKSTORE_IMAGES_DIR` | `../BookStore/WebRoot/images` | 封面上传/读取目录；演示封面同时打包在 `backend/src/main/resources/covers/`，目录缺失时 `/api/images` 自动回退打包封面，不依赖启动目录。封面来源见 `docs/cover-sources.md` |
| `BOOKSTORE_FRONTEND_DIR` | `../frontend/dist` | 生产静态 SPA 目录 |
| `BOOKSTORE_SPA_ENABLED` | `true` | 是否启用 SPA history 回退 |
| `BOOKSTORE_CORS_ORIGINS` | `http://localhost:5173,http://127.0.0.1:5173` | 开发 CORS 白名单 |
| `SERVER_PORT` | `8080` | 后端端口 |

## JSON API 一览

统一响应 `{ code, message, data, timestamp }`；错误码对应 HTTP 状态（400 参数错误、401 未登录、403 无权限、404 不存在、409 冲突、500 通用提示，不泄露内部异常）。

| 方法 | 路径 | 鉴权 | 说明 |
| --- | --- | --- | --- |
| GET | `/api/books?page=1&size=9&categoryId=&q=&sort=&inStockOnly=&minPrice=&maxPrice=` | 公开 | 书目分页/分类/关键词 + **排序与筛选**（详见下方「列表排序与筛选（数据库层）」）：`sort` 可选 `name`（默认，书名升序）/`priceAsc`/`priceDesc`/`ratingDesc`/`reviewCountDesc`，`inStockOnly=true` 只留 `stock>0`（null 未知与 0 缺货都排除），`minPrice`/`maxPrice` 为含边界的价格区间；全部可选，不传时行为与旧版完全一致；**非法 sort、负价格、非有限数字、`minPrice > maxPrice` 均返回 400 人话提示说明可选值/原因**，不静默忽略、不 500。返回 `stock`：null 未知 / 0 缺货 / >0 在售库存；每项另带真实 `averageRating`（一位小数，无评价为 null、不编造 0 分）与 `reviewCount`（无评价为 0），由一次 `GROUP BY` 批量汇总，无 N+1 |
| GET | `/api/books/suggest?q=&limit=8` | 公开 | **搜索联想建议**（固定路径 `/books/suggest` 精确匹配优先于 `/books/{id}`，不会被当成图书 id）：`q` 缺失或 trim 后为空返回 **200 `data:[]`**（不查库、绝不全表返回）；**q 超 50 字符选定返回 400 人话**（不静默截断、不 500）。`limit` 可选默认 **8**，合法 **1~10** 整数，`0`/负数/超 10/空串/非数字/小数均 **400 人话**。匹配为**书名包含 q 或作者包含 q**（`lower` + `like`，英文大小写不敏感、中文按子串；只匹配书名/作者，不匹配简介）。排序与条数上限在**同一条数据库 JPQL 查询**内先 `ORDER BY` 再由 `PageRequest` `LIMIT` 截断，不全表拉回内存：**书名以 q 开头优先（0）→ 书名包含其次（1）→ 仅作者命中最后（2）→ 同档 `name asc, id asc` 稳定排序**。LIKE 模式沿用 `escapeLike`（`!`→`!!`、`%`→`!%`、`_`→`!_`）并配 `escape '!'`，`%` / `_` 仅按字面匹配；反斜杠 `\` 在显式 `escape '!'` 下不是转义符，也按普通字符字面匹配。每项只返回精简字段 `id`、`name`、`author`、`categoryName`、`price`、`imageUrl`（值取自现有 `book.image` 封面标识，前端经 `coverUrl` 转 `/api/images/...`）与 `matchType`（枚举仅 `TITLE`=书名命中，含书名与作者同时命中；`AUTHOR`=仅作者命中），**不含评分、库存字段**。前端 `AppNav` 桌面与移动搜索框共用 250ms 防抖联想：封面小图/书名/作者/价格/命中标签下拉展示，上下键选择、Enter 直达 `/books/{id}` 并清空收起、Esc/点击外部关闭，空输入不请求、无结果显示「没有找到相关图书」、失败静默收起不阻塞原回车搜索，请求序号防旧结果覆盖新输入 |
| GET | `/api/books/hot-keywords?limit=8` | 公开 | **热门搜索词（近 7 天真实聚合）**：固定路径字面量优先于 `/books/{id}`（不被当成图书 id），无需登录，`ApiResponse` 包装 `[{ keyword, count }]`；窗口 `created_at >= now - 7天`（按注入 `Clock`），按规范化关键词分组计数，排序 **count 降序 → 最近一次搜索时间降序 → keyword 升序**，默认 Top 8；`limit` 采用**钳制 + 默认回退（不 400）**：越界数值钳制到 1~20，非整数/空白回退 8。无数据返回 `[]` 绝不塞默认词。记录侧仅在 `GET /api/books` 带非空 `q` 且 `page=1` 时记一次（`result_count` 取 `totalElements`），60 秒内同词去重，只存词/结果数/时间不存任何个人信息，失败隔离不影响搜索（详见下方「热门搜索词契约」） |
| GET | `/api/books/{id}` | 公开 | 书目详情（含真实 `stock` 与同口径 `averageRating` / `reviewCount`） |
| GET | `/api/books/{id}/related?limit=6` | 公开 | **相关推荐**：排除本书自身，候选在数据库层分三池各取上限 50 条（同作者池、同分类池、按真实平均分预排序的补齐热门池）合并去重（≤150 条，绝不全表拉回），排序为**同作者优先 → 同分类其次 → 补齐最后，组内再按真实平均分降序（无评价 `averageRating=null` 排有分之后，绝不编造 0 分）→ 评价数降序 → 书名/id 升序**。每项含 `BookDto` 全部现有字段（`averageRating` 一位小数或 null、`reviewCount`、`stock` 等）外加 `reason`，取值仅 `SAME_AUTHOR`（同作者，含同作者且同分类）/ `SAME_CATEGORY`（非同一作者但同分类）/ `POPULAR`（其他分类补齐项，如实标注不冒充同分类）。`limit` 可选默认 6，合法 1~12 整数；`0`、负数、超 12、非数字/小数/空串均 **400 人话**（提示含 `limit`），不 500；图书不存在 **404**「这本书不存在或已下架」（与详情同口径，无需登录）。评分复用一次 `aggregateByBookIds` `GROUP BY` 批量汇总，无 N+1 |
| GET | `/api/books/{id}/preview` | 公开 | **免费试读前 10%（严格字数上限，不泄露上限外正文）**：返回 `{ bookId, totalChapters, totalChars, previewLimitChars, previewPercent: 10, chapters: [{ chapterNo, title, content, charCount, readable, truncated }], hasPreview }`。`previewLimitChars = totalChars / 10`（向下取整），按 `chapterNo` 升序消耗额度：完整落入额度的章原样返回（`readable=true, truncated=false`），跨界章正文 `substring` 截断到剩余额度并标 `truncated=true`，后续锁定章仅回目录标题且 **`content=""`、`readable=false`**（前端显示「购买后解锁」）。章节 `charCount` 为整章完整字数（篇幅元数据），所有返回 `content` 长度之和恒 `≤ previewLimitChars`。书不存在 **404**「图书不存在或已下架」；无试读行或总字数 <10 导致额度为 0 时 **`hasPreview=false, chapters=[]`** 如实空状态，绝不编造正文或强行多给第一章 |
| GET | `/api/books/previewable-ids` | 公开 | 有公开可读试读的图书 id 列表（固定路径精确匹配优先于 `/books/{id}`；一条 `GROUP BY book_id HAVING SUM(char_count) >= 10` 查询得出，与 `hasPreview=true` 口径完全一致，无 N+1），供前端书卡一次性判断「可试读」徽标（Pinia `preview` store 缓存） |
| GET | `/api/admin/books/{id}/preview-chapters` | 管理员（类级+方法级 `@RequireAdmin`） | 后台试读章节列表（按 `chapterNo` 升序，**管理端可见完整 `content`** 与 `id/charCount/createdAt/updatedAt`）；图书不存在 **404**；未登录 **401**、非管理员 **403**；只读不写审计 |
| POST | `/api/admin/books/{id}/preview-chapters` `{chapterNo,title,content}` | 管理员（类级+方法级 `@RequireAdmin`） | 新增试读章节：`chapterNo` 为 ≥1 整数、`title` trim 后非空 ≤200 字、`content` trim 后非空 ≤20000 字（Bean Validation + Service 双重校验，非法 **400 人话**）；图书不存在 **404**；同书 `chapterNo` 重复（预查或数据库 `book_preview_chapter_book_no_UQ` 唯一约束兜底）**409**「第 N 章试读章节已存在，请更换章序或直接编辑原章节」。`charCount` 由服务端按 `content.length()` 计算落库。成功写 **1 条** `PREVIEW_CREATE` 审计（`targetType=BOOK_PREVIEW`），失败不写审计 |
| PUT | `/api/admin/books/{id}/preview-chapters/{chapterId}` `{chapterNo,title,content}` | 管理员（类级+方法级 `@RequireAdmin`） | 修改试读章节：字段校验同上；图书不存在 **404**；章节 id 不存在或不属于该书统一 **404**「试读章节不存在或不属于这本书」；改成与其他章节冲突的 `chapterNo` **409**「第 N 章试读章节已存在，请更换章序后再保存」（与自身同章序不冲突）。成功写 **1 条** `PREVIEW_UPDATE` 审计（`targetType=BOOK_PREVIEW`） |
| DELETE | `/api/admin/books/{id}/preview-chapters/{chapterId}` | 管理员（类级+方法级 `@RequireAdmin`） | 删除试读章节：图书不存在或章节不属于该书 **404**；成功删除返回 message「试读章节已删除」并写 **1 条** `PREVIEW_DELETE` 审计（`targetType=BOOK_PREVIEW`，删除前留存快照摘要） |
| GET | `/api/admin/knowledge/overview` | 管理员（类级+方法级 `@RequireAdmin`） | **知识库维护概览统计（只读真实聚合、无 N+1、不写审计）**：返回 `{ bookCount, categoryCount, faqCount, enabledFaqCount, previewChapterCount, previewCoveredBookCount, zeroResultWindowDays, zeroResultKeywordCount, zeroResultKeywords }`。其中 `bookCount/categoryCount/faqCount/enabledFaqCount/previewChapterCount/previewCoveredBookCount` 来自 `count` / `count distinct` 单条聚合查询；`zeroResultWindowDays=30`，`zeroResultKeywordCount` 为近 30 天 `result_count=0` 的**去重关键词数**（单条 `count(distinct keyword)` 查询，区别于同词多次搜索行数），`zeroResultKeywords` 复用既有 Top 10 零结果词聚合。未登录 401 / 非管理员 403 |
| GET | `/api/categories` | 公开 | 分类列表（按 `sort_order` 升序、同值按名称升序稳定排序），每项含 `id/name/description/bookCount/sortOrder`（`bookCount` 为 `long`）：`bookCount` 由一次 `GROUP BY` 聚合回填、无书分类为 0，无 N+1；`category_id` 为 NULL 的图书不计入任何分类，也不生成「未分类」伪分类（前台分类胶囊、首页分类入口与专题均直接按接口顺序渲染，不做前端再排序） |
| POST | `/api/auth/register` / `/api/auth/login` | 公开 | 注册/登录（PBKDF2 校验，返回 256 位随机 Bearer token；**仅令牌 SHA-256 哈希落库 `auth_session`**，重启/多实例共享，登录/注册发新会话时顺带全局清理全部已过期会话行（用户永不回来也不会留表）；每用户最多保留 10 个会话（`BOOKSTORE_AUTH_MAX_SESSIONS_PER_USER` 可调），超限淘汰最旧、刚登录的会话不会被淘汰）；登录按用户名限流（默认连续失败 5 次锁 15 分钟，落库 `login_attempt`，成功清零）+ 登录失败按 IP 限流（默认 30 次失败/10 分钟滑动窗口，只数失败、成功不清零，挡换用户名喷洒，超限 429；用户名不存在时跑 dummy PBKDF2 校验对齐耗时防枚举）；注册按 IP 限流（默认 10 次/10 分钟滑动窗口，超限 429 且不建用户，见环境变量表） |
| GET / POST | `/api/auth/me` / `/api/auth/logout` | 登录 | 当前用户 / 退出（删除会话行；滑动续期在剩余有效期 ≤ TTL/2 时才写库） |
| GET / PUT | `/api/profile` | 登录（`@RequireAuth`） | 查看/修改**本人**资料：仅 `phone` / `cellphone` / `email` / `address`（沿用 `user` 表已有字段），用户名不可改（已写入订单与 `auth_session` 快照）；目标用户只从登录会话取，请求体里伪造 `userId` / `username` / `admin` 一律忽略；Bean Validation 人话报错 |
| POST | `/api/profile/password` `{currentPassword,newPassword}` | 登录（`@RequireAuth`） | 修改密码：校验当前密码（错则 400「当前密码不正确，请重新输入」）、新密码 6-100 字符人话报错、沿用 PBKDF2-HmacSHA256 哈希；成功后删除该用户**除当前会话外**的全部 `auth_session` 行，响应与日志均不含口令/令牌 |
| GET/POST/PUT/DELETE | `/api/cart` `/api/cart/items` `/api/cart/items/{bookId}` | 匿名可用 | 购物车增删改查（`X-Cart-Token`，落库 `cart_item`；返回 `warnings` 提示失效书/库存不足，条目含真实 `stock`；购物车 7 天未更新整车过期，查看/加购/改量/删除/复购合并/下单任一路径先清过期车，旧书不复活进新订单；访客永不回来的废弃车由加购成功后机会式全局清理（整车最近更新超 7 天才删、活跃车旧行保留、清理失败不影响加购）） |
| GET | `/api/favorites?page=&size=&q=` | 登录（`@RequireAuth`） | 本人收藏**服务端分页**（`page` 默认 1、`size` 默认 12，钳制 page≥1、size 1~50，非数字 400 人话）+ 可选 `q` 书名/作者关键词（trim 后不区分大小写模糊匹配，`%`/`_` 转义按字面）；响应 `PageResponse<FavoriteDto>`（`items/page/size/totalElements/totalPages`，`totalElements` 为筛选后条数），按收藏时间倒序（`created_at desc, id desc`，DB 层 JOIN 图书表筛选分页）；每项 `FavoriteDto { book: BookDto, favoritedAt }`，`book` 含完整图书信息与真实 `stock` 及 `averageRating` / `reviewCount`（本页一次批量汇总）；图书已删除的失效行读取时过滤并顺带清理残留，不 500、不返回幽灵书 |
| GET | `/api/favorites/ids` | 登录（`@RequireAuth`） | 本人全部已收藏 `bookId` 字符串数组（轻量接口，供前端 store 判断全站收藏按钮状态，不含书目详情）；失效行不返回并顺带清理；未登录 401 |
| POST | `/api/favorites/{bookId}` | 登录（`@RequireAuth`） | 收藏一本书，幂等（重复收藏同一本不报错、不产生重复行），返回该收藏项 `FavoriteDto`；bookId 不存在返回 404「图书不存在或已下架，无法收藏」 |
| DELETE | `/api/favorites/{bookId}` | 登录（`@RequireAuth`） | 取消收藏，幂等（未收藏过也返回成功）；目标用户只从登录会话 `AuthContext` 取，控制器不接收请求体，绝不接受传入 userId |
| GET | `/api/books/{id}/stock-alert` | 公开（带有效 Bearer token 时返回本人状态） | **查询到货提醒订阅状态**（不改动 `BookDto` / 详情接口契约，独立轻量接口供按钮查询）：返回 `{ bookId, subscribed, notified, notifiedAt, createdAt }`；匿名或无效 token 返回 **200 `subscribed=false`** 不报错；书不存在 **404**「图书不存在或已下架」（详见「缺货到货提醒订阅契约」） |
| POST | `/api/books/{id}/stock-alert` | 登录（方法级 `@RequireAuth`） | **订阅到货提醒**：缺货（`stock=0` 或 null 库存未知）可订阅，成功返回 **200**（message「已订阅到货提醒」）与 `StockAlertSubscriptionDto { id, bookId, bookName, image, stock, subscribed, createdAt, notifiedAt, notified }`；**有货（`stock>0`）返回 409「这本书现在有货，可以直接购买」且不建行**；书不存在 **404**、未登录 **401**「请先登录后再操作」。未通知行重复订阅严格幂等（同 id、同 `createdAt`、只有一行）；已通知行在书再次缺货后重新订阅会重置 `notified_at=null` 并刷新 `createdAt`；伪造请求体 `userId` 完全忽略 |
| DELETE | `/api/books/{id}/stock-alert` | 登录（方法级 `@RequireAuth`） | **取消到货提醒**：幂等，未订阅过也返回 **200**（message「已取消到货提醒」，`data` 为 `subscribed=false` 的状态 DTO）；只删本人订阅行（userId 只取登录会话）；未登录 **401** |
| GET | `/api/profile/stock-alerts?page=1&size=12&q=` | 登录（方法级 `@RequireAuth`） | **我的到货提醒分页列表**（与收藏分页同一口径）：`page` 默认 1、`size` 默认 12（钳制 `page≥1`、`size` 1~50，非数字 400 人话），可选 `q` 按书名/作者不区分大小写模糊匹配（trim + 小写 + `escapeLike` 转义 `%_`，空=不筛选）；按订阅时间 `createdAt` 倒序（同刻 id 倒序兜底），返回 `PageResponse<StockAlertSubscriptionDto>`（`items/page/size/totalElements/totalPages`，`totalElements` 为筛选后条数；行含实时书名/封面/当前库存/`notified`/`notifiedAt`/`createdAt`，不含 `userId`）；筛选/分页在 DB 层（EXISTS JOIN 图书表，count 同 WHERE），已删图书失效行读取前清理且不进列表与 total；未登录 **401** |
| GET | `/api/profile/reviews?page=1&size=12&q=` | 登录（`@RequireAuth`） | **我的评价分页列表**（与收藏/到货提醒分页同一口径）：`page` 默认 1、`size` 默认 12（钳制 `page≥1`、`size` 1~50，非数字 400 人话），可选 `q` 按书名/作者/评价内容不区分大小写模糊匹配（trim + 小写 + `escapeLike` 转义 `%_`，空=不筛选）；按 `updatedAt` 倒序（同刻 id 倒序兜底），返回 `PageResponse<MyReviewDto>`（`items/page/size/totalElements/totalPages`，`totalElements` 为筛选后条数；行含 `bookId`/实时书名/作者/封面/`rating`/`content`/`createdAt`/`updatedAt`，不含 `userId`）；筛选/分页在 DB 层（EXISTS JOIN 图书表，count 同 WHERE），已删图书失效行读取前清理且不进列表与 total；个人中心「我的评价」区块分页搜索、删除复用 `DELETE /api/books/{bookId}/reviews/mine`；未登录 **401** |
| GET | `/api/books/{bookId}/reviews?page=&size=&rating=` | 公开（可选登录态） | 读者评价**服务端分页 + 星级筛选** + 真实汇总：`{ averageRating, reviewCount, reviews, page, size, totalElements, totalPages, mine, ratingDistribution }`；`page` 默认 1、`size` 默认 10（钳制 `page≥1`、`size` 1~50，非数字 400 人话），`rating` 可选 1~5 只看该星级（空=全部，0/6/小数/非数字 400「星级筛选只能是 1 到 5 星，请重新选择」）；`averageRating / reviewCount / ratingDistribution`（键 `"1"`~`"5"` 各星级真实条数）永远全量口径、不受筛选分页影响，无评价时 `averageRating=null`（不编造 0 分）、`reviewCount=0`、分布全 0；`reviews` 只含当前页、`totalElements` 为筛选后条数；`mine` 为带有效 Bearer 且本人已评价时的本人评价（不含 `userId`），未登录/无效 token/未评价为 `null`（不 401）；每条含 `id / username / rating / content / verifiedPurchase / createdAt / updatedAt`，按 `updated_at` 倒序（id 倒序兜底）；`verifiedPurchase` 为**「已购评价」可信标识**：作者在本店有该书未取消订单（`status='CANCELLED'` 排除、`status=null` 老行计入，与热销聚合口径一致）时为 `true`，按当前订单实时判定、本页作者一次批量查询无 N+1，详情页评价行用户名旁显示「已购评价」小徽标；绝不返回 `user_id`；bookId 不存在 404「这本书不存在或已下架」 |
| POST | `/api/books/{bookId}/reviews` `{rating,content}` | 登录（`@RequireAuth`） | 发表/修改**本人**评价：rating 必须 1~5 整数、content 去空白后 1~1000 字，非法 400 人话提示；已评价过只更新原行（rating/content/updated_at），返回该评价（含实时 `verifiedPurchase` 已购判定；未购买不禁止发表、只是无「已购评价」标）；目标用户只从 `AuthContext` 取，请求体伪造 `userId` / `username` 一律忽略；bookId 不存在 404 人话，未登录 401「请先登录后再操作」 |
| DELETE | `/api/books/{bookId}/reviews/mine` | 登录（`@RequireAuth`） | 删除**本人**对该书的评价，幂等（没评价过也成功），绝不删他人；返回 message「已删除我的评价」、`data=null` |
| GET | `/api/addresses?page&size&q` | 登录（`@RequireAuth`） | **本人地址分页列表**：`page` 默认 1、`size` 默认 10（1~100，越界/非数字 400 人话），`q` 对收货人/电话/省/市/区/详细地址/标签不区分大小写模糊搜索（trim+小写+`escapeLike` 转义 `!`/`%`/`_`，空=不筛选，>100 字 400）；DB 层 JPQL 分页、count 同 WHERE，默认地址排第一，其余按 `created_at` 倒序（同一时刻用 id 倒序兜底，稳定可复现）；响应 `PageResponse<AddressDto>`（`totalElements` 为筛选后条数），每项含 `id/receiver/phone/province/city/district/detail/label/isDefault/createdAt/updatedAt`，**不含 userId**；空列表是真实空状态；结算选地址传 `size=100` 取全量（本人上限 10 条）；`q` 只影响列表筛选，不改变默认地址标记 |
| POST | `/api/addresses` | 登录（`@RequireAuth`） | **新增地址**：`receiver` 1~50 字、`phone` 5~20 位（数字/+/-/空格）、`province/city/district/detail` 必填（上限 50/50/50/200）、`label` 可空 ≤20 字，非法 400 人话；`isDefault=true` 时同事务清其他默认（至多一个默认），**第一个地址自动设为默认**；本人地址 ≤10 条，超限 400「最多只能保存 10 条收货地址，请先删除旧地址再新增」；目标用户只取登录会话，请求体伪造 `userId` 忽略 |
| PUT | `/api/addresses/{id}` | 登录（`@RequireAuth`） | **修改本人地址**（同上校验与默认互斥）；他人 / 不存在的 id 一律 404「收货地址不存在或不属于你，请检查后重试」，不泄露他人地址存在性；原本是默认的地址不传 `isDefault` 时仍保持默认，保证「有地址就有默认」 |
| DELETE | `/api/addresses/{id}` | 登录（`@RequireAuth`） | **删除本人地址**；删掉默认地址后若还有剩余，创建时间最早的一条自动升为默认；他人 / 不存在 404 |
| POST | `/api/addresses/{id}/default` | 登录（`@RequireAuth`） | **设为默认**（同事务清其他默认，至多一个默认）；他人 / 不存在 404 |
| POST / GET / GET | `/api/orders` `/api/orders` `/api/orders/{id}` | 登录 | 下单（`status=PENDING`、`state=false` 待发货，已知库存原子校验并同事务扣减）/ 我的订单（**服务端分页 + 状态筛选 + 关键词搜索**：`GET /api/orders?page=1&size=10&status=&q=`，`page` 默认 1、`size` 默认 10，钳制与图书列表一致 `page≥1`、`size` 1~50，非数字参数 400 人话；`status` 可选四态 `PENDING/SHIPPED/COMPLETED/CANCELLED`（大小写敏感与管理员筛选一致，非法值 400 人话不静默忽略，历史行 `status=null` 按旧 `state` 推导归类）；`q` 可选关键词，trim 后非空时按订单号或订单内任一书名子串大小写不敏感匹配（LIKE 通配符 `!`/`%`/`_` 转义按字面匹配，一单多行同词只出现一次，已删书不参与书名匹配但订单号仍可搜）；只查本人订单（`userId` 只取登录态、前端传参无效），筛选/排序（`ordertime` 倒序 + `id` 倒序兜底）/分页全在数据库层，响应为 `PageResponse<OrderDto>`（`items/page/size/totalElements/totalPages`，`items` 含明细/收货快照/`status`/`statusLabel` 等既有字段））/ 明细（仅本人或管理员）。**下单可选 `addressId`**：传了必须是本人地址（他人/不存在 400 人话且整单不创建），不传用本人默认地址，没有地址簿地址则回退注册 `user.address`；下单时把 `receiver_name` / `receiver_phone` / `shipping_address` 三个文本快照写入订单，`OrderDto` 同步返回；历史订单三字段为 null。下单可选请求头 `Idempotency-Key` 防重复提交，协议详见下一行与「下单幂等键契约」 |
| POST | `/api/orders`（带请求头 `Idempotency-Key`） | 登录（`@RequireAuth`） | **下单幂等键防重复提交（可选头，不带时行为与旧版完全一致）**：值为 UUID 等 1-64 位以字母/数字开头的 ASCII 字母数字或 `-_.:` 字符串，超长（>64）/空白/含空格中文引号等非法字符 **400 人话**；同一用户同一键首次成功后同键重放**返回首单**（200 同订单号，不新建单、不重复扣库存、不重复发 `ORDER_CREATED`、不清购物车）；**同键异体返回 409 冲突人话**（口径：当前解析收货快照与首单不一致，或当前购物车非空且商品数量映射与首单订单项不一致；首单已清购物车后空购物车重放属正常重放）；**首次下单业务失败（库存不足/地址非法）不占键**，改好后可用同键重试成功；**按用户隔离**（不同用户同键互不影响）。详见「下单幂等键契约」 |
| POST | `/api/orders/{id}/cancel` | 登录（`@RequireAuth`） | **取消本人订单**：只能取消 `PENDING` → `CANCELLED`（写 `cancelled_at`、`state=false`），同一事务内按订单项调用 `restoreStock` 原子回补库存（book 存在且 `stock` 非 null 才回补，`stock=null` 不动）；已 `CANCELLED` **幂等返回**当前订单绝不二次回补；`SHIPPED`/`COMPLETED` 取消返回 **409 人话**且库存不变；他人订单与不存在统一 **404**（不泄露存在性）、未登录 **401**。文案只说库存回补，未接入支付、不承诺退款/到账 |
| POST | `/api/orders/{id}/confirm-receipt` | 登录（`@RequireAuth`） | **确认收货**：仅本人 `SHIPPED` → `COMPLETED`（写 `completed_at`、`state=true`）；已 `COMPLETED` **幂等返回**（`completed_at` 不变）；`PENDING`/`CANCELLED` 返回 **409 人话**；他人/不存在 **404**、未登录 **401** |
| POST | `/api/orders/{id}/buy-again` | 登录（类级+方法级 `@RequireAuth`） | **订单一键复购（再次购买）**：请求头 `X-Cart-Token` 可空（空时服务端生成新 token 并在 `cart.cartToken` 带回），不接收请求体（前端传 `userId`/`price`/`quantity` 一律忽略）；只能复购本人订单（管理员复购他人订单同样 **403**「只能复购自己的订单」，订单不存在 **404**「订单不存在」，未登录 **401**「请先登录后再操作」）；空订单 **400**「这笔订单没有可再次购买的商品」且不动购物车。同书多行先合并请求数量再与购物车累加：已删书跳过、库存 0 跳过、库存 >0 封顶到库存且单书 ≤99、库存 NULL 按请求加入但封顶 99；**非幂等**，重复点击每次按规则再累加。**全部跳过仍返回 200**（`added=[]`、`skipped` 明细、未变的购物车）。响应 `BuyAgainDto { cart: CartDto, added: [...], skipped: [...], addedTotalQuantity, skippedCount }`（详见下方「订单一键复购契约」） |
| GET | `/api/notifications?page=1&size=10&unreadOnly=&q=` | 登录（`@RequireAuth`） | **本人通知分页列表**：按 `created_at` 倒序（同刻 `id` 倒序兜底），返回 `PageResponse<NotificationDto>`（`items/page/size/totalElements/totalPages`，`totalElements` 为筛选后条数）；`unreadOnly=true` 只看未读；`q` 关键词对标题/正文/类型/关联订单 id 不区分大小写模糊匹配（trim + `escapeLike` 转义 `!`/`%`/`_`，空=不筛选，超过 100 字 400 人话），可与 `unreadOnly` 叠加，DB 层 JPQL 分页筛选；`page ≥ 1`、`size` 1-100 越界或非数字 400 人话。前端 `/notifications` 页搜索框（回车/按钮触发+清除）与全部/未读切换、`PaginationBar` 每页 10 条、空态区分「还没有通知/没有未读通知/没有匹配的通知」、URL 同步 `q`/`unread`/`page`。`NotificationDto` 含 `id/type/title/content/relatedOrderId/isRead/createdAt/readAt/link`（不下传 `userId`；`type` 除 4 类订单通知外有 `STOCK_ARRIVED` 到货通知与 `PRICE_DROP` 收藏降价通知，两者 `relatedOrderId=null`、`link="/books/{bookId}"` 供前端点击直达图书详情，订单通知 `link=null`） |
| GET | `/api/notifications/unread-count` | 登录（`@RequireAuth`） | **本人未读数**：返回 `data = { count }`（`long`，未读 0 为真实 0） |
| POST | `/api/notifications/{id}/read` | 登录（`@RequireAuth`） | **标记单条已读**：幂等，返回更新后的 `NotificationDto`；已读再标返回 200 且**不改首次 `read_at`**；他人通知与不存在统一 **404**（同一句「通知不存在或不属于你，请核对通知」，不泄露存在性），原通知不变 |
| POST | `/api/notifications/read-all` | 登录（`@RequireAuth`） | **全部标记已读**：只把本人当前未读行批量置为已读（写 `read_at`），返回 `data = { marked }` 为**本次真正标记的条数**（不含此前已读行，重复调用返回 0） |
| GET/POST | `/api/admin/categories` | 管理员 | 分类列表（按 `sort_order` 升序、同值按名称升序，与公开 `/api/categories` 同一顺序；每项含真实 `bookCount` 与 `sortOrder`）/新增（返回 `bookCount=0`，`sortOrder` 默认取当前 `max+1` 排到末尾，空表或最大值 ≤0 时取 1；并发同值不加锁、由名称升序兜底）；运营台「分类管理」显示「N 本书」、空分类徽标与「共 X 个分类，其中 Y 个空分类」汇总 |
| DELETE | `/api/admin/categories/{id}` | 管理员（类级 `@RequireAdmin`） | **安全删除空分类**：id 空白或不存在 **404「分类不存在」**；分类下仍有图书 **409 人话**（说明还有 N 本书、需先移走或修改图书分类，绝不删除、不级联、不把图书 `category_id` 置空）。空分类删除成功返回 **200** 与被删 `CategoryDto`（`bookCount=0`），message「空分类已删除」，并写 **1 条** `CATEGORY_DELETE` 审计（`targetId` 为分类 id、摘要含分类名）；失败不写审计。`CatalogService.deleteCategory` 在 `@Transactional` 内先 `PESSIMISTIC_WRITE` 锁分类行、再复查本数后删除，封住复查后并发塞入图书的查删竞态窗口。前端仅 `bookCount=0` 显示「删除空分类」按钮（有书分类不显示），`window.confirm` 含分类名二次确认、删除中禁用防重，成功后刷新列表并 toast、失败 toast 后端人话 |
| PUT | `/api/admin/categories/{id}` | 管理员（类级 `@RequireAdmin`） | **编辑分类（改名 + 改描述）**：请求体复用 `CategoryRequest`（`name` 非空白 ≤100 字、`description` ≤255 字，空白名 400「请输入分类名称」）；id 空白或分类不存在 **404「分类不存在」**；`name`/`description` trim 规则同新增（`description` null→`""`）。**重名冲突口径**：trim 后新名与**其他**分类重名 → **409「该分类已存在」**（含 trim 后撞名），**与自身同名不算冲突**（只改描述可正常保存）。只更新 `name`/`description` 两列，不改分类 id、不动图书关联，返回更新后的 `CategoryDto`（`bookCount` 取 `countByCategory_Id` 真实本数）；列表按 `sort_order` 升序（同值按名称升序），改名只可能影响同值时的名称兜底次序，公开 `GET /api/categories` 同一顺序口径。成功记 **1 条** `CATEGORY_UPDATE` 审计（改名摘要 `编辑分类「旧名」→「新名」`，仅改描述摘要注明仅修改描述，`targetId` 为分类 id），失败不记审计。前端分类卡片（有书/空分类均有）提供「编辑」就地编辑：同一时间只编辑一个（切换对象直接覆盖表单、丢弃未保存修改），名称 trim 空前端拦截不发请求，保存中禁用防重，成功刷新列表 + toast 并退出编辑态，失败 toast 后端人话且保留编辑态与已填内容 |
| POST | `/api/admin/categories/{id}/merge` `{targetCategoryId}` | 管理员（类级 `@RequireAdmin`） | **合并分类（迁移图书 + 删除源分类）**：把源分类（路径 `{id}`）的全部图书在同一 `@Transactional` 事务内批量改挂到目标分类（`targetCategoryId`），随后删除源分类——**绝不删除图书、绝不把图书 `category` 置空**；源分类为 0 本书时等价于删除空分类（`movedCount=0`，允许执行）。请求 `MergeCategoryRequest.targetCategoryId` 非空白（`@NotBlank` 400「请选择目标分类」，长度 ≤40）。**不能合并到自身**：源与目标 id trim 后相同（即同一分类）返回 **400「不能合并到自身，请选择其他目标分类」**，不做任何改动；源 id 空白或不存在 **404「分类不存在」**，目标 id 空白或不存在 **404「目标分类不存在」**；失败（400/404/校验失败/并发完整性冲突）事务整体回滚，源分类与图书原样保留且不写审计。批量迁移用单条 `@Modifying(flushAutomatically=true, clearAutomatically=true)` JPQL UPDATE（`movedCount` 取 UPDATE 影响行数，清一级缓存防旧实体引用），源、目标分类行复用 `findByIdForUpdate` **按 id 字典序加 `PESSIMISTIC_WRITE` 锁**防互合并死锁，父行排他锁同时阻塞并发向源分类插入引用它的图书（外键检查需父行共享锁）；删除后立即 `flush` 并在同一事务内用 `countByCategory_Id` 取目标真实本数。成功返回 `CategoryMergeResultDto { sourceName, targetCategory: CategoryDto（合并后真实 bookCount）, movedCount }`，message「分类已合并」，并记 **1 条** `CATEGORY_MERGE` 审计（`targetId` = 目标分类 id，摘要「合并分类「A」→「B」，迁移 N 本书」）。公开 `GET /api/categories` 行为不变。前端分类卡片提供「合并到…」就地展开区（下拉只列其他分类并显示各自本数、含源名/目标名/源本数/「源分类将被删除」的 `window.confirm`、合并中禁用防重、与编辑态互斥且同一时间只展开一个、成功刷新列表 + 含迁移本数 toast 并退出合并态、失败 toast 后端人话且保留选择；仅 1 个分类时不显示合并按钮并提示不可合并），`AUDIT_ACTION_LABELS` 补 `CATEGORY_MERGE: '合并分类'` |
| POST | `/api/admin/categories/{id}/move` `{direction}` | 管理员（类级 `@RequireAdmin`） | **调整分类展示顺序（上移/下移交换）**：请求 `MoveCategoryRequest.direction`（`@NotBlank` 400「请指定移动方向（up 或 down）」，服务层校验取值仅 `up`/`down`，缺失/空白/非法值均 **400 人话**；坏 id/不存在 **404「分类不存在」**；未登录 **401**、非管理员 **403** 不变）。在同一 `@Transactional` 事务内与当前展示顺序（`sort_order` 升序、`name` 升序）的相邻分类交换 `sort_order`：首位再上移 / 末位再下移**幂等返回 200 当前分类 `CategoryDto`**（message「已在首位，无需上移」/「已在末位，无需下移」，**不写审计**）；真实交换返回 200 被移动分类最新 `CategoryDto`（message「分类已上移」/「分类已下移」）并记 **1 条** `CATEGORY_REORDER` 审计（`targetId` 为被移动分类 id，摘要含分类名、方向「上移/下移」与被交换的相邻分类名）。**同值规范化**：若当前存在重复 `sort_order`（如历史数据迁移后全 0），先按当前展示顺序把全部 `sort_order` 规范化为 `1..n` 再交换相邻值，保证交换生效；已互不相同则只交换两行值不动其它行。合并/删除后不重排剩余行。前端分类卡片每行新增「上移 / 下移」按钮（首行禁用上移、末行禁用下移、请求中禁用全部移动按钮防重），成功后刷新共享的 `categories` 列表（图书筛选/导出下拉与合并目标下拉同步一致）并 toast，失败 toast 后端人话且保留旧列表不白屏；`AUDIT_ACTION_LABELS` 补 `CATEGORY_REORDER: '调整分类顺序'` |
| GET | `/api/admin/books?page=1&size=20&categoryId=&q=&lowStock=false` | 管理员（类级 `@RequireAdmin`） | **后台图书真分页列表（只读、不写审计）**：`page` 默认 1（<1 钳到 1）、`size` 默认 20（沿用 `CatalogService.listBooks` 既有 1~50 钳制，超限不报错而是钳制），返回 `PageResponse<BookDto>`（`items/page/size/totalElements/totalPages`）；`categoryId` 可选（空白/不传=全部分类），传了但分类不存在返回 **404「分类不存在」**（与图书导出接口一致）；`q` 可选（空白/不传=不按关键词筛），非空复用 `BookQuery.defaults` + `BookSearchCustomImpl` 既有书名/作者/简介 LIKE（`!`/`%`/`_` 通配符转义）与书名/id 升序；`lowStock` 默认 `false`，为 `true` 时只返回 `stock IS NOT NULL AND stock <= 5`（阈值 5 为命名常量 `BookQuery.LOW_STOCK_THRESHOLD`，库存未知 `null` 与 >5 均不返回），筛选条件全部在数据库 SQL `WHERE` 与 `LIMIT/OFFSET` 完成，`COUNT(*)` 用同一份 `WHERE` 给出真实 `totalElements`。前台 `GET /api/books` 默认 `lowStockOnly=false`，行为不变。前端运营台「图书管理」图书列表支持分类下拉（含各分类本数）、关键词回车/按钮搜索、低库存开关、每页 20 本上一页/下一页分页 |
| POST/PUT/DELETE | `/api/admin/books` | 管理员 | 图书新增/修改/删除与封面上传 `POST /api/admin/books/covers`（封面仅 png/jpg/jpeg/webp/gif、≤5MB，且校验文件头魔数与扩展名一致，改名伪造的假图片 400 拒绝不落盘；`stock` 可空，0=缺货，>0=在售）；`PUT` 修改库存使库存从 ≤0/null 变为 >0 时触发未通知订阅者的到货提醒（与「一键补货」同一触发口径） |
| GET | `/api/admin/books/import-template` | 管理员（类级 `@RequireAdmin`） | **批量导入 CSV 模板下载**：返回 `text/csv; charset=UTF-8`（带 UTF-8 BOM），`Content-Disposition: attachment; filename="book-import-template.csv"`，不包 `ApiResponse`；表头固定 `name,author,price,categoryName,stock,description,image`，附两行明确标注「示例占位书名（非真实图书）」与 `请替换为现有分类名` 的示例（一行演示普通字段、一行演示含英文逗号字段的双引号包裹）；纯静态不查库、不编造分类名、不写审计，未登录 401 / 非管理员 403 |
| GET | `/api/admin/books/export?categoryId=&q=` | 管理员（类级 `@RequireAdmin`） | **后台图书 CSV 导出（按分类/关键词盘点、备份、迁移）**：固定路径精确匹配优先于 `/books/{id}`；`categoryId` 可选（空白/不传=全部分类），传了但分类不存在返回 **404「分类不存在」**（不导出、不记审计，不静默导出空表）；`q` 可选（空白=不按关键词筛），非空复用 `BookQuery`/`BookSearchCustomImpl` 的书名/作者/简介 LIKE 筛选（`!`/`%`/`_` 通配符转义，与公开搜索同口径）与书名/id 升序稳定排序，在数据库层 `LIMIT` 一次取上限+1 行判断截断，最多导出 **5000 本**，响应头 **`X-Export-Truncated` 始终返回 `true`/`false`**（`WebConfig` 已暴露该头，无需改 CORS）。响应为裸 CSV 字节流（不包 `ApiResponse`）：`text/csv;charset=UTF-8` + UTF-8 BOM + CRLF，`Content-Disposition: attachment; filename="books-YYYYMMDD-HHmmss.csv"`（Asia/Shanghai）；11 列中文表头 `图书ID,书名,作者,价格,分类ID,分类名,库存,平均评分,评价数,封面文件名,简介`：**价格两位小数，`stock=null` 库存未知留空（绝不写 0）、`stock=0` 写 `0`，`averageRating=null` 无评价留空（不编造 0 分）、有值一位小数，`reviewCount` 为真实值**；单元格统一复用 `OrderCsvExporter.escapeCell` 做公式注入中和与 RFC 4180 引号转义。成功记 **1 条** `BOOK_EXPORT` 审计（`targetId` 留空，摘要含导出本数、分类名或「全部分类」、关键词或「未指定」、截断时注明超过 5000 已截断），401/403/404 均不记；未登录 401 / 非管理员 403。前端「图书管理」图书列表上方新增「导出图书 CSV」区（分类下拉含各分类本数、关键词输入、导出中禁用防重、复用共用 `saveBlobAsFile` 保存与 toast 人话提示），`AUDIT_ACTION_LABELS` 补 `BOOK_EXPORT: '导出图书 CSV'` |
| GET | `/api/admin/books/import-template-excel` | 管理员 | **批量导入 Excel 模板下载**：`.xlsx` 三表（图书导入/填写说明/分类选项隐藏表），墨黑冷灰表头、必填星号、示例行、冻结首行、分类下拉（现有分类）+价格/库存数据校验、列宽；不写审计 |
| POST | `/api/admin/books/import-file` | 管理员 | **Excel/CSV 文件一键导入入库**：multipart `file`+`dryRun`，.xlsx 零依赖 OOXML 解析（表头中英文映射、示例行/空行跳过、报告行号为文件实际行号），.csv 同口径；.xls/坏文件 400 人话；逐行校验好行入库坏行跳过，成功记 BOOK_IMPORT 审计 |
| POST | `/api/admin/books/import` | 管理员（类级 `@RequireAdmin`） | **后台图书批量导入（逐行校验 / dry-run 预检 / 部分成功）**：请求 `{ dryRun?: boolean（默认 false）, books: [...] }`，每行含 `name/author/price/categoryId/categoryName/stock/description/image`（`categoryId` 优先，否则 `categoryName` 精确匹配分类名，重名多条或找不到均算行错，绝不自动新建分类）；`books` 缺失/null、空数组或超 **200** 行整批 **400 人话**；其余逐行手工校验（不用 `@Valid` 整批拦截），**好行入库、坏行跳过**，每行只报第一个含行号的人话错误，绝不因一行坏数据整批 400。`dryRun=true` 只校验不落库、成功行 `bookId=null` 且 message 含「校验通过（未导入）」；返回 `{ dryRun, total, successCount, failureCount, results:[{ index, name, success, bookId, message }] }`，results 顺序与输入一致；非 dryRun 且 `successCount>0` 写一条 `BOOK_IMPORT` 审计。详见下方「后台图书批量导入契约」 |
| GET | `/api/admin/books/low-stock?threshold=&page=1&size=10&q=` | 管理员 | **低库存预警分页列表（只读、不写审计）**：只返回 `stock` 非 null 且 `≤` 阈值的图书当前页（`threshold` 可选 0~100，默认取 `BOOKSTORE_LOW_STOCK_THRESHOLD`=5，空视为默认；非整数/负数/超 100 **400 人话**，口径不变）；`page` 默认 1、`size` 默认 10（1~100），越界/非数字 **400 人话**（与 FAQ 分页同口径、不钳制）；`q` 可选，对书名/作者/分类名不区分大小写模糊（trim，`!`/`%`/`_` 转义字面，>100 字 400）。返回 `{ threshold, total, outOfStockCount, lowStockCount, unknownCount, filteredTotal, page, size, totalPages, items }`：**统计卡 `total`（=缺货+低库存）/`outOfStockCount`（`stock=0`）/`lowStockCount`（`0<stock≤阈值`）/`unknownCount` 为全量口径，不受 `q` 与分页影响**；`filteredTotal` 为 `q` 命中总数（分页条用，`totalPages` 按它计算）；`items` 只含当前页、复用完整 `BookDto`，按 `stock` 升序、同库存按书名/id 升序，DB 层 JPQL 分页（count 同 WHERE）；`stock=null` **库存未知只统计 `unknownCount`、绝不混入预警也不编造为 0**。前端库存预警区搜索框+PaginationBar（每页 10）+空态区分+URL 同步 `lsQ/lsPage`，补货后重拉当前页、页空自动回退最后一页 |
| GET | `/api/admin/books/cover-check` | 管理员（类级 `@RequireAdmin`） | **图书封面健康检查（只读报告）**：遍历全部图书逐本按固定顺序判定——① `image` 为 null/空白 → `MISSING_IMAGE`（未设置封面）；② 不匹配 `resolveImage` 白名单正则 `[A-Za-z0-9][A-Za-z0-9._-]{0,120}` 或扩展名不在 `png/jpg/jpeg/webp/gif/svg`（大小写不敏感，无扩展名不合法）→ `INVALID_FILENAME`；③ `normalize` 后不在 `imagesDir` 内或下非常规普通文件（不存在或是目录）→ `FILE_NOT_FOUND`；其余为正常。返回 `{ totalBooks, okCount, missingCount, fileMissingCount, invalidCount, issues:[{ bookId, bookName, image（原值）, issue, message }] }`，恒满足 `ok+missing+fileMissing+invalid=total`，正常书不进 `issues`，`issues` 按 `bookName`、`bookId` 升序稳定排序。未登录 401 / 非管理员 403；**只读检查、不写审计、绝不自动修改 `book.image`、不删改文件、不自动生成/联网下载封面，且不暴露 `imagesDir` 服务器绝对路径**（前端在「图书管理」点击「封面检查」查看报告并可逐条「编辑补图」） |
| POST | `/api/admin/books/{id}/restock` `{quantity}` | 管理员 | **一键补货**：`quantity` 必填且为 1~9999 整数（非法 400 人话）；用单条条件 UPDATE `stock = stock + quantity WHERE id=? AND stock IS NOT NULL` **原子累加**（并发不丢更新、不先读后写）；`book` 不存在 **404「图书不存在」**；`stock=null` 库存未知 **409 人话拒绝**（绝不当成 0 再加）；成功返回更新后的 `BookDto`（当前库存），并写 `BOOK_RESTOCK` 审计（操作者取登录会话、摘要含书名/补货数量/补货后库存）；当补货前库存为 0 使补货后库存 >0 时同样触发到货提醒 |
| GET / POST | `/api/admin/orders` `/api/admin/orders/{id}/confirm` | 管理员 | 运营台订单**服务端分页 + 状态筛选 + 关键词搜索**与确认发货：`GET /api/admin/orders?page=1&size=10&status=&state=&q=`，`page` 默认 1、`size` 默认 10，钳制与图书/我的订单一致 `page≥1`、`size` 1~50，非数字参数 **400 人话**，响应 `PageResponse<OrderDto>`（`items/page/size/totalElements/totalPages`，`items` 字段一个不少，未登录 401、非管理员 403）；`status` 可选四态 `PENDING/SHIPPED/COMPLETED/CANCELLED`（大小写敏感，非法值 **400 人话**列出可选值）；旧 `state` 参数保留兼容——`state=false` **只含 PENDING**（不混入已取消），`state=true` 含 **SHIPPED + COMPLETED**，同时传 `status` 时 `status` 优先；历史行 `status=null` 按旧 `state` 推导归类（`true→SHIPPED`、`false/null→PENDING`，与 `resolvedStatus` 及我的订单同口径，`status`/`state` 两条路径都含推导行）；`q` 可选关键词，trim 后非空时按**订单号 / 订单内任一书名 / 下单用户名**子串大小写不敏感匹配（LIKE 通配符 `!`/`%`/`_` 转义按字面，EXISTS 子查询一单多行同词只出现一次、count 与数据同 WHERE，已删书不参与书名匹配但订单号/用户名仍可搜）；筛选/排序（`ordertime` 倒序 + `id` 倒序）/分页全在数据库层，本页明细批量组装无 N+1。**统计口径：运营台数据概览走独立 `GET /api/admin/overview` 全量聚合，不依赖本分页列表，分页不会把概览数字算小。**`confirm` **仅 PENDING→SHIPPED**（写 `shipped_at`、`state=true`），已 `SHIPPED` 幂等返回不改时间，`CANCELLED`/`COMPLETED` **409 人话**（已取消订单绝不能发货），原有 `ORDER_CONFIRM` 审计动作保留 |
| POST | `/api/admin/orders/confirm-batch` | 管理员（类级 `@RequireAdmin`） | **后台订单批量确认发货（部分失败逐单报告）**：请求 `{ "orderIds": ["...", ...] }`，`orderIds` 为 null/缺失/空数组整批 **400「请至少选择一笔订单」**、超 **100** 笔整批 **400「一次最多批量发货 100 笔」**（Bean Validation + service 双重校验）；重复 id 去重只处理一次，null/空白元素不整批 400 而是计入失败报告；逐单在独立 `REQUIRES_NEW` 事务内复用单笔语义（PENDING→SHIPPED、已 SHIPPED 幂等、其余 409、不存在 404），**一单失败绝不回滚其他已成功单**，全失败也返回 **200**。响应 `{ total, shippedCount（本次真正流转）, alreadyShippedCount（幂等跳过）, failedCount, results:[{ orderId, outcome: SHIPPED/ALREADY_SHIPPED/FAILED, message }] }`；只给本次真正发货单发 `ORDER_SHIPPED` 通知，整批只记 **1 条** `ORDER_CONFIRM_BATCH` 审计。详见下方「后台订单批量确认发货契约」 |
| GET | `/api/admin/overview` | 管理员（类级 `@RequireAdmin`） | **后台数据概览（真实聚合，只读）**：未登录 401 / 非管理员 403 与其它 admin 接口一致，统一 `ApiResponse` 包装。返回 `todayOrderCount / todayRevenue / totalOrderCount / totalRevenue / totalBookCount / totalUserCount / statusCounts（PENDING/SHIPPED/COMPLETED/CANCELLED 四态键）/ last7Days（date/orderCount/revenue，7 项日期升序补 0）/ topBooks（bookId/bookName/quantitySold/revenue，前 5）/ stock（outOfStockCount/lowStockCount/unknownStockCount）`。口径：**订单数（今日/累计/近 7 日/状态分布）含全部状态（含已取消）；营收（今日/累计/近 7 日）与热销 Top5 只统计未取消订单**；「今天」按注入 `Clock` 的 `Asia/Shanghai` 墙钟日期；状态判定一律用 `OrderEntity.resolvedStatus()`（老行 `status=null` 按 `state` 推导）；金额用 `BigDecimal` 四舍五入保留 2 位小数。空店如实返回 0 与空列表，绝不编造销量与金额（详见「后台数据概览契约」） |
| GET | `/api/admin/search-zero-results?days=30&limit=20` | 管理员（类级 `@RequireAdmin`） | **后台零结果搜索词报表（只统计 `result_count=0`）**：未登录 401 / 非管理员 403 与其它 admin 接口一致，统一 `ApiResponse` 包装 `[{ keyword, count, lastSearchedAt }]`。窗口 `created_at >= LocalDateTime.now(clock) - days 天`；**`days` 默认 30、数值越界钳制 1~90、非整数/空白回退默认 30（不 400）；`limit` 默认 20、数值越界钳制 1~50、非整数/空白回退默认 20（不 400）**。只聚合 `result_count=0` 的行（`result_count>0` 绝不计入；同一词既有 0 又有 >0 结果时只数 0 的那几次，`lastSearchedAt` 也只取这些 0 结果行的 `max(created_at)`）。排序 **`count` 降序 → `lastSearchedAt` 降序 → `keyword` 升序** 与 Top N 全在数据库 JPQL + `Pageable` 完成。无数据返回空数组 `[]`，绝不塞演示词；只读不写审计、不改表结构（复用 `search_log.result_count`）、无需新迁移脚本（详见「搜索无结果兜底与后台零结果词报表契约」） |
| GET | `/api/admin/orders/export?state=&status=&q=` | 管理员（类级 `@RequireAdmin`） | **后台订单 CSV 导出（Excel 可直接打开）**：与运营台订单列表同一筛选口径（`orderService.listAdminOrdersForExport(state, status, q)`：`status` 优先，`state=false` 只 PENDING、`state=true` 为 SHIPPED+COMPLETED，历史 `status=null` 按 `state` 推导，`q` 匹配订单号/书名/用户名），**不分页**；**非法 `status` 与列表接口完全一致返回 400 人话 JSON**（不静默忽略），未登录 401 / 非管理员 403。响应为**裸 CSV 字节流（不包 `ApiResponse`）**，`Content-Type: text/csv; charset=UTF-8`，带 **UTF-8 BOM**，`Content-Disposition: attachment; filename="orders-YYYYMMDD-HHmmss.csv"`（文件名时间取 **Asia/Shanghai** 时区）。13 个中文表头列：`订单号、下单时间、用户名、状态、总价、商品件数、商品明细、收货人、收货电话、收货地址、发货时间、完成时间、取消时间`，全部取自 `OrderDto` 现有字段，null 输出空串，时间 `yyyy-MM-dd HH:mm:ss`，总价两位小数；字段做 RFC 4180 引号转义并以 `'` 中和公式注入。最多导出**前 5000 单**，响应头 **`X-Export-Truncated` 始终返回 `true`（被截断）或 `false`（未截断）**；成功后写 `ORDER_EXPORT` 审计（含筛选条件与实际导出单数）。详见下方「后台订单 CSV 导出契约」 |
| GET/POST/PUT/DELETE | `/api/admin/faqs?page=1&size=10&q=&enabled=` `/api/admin/faqs/{id}` | 管理员 | FAQ 管理（**列表服务端分页 + 关键词搜索 + 启停筛选**：`page` 默认 1、`size` 默认 10（1~100，越界/非数字 400 人话），`q` 对问题/回答/关键词不区分大小写模糊搜索（`!`/`%`/`_` 转义按字面，>100 字 400），`enabled` 可选 `true`/`false`（大小写不敏感，非法值 400，不传=全部含停用项），DB 层 JPQL 分页、排序 `sortOrder`/`created_at`/`id` 升序与旧全量一致，响应 `PageResponse<FaqDto>`，只读不写审计；前端 FAQ 页签搜索框 + 全部/启用中/已停用筛选 + `PaginationBar` 每页 10 条 + 空态区分 + URL 同步 `faqQ`/`faqEnabled`/`faqPage` / 新增 / 编辑 / 删除；`question` 非空 ≤200 字、`answer` 非空 ≤2000 字、`keywords` 逗号分隔、`sortOrder`、`enabled`） |
| PATCH | `/api/admin/faqs/{id}/enabled` `{enabled}` | 管理员 | FAQ 启停（仅 `enabled=true` 参与检索，保存后 KB/AI 立即生效；非管理员一律 403） |
| GET | `/api/admin/audit-logs?page=1&size=20&action=&q=` | 管理员 | **审计只读查询**：服务端分页（`page` 默认 1、`size` 默认 20，钳制 `page≥1`、`size` 1-100，非数字 400 人话），按 `created_at` 倒序返回 `PageResponse<AdminAuditLogDto>`，`totalElements` 为筛选后条数；`action` 可选精确过滤（如 `BOOK_CREATE`），`q` 可选关键词对操作者/动作/对象类型/对象 id/摘要不区分大小写模糊匹配（`%_` 字面转义），两者可叠加；未登录 401 / 非管理员 403；无删除/修改审计接口。前端后台「操作审计」区搜索框 + 动作下拉 + PaginationBar 分页，URL 同步 `auditQ/auditAction/auditPage`，空态区分无记录/无匹配 |
| GET | `/api/kb/search?q=&limit=5` | 公开（限流：单 IP 默认 60/分、全局 300/分，`BOOKSTORE_KB_RATE_LIMIT_PER_MINUTE`/`BOOKSTORE_KB_RATE_LIMIT_GLOBAL_PER_MINUTE` 可调，超限 429 人话；独立计数桶不与 `/api/ai/chat` 互吃） | 知识库检索（书目实时查库 + `faq` 表启用行 + **公开 10% 上限内试读检索**，`BookHit.stock` 返回真实值，null 仍为 null；表为空时返回人话空结果不 500）。响应在原有 `books` / `faqs` 外新增 `previews: [{ source:"preview", bookId, bookName, chapterNo, chapterTitle, snippet, previewPercent:10, score }]`：命中试读标题或**上限内**正文时返回 `source="preview"` 与书名/章名，`snippet` 只从截断后的安全 `content` 截取（锁定章仅标题命中时 `snippet=""`）。无试读命中时 `message` 保持旧文案不变，有试读命中时形如「找到 X 本相关图书、Y 条常见问题、Z 处试读章节（可免费试读前10%）。」（详见「知识库维护与试读纳入检索契约」） |
| POST | `/api/ai/chat` `{message}` | 公开 | **AI 知识库对话（只基于本店书目 + 启用 FAQ + 公开 10% 试读元数据）**：默认未配置 `ALI-KEY` / `ALI_KEY` / `BOOKSTORE_AI_API_KEY` 时不发任何外部模型请求，返回 `mode="retrieval-fallback"` 的人话知识库回答（无「未调用大模型/兜底/null」等技术词，逐本报真实书名/作者/价格/库存，FAQ 原样引用，结尾固定「以上来自本店书目与常见问题，价格和库存以图书页面为准。」）；有试读命中时回答附「相关试读章节」行提示「可免费试读前10%，到该书详情页点击「试读」即可阅读」，绝不引用或复述上限外正文，也不编造价格/库存/运费。配 Key 后才调模型且只依据检索结果（grounding JSON 含 `previews`，system prompt 禁止推测未解锁内容），返回 `mode="rag"`（模型异常仍退回知识库回答）。**契约字段**：`books` 始终是检索命中的书（零命中为 `[]`），`faqs` 为命中的常见问题，`previews` 为安全试读命中列表（6 参旧构造器兼容缺省为空），`recommendations` **仅在书目/FAQ/试读三者全部零命中时**填从 `book` 表真实取的至多 3 本书（`stock>0` 有库存优先、再按 `id` 升序，价格/库存真实，库里没书则 `[]`，`score=0`），绝不混入 `books` 冒充命中（详见「AI 知识库模式契约」） |
| GET | `/api/images/{filename}` | 公开 | 上传封面优先，缺失回退 classpath 打包演示封面（中文版封面图） |
| GET | `/api/health` | 公开 | **健康检查/探活**：统一 `ApiResponse`，`data` 含 `status=UP`、`application`（应用名）、`time`（ISO-8601 当前时间）、`database=UP`；对数据源执行 `select 1`（结果短缓存默认 2 秒、并发单飞，`BOOKSTORE_HEALTH_CACHE_SECONDS` 可调，防刷探活占满连接池），库不通返回 503「数据库暂时连不上，服务当前不健康，请稍后重试」，不泄露连接串/账号，不引入 actuator |

## 新旧技术对照

| 维度 | 旧架构（`BookStore/`） | 新架构（`backend/` + `frontend/`） |
| --- | --- | --- |
| 后端 | Servlet 3.0 (javax) + JSP，JDK 8/1.6，GBK 源码 | Spring Boot 3.3 + JDK 17，UTF-8 |
| 构建 | 无构建工具，jar 手放 `WEB-INF/lib` | Maven + npm/Vite |
| 连接池/ORM | c3p0 + Commons DBUtils 手写 SQL | HikariCP + Spring Data JPA (Specification) |
| 前端 | 原生 HTML/JSP + 手写 CSS，frameset 历史 | Vue 3 + Vite + Vue Router + Pinia + TS + Tailwind CSS |
| 会话/鉴权 | HttpSession，后台无鉴权 | Bearer 令牌落库 `auth_session`（仅哈希）+ `@RequireAuth`/`@RequireAdmin`，后台管理员校验 |
| 口令 | PBKDF2-HmacSHA256 (`pbkdf2$...`) | 同格式兼容实现，旧明文登录成功自动升级 |
| 异常/响应 | 各 Servlet 自行转发/拼 JSON | `ApiResponse` 统一封装 + `GlobalExceptionHandler` |
| AI | 仅知识库检索接口 | 知识库检索 + RAG 对话（无 Key 兜底，不编造） |
| 测试 | 2 个 main 方法手工测试 | JUnit 5 + Mockito + MockMvc 集成测试 |

## 迁移路线与清单

### 已迁移到新架构

- [x] 书目列表（分页 / 分类 / 关键词）、书目详情、分类列表
- [x] 注册、登录、退出（PBKDF2 兼容 + 旧明文登录自动升级）
- [x] **会话持久化**：Bearer 随机令牌落库 `auth_session`（仅存 SHA-256 哈希，重启/多实例共享、多端互不影响、过期删行、节流滑动续期、登录/注册发新会话时全局清理全部过期行、每用户会话上限默认 10 超限淘汰最旧且新会话不被淘汰）
- [x] 购物车增删改查（匿名 `X-Cart-Token`，价格实时查库，**落库 `cart_item` 持久化**，失效书过滤并人话提示；7 天未更新整车过期且所有读写路径统一清理，加购/改量不复活旧书）
- [x] 下单（`state=false` 待发货，金额按订单项小计重算，已知库存原子扣减防超卖）、我的订单、订单明细（本人/管理员边界；订单详情页提供「打印清单」按钮，可打印或另存为 PDF 留底，纯前端打印样式实现）
- [x] 后台图书/分类管理（含封面上传、库存 `stock` 维护）与订单按状态查询、确认发货
- [x] **库存字段全链路**（`book.stock`：NULL 未知 / 0 缺货 / >0 在售，实体/DTO/KB/AI/前端/下单扣减一致）
- [x] **FAQ 入库 + 后台编辑**：`faq` 表替代代码内 7 条种子，后台「FAQ 管理」增删改查/启停，仅 `enabled=true` 参与 AI 知识库检索
- [x] AI 知识库检索（书目实时查库含真实 `stock` + `faq` 表启用行，保留原打分规则）
- [x] AI 对话接口（检索增强 + 无 Key 兜底，按真实库存报数/缺货/未知，Key 仅读环境变量）
- [x] 现代 SPA UI：封面墙、冷白半透明细线悬浮导航、分类胶囊、搜索、骨架屏、空状态、深色模式、响应式、AI 聊天窗、库存状态徽标、后台 FAQ 管理区、个人中心 / 账号设置（资料表单 + 改密表单 + 登录后用户菜单入口）
- [x] **用户资料修改 + 修改密码（登录态自助）**：`GET/PUT /api/profile` 与 `POST /api/profile/password`，只能改本人（目标取自登录会话，不接收前端 userId）；用户名不可改；改密校验当前密码、沿用 PBKDF2 哈希，改密后其他端会话失效、当前会话保留
- [x] **后台分类图书数 + 空分类安全清理**：分类 DTO 恒带 `bookCount`（一次 `GROUP BY` 聚合，未分类图书不混入）；新增 `DELETE /api/admin/categories/{id}`，仅空分类可删（有书 409、不存在 404，不级联不置空，事务内行锁 + 复查防竞态），成功记 `CATEGORY_DELETE` 审计；后台分类卡片显示本数、空分类提示与汇总，仅空分类提供二次确认删除入口
- [x] **后台分类编辑（改名 + 改描述）**：`PUT /api/admin/categories/{id}`（复用 `CategoryRequest` + 类级 `@RequireAdmin`），其他分类重名 409「该分类已存在」、与自身同名不冲突，只改 `name`/`description` 不动分类 id 与图书关联，返回真实 `bookCount`，成功记 `CATEGORY_UPDATE` 审计；后台分类卡片就地编辑（单编辑态切换丢弃未保存输入、保存防重、失败保留输入）
- [x] **后台分类合并（迁移图书 + 删除源分类）**：`POST /api/admin/categories/{id}/merge`（请求 `{targetCategoryId}`，类级 `@RequireAdmin`），同一事务内把源分类全部图书批量迁到目标分类并删除源分类（绝不删书、绝不置空分类；空源分类 `movedCount=0` 也可合并；不能合并到自身 400，源/目标不存在或空白 404 人话，失败整体回滚且不记审计），成功记 `CATEGORY_MERGE` 审计（targetId 为目标分类 id）并返回 `{ sourceName, targetCategory, movedCount }`；后台分类卡片「合并到…」就地选择目标（含二次确认、防重、与编辑态互斥）
- [x] **后台删书依赖清理**：`DELETE /api/admin/books/{id}` 同事务先清四张软引用表的依赖行（购物车 `cart_item` / 收藏 `user_favorite` / 评价 `book_review` / 到货提醒 `stock_alert_subscription`）再删图书行，不再留孤儿行靠各列表过滤；试读章节靠外键 `ON DELETE CASCADE` 自动清理。已有订单明细的书直接 **409「这本书已有订单记录，不能删除」** 且什么都不删（`orderitem.book_id` 真实外键、订单历史保留，不再等 FK 违规抛通用冲突文案）；图书不存在仍 404「图书不存在」。测试 `AdminDeleteBookCleanupApiTest`（3 用例：四类依赖行清理、有订单 409 且不删任何行、不存在 404）
- [x] **分类展示排序（`sort_order` 全链路）**：`category` 新增 `sort_order int not null default 0`（幂等迁移 `sql/migration-2026-12-29-category-sort.sql`，存量默认 0 按名称升序兜底）；前台 `/api/categories` 与后台 `/api/admin/categories` 统一按 `sort_order` 升序、同值按名称升序返回且 `CategoryDto` 带 `sortOrder`，前台分类入口直接按接口顺序渲染不再排序；新建分类 `sort_order = max+1`（空表/非正最大值从 1 起）默认排末尾；新增 `POST /api/admin/categories/{id}/move`（`{direction: "up"|"down"}`，同值先规范化为 `1..n` 再同事务交换、首尾幂等 200 不写审计、真实交换记 `CATEGORY_REORDER`），运营台分类卡片提供「上移 / 下移」按钮与防重/失败保留旧列表处理
- [x] **后台操作审计日志**：`admin_audit_log` 表覆盖 AdminController 全部写操作，操作者只从登录会话取；`GET /api/admin/audit-logs` 只读分页查询 + 前端「操作审计」区（详见下方「审计取舍」）；审计日志保留 365 天（`BOOKSTORE_ADMIN_AUDIT_RETENTION_DAYS` 可调、小于 30 钳制为 30），写新审计成功后机会式清理超期行、清理失败只 warn，前端仍无删除按钮
- [x] **登录失败限流防爆破 + 健康检查**：`login_attempt` 表按用户名落库失败次数与锁定状态（阈值 5 次 / 锁定 15 分钟，环境变量可调，成功清零，重启不丢、多实例共享），锁定期内正确口令也拒绝并人话提示等待分钟；公开 `GET /api/health` 探活含轻量库连通性检查（详见下方「限流策略」与接口表）
- [x] **收藏 / 心愿单**：`user_favorite` 表（第 11 张）落库登录用户收藏，幂等收藏/取消收藏、真实 `stock`、失效行读取时过滤清理；收藏列表已做**服务端分页 + 书名/作者关键词搜索**（每页 12、`PaginationBar`、URL 同步 `q`/`page`、空态区分未收藏与无匹配），另有轻量 `GET /api/favorites/ids` 保全站收藏按钮状态；`GET/POST/DELETE /api/favorites` 全部 `@RequireAuth` 且目标用户只取登录会话；Pinia `favorites` store 以 ids 集合统一卡片 / 详情 / 「我的收藏」页三处状态，登录拉取、登出清空、刷新从后端恢复（详见下方「收藏表结构与契约」）
- [x] **图书评价 / 评分**：`book_review` 表（第 12 张）落库读者评价，一人一书一条（可修改/删除本人行）、真实平均分与条数汇总；`GET / POST / DELETE /api/books/{bookId}/reviews` 全链路 + 详情页「读者评价」区与星级 SVG；评价列表已做**服务端分页 + 星级筛选胶囊**（带全量真实分布条数）、`mine` 字段回填编辑框、`PaginationBar` 页码窗口截断（首尾页 + 当前页 ±2 + 省略号，详见下方「评价表结构与契约」）
- [x] **图书卡片平均分徽标（列表批量汇总，杜绝 N+1）**：`BookDto` 增 `averageRating` / `reviewCount`，`BookReviewRepository.aggregateByBookIds` 一条 `GROUP BY` 批量查完一整页，由 `CatalogService` 统一回填列表 / 详情 / 收藏 / 后台书目；`BookCard` 用 inline SVG 星形徽标展示真实平均分与条数，无评价弱化占位且固定行高不跳动（详见下方「卡片评分徽标与批量汇总」）
- [x] **图书列表排序与筛选（价格 / 评分 / 仅看有货）**：`GET /api/books` 增 `sort` / `inStockOnly` / `minPrice` / `maxPrice`，`LEFT JOIN book_review` 聚合子查询在数据库层 `ORDER BY` 后再 `LIMIT/OFFSET` 分页、同条件 `COUNT(*)` 给真实 total；首页与分类页共用 `CatalogToolbar`，状态同步 URL query、切条件回第 1 页（详见下方「列表排序与筛选（数据库层）」）
- [x] **收货地址簿 + 下单选地址快照**：`user_address` 表（第 13 张，软引用无外键 + `user_id` 索引）与 `orders` 三个可空收货快照列；`GET/POST/PUT/DELETE /api/addresses` 与 `POST /api/addresses/{id}/default` 全链路（默认互斥、首个自动默认、删默认升最早、10 条上限、越权 404）；购物车结算区选地址、订单详情显示快照、历史订单人话提示（详见下方「收货地址簿与下单快照契约」）
- [x] **订单生命周期补全（取消订单回补库存 + 确认收货 + 状态机）**：`orders` 增 `status` 与 `shipped_at`/`completed_at`/`cancelled_at`（幂等迁移按旧 `state` 回填，`state` 保留并同步）；用户取消（`POST /api/orders/{id}/cancel`，条件 UPDATE 抢占防双回补、同事务原子回补库存、重复取消幂等、越权 404）与确认收货（`POST /api/orders/{id}/confirm-receipt`，SHIPPED→COMPLETED、幂等）；后台发货收紧为仅 PENDING→SHIPPED 且已发货幂等、后台筛选增 `status` 并修正 `state` 语义；前端详情时间线、四态徽标、二次确认按钮与后台五档筛选（详见下方「订单状态机契约」）
- [x] **站内通知中心（订单状态变更自动通知 + 未读徽标 + 标记已读）**：`user_notification` 表（第 14 张，软引用无外键 + `(user_id, is_read, created_at)` 联合索引）；服务端在下单成功与订单状态机真正流转时自动发 `ORDER_CREATED` / `ORDER_SHIPPED` / `ORDER_COMPLETED` / `ORDER_CANCELLED` 四类通知，幂等重复调用绝不重复发，通知写入失败只 warn 不拖垮订单；已读通知保留 180 天（`BOOKSTORE_NOTIFICATION_READ_RETENTION_DAYS` 可调），发新通知成功后机会式清理接收人自己超期的已读行、未读永不删，清理失败只 warn 不回滚已写入的通知；`GET /api/notifications`、`GET /api/notifications/unread-count`、`POST /api/notifications/{id}/read`、`POST /api/notifications/read-all` 全部 `@RequireAuth`、越权 404；前端导航铃铛徽标（0 隐藏、>99 显示 99+）与 `/notifications` 消息通知页（图标/未读圆点高亮/点击已读并跳订单详情/全部已读/未读筛选/分页/空状态）（详见下方「站内通知中心契约」）
- [x] **下单幂等键防重复提交（Idempotency-Key）**：`orders` 增可空 `idempotency_key varchar(64)` 与 `(user_id, idempotency_key)` 联合唯一约束 `orders_user_idempotency_UQ`（多行 NULL 不冲突，不带键旧流程完全兼容）；同用户同键重放只读返回首单（不新建、不扣库存、不重复发 `ORDER_CREATED`、不清购物车），同键异体 409 人话，首次失败不占键可同键重试，不同用户同键互不影响；并发由数据库唯一约束兜底（后到者整事务回滚后重查首单或 409 可重试，不 500）；前端结算页生成 UUID 幂等键随请求头发送，失败保键重试、成功换新键（详见下方「下单幂等键契约」）
- [x] **订单一键复购（再次购买）**：新增 `POST /api/orders/{id}/buy-again`（`@RequireAuth`，`X-Cart-Token` 可空并在 `cart.cartToken` 带回），只合并本人订单商品进当前购物车，价格实时读 `book.price` 不沿用历史价、不编造促销/运费；按删书/缺货跳过、已知库存与单书 99 上限封顶、`stock=NULL` 不编造库存规则合并，非幂等（重复点击每次再累加）、全跳过返回 200 + 跳过明细；订单列表每笔卡片与订单详情操作区（所有状态）均提供「再次购买」按钮（防重复提交），结果以 toast 汇总 + 页面内明细卡片展示并给出「去购物车」入口（详见下方「订单一键复购契约」）
- [x] **我的订单服务端分页 + 状态筛选 + 关键词搜索**：`GET /api/orders` 改为数据库层真分页（`page` 默认 1、`size` 默认 10，钳制 `page≥1`/`size` 1~50 与图书列表一致，响应复用 `PageResponse<OrderDto>`），可选 `status` 四态筛选（非法值 400 人话、历史行 `status=null` 按 `state` 推导）与 `q` 关键词（订单号/书名子串、大小写不敏感、LIKE 通配符转义、EXISTS 子查询一单多行同词只出现一次且 total 同口径，本页明细一次批量组装无 N+1）；前端「我的订单」新增状态胶囊、回车/按钮触发搜索、上一页/下一页分页控件，筛选状态同步 URL query，空状态区分「还没有订单」与「没有符合条件的订单」（可清除筛选）；管理员订单与再次购买行为不变，不改表结构、无需迁移
- [x] **运营台订单服务端分页 + 状态筛选 + 关键词搜索 + 历史状态归类统一**：`GET /api/admin/orders` 改为数据库层真分页（`page` 默认 1、`size` 默认 10，钳制 `page≥1`/`size` 1~50，非数字 400 人话，响应复用 `PageResponse<OrderDto>`，未登录 401/非管理员 403），`status` 四态筛选优先于旧 `state` 兼容语义（`false` 只 PENDING、`true` 为 SHIPPED+COMPLETED），历史 `status=null` 行在 JPQL 内按 `state` 推导归类（修掉管理员筛选对历史行不归类的存量差异，与我的订单同口径），`q` 关键词匹配订单号/任一书名（EXISTS 子查询一单多行只出现一次）/下单用户名（大小写不敏感、LIKE 通配符转义、已删书不参与书名匹配），本页明细批量组装无 N+1；CSV 导出同步支持 `q`（不分页、保留 5000 截断与响应头）；前端运营台「订单管理」保留状态胶囊并新增搜索框（回车/按钮触发 + 清除）与分页条（每页 10 笔、「共 N 笔」用真实 total），切换筛选/搜索/页码清空已选，批量发货改为「全选本页待发货」只作用于当前页，失败保留旧列表，空态区分「还没有订单」与「没有符合条件的订单」，发货后刷新当前页且页空自动退页；**数据概览统计走独立 `/api/admin/overview` 全量聚合，不因订单分页算小**；不改表结构、无需迁移
- [x] **后台低库存预警 + 一键补货**：新增 `GET /api/admin/books/low-stock?threshold=`（只列 `stock` 非 null 且 ≤ 阈值，0 缺货单列、`stock=null` 库存未知只计数不预警、明细按库存升序）与 `POST /api/admin/books/{id}/restock`（1~9999 正整数校验、条件 UPDATE 原子累加、库存未知 409 拒绝、图书不存在 404），后端写 `BOOK_RESTOCK` 审计；运营台新增「库存预警」标签（预警数徽标、缺货/低库存/库存未知/阈值统计、逐本数量输入 + 一键补货二次确认、图书管理页预警横幅），不改表结构无需新迁移（详见下方「后台低库存预警与一键补货契约」）
- [x] **图书详情「相关推荐」（同分类优先 + 同作者加权 + 真实评分排序）**：公开 `GET /api/books/{id}/related?limit=`（默认 6，1~12 整数，非法 400 人话，不存在 404）；同作者/同分类/热门补齐三池在数据库层各限 50 条后合并去重，复用 `CatalogService.toDtos` 一次 `GROUP BY` 批量回填真实 `averageRating`/`reviewCount`（无评价 `averageRating=null` 排有分之后，不编造、无 N+1）；按同作者 > 同分类 > `POPULAR` 补齐排序，每项带 `SAME_AUTHOR`/`SAME_CATEGORY`/`POPULAR` 标签（同作者且同分类归 `SAME_AUTHOR`）；详情页底部新增「相关推荐」卡片网格（同作者/同分类/热门推荐人话标签，复用封面/`RatingBadge`/`StockBadge`，路由参数变化重拉详情+评价+推荐，骨架屏/单书空态/失败提示不白屏），不改表结构无需新迁移（详见下方「相关推荐契约」）
- [x] **搜索联想建议（输入即提示，点选直达详情）**：公开 `GET /api/books/suggest?q=&limit=8`（精确路由优先于 `/books/{id}`；空/缺失 q 返回 200 空数组，超 50 字与非法 limit（非 1~10 整数）均 400 人话；书名/作者大小写不敏感子串匹配，LIKE `!`/`%`/`_` 用 `escape '!'` 转义、`\` 按普通字符字面匹配，数据库内完成前缀 > 书名包含 > 仅作者三档排序 + `name,id` 稳定兜底与 limit 截断；精简 DTO 含 `matchType=TITLE|AUTHOR` 与 `imageUrl`，不带评分/库存）；`AppNav` 桌面与移动搜索框接入 250ms 防抖下拉、键盘上下/Enter/Esc、点击外部关闭、空态提示、失败静默收起与防竞态，回车未选建议仍跳首页列表搜索（详见接口表 `/api/books/suggest` 行）
- [x] **首页轮播图与杂志式板块充实**：新增自研无依赖 `HeroCarousel.vue`（5 秒自动播放、悬停/聚焦/触摸暂停、箭头/指示点/触摸滑动/键盘左右键切换、`prefers-reduced-motion` 停自动播放、`aria-roledescription`/`aria-label`/`aria-live` 无障碍），真实图书与分类专题交错 slide，封面/书名/作者/价格/真实评分/分类名展示；首页新增分类入口、高评分榜（无评价改「编辑推荐」口径）、横向滚动书单、3 个分类专题块与真实服务说明条；全部复用 `/api/books` 与 `/api/categories`，**未新增后端接口**（详见下方「首页轮播与板块数据口径」）
- [x] **后台订单 CSV 导出（按当前筛选导出，Excel 可直接打开）**：`GET /api/admin/orders/export?state=&status=&q=` 复用类级 `@RequireAdmin` 与运营台订单列表同一筛选口径（含 `q` 订单号/书名/用户名、不分页）（非法 `status` 与列表一样 400 人话），输出 `text/csv; charset=UTF-8` + UTF-8 BOM + Asia/Shanghai 时间戳文件名，13 列中文表头全部取自 `OrderDto`，含逗号/引号/换行标准双引号转义并对 `=`/`+`/`-`/`@`/制表符/回车开头字段加 `'` 防公式注入；最多导出前 5000 单并以 `X-Export-Truncated: true/false` 始终标明截断，成功记 `ORDER_EXPORT` 审计；运营台「订单管理」提供「导出 CSV」按钮（按当前状态 + 已生效关键词导出）（带 Bearer fetch Blob 下载、导出中禁用防重、失败人话提示、截断提示「仅导出前 5000 单，请缩小筛选范围」），不改表结构无需新迁移（详见下方「后台订单 CSV 导出契约」）
- [x] **后台订单批量确认发货（部分失败逐单报告 + 前端多选）**：`POST /api/admin/orders/confirm-batch`（`{ orderIds }` 请求体，Bean Validation + 手工校验，空/null/超 100 笔 400，元素空白入失败报告、重复 id 去重），逐单 `REQUIRES_NEW` 独立事务复用单笔 `shipIfPending` 条件流转与通知口径，部分失败不回滚其他单；整批只写 1 条 `ORDER_CONFIRM_BATCH` 审计；运营台「订单管理」仅 PENDING 卡片显示勾选框（含订单号 `aria-label`）、「全选本页待发货」（只勾选当前页待发货单）「批量确认发货（已选 N 笔）」（二次确认、处理中防重、toast 汇总 + 可关闭的失败原因持久提示区、完成后刷新当前页并清空已选，页空自动退页），单笔「确认发货」行为不变（详见下方「后台订单批量确认发货契约」）
- [x] **登录态恢复竞态修复（整页刷新直达后台数据正常加载、权限不闪烁、fetchMe 去重）**：`auth` store 新增 `sessionReady` / `restoring` 与 `ensureSession()`，`fetchMe()` 转调 `ensureSession()` 并缓存 in-flight Promise，并发/重复调用只发一次 `/api/auth/me`；登录/注册/清会话/登出/401 后 `sessionReady=true`；`/admin` 路由守卫先 `await ensureSession()` 再鉴权（未登录跳 `/login?redirect=/admin`，已登录非管理员放行到页面看权限提示），`AdminView` 分「正在恢复登录状态… / 需要管理员权限 / 运营台」三态且初始 `loadAll()` 只触发一次；`AccountView` 挂载拉资料前先等 `ensureSession()`（详见下方「登录态恢复与后台访问契约」）
- [x] **全站视觉升级「墨石冷灰编辑风」冷色配色（不改业务逻辑/接口/文案）**：以 CSS 变量 RGB 三元组 + `tailwind.config.js` 语义令牌统一落地冷灰画布 `#EEF0F1`、冷白卡片 `#F8F9F9`、墨黑主色/深色段 `#151618`、炭灰次色与按钮 hover `#3C4449`、次级字 `#62676B`、冷银灰 `#8D9295`、冷银 `#A8B0B4`、雾灰 `#CED3D6` 细线与标签底；按钮墨黑实底冷白字（hover `#3C4449`），标签 `#CED3D6` 底 + `#3C4449` 字，链接/选中 `#62676B`（hover `#151618` + 冷银下划线），价格墨黑衬线加粗，星级冷银；库存/订单四态/通知/审计徽标、骨架屏、toast、无封面占位色板与深色模式（`#151618` 画布 + `#1E2124` 面板 + `#A8B0B4` 次级字 + `#3C4449` 细线 + 冷白底墨黑字主按钮）全部去暖色，让书封成为唯一彩色（详见下方「视觉设计系统（「墨石冷灰编辑风」）」）
- [x] **全站时间时区统一（Asia/Shanghai 契约）**：后端统一注入 `TimeConfig` 的 `Clock`（`bookstore.time-zone` / `BOOKSTORE_TIME_ZONE`，默认 `Asia/Shanghai`，非法时区启动即报错），业务 `LocalDateTime` 落库与 JSON 裸时间一律为上海墙钟（DTO 类型与表结构不变，无存量迁移）；前端集中在 `api/client.ts` 用 `parseBookstoreDate` / `formatDateTime` / `formatDate` 按上海时区解析与显示，通知相对时间基于解析后的绝对时刻计算，不受服务器或浏览器所在时区影响（详见下方「全站时间时区契约」）
- [x] **后台数据概览（真实聚合）**：新增只读 `GET /api/admin/overview`（沿用类级 `@RequireAdmin` 与 `ApiResponse`，不改表结构、不加依赖）与运营台顶部「数据概览」区（今日/累计订单与营收、图书数、用户数 6 张指标卡，四态状态计数与占比条，纯 CSS 近 7 日订单/营收切换柱状图，热销 Top5 点击书名直达图书详情，缺货/低库存/库存未知三卡点击跳库存预警）。全部数字来自真实 `orders` / `orderitem` / `book` / `user` 聚合，空数据如实显示 0 与「暂无订单数据」，概览接口失败只在概览区提示不拖垮后台（详见下方「后台数据概览契约（真实聚合）」）
- [x] **后台图书批量导入（逐行校验 / dry-run 预检）**：`POST /api/admin/books/import` 一次提交 1~200 行图书，service 逐行手工校验（name/author 非空 ≤100 字、price >0 有限数、description ≤255、image ≤100、stock 可空或 ≥0 整数、`categoryId` 优先于精确匹配的 `categoryName`、库中已有书名跳过、同批后行重名注明与第几行重复），`books` 缺失/空/超 200 行才整批 400；好行在各自 `REQUIRES_NEW` 独立事务内入库（部分成功不回滚），`dryRun=true` 只校验不落库；运营台「图书管理」新增批量导入 CSV 区（表头 `name,author,price,categoryName,stock,description,image`、双引号含逗号字段解析、解析错误明确报行号并阻止提交、先校验/确认导入双按钮、结果报告与自动刷新图书/概览），不改表结构无需新迁移（详见下方「后台图书批量导入契约（逐行校验 / dry-run）」）
- [x] **后台图书按分类/关键词导出 CSV**：`GET /api/admin/books/export?categoryId=&q=`（类级 `@RequireAdmin`，复用 `BookQuery`/`BookSearchCustomImpl` 数据库层筛选与书名升序、上限+1 取数判断 5000 截断并恒返 `X-Export-Truncated`；分类不存在 404 不导出无审计），UTF-8 BOM + 中文 11 列 + 复用 `OrderCsvExporter.escapeCell`，库存未知/无评分留空、缺货写 0，成功记 `BOOK_EXPORT` 审计；运营台图书列表上方新增筛选导出卡片（详见接口表对应行）
- [x] **后台图书列表真分页 + 筛选**：`GET /api/admin/books` 在原有 `page/size`（1~50 钳制）上新增可选 `categoryId`（不存在 404「分类不存在」，空白为全部）、`q`（复用 `BookQuery.defaults` + `bookRepository.search` 同一套 LIKE/转义/书名升序 SQL）与 `lowStock`（默认 false，`true` 时只返回 `stock` 非 null 且 ≤5，阈值 5 为单一命名常量）；全部条件与 `COUNT(*)` 在数据库层完成，前台 `/api/books` 默认路径行为不变；运营台「图书管理」改为每页 20 本真分页列表，提供含本数的分类下拉、回车/按钮触发关键词搜索、「仅看低库存（≤5）」开关与上一页/下一页控件，筛选变化自动回第 1 页、翻页保留筛选、加载中禁用防重、失败保留旧列表并 toast 人话（详见接口表对应行）
- [x] **热门搜索词（近 7 天真实聚合）**：新增第 15 张表 `search_log`（只存规范化关键词/结果数/时间，不存任何个人信息）与公开 `GET /api/books/hot-keywords?limit=`（近 7 天真实计数、默认 Top 8、count 降序/最近时间降序/词升序、无数据返回 `[]`）；仅在 `GET /api/books` 非空 `q` 且 `page=1` 记录、60 秒去重、独立事务与双层 try/catch 失败隔离；首页三处互斥搜索区复用小组件 `HotSearchKeywords.vue` 展示「热门搜索」胶囊行，点击跳现有 `?q=` 搜索，无数据/失败整区静默隐藏不编造（详见下方「热门搜索词契约」）
- [x] **搜索无结果兜底 + 后台零结果词报表**：用户侧 URL `q`（trim 后）非空且结果为 0 本时，书目区 `EmptyState` 改为「没找到「<q>」相关的书」并在下方展示「评分靠前的书」推荐区（复用现有 `api.books` 调 `GET /api/books` 不带 `q`、`sort=ratingDesc&size=4&page=1` 的真实图书 + `BookCard`，失败或无书整区静默隐藏；无 `q` 的分类/筛选为空保持原文案且不显示推荐区）；后台新增只读 `GET /api/admin/search-zero-results`（只聚合 `result_count=0`、days 默认 30 钳制 1~90、limit 默认 20 钳制 1~50、数据库层三级排序取 Top N、无数据 `[]`）与运营台数据概览下方「零结果搜索词」区（7/30/90 天胶囊切换 + 关键词/搜索次数/最近一次表格，独立 loading/error/空态不影响其它管理区）；不改表结构无需新迁移（详见下方「搜索无结果兜底与后台零结果词报表契约」）
- [x] **登录态不持久修复（401 全局清会话竞态封堵 + 网络抖动保留登录态）**：定位根因为前端 `request()`/`downloadCsv()` 对任何 401（含登录前在途请求迟到的 401、登录/注册自身的 401）无条件派发 `bookstore:unauthorized` 并立即 `clearSession()`，把刚登录写入的新 token 抹掉（导致 localStorage 无 token、导航闪回「登录」）；现改为只有「请求带了 token 且响应回来时 localStorage 仍是同一 token 且非登录/注册接口」才派发；`ensureSession` 仅对确认的 401 清会话，网络/5xx 暂时失败保留 token 并置 `sessionReady=true`；导航恢复中显示「我的账号」不闪「登录」，登录后桌面与移动菜单齐全，已登录访问 `/login` 自动跳回 `redirect`（详见下方「登录态持久化与 401 处理口径」）
- [x] **AI 对话以书店本身为知识库（API 默认空走知识库模式）**：未配置 `ALI-KEY` / `ALI_KEY` / `BOOKSTORE_AI_API_KEY`（默认空）时绝不发外部模型请求，`mode="retrieval-fallback"` 回答去掉所有技术词、人话报真实书名/作者/价格/库存并原样引用 FAQ；零命中时如实说「没找到」，并在独立字段 `recommendations` 附真实 `book` 行推荐（有库存优先至多 3 本，不混入 `books`）；前端 `ChatWidget` 状态文案统一为「知识库模式 · 只查本店书目与常见问题」/「AI 助手 · 基于本店知识库」，展示来源书目卡片、推荐区「店里正在卖的书」与快捷问题按钮（详见下方「AI 知识库模式契约」）
- [x] **缺货到货提醒订阅**：新增第 17 张表 `stock_alert_subscription`（唯一约束 `(user_id, book_id)`，软引用无外键，`notified_at` 可空），`GET/POST/DELETE /api/books/{id}/stock-alert` 与 `GET /api/profile/stock-alerts` 四接口（状态查询公开匿名 `subscribed=false`，写操作与列表 `@RequireAuth` 且 userId 只取登录会话；缺货可订阅、有货 409「这本书现在有货，可以直接购买」、未订阅取消也成功、未通知重复订阅幂等、已通知后再次缺货重新订阅重置 `notified_at`）；后台编辑库存 `PUT /api/admin/books/{id}` 或一键补货 `POST /api/admin/books/{id}/restock` 使库存从 ≤0/null 变为 >0 时，向所有未通知订阅者发送 `STOCK_ARRIVED` 站内通知（文案含书名与「已到货」，不编造促销/时效）并写 `notified_at`，通知用 `REQUIRES_NEW` 独立事务写入、失败只 warn 不回滚库存更新也不阻塞其他订阅者；前端详情购买区缺货显示「到货提醒我 / 已订阅到货提醒（点击取消）」（有货隐藏、未登录引导登录）、个人中心新增「到货提醒」卡片区（封面/书名/真实库存/已通知或等待中/取消/空态），消息通知页支持到货通知 `link` 跳转 `/books/{bookId}`（详见下方「缺货到货提醒订阅契约」）
- [x] demo-seed 数据（MySQL + H2 等价版，含三种演示库存与 8 条 demo FAQ——7 条原样迁入 + 1 条试读 FAQ；**不含假地址行、不含假通知行、不含假搜索日志行、不含假订阅行**）、CI、README

### 首页轮播与板块数据口径

- **数据全部来自现有公开接口，未加后端接口**：`/api/categories` 取分类，`/api/books` 用 `sort=ratingDesc` / `reviewCountDesc`、`categoryId`、`size` 取书目。`loadDiscovery()` 内每个板块单独 `try/catch` 并经 `safeBooks` 兜底：任一板块接口失败或返回空数组时**该板块静默隐藏**，不弹错误 toast、不影响原「全部书目」列表（原搜索 / 分类胶囊 / 排序筛选 / 分页 / AI 聊天窗全部保留）。
- **Hero 轮播 slide 口径**：候选取 `sort=ratingDesc&size=12`（失败或空则回退 `reviewCountDesc`），同批候选中**有真实 `image` 封面的优先排前**，取前 3 本做图书 slide；前 2 个成功取到书目的分类做分类专题 slide（各取 `categoryId + sort=ratingDesc&size=4`），按「书 → 分类 → 书 → 分类 → 书」交错合成最多 5 张（数据不足按实际张数展示，≥1 张即渲染）。每张展示真实封面（`BookCover` 自带图片加载失败色块封面占位）、书名、作者、`¥` 价格与分类名；**`averageRating` 为 null 时完全不渲染评分行内容**（固定行高不跳版），非 null 才显示一位小数与真实 `reviewCount`。**全片不写任何促销折扣、活动时效、销量、「限时」字样**。轮播无数据时回退原静态 Hero 文案与搜索框，不白屏；轮播在架时下方另有一条常驻搜索栏。
- **轮播玻璃全幅视觉设计**：每张 slide 用该书封面同图（分类 slide 用该分类第一本书封面，经 `coverUrl` 取 URL）`object-cover` 放大模糊铺满整幅背景（`blur(28px) saturate(1.2) brightness(0.75)`，激活时约 6s 从 scale 1.12 缓慢推近至 1.18、变换中心偏右），无封面或加载失败回退 slate 冷灰蓝渐变 `#0F172A→#1E293B`，不空白、不出破图；上覆左深右浅 slate 渐变罩（`rgba(15,23,42,.62)→.28→.08`）与底部压暗层。整体共用 `.glass-surface` 液态玻璃三件套（变量 `--glass-bg: rgba(226,232,240,.14)`、`--glass-bg-strong: rgba(226,232,240,.22)`、`--glass-border: rgba(255,255,255,.38)`，`backdrop-filter: blur(20px) saturate(140%)` + 1px 亮边 + 内高光 + 柔阴影；`@supports` 检测不支持 `backdrop-filter` 时回退 `rgba(15,23,42,.72)` 深色实底），统一作用于左侧文案卡（左边缘 ≥96px 避开箭头）、前景书封玻璃小卡（分类 slide 3 本错落）、左右贴边垂直居中的玻璃胶囊箭头（桌面 48×64 距边 20px、移动端 40×52 距边 12px，z-index 最高）与底部居中玻璃胶囊指示点条（当前点拉长 26×6 冷白）。文案卡内标题冷白衬线、眉题冷银宽字距、CTA 主按钮冷白实底墨字、次按钮玻璃描边，全片保持冷灰 slate 不暖色；容器高 `clamp(460px, 62vh, 560px)`（移动）/ `clamp(420px, 56vh, 620px)`（桌面），圆角 24px，`overflow: hidden`。
- **轮播交互与无障碍**：自实现无第三方轮播库。递归 `setTimeout` 每 **5 秒**切一张；鼠标悬停、内部焦点（`focusin`/`focusout`）、触摸按住期间暂停，离开后重新计满 5 秒恢复；左右箭头、底部指示点可点击；移动端 `touchstart/move/end` 横向位移 ≥45px 且大于纵向位移时切换；根容器可聚焦并响应 `ArrowLeft` / `ArrowRight`。响应式轨道高度（移动 `clamp(460px, 62vh, 560px)` / 桌面 `clamp(420px, 56vh, 620px)`）+ `translate3d` 过渡不跳版；带 `role="region"`、`aria-roledescription="carousel"`、slide `role="group"`、`aria-roledescription="slide"`、隐藏文本 `aria-live="polite"` 播报当前页，非当前 slide 内部链接/按钮 `tabindex=-1`；`prefers-reduced-motion: reduce` 时不启动自动播放、切换过渡时长为 0 且关闭背景推近与悬浮过渡。点击非按钮/链接区域或主按钮跳图书详情 `/books/{id}` 或对应分类（`categoryId` 写回首页 query）。
- **首页其余板块口径**：
  - **分类入口区**：圆形图标胶囊展示真实分类名；分类数因 `/api/categories` 本身不含 count，另用 `/api/books?categoryId={id}&size=1` 的真实 `totalElements` 显示「N 本书」，取不到就不显示数量。点击清空旧 `q` 写入 `categoryId` 并滚动到书目区。
  - **高评分榜（墨黑杂志块）**：`sort=ratingDesc&size=5` 后仅保留 `averageRating !== null && reviewCount > 0` 的图书展示大序号 `01–05`、封面、书名/作者、真实星级均分与评价数；若一本有评分的书都没有，自动改用 `reviewCountDesc&size=5` 并切换标题为「编辑推荐书单」，不显示任何编造分数；列表为空整块隐藏。
  - **编辑推荐 / 热门书单**：`sort=reviewCountDesc&size=8` 横向滚动卡行（移动端可横滑），直接复用 `BookCard`（评分徽标、真实库存三态、收藏与加购物车逻辑完全沿用）。
  - **主题书架（3 个专题块）**：取分类列表前 3 个分类各取 4 本（失败或空分类跳过），卡片陈列分类名、真实 `description`（无描述时只写引导文案）、前 3 本封面错落陈列与真实 `totalElements`，「查看全部」清空 `q` 跳该分类。
  - **服务说明条**：只陈述已有真实功能（AI 助手先查知识库、收藏心愿单、站内通知、收货地址簿与下单快照），不写包邮、运费、退换期限等未定义承诺。
- **带搜索词/分类筛选时的口径**：`route.query` 存在非空 `q`（trim 后）或 `categoryId` 即视为**筛选视图**——隐藏轮播、分类入口、榜单、横滑书单、专题块与服务条，只保留顶部紧凑搜索条（含「返回完整首页」）与「全部书目」工具栏/网格/分页，避免筛选结果被首页板块淹没。仅切换排序、仅看有货或价格区间（不带 `q`/`categoryId`）仍保留完整首页板块。

### 后台订单 CSV 导出契约

- **鉴权与筛选口径**：`GET /api/admin/orders/export?state=&status=&q=` 位于 `AdminController` 下，复用类级 `@RequireAdmin`（未登录 401、非管理员 403，响应为拦截器原有 JSON 错误体），不新开任何公开口。查询直接调用 `orderService.listAdminOrdersForExport(state, status, q)`，与分页列表 `GET /api/admin/orders` 共用同一 WHERE：传 `status`（`PENDING`/`SHIPPED`/`COMPLETED`/`CANCELLED`）优先；未传 `status` 时 `state=null` 查全部、`state=true` 查 SHIPPED+COMPLETED、`state=false` 只查 PENDING（不含已取消）；历史 `status=null` 行按 `state` 推导归类（`true→SHIPPED`、`false/null→PENDING`）；`q` trim 后非空时匹配订单号/任一书名/下单用户名子串（大小写不敏感、LIKE 通配符转义、已删书不参与书名匹配）。导出**不分页**（一次最多取 5001 单判断截断）；**非法 `status` 抛与 `GET /api/admin/orders` 完全相同的 `BusinessException.badRequest` → HTTP 400 人话 JSON**（经统一异常处理器返回 JSON 错误信封而非 CSV，不静默忽略）。
- **响应格式与文件名**：`Content-Type: text/csv; charset=UTF-8`；正文开头写 UTF-8 BOM（`EF BB BF`），Excel 双击直接打开中文不乱码；不包 `ApiResponse` JSON 信封。`Content-Disposition` 为 `attachment; filename="orders-YYYYMMDD-HHmmss.csv"`，时间戳按 `ZoneId("Asia/Shanghai")` 格式化。行尾为 RFC 4180 的 `\r\n`。
- **13 列与取值（全部来自 `OrderDto`，不编造字段）**：`订单号`←`id`、`下单时间`←`ordertime`、`用户名`←`username`、`状态`←`statusLabel`（为空回退 `status`）、`总价`←`price`（`BigDecimal` `HALF_UP` 保留两位小数）、`商品件数`←`items.quantity` 总和（空 items 为 0）、`商品明细`←`items` 拼成 `bookName×quantity` 并以英文分号 `;` 分隔（如 `三体×2;活着×1`）、`收货人`←`receiverName`、`收货电话`←`receiverPhone`、`收货地址`←`shippingAddress`、`发货时间`←`shippedAt`、`完成时间`←`completedAt`、`取消时间`←`cancelledAt`。**所有 null 字段输出空串**；历史订单收货快照与时间戳为 null 即留空。时间统一 `yyyy-MM-dd HH:mm:ss`，直接格式化 `OrderDto` 的 `LocalDateTime` 落库墙钟，不做时区换算。
- **CSV 转义与公式注入防护**：先做空值兜底与公式中和——字段首字符为 `=`、`+`、`-`、`@`、制表符（`\t`）、回车（`\r`）（含换行 `\n`）时，最前面加单引号 `'`（如 `=HYPERLINK(...)` → `'=HYPERLINK(...)`，Excel 当纯文本不执行）；随后做标准 CSV 引号转义——字段含英文逗号 `,`、双引号 `"`、换行 `\n` 或回车 `\r` 时用一对 `"` 包裹，内部 `"` 双写为 `""`。用户名、书名、收货人、地址等用户可控字段一律经过 `escapeCell`。
- **5000 上限与截断头**：最多导出前 5000 单（沿用列表按 `ordertime` 倒序，截取前 5000 条），**`X-Export-Truncated` 响应头始终显式返回**：截断为 `true`，未截断为 `false`（前后端与测试统一约定，避免缺头歧义）。`WebConfig` 已把 `Content-Disposition` 与 `X-Export-Truncated` 加入 CORS `exposedHeaders`，跨源部署时浏览器 `fetch` 也能读到这两个头。生成用 `StringBuilder` 一次拼装 + `byte[]` 返回，不引入任何 CSV 依赖，内存占用有界。
- **审计**：CSV 生成成功后调用现有 `auditService.record("ORDER_EXPORT", "ORDER", null, summary)`，操作者取登录会话，`summary` 写明 `state`/`status`/关键词筛选条件、实际导出单数及是否超 5000 截断；沿用 `REQUIRES_NEW` 独立事务与失败只 warn 不拖垮响应的审计取舍。前端审计动作下拉与标签已补 `ORDER_EXPORT → 导出订单 CSV`。空结果正常返回 200，只含一行中文表头（带 BOM），不报错也不写 0 行以外的假数据。
- **前端下载**：`AdminView`「订单管理」筛选胶囊右侧提供「导出 CSV」按钮，按当前 `orderFilter` 传 `status`（`all` 不传）并带已生效关键词 `q` 调用 `api.exportAdminOrders`。`api/client.ts` 的 `downloadCsv` 带 `Authorization: Bearer <token>` 发 `fetch`（不用裸 `<a href>`），校验非 2xx 时解析后端 JSON `message` 人话抛 `ApiError`（401 仅在请求所带 token 与当前 localStorage token 一致时派发 `bookstore:unauthorized` 事件）；成功取 `Content-Disposition` 的 `filename`（取不到回退 `orders.csv`），通过 `URL.createObjectURL(blob)` + 临时 `<a download>` 触发浏览器保存。导出期间 `exportingOrders=true` 禁用按钮并显示「导出中…」；失败 toast 人话提示不白屏；成功提示导出完成，若 `X-Export-Truncated=true` 则提示「仅导出前 5000 单，请缩小筛选范围」。

### 订单一键复购契约

- **接口与鉴权**：`POST /api/orders/{id}/buy-again` 位于 `OrderController`，沿用类级与 `cancel` 一致的方法级 `@RequireAuth`——未登录 **401**「请先登录后再操作」，由 `AuthContext.require().userId()` 取登录用户 id。**不接收请求体**（前端传 `userId`、`price`、`quantity` 或 `items` 均被忽略），请求头 `X-Cart-Token` 与购物车接口同口径（trim、空则服务端生成 UUID 新 token 并在响应 `cart.cartToken` 带回，前端保存到 `localStorage`）。复购只往购物车合并商品，**不扣库存、不新建订单、不改原订单状态、不发订单通知、不扣/收任何费用**，不改表结构、无需新迁移脚本。
- **他人订单与不存在状态码（对齐 `getOrderForUser` 状态码，但去掉管理员越权例外）**：订单不存在 **404**「订单不存在」（与 `getOrderForUser` 一致）；订单属于他人一律 **403**「只能复购自己的订单」——状态码与普通用户查看他人订单详情的 403 口径一致，但**管理员也不例外**（`getOrderForUser` 允许 `admin` 查看他人详情，复购刻意不传/不用 `admin` 放行）。拒绝时购物车完全不动。
- **空订单（无订单商品行）**：返回 **400**「这笔订单没有可再次购买的商品」，不返回空成功、不生成/写入任何新购物车行、原购物车保持不变。
- **合并粒度与规则（`OrderService.buyAgain` 一个 `@Transactional` 内完成）**：
  - 同一本书在订单中出现多行时，**先按 `bookId` 合并请求数量**再统一处理（与逐行累加进购物车的结果等价，明细按一书一条输出更清晰）。读取订单行用 `OrderItemRepository.findBuyAgainLines` 原生标量 SQL 只取 `quantity, book_id`，不初始化懒加载 `BookEntity` 代理，书被删后也不会触发 `EntityNotFoundException`。
  - **图书不存在/已删除**：跳过（`addedQuantity=0`），记入 `skipped`，reason「该图书已下架或被删除，已跳过」（`orderitem` 表无书名快照列，书删后无法取快照名，`bookName` 与 reason 统一回退「该图书」）。
  - **缺货（`stock=0`，防御含 `<0`）**：跳过记入 `skipped`，reason「《X》暂时缺货，已跳过」。
  - **库存已知（`stock>0`）**：`maxAllowed = min(99, stock)`，`actual = max(0, min(requestedQuantity, maxAllowed - currentCartQty))`（`currentCartQty` 取 `cartService.snapshot(token)` 当前购物车该书数量，过期购物车先按既有口径清理）。若购物车已有数量已达/超过库存（`actual=0`），记入 `skipped`，reason「《X》库存只有 N 本，购物车中已有 M 本，未再加入」；若部分封顶（`0<actual<requested`），记入 `added`，reason「《X》库存只有 N 本，已按库存上限加入 K 本」。
  - **库存未知（`stock=NULL`）**：不按库存拦截或编造库存，仍受单书 **99** 上限封顶；封顶时 reason 说明「单书最多 99 本 / 已达 99 本上限」。
  - **购物车已有同书数量**：一律**累加**而非覆盖（落库复用 `CartService.addManyCapped`，只写本次实际要加的增量，不改动 `CartService.addItem` 原有抛异常口径）。
  - **非幂等口径**：重复点击「再次购买」每次请求都重新按上述规则合并累加一遍（直到库存或 99 上限封顶），**不做幂等去重、不静默忽略重复请求**。
- **响应 `BuyAgainDto` 字段与计数口径**：
  - `cart`：合并后的完整 `CartDto`（`cartToken / items / totalQuantity / totalPrice / warnings`；`items[].unitPrice` 与 `subtotal`、`totalPrice` 全部实时读 `book.price` 计算）。
  - `added`：本次**实际加入数量 `addedQuantity > 0`** 的明细列表（含全量加入与部分封顶加入；全量加入 `reason="已加入"`，部分封顶 `reason` 注明封顶原因）。与 `skipped` 互不重叠。
  - `skipped`：本次**完全未加入（`addedQuantity = 0`）** 的明细列表，每条含 `bookId / bookName / requestedQuantity / addedQuantity / reason`。
  - `addedTotalQuantity`：本次共加入购物车的总件数（`added` 各条 `addedQuantity` 之和）。
  - `skippedCount`：**未全量加入的合并商品条数** = `skipped.size()`（完全跳过条数）+ `added` 中 `addedQuantity < requestedQuantity` 的部分封顶条数。因此存在部分封顶时 `skippedCount` 会大于 `skipped.size()`，这是有意区分「完全未加入的明细列表长度」与「未全量加入条数」。
  - **全部跳过**：仍返回 **200** 成功响应（`added=[]`、`skipped` 全量明细、`addedTotalQuantity=0`、`cart` 为未变的购物车，信封 `message="没有可加入的商品"`），不抛异常让前端只看到笼统报错。单条跳过不回滚同事务已加入的其它书。
- **前端交互（`OrdersView.vue` / `OrderDetailView.vue`）**：两处均调 `api.buyAgain`（`client.ts` 的 `request()` 自动带 Bearer 与 `X-Cart-Token`，`api.buyAgain` 另把嵌套的 `cart.cartToken` 保存进 localStorage）并走 `cart store.buyAgain` 直接以返回的 `cart` 刷新导航徽标数量。所有状态订单都显示「再次购买」按钮（列表卡片外层由整卡 `RouterLink` 调整为 `div`、内部信息区保留详情链接，避免按钮嵌套链接误跳；请求中 `buyingAgainOrderId` / `buyAgainLoading` 禁用防连点）。`toast` store 仅支持纯文本，故选择 **toast 汇总 + 页面内 `BuyAgainResultCard` 明细卡片**展示全部 `added`/`skipped` 原因；**「去购物车」入口**放在明细卡片底部（`RouterLink` 到 `/cart`，路由 name `cart`）及详情页按钮旁「去购物车 →」链接，点击才跳购物车，**不自动跳**。全部跳过时 toast 与卡片提示「没有可加入的商品」，**不跳购物车**，卡片内仍保留「查看购物车」链接但文案明确本次未加入任何商品。401 错误由 `client.ts` 既有广播清会话后，视图 toast 人话并 `router.push({ path: '/login', query: { redirect: route.fullPath } })`；其它错误 toast 后端人话（详情页同时显示原 `actionError` 提示条），不白屏、不吞错。
- **测试**：`OrderBuyAgainApiTest`（H2 + MockMvc，12 个用例）覆盖正常合并按当前价、库存封顶部分加入、缺货跳过其它照加、删书跳过（原生 SQL 模拟悬空 `book_id`）、已达库存加 0 不动、库存未知与 99 封顶、全跳过 200、同书多行合并+已有数量累加、重复点击非幂等累加直到封顶、他人 403（含管理员复购他人 403）与不存在 404、未登录 401、空订单 400、伪造请求体字段忽略，以及「登录→加购→下单→复购→独立查购物车核对数量/总价/库存不变」全链路。演示种子无需新增（沿用现有 2 笔订单与演示库存）。

### 后台订单批量确认发货契约

- **接口与鉴权**：`POST /api/admin/orders/confirm-batch` 位于 `AdminController` 下，沿用类级 `@RequireAdmin`（未登录 401「请先登录管理员账号」、非管理员 403「没有后台管理权限」）与统一 `ApiResponse` 信封；不改表结构、不加依赖、不新增物流单号/运费等字段，单笔 `POST /api/admin/orders/{id}/confirm` 契约完全不变。
- **DTO 与请求级 400**：请求 record `ConfirmBatchRequest` 放在 `dto/AdminRequests.java`（与 `BookImportRequest` 同处管理后台批量请求），响应 `OrderConfirmBatchDto` 单独建文件（仿照 `BookImportDto` 嵌套 `Item`）。`orderIds` 上标 `@NotNull(message = "请至少选择一笔订单")` 与 `@Size(max = 100, message = "一次最多批量发货 100 笔")`，控制器参数标 `@Valid`，空列表/超 100 再由 `OrderService` 手工兜底同文案 400；**刻意不在 `List<String>` 元素上加 `@NotBlank`**，避免 null/空白元素被 Bean Validation 整批 400 拦截。重复的非空白 id（trim 后）按首次出现顺序去重只处理一次；null/空白元素逐条计入 `FAILED`（message「订单号不能为空或纯空白，无法确认发货」）。`total` 恒等于 `results.size() = shippedCount + alreadyShippedCount + failedCount`。
- **事务边界（为什么部分成功成立、一单失败绝不整批回滚）**：`OrderService.confirmOrdersBatch` **不加 `@Transactional`**，控制器方法也不开事务，外层没有共享大事务；也不采用 `this.confirmOrder(id)` 同类自调用（自调用绕过 Spring 代理，`@Transactional` 失效，`@Modifying` 的 `shipIfPending` 会因无事务环境报错）。实现改为对每笔订单调用专用 `TransactionTemplate`（`PROPAGATION_REQUIRES_NEW`，与 `BookImportService` 逐行导入同款）执行私有方法 `doConfirmOrder`：每笔订单在独立物理事务内完成 `findById` → 状态判断 → `shipIfPending` 条件 UPDATE → 重读组装 DTO，`execute` 返回时该笔已提交；`BusinessException`（404 不存在 / 409 已取消或已完成）与单笔意外异常都在循环内捕获记入 `results`，只回滚该笔自己的小事务。单笔 `confirmOrder` 同样委托给 `doConfirmOrder`，单笔 `@Transactional` 与行为不变。全部失败仍正常返回 200 与逐单报告。
- **SHIPPED 与 ALREADY_SHIPPED 区分、通知与审计**：`doConfirmOrder` 返回 `ConfirmResult(order, shippedNow)` 标记——开头已是 `SHIPPED` 直接返回或 `shipIfPending` 命中 0 行重读已是 `SHIPPED` 并发分支 `shippedNow=false`（计入 `alreadyShippedCount`，message「此前已发货，未重复处理」），`shipIfPending` 命中 1 行（真正 PENDING→SHIPPED）才 `shippedNow=true`（计入 `shippedCount`，message「已确认发货」）并调用 `ORDER_SHIPPED` 通知（沿用单笔同一调用点与 `NotificationService` 独立事务失败只 warn 隔离），幂等与失败单绝不发通知。控制器在批次结束后统一调用一次 `auditService.record("ORDER_CONFIRM_BATCH", "ORDER", null, summary)`（摘要含请求笔数、成功发货/已发货跳过/失败笔数），不逐单写 `ORDER_CONFIRM`；`AUDIT_ACTION_LABELS` 已映射为「批量确认发货」。请求级 400 在进入批次循环前抛出，不写审计。
- **前端交互（`AdminView.vue` 订单管理）**：仅 `orderEffectiveStatus(o) === 'PENDING'` 的订单卡片显示 checkbox（`v-model` 绑定 `selectedOrderIds`，`aria-label` 含订单号），墨石冷灰令牌与现有 `accent-primary` 复选框样式不变。顶部提供「全选本页待发货」（只并入当前页 `orders` 中 PENDING 单，不跨页）、「清空已选」与「批量确认发货（已选 N 笔）」（N=0 或处理中禁用，点击先 `window.confirm` 写明笔数）。**切换状态筛选/搜索/页码时「清空已选」**（避免隐藏在其他筛选或页码下的勾选单被误提交），且 `watch(orders)` 在单笔发货或列表刷新后自动剔除已非 PENDING 的 id，提交前再按当前 PENDING 集合过滤去重一次。接口 200 后 toast 汇总「成功 X、已发货跳过 Y、失败 Z」，并在列表上方渲染可手动关闭的结果提示区逐条列出失败订单号与原因（不依赖一闪而过的 toast），随后清空已选并刷新当前页（当前页变空且页码 >1 自动退到最后一页；仍为 PENDING 的失败单可重新勾选）。单笔「确认发货」按钮保留原行为。新增集成测试 `OrderConfirmBatchApiTest`（H2 + MockMvc）覆盖混合批次、通知与审计条数、400/401/403、去重与空白元素、全失败 200。

### 登录态恢复与后台访问契约

- **`sessionReady` / `restoring` 语义**：`sessionReady` 初始值在无 token 时为 `true`（无需恢复），有持久化 token 时为 `false`（等待 `/api/auth/me` 恢复）；`restoring` 为 `!sessionReady`。登录/注册成功（`setSession`）、`clearSession`（含 `logout` 兜底清理与全局 `bookstore:unauthorized` 401 事件）都会置 `sessionReady=true`，绝不卡在恢复中。`localStorage` 仍只存 token，不持久化 `user`。
- **`ensureSession()` 去重与 `fetchMe` 兼容**：`ensureSession(): Promise<void>` 内部捕获异常永不 reject——无 token 立即 resolve；已就绪且 `user` 已存在直接复用内存结果不发请求；正在请求时返回同一个 in-flight Promise，并发/重复调用只发一次 `/api/auth/me`。请求成功且 token 未变时更新 `user` 并置 `sessionReady=true`；**仅当捕获到 `ApiError` 且 `status === 401` 且 token 未变时才 `clearSession()`**；网络错误/5xx/非 401 异常在 token 未变时**保留 token 登录态并置 `sessionReady=true`**（避免界面卡死在恢复中，此时 `user` 暂为 null，下次进入受保护页 `ensureSession` 会因 `!user.value` 重新发 `/auth/me` 恢复）。若请求途中发生登出/换号（token 已变），丢弃过期响应与异常处理避免串号。`fetchMe()` 保留导出并转调 `ensureSession()`，`App.vue` 等原有调用方无需修改、与路由守卫共享同一次请求。
- **`/admin` 路由守卫取舍**：`/admin` 标记 `meta.requiresAdmin = true`，`beforeEach` 仅对 `requiresAdmin` / `requiresAuth` 路由 `await auth.ensureSession()`（普通公开页不阻塞、无 token 立即 resolve）。未登录访问 `/admin` 跳 `{ name: 'login', query: { redirect: '/admin' } }`，登录成功后由 `LoginView` 自动跳回 `/admin`；**已登录非管理员不踢去登录页**，放行到 `AdminView` 显示原有「需要管理员权限」提示；`/login` 无受限 meta，不会形成导航死循环。`requiresAuth` 原有未登录跳登录带 `redirect` 行为保持不变，且过期 token 会先被 `ensureSession` 清理再跳转。
- **`AdminView` 三态与单次加载**：模板按 `!auth.sessionReady`（`aria-busy="true"` 卡片「正在恢复登录状态…」）→ `!auth.isAdmin`（原权限提示卡片）→ 管理员运营台三态互斥渲染，不再先闪权限提示。`onMounted` 先 `await auth.ensureSession()` 再尝试加载；另有 `watch` 监听 `[sessionReady, isAdmin, isAuthenticated]`，用实例级 `initialLoadStarted` 标志保证初始 `loadAll()` 只执行一次（登录/管理员身份后到时也能触发；会话清空后复位标志以便再次进入时加载；补货等主动操作调用 `loadAll()` 不受此限）。
- **同类竞态自查**：`AccountView` 挂载时虽以 `auth.isAuthenticated`（基于同步恢复的 token）判断、资料来自 `api.profile()` 而非 `auth.user`，但原逻辑在 token 已过期时会先发出必失败的请求；已改为先 `await auth.ensureSession()` 再拉取（期间沿用原骨架屏）。`AppNav` 等公共组件对 `auth.user` / `auth.isAdmin` 的使用均为模板响应式绑定，不存在挂载一次性读快照的同类竞态；后端本轮零改动。

### 登录态持久化与 401 处理口径

- **根因（UI 登录后导航闪回「登录」、localStorage 丢 token）**：后端登录与 `/api/auth/me` 本身正常，问题在前端清会话链路——原 `client.ts` 的 `request()` / `downloadCsv()` 对**任何** 401 都派发 `bookstore:unauthorized` 事件，`auth` store 监听器无条件执行 `clearSession()`（清内存 `token`/`user` 并 `localStorage.removeItem('bookstore_auth_token')`）。因此登录前发出的在途受保护请求（携带过期旧 token 的 `/auth/me`、收藏、未读通知等）若在 `login()` 成功 `setSession` **之后**才返回 401，就会把刚写入的新 token 一并误清；`/auth/login` 密码错误或 `/auth/register` 返回 401 时也会误清当前已有会话。叠加原 `ensureSession()` 对所有异常（含网络断开/5xx）一律 `clearSession()`，导致登录态看似「不持久」。
- **401 广播三条件（`client.ts` 的 `shouldDispatchUnauthorized`，`request` 与 `downloadCsv` 同一口径）**：只有同时满足 ①**该请求发出时确实带了 `Authorization: Bearer <token>`**（`sentToken` 非空，未登录无 token 的 401 不广播）；②**响应回来那一刻 `localStorage.getItem(AUTH_TOKEN_KEY)` 仍严格等于 `sentToken`**（登录前旧 token 的迟到 401、登出后或换号后的迟到 401 一律忽略）；③**路径不是 `/auth/login` 或 `/auth/register`**（登录密码错误、注册失败绝不清已有会话）时，才派发 `bookstore:unauthorized` 并清会话。后端鉴权契约与 token 存储位置（仅 localStorage 的 `bookstore_auth_token`）完全不变，无新依赖。
- **auth store 行为口径**：`ensureSession()` 只在确认 `ApiError.status === 401` 且闭包捕获的 `requestToken` 仍等于当前 `token.value` 时 `clearSession()`；网络/5xx 等暂时失败保留 token、`sessionReady` 置 `true` 防卡死，下次进入受保护页自动重试恢复 `user`。登录/注册成功 `setSession` 立即写 `token`+`user` 到内存与 localStorage 并置 `sessionReady=true`；登出 `finally` 必走 `clearSession()`，由 `App.vue` 现有 `watch(() => auth.token)` 同步清空收藏与未读通知。
- **导航与登录页交互**：`AppNav` 的登录/账号切换以 `auth.isAuthenticated`（基于同步从 localStorage 初始化的 `token`）判定——只要 token 在（含 `user` 恢复中）绝不闪现「登录」按钮，恢复中头像/下拉标题显示占位「我 / 我的账号」。登录后桌面用户下拉含用户名、我的订单、我的收藏、消息通知、收货地址、账号设置与退出登录，管理员（`isAdmin`）额外显示「运营台」（普通用户无运营台入口）；移动端折叠菜单新增「当前账号」行，并完整提供上述链接与退出/登录按钮（修正恢复中 `账号设置 ()` 空括号文案）。`LoginView` 监听 `isAuthenticated`（含 immediate），已登录访问 `/login` 立即 `router.replace` 到合法 `redirect`（仅允许 `/` 开头且非 `//` 的站内路径，防开放式跳转，否则回 `/`）；提交有 `if (auth.loading) return` 与按钮 `:disabled="auth.loading"` 双重防重复点击。

### 全站时间时区契约（Asia/Shanghai）

- **落库与接口裸时间**：所有业务 `LocalDateTime`（下单、发货、完成、取消、收藏、评价、地址、FAQ、通知、审计、会话、限流、购物车时间戳）统一调用 `LocalDateTime.now(clock)`。默认 `bookstore.time-zone=Asia/Shanghai`（环境变量 `BOOKSTORE_TIME_ZONE`）时，写入数据库和 JSON 返回的无偏移裸字符串（如 `2026-12-28T20:17:00`）**就是上海墙钟时间**，不再是服务器所在系统时区的墙钟。DTO 字段类型、数据库表结构与 Jackson 序列化格式均不变。
- **时钟注入与启动校验**：`TimeConfig` 提供 `Clock.system(ZoneId.of(timeZone))` Bean，各业务服务通过构造器注入 `Clock`（不字段注入、不静态持有），原有 `truncatedTo(ChronoUnit.MICROS)` 微秒精度处理保留；登录限流沿用同一 `Clock`。时区使用 IANA 名称（如 `Asia/Shanghai`、`UTC`），配置非法时 `ZoneId.of` 直接抛异常导致**应用启动失败，不静默回退**。
- **前端解析与显示**：`frontend/src/api/client.ts` 集中提供 `parseBookstoreDate`、`formatDateTime`、`formatDate`。无 `Z` 或 `±hh:mm` 偏移的裸时间补 `+08:00` 后解析成绝对时刻；已带 `Z` 或偏移的字符串原样按标准 ISO 解析（不重复补偏移）；空值/非法值由 `parseBookstoreDate` 返回 `null`。`formatDateTime` 固定 `timeZone: 'Asia/Shanghai'` 输出，非法非空值原样返回；评价日期 `formatDate` 同样固定上海时区；通知「x 分钟前」基于 `parseBookstoreDate` 得到的绝对 epoch 与 `Date.now()` 差值计算。因此**浏览器换到任何时区，看到的上海时间与时差都一样**。
- **存量数据口径（不做迁移）**：存量裸时间统一按新契约解释为「上海墙钟」，不做数据库批量改写。**注意**：若历史数据是在服务器默认时区为 UTC 的旧版本上生成，其落库裸值实际是 UTC 墙钟，按新契约直接解释会比真实北京时间慢 8 小时（例如库中 `12:17` 对应真实北京 `20:17`）；若历史数据原本就在 Asia/Shanghai 服务器上产生，则数值无需调整。部署前若存在大量 UTC 服务器旧数据，须由店主确认后另行人工核对处理，应用不会自动猜测或搬移。
- **不受契约影响的绝对时间**：`ApiResponse.timestamp` 与健康检查时间使用 `Instant`（带 `Z` 的绝对时刻），保持原样且前端不展示。后台订单 CSV 导出体中的订单/发货/完成/取消时间直接对 `OrderDto` 的 `LocalDateTime` 做 `yyyy-MM-dd HH:mm:ss` 格式化，**不做时区换算**，输出的就是落库墙钟；CSV 文件名时间戳仍按 Asia/Shanghai 生成。若显式把 `bookstore.time-zone` 改成非上海时区，后端落库墙钟随之改变，而前端展示时区仍固定为 `Asia/Shanghai`，非上海场景仅限专项测试或明确知晓该口径的部署。

### 后台数据概览契约（真实聚合）

- **接口与鉴权**：`GET /api/admin/overview` 位于 `AdminController`，复用类级 `@RequireAdmin`（未登录 401、非管理员 403，与其它 admin 接口完全一致）并套统一 `ApiResponse` 信封。只读、不改任何表、不写审计、不需要新迁移脚本或第三方依赖。
- **订单数与营收口径分开（代码注释与页面均标注）**：
  - **订单数含全部状态（含 CANCELLED）**：`todayOrderCount`、`totalOrderCount`、`last7Days[].orderCount`、`statusCounts` 都统计真实下单行（含已取消单）。
  - **营收与热销只算未取消订单**：`todayRevenue`、`totalRevenue`、`last7Days[].revenue` 为 `resolvedStatus() != CANCELLED` 订单的 `price` 合计；`topBooks` 只汇总未取消订单明细的 `orderitem.quantity` 与行小计 `orderitem.price`。本店未接入支付，「营收」仅指未取消订单金额合计，不代表已收款。
  - **状态兼容老行**：状态判定全部调用 `OrderEntity.resolvedStatus()`，老行 `status=null` 按 `state` 推导（`true→SHIPPED`、其余→`PENDING`），绝不只按 `status` 列 `GROUP BY` 而漏掉老行；`statusCounts` 固定输出 `PENDING / SHIPPED / COMPLETED / CANCELLED` 四个键。
  - **今天与近 7 日窗口**：`AdminOverviewService` 构造器注入 `Clock`，用 `LocalDate.now(clock.withZone(ZoneId.of("Asia/Shanghai")))` 取上海墙钟日期（不使用无参 `LocalDate.now()`）。`last7Days` 从 `今天-6 天` 到 `今天` 共 7 项、按日期升序（`yyyy-MM-dd`），无订单日补 `orderCount=0, revenue=0.00`，窗口外订单不计入。订单 `ordertime` 本身是落库的裸 `LocalDateTime` 墙钟，直接按日期比较。
  - **热销与已删/空关联**：`topBooks` 按未取消订单明细 `quantity` 合计降序取前 5（同销量按 `bookId` 升序稳定排序）；`book` 关联为空或图书行不存在的明细跳过不报错，不编造书名。
  - **库存三计数**：`stock.outOfStockCount`（`stock=0` 缺货）、`lowStockCount`（`0<stock<=5`，与默认低库存预警阈值 5 一致）、`unknownStockCount`（`stock=null` 库存未知，不计入低库存预警，绝不编造成 0）。`totalBookCount` / `totalUserCount` 为 `book` / `user` 表真实 `count`。
- **聚合实现（数据库层聚合、无 N+1、无浮点尾巴）**：`AdminOverviewService` 不再全量拉订单/明细进内存——累计订单数/四态计数/累计未取消营收一条 JPQL 聚合（`status=null` 老行在 JPQL 内按旧 `state` 推导归类），近 7 日按上海墙钟日界逐日聚合（今日取最后一桶同源），热销 Top5 数据库层 `group by` 图书 + `LIMIT 5`，另加库存/图书/用户几条 `count` 查询；订单只增不减，概览耗时不再随历史行数线性膨胀。金额先数据库求和、再 `BigDecimal` 两位 `HALF_UP` 取整到分，避免 `0.30000000004` 浮点尾差。
- **前端与降级**：`types.ts` 定义 `AdminOverview` 等类型，`client.ts` 提供 `api.getAdminOverview()` 及集中格式化函数 `formatCount`（千分位整数）与 `formatCurrency`（`¥` + 千分位 + 两位小数）。`AdminView` 的 `loadAll()` 并行触发 `loadOverview()`（内部自捕获异常），概览失败仅在该区显示人话提示与「重试」按钮；补货/保存图书/发货后随 `loadAll` 自动刷新概览。纯 CSS/div 柱状图支持「订单数 / 营收」切换并按所选指标最大值归一化，全 0（或全 0 营收）时展示「暂无订单数据」空状态而不做除法；Top5 书名经 `/books/{id}` 直达图书详情，库存三卡点击切到现有「库存预警」标签并滚动到管理区。
- **测试**：`AdminOverviewServiceTest`（Mockito + 固定 `Clock`）覆盖跨日订单、已取消口径分离、`status=null` 老行按 `state` 推导、7 日补零与升序及边界秒、UTC `Clock` 下的上海「今天」、Top5 排序与已取消/空图书排除、库存三计数与空店真实 0。

### 后台图书批量导入契约（逐行校验 / dry-run）

- **接口与鉴权**：`POST /api/admin/books/import` 位于 `AdminController`，复用类级 `@RequireAdmin`（未登录 401「请先登录管理员账号」、非管理员 403「没有后台管理权限」，与其它 admin 接口完全一致）并套统一 `ApiResponse` 信封；不改表结构、不加第三方依赖、不写库自动建分类。
- **请求体**：`{ "dryRun": boolean（可空，默认 false）, "books": [ 行 ] }`；每行字段：`name`、`author`、`price`、`categoryId`（可空）、`categoryName`（可空）、`stock`（可空）、`description`（可空）、`image`（可空）。
- **请求级 400（整批拒绝、一行都不入库）**：仅当请求体缺失、`books` 缺失或为 `null`、`books` 为空数组或 `books` 行数 **> 200** 时抛 `BusinessException.badRequest` → HTTP 400 人话（非 500）。刻意**不对请求体用 `@Valid` 整包校验**：单行字段非法（含把 `price` 写成 `"abc"`、`stock` 写成小数等非数字/非整数类型）都在 service 逐行判错，绝不整批 400。
- **逐行校验口径（与 `BookRequest` 对齐，每行只报第一个错误）**：
  1. `name` 非空白且 ≤100 字（trim 后入库）；`author` 非空白且 ≤100 字；
  2. `price` 必须是数值类型、`> 0` 且为有限数（`NaN`/`Infinity`/负数/0/非数字均该行失败）；
  3. `description` ≤255 字、`image` ≤100 字（可空）；
  4. `stock` 可空（null = 库存未知，保持 null 绝不编造为 0）或为 `0 ~ Integer.MAX_VALUE` 的整数（0 = 缺货）；
  5. **分类**：`categoryId` trim 后非空时**优先**按 id 查找（不存在即该行失败，即使 `categoryName` 有效也不静默回退）；`categoryId` 为空时用 `categoryName` trim 后按名称**精确匹配**，找不到或匹配到多条同名分类均算该行失败，**绝不自动新建分类**；两者都空也报该行错；
  6. **重名**：同一批次内按 trim 后书名判重，**后出现的行失败**并在 message 注明「与本批第 X 行重复」；与库中已有图书（`book.name` unique 列）重名的行报「书名《X》已存在，已跳过」。批内重名检查在 dryRun 与正式导入一致。
  失败 `message` 统一形如 `第 N 行：<原因>，已跳过`（N 为 1 起 `books` 数组行号），`results` 数组顺序与输入严格一致。
- **部分成功与事务边界（不毒化整批）**：`BookImportService.importBooks` 外层**不加 `@Transactional`**；`dryRun=false` 时每个通过校验的行在独立 `TransactionTemplate`（`PROPAGATION_REQUIRES_NEW`）内构建 `BookEntity`（`UUID` id、trim 字段、`stock` 原样映射、`category` 引用）并 `saveAndFlush` 后提交：好行即时落库，后续坏行失败不会回滚已提交的好行；若并发下仍触发数据库唯一约束/完整性冲突（`DataIntegrityViolationException`），仅回滚该行自己的独立事务并记为该行失败，不会把外层共享事务标成 rollback-only。`dryRun=true` 完全不进入写库分支，成功行 `bookId=null`、message 含「校验通过（未导入）」。
- **响应与审计**：返回 `BookImportDto { dryRun, total, successCount, failureCount, results: [{ index（1 起）, name（回显原值，可空）, success, bookId（仅非 dryRun 且成功时非 null）, message }] }`。非 dryRun 且 `successCount > 0` 时由控制器调用现有 `auditService.record("BOOK_IMPORT", "BOOK", null, summary)` 写一条审计（summary 含总行数、成功本数、跳过本数；沿用 `REQUIRES_NEW` 与失败只 warn 不拖垮响应的审计取舍），前端审计动作标签已映射 `BOOK_IMPORT → 批量导入图书`。
- **前端 CSV 口径（运营台「图书管理」底部「批量导入图书（Excel / CSV）」区（拖拽/选择 .xlsx/.csv 一键导入 + 下载 Excel/CSV 模板 + 粘贴 CSV））**：
  - 标准表头：`name,author,price,categoryName,stock,description,image`（**大小写不敏感**、忽略首列 UTF-8 BOM 与表头首尾空格；可选支持 `categoryId` 列）。`stock/description/image` 可留空。
  - **模板下载与分类名提示**：导入区提供「下载 CSV 模板」按钮，调用 `GET /api/admin/books/import-template`（前端 `api.downloadBookImportTemplate()` 复用 `downloadCsv` 带 Bearer 鉴权拉 Blob 后保存为 `book-import-template.csv`），文件表头与上述标准表头完全一致（带 UTF-8 BOM，Excel 直接打开不乱码），示例行明确标注占位、分类名占位为「请替换为现有分类名」。导入区同时直接读取页面已加载的 `categories` 展示「现有分类：X、Y、Z，categoryName 请填其中之一」（无分类时提示先到「分类管理」新建），不额外发起分类请求、不编造分类名。
  - 词法解析为纯前端无依赖实现：支持双引号包裹含英文逗号/换行的字段、字段内 `""` 转义双引号、CRLF/LF 换行，**纯空白空行自动跳过**；`price`/`stock` 空串转 `null`，能解析为有限数转数字，非法字符串（如 `abc`）原样传给后端判为该行失败（不在前端静默改成 0）。
  - **解析失败处理口径（选定「明确提示并阻止提交」）**：数据行列数与表头不一致、双引号未闭合、表头缺少必需列（`name`/`author`/`price` 与 `categoryName`/`categoryId`），或解析后数据行为 0 行、超过 200 行时，在导入区列出错误明细（标注「CSV 第 N 行（含表头）」）并**阻止提交、不发出请求**，绝不静默丢行。提交后结果区标注「结果行号不含 CSV 表头，从 1 起」，与后端 `index` 口径一致。
  - 两个操作按钮：「先校验（不导入）」传 `dryRun=true`、「确认导入」传 `dryRun=false`；请求期间两个按钮同时禁用防重复提交。结果区顶部显示成功/失败汇总与「预检报告（未落库）/正式导入报告」标识，下方逐行展示行号、成功/跳过徽标、回显书名与 message；正式导入 `successCount > 0` 后复用 `loadAll()` 自动刷新图书列表、低库存与后台数据概览。示例 CSV 中的书名均为明确标注的占位示例（非真实图书），分类名占位需店主替换为现有分类名后才可导入。

### 热门搜索词契约（近 7 天真实聚合与隐私口径）

- **表结构与隐私红线（第 15 张表 `search_log`）**：列为 `id varchar(64)`（UUID 字符串主键）、`keyword varchar(50) NOT NULL`、`result_count int NOT NULL`、`created_at datetime NOT NULL`，联合索引 `search_log_keyword_created_at_idx (keyword, created_at)`。**只存规范化关键词、本次结果总数、搜索时间，绝不存 user_id、IP、User-Agent、session、referer 等任何个人信息——表里根本没有这些列**。`created_at` 取注入 `Clock` 的 `LocalDateTime.now(clock).truncatedTo(MICROS)`（默认 `Asia/Shanghai` 墙钟，与全站时区契约一致），不用裸 `LocalDateTime.now()`。SQL 迁移脚本 `sql/migration-2026-12-28-search-log.sql` 为 MySQL 8 `CREATE TABLE IF NOT EXISTS` 幂等建表，`sql/bookstore.sql` 已同步；生产 `ddl-auto: none` 需执行迁移脚本，**H2 测试/演示靠 JPA `ddl-auto: create-drop` 自动建表**。`demo-seed.sql` 与 H2 `data.sql` 均**不灌假搜索日志**：空表 = 没人搜过，是真实空状态。
- **关键词规范化**：`strip()` 去首尾空白 → `replaceAll("\\s+", " ")` 合并连续空白为单个空格 → `toLowerCase(Locale.ROOT)` 英文字母转小写；规范化后为空不记；超过 50 字**截断到 50 字再记**（仅日志关键词截断，搜索本身不因此报错或改变，`result_count` 仍是原始 q 本次搜索的真实总结果数）。聚合与展示都用规范化后的词。
- **记录时机与可接受口径**：由 `CatalogController.listBooks` 在 `catalogService.listBooks` 成功返回后，仅当原始参数 **`page == 1` 且 `q` trim 后非空**时调用 `searchLogService.recordSearch(q, response.totalElements())`。`page≥2` 翻页不记（`page<=0` 也不记）；空 `q`/无 `q`/纯空白 `q` 不记；搜索联想 `GET /api/books/suggest` **绝不记**（打字过程不算搜索）。**如实口径**：同一搜索里改排序/筛选也会带 `q`+`page=1` 发请求，靠下面的 60 秒去重挡住即时重复；**超过 60 秒后再次搜同词算一次新搜索**，这是明确接受的口径。
- **60 秒防刷去重**：落库前在同一事务内查询 `existsByKeywordAndCreatedAtAfter(keyword, now - 60秒)`（命中 `(keyword, created_at)` 索引的轻量 `exists` 查询），已存在则跳过，否则插入。**局限**：只靠落库前预查，未加分布式锁或关键词时间桶唯一约束，并发竞态下两个请求同时查不到时极端情况可能多记一条——作为防即时重复的去重口径可接受，不为此上重型锁。
- **90 天保留期机会式清理**：`search_log` 只保留近 90 天（`SearchLogService.RETENTION_DAYS` 与零结果报表最长窗口 `MAX_ZERO_RESULT_DAYS` 同源，改窗口自动跟随）；`recordSearch` 在既有 `REQUIRES_NEW` 独立事务内、去重预查之前先批量删除 `created_at < now - 90天` 的行（严格小于，窗口内行绝不误删，去重命中也照常清理），参照登录时顺带清理过期会话的模式，不上定时任务。90 天以前的行任何聚合都用不到，清理后表增长有界；清理与写入同事务，清理失败连带本次日志不落库（best-effort）且仍被失败隔离吞掉只打 warn，绝不影响搜索接口。
- **失败隔离（绝不毒化搜索事务、绝不让搜索失败）**：`SearchLogService.recordSearch` 使用独立 `TransactionTemplate`（`PROPAGATION_REQUIRES_NEW`，与 `NotificationService`/`AdminAuditService` 同款取舍）执行去重查询与插入，并把整个 `executeWithoutResult` 包在 `try/catch (Exception)` 内只 `log.warn`；调用点又在搜索的只读事务已结束后（Controller 层非事务方法中），且 Controller 调用处再包一层 `try/catch (Exception)` 双保险。因此 `search_log` 缺表、预查/写入异常、甚至 `SearchLogService` bean 自身意外抛异常，搜索接口仍照常 200 返回搜索结果。
- **聚合接口契约 `GET /api/books/hot-keywords`**：公开无需登录，统一 `ApiResponse` 包装，`data` 为 `[{ "keyword": "...", "count": n }]`（`HotKeywordDto` record，仅这两个字段，`count` 为近 7 天该词被记录的真实次数）。固定路径字面量由 Spring MVC 精确匹配优先于 `/books/{id}`（测试专门建了 `id="hot-keywords"` 的书验证不被吞掉，原 `/books/{id}` 详情不受影响）。窗口条件 `created_at >= now - 7天`（按注入 `Clock`）；按 `keyword` 分组，JPQL 内完成 **`count(s) desc, max(s.createdAt) desc, s.keyword asc`** 排序并用 `PageRequest` 截断（数据库层完成，不全表拉回）。默认 Top 8；**`limit` 选定「数值越界钳制到 1~20 + 非整数/空白回退默认 8」口径（不返回 400）**：如 `limit=0`→1、`limit=-5`→1、`limit=50`→20，`limit=abc`/`limit=1.5`/`limit=`→8，不传→8。无数据（含窗口内无数据）返回空数组 `[]`，绝不塞默认词/演示词。
- **前端热门词区构成与交互**：新增 `api/types.ts` 的 `HotKeyword` 类型与 `api/client.ts` 的 `api.hotKeywords(limit?)`，新建无依赖小组件 `components/HotSearchKeywords.vue`。在 `HomeView.vue` 的三处搜索框下方复用：①轮播为空时的静态 Hero 回退搜索框下、②轮播在架时的常驻紧凑搜索卡内（①②由 `heroSlides.length` 互斥，②始终位于 `!isFiltering` 分支内）、③筛选视图顶部紧凑搜索卡内（`v-else`，与前两者严格互斥）——**任何时刻页面只挂载并渲染一份**，不会同时出现两份。样式沿用墨石冷灰令牌（小字标签 `text-muted`「热门搜索」+ `rounded-full border-line bg-surface text-secondary hover:bg-mist` 胶囊，右侧小字 `text-muted` 弱化显示真实 `count`），外层 `flex-wrap` 移动端可换行、词文本 `truncate` 且按钮 `max-w-full` 不溢出。点击胶囊 `router.push({ path: '/', query: { q: keyword } })` 跳现有首页 `?q=<词>` 搜索（复用现有 URL query watch 自动回第 1 页，不新造路由）并平滑滚动至 `#catalog`。接口返回空数组或加载未完成时 `v-if="items.length"` 整区不渲染不占位；请求失败 `catch` 置空静默隐藏，不弹 toast、不刷错误。
- **测试隔离与性能说明**：`HotKeywordsApiTest` 覆盖记录时机（page1/page2/空 q/suggest）、规范化与 50 字截断、60 秒去重与超期再记、7 天窗口与三级稳定排序、空数组、limit 钳制/回退、路由不被 `/books/{id}` 吞掉、repository/service 抛异常时记录与搜索仍正常。时间窗口测试直接向 `searchLogRepository` 写入相对注入 `Clock` 偏移不同时间的行构造，60 秒超期通过把落库行 `created_at` 回拨 61 秒验证（不用 `sleep`、不改全局 Clock）；故障隔离用 Mockito mock 抛异常验证。`search_log` 是共享内存表，测试类每条用例前后清空并用 UUID 前缀关键词隔离，不依赖其它测试残留；其它带 `q` 的既有测试只多一次轻量索引 `exists` 预查与少量独立事务写入，接口返回完全不变。

### 搜索无结果兜底与后台零结果词报表契约

- **后台报表接口与鉴权**：`GET /api/admin/search-zero-results?days=&limit=` 放在 `AdminController` 内，沿用类级 `@RequireAdmin`——未登录 **401**「请先登录管理员账号」、已登录非管理员 **403**「没有后台管理权限」，与其它 admin 接口完全一致；统一 `ApiResponse` 包装，`data` 为 `[{ "keyword": "...", "count": n, "lastSearchedAt": "..." }]`（`ZeroResultKeywordDto` record，`count` 为 `long`，`lastSearchedAt` 为 `LocalDateTime` 序列化的上海墙钟裸时间字符串）。只读、不写审计日志、不加第三方依赖、不改表结构（直接复用 `search_log.result_count`，无需新迁移脚本）。
- **只数 `result_count = 0` 与「同词混合」口径**：JPQL `where s.resultCount = 0 and s.createdAt >= :since group by s.keyword` 只聚合 `result_count=0` 的搜索日志行，`result_count>0`（包括 `result_count=1`）的行绝不进入分组与计数；**同一关键词既有 0 结果又有 >0 结果时（例如先搜没货、补书后搜到有货，或不同筛选下部分零结果），只累计其中 `result_count=0` 的那几次**，且 `lastSearchedAt` 也只取这些 `result_count=0` 行的 `max(s.createdAt)`，不被同词搜到书的最近时间推高。关键词直接取日志落库时已规范化的小写合并空白词。
- **时间窗口、`days`/`limit` 钳制与排序（数据库层完成）**：`since` 由注入 `Clock` 计算 `LocalDateTime.now(clock).minusDays(days)`（不裸调 `LocalDateTime.now()`），条件 `created_at >= since`（含边界）。参数统一用 `String` 接收，采用与热门词一致的**「数值越界钳制 + 非法/空白回退默认（不 400）」**口径：
  - `days`：默认 **30**；`0`/负数钳制到 **1**，`>90` 钳制到 **90**（如 `days=0`→1、`days=200`→90）；非整数（`abc`/`1.5`/超 `int` 范围长数字）、空串或纯空白、不传 → 回退 **30**。
  - `limit`：默认 **20**；`0`/负数钳制到 **1**，`>50` 钳制到 **50**；非整数、空串或纯空白、不传 → 回退 **20**。
  - 排序在 JPQL 内写死 **`count(s) desc, max(s.createdAt) desc, s.keyword asc`**，再用 `PageRequest.of(0, limit)` 做 Top N 截断，全部在数据库层完成，不把全量日志拉回内存排序。窗口内无零结果数据时返回空数组 `[]`，绝不塞演示词或推荐词。
- **后台前端「零结果搜索词」区（`AdminView.vue` 数据概览下方）**：`api/types.ts` 新增 `ZeroResultKeyword`，`api/client.ts` 新增 `api.adminSearchZeroResults(days?)`（沿用统一 `request` 自动带 Bearer 鉴权头，不传 `days` 时不拼参数）。区域由小标题「零结果搜索词」+ 说明一句（近 N 天有人搜却没搜到的词、只统计结果数为 0 的搜索、可作补货参考）+ **近 7 天 / 近 30 天 / 近 90 天**三档 `pill`/`pill-active` 胶囊切换 + 刷新按钮 + 表格（**关键词 / 搜索次数 / 最近一次**，次数复用 `formatCount`，时间复用 `formatDateTime` 固定按 `Asia/Shanghai` 显示）构成。该区**独立** `loading` / `error` / 数据 / 空态：加载失败只在本区显示人话提示与「重试」按钮（注明不影响其它管理功能），不弹全局错误、不影响概览与下方任何标签页；无数据显示如实空状态文案「这段时间没有零结果搜索」，不编造。表格容器 `overflow-x-auto` + `min-w-[480px]` 包裹在 `overflow-hidden` 卡片内，移动端表格自身横向滚动而不撑破页面。切换天数用请求序号丢弃过期响应防竞态；`loadAll()` 并行触发该区加载（内部自捕获异常）并在保存图书、补货等后台操作后同步刷新。
- **用户侧搜索零结果兜底（`HomeView.vue` 书目区）**：只在 **URL `route.query.q` 为字符串且 `trim()` 后非空**、主列表非加载中且 `result.items.length === 0` 时进入搜索零结果分支：`EmptyState` 标题改为 ``没找到「<q>」相关的书``（模板字符串经 **Vue 插值**输出，天然转义防 XSS，不使用 `v-html`），文案提示换个关键词或清除筛选、也可以看看下面评分靠前的书；下方新增「评分靠前的书」推荐区，复用现有 `api.books`（即 `GET /api/books`）传 `{ page: 1, size: 4, sort: 'ratingDesc' }`（**不带 `q`、不带 `categoryId`**）取真实图书，用现有 `BookCard`（props `{ book: Book }`）渲染 4 张书卡。推荐接口加载失败或返回空列表时，推荐区由 `v-if="emptySearchQuery && zeroResultBooks.length"` **整区静默隐藏**，不弹 toast、不显示错误块、不编造书名；并用请求序号避免快速切换关键词时旧响应覆盖新推荐。「清除筛选」按钮保留；URL 无 `q`（纯分类为空、或仅排序/价格筛选为空）时完全保持原「这个书架还是空的」文案且不显示推荐区。`HotSearchKeywords` 热门搜索胶囊仍保持原有 **三处互斥挂载**（静态 Hero 回退 / 轮播常驻搜索栏 / 筛选视图顶部搜索卡），本轮未新增第四份。
- **测试（`ZeroResultKeywordsApiTest`，6 个用例，真实 H2 + MockMvc）**：覆盖 ①只聚合 `result_count=0`（`>0` 与 `result_count=1` 不进、同词混合只数 0 次且 `lastSearchedAt` 只取 0 结果行时间）；②`count` 降序 → 并列 `lastSearchedAt` 降序 → `keyword` 升序三级稳定排序；③`days` 默认 30 / 显式 7 / 1 天窗口边界排除与 `days`（钳制 1~90、非法回退 30）和 `limit`（默认 20、钳制 1~50、数据库 Top N 截断、非法回退 20）口径；④无数据与只有 `>0` 或窗口外数据时返回 `[]`；⑤未登录 401、非管理员 403、管理员 `demo` 200。时间数据直接向 `searchLogRepository` 写入相对注入 `Clock` 偏移（截断到毫秒）的行构造，不 `sleep`、不改全局 `Clock`；每条用例前后清空 `search_log` 并清理自建非管理员用户与其会话，不依赖其它测试残留。既有 185 个测试原样保留。

### AI 知识库模式契约（只基于本店数据，API 默认空）

- **知识来源与「API 先空着」原则**：AI 荐书助手（`POST /api/ai/chat`）只基于本店真实数据——`book` 表实时书目（书名/作者/价格/真实 `stock`）与 `faq` 表 `enabled=true` 的常见问题（含下单、运费等已录入规则，运费/退换未维护固定标准时 FAQ 原文如实说明，绝不编造期限）。模型 API Key **只**从环境变量 `ALI-KEY`（兼容 `ALI_KEY` / 旧名 `BOOKSTORE_AI_API_KEY`；`application.yml` 的 `bookstore.ai.api-key`）读取，**默认空、绝不写任何 Key 进仓库**。`BOOKSTORE_AI_BASE_URL` / `BOOKSTORE_AI_MODEL` / `BOOKSTORE_AI_FALLBACK_MODEL` / `BOOKSTORE_AI_REASONING_EFFORT`（默认 `minimal`）/ `BOOKSTORE_AI_TIMEOUT` 配置入口保留。
- **无 Key 与有 Key 的分支**：`AiChatService.chat` 每次先调 `KnowledgeSearchService.search(message, 5)` 做知识库检索；`apiKey` 为空（trim 后）时**绝不发起任何外部模型 HTTP 请求**，直接返回 `mode="retrieval-fallback"` 的本地知识库回答。配置了 Key 后才调用 OpenAI 兼容 `/chat/completions`（默认阿里云百炼 `deepseek-v4.1-flash`，降级 `deepseek-v4.1-flash-1214`，请求体带 `reasoning_effort=minimal` 最低思考档位；system prompt 强制只依据本店检索结果、禁止编造价格/库存/运费/退换期限、禁止提及模型/Key 等技术细节），成功返回 `mode="rag"`；模型超时/异常或空内容时自动落回知识库回答（`mode="retrieval-fallback"`），绝不报错给终端用户。后端 `mode` 字段值保持 `"rag"` / `"retrieval-fallback"` 枚举不变以兼容契约，仅展示文案全面人话化。
- **回答文案口径（人话、无技术词）**：本地知识库回答固定结构：命中时列出「相关图书」（每本 `- 《书名》作者：X · 价格 ¥XX.XX · 库存状态`，`stock>0` 写 `库存 N`、`stock=0` 写 `缺货`、仅 `stock` 为 SQL NULL 时写 `库存未知`）与「常见问题」（`Q：问题` / `A：FAQ 原文 answer`，原样引用不改写、不扩写运费退换承诺），**结尾固定一句「以上来自本店书目与常见问题，价格和库存以图书页面为准。」**；去掉旧文案中的「未调用大模型」「检索兜底」「（null）」等技术词（库存未知也不出现字面量 `null`）。
- **零命中推荐口径与 `books`/`recommendations` 区分**：当检索结果**书目与 FAQ 均为空**（知识库零命中）时，文案如实说「在店里暂时没找到和「…」相关的书或常见问题」并建议换关键词，同时在响应新增字段 **`recommendations`** 中附真实在售图书推荐：从 `book` 表通过 JPQL `order by case when b.stock is not null and b.stock > 0 then 0 else 1 end asc, b.id asc` 在**数据库层**取**有库存优先的至多 3 本真实行**（`PageRequest.of(0, 3)`），`price`、`stock` 原样读取绝不编造，`score` 固定为 `0` 以区别于检索命中；查询异常降级为空列表不拖垮对话；`book` 表无书时返回 `[]`。**有命中时 `recommendations` 恒为 `[]`**；`books` 字段任何情况下都**只装检索命中的书**（零命中时为 `[]`），推荐绝不混进 `books` 冒充命中。
- **前端 `ChatWidget` 展示口径**：头部副标题默认（及知识库回答时）显示「知识库模式 · 只查本店书目与常见问题」，`rag` 回答后显示「AI 助手 · 基于本店知识库」；每条非加载中回答底部的状态标签同样用这两句人话，**UI 文案绝不出现 `retrieval-fallback`、兜底、API Key 等技术词**。欢迎语说明可问书名/作者/价格库存/下单运费等店内问题；有命中时展示「来源书目（点击查看详情）」卡片（保留真实价格 `¥` + `StockBadge` 库存徽章，点击跳 `/books/{id}` 并收起聊天窗）与可折叠 FAQ `<details>`；零命中且有 `recommendations` 时展示「店里正在卖的书」推荐卡片区（同款价格+库存徽章+详情跳转）和一组快捷问题胶囊按钮（底部常驻快捷问题栏也保留）。请求失败在气泡内显示人话中文提示，不白屏、不抛未捕获异常。配色沿用墨石冷灰令牌。
- **测试（`AiChatServiceTest`）**：保留原 3 个库存三态用例（并强化无技术词与推荐隔离断言），新增 3 个用例：FAQ 原样引用与结尾固定句及禁含技术词清单（「未调用大模型/大模型/兜底/retrieval-fallback/null/API/Key/RAG」）、零命中时 `books=[]` 而 `recommendations` 返回真实 mock `book` 行（价格/三种库存原样、校验 `Pageable` pageSize=3、文案含真实书名与库存）、`book` 表为空时 `recommendations=[]` 且不报错。后端测试总数由 **191 增至 194**。

### 尚未迁移 / 已知限制（按优先级）

- [ ] **忘记密码**：原「忘记密码 / 用户资料修改」中的自助找回部分；需店主先确定邮箱/短信验证码渠道口径（发信方式、验证码有效期、限流与重置凭据），本轮不做、不编造找回流程；当前忘记密码请联系店主重置（与 `demo-faq-04` 口径一致）
- [ ] **订单支付、运费/退换货规则**：业务未定义，需店主确认后维护；demo FAQ 仍保留「暂未维护固定标准」口径，不编造。
- [ ] **旧 `/client/KnowledgeSearchServlet` 地址 / 旧 JSP 退役**：新接口为 `/api/kb/search`；旧 Servlet 与 `BookStore/` 保留在仓库内继续服务旧部署，按文末「退役路线」逐步下线。

### 数据库迁移脚本用法

| 场景 | 操作 |
| --- | --- |
| 全新 MySQL 8 安装 | `mysql -u <用户> -p < sql/bookstore.sql`（已含 17 张表：`book.stock`、`cart_item`、`auth_session`、`faq`、`admin_audit_log`、`login_attempt`、`user_favorite`、`book_review`、`user_address`、`user_notification`、`search_log`、`book_preview_chapter`（第 16 张，含 `ON DELETE CASCADE` 外键与 `(book_id, chapter_no)` 唯一约束）、`stock_alert_subscription`（第 17 张，到货提醒订阅，含 `(user_id, book_id)` 唯一约束），以及 `orders` 的 `receiver_name` / `receiver_phone` / `shipping_address` 三个可空快照列和 `idempotency_key` 可空列 + `orders_user_idempotency_UQ` 唯一约束）；可选再导入 `sql/demo-seed.sql`（含演示库存、8 条 demo FAQ（7 条原样迁入 + 1 条试读 FAQ）与 48 条明确标注「演示试读」的导读种子；**不含假审计数据、不含假限流数据、不含假收藏数据、不含假评价数据、不含假地址数据、不含假通知数据、不含假搜索日志数据、不含假订阅数据**） |
| 已有旧库升级（无 `stock` 列 / 无 `cart_item` 表） | `mysql -u <用户> -p bookstore < sql/migration-2026-12-28-stock-cart.sql`，用 `information_schema` 判断加列、`CREATE TABLE IF NOT EXISTS` 建表，**重复执行不报错**、不改已有数据 |
| 已有库升级（无 `auth_session` / `faq` 表） | `mysql -u <用户> -p bookstore < sql/migration-2026-12-28-session-faq.sql`，`CREATE TABLE IF NOT EXISTS` 建两表，**重复执行不报错**、不改已有数据；新装库无需执行 |
| 已有库升级（无 `admin_audit_log` 表） | `mysql -u <用户> -p bookstore < sql/migration-2026-12-28-admin-audit.sql`，`CREATE TABLE IF NOT EXISTS` 建表并加 `created_at` 索引，**重复执行不报错**、不改已有数据；新装库无需执行 |
| 已有库升级（无 `login_attempt` 表） | `mysql -u <用户> -p bookstore < sql/migration-2026-12-28-login-throttle.sql`，`CREATE TABLE IF NOT EXISTS` 建表并加 `locked_until` 索引，**重复执行不报错**、不改已有数据；新装库无需执行 |
| 已有库升级（无 `user_favorite` 表） | `mysql -u <用户> -p bookstore < sql/migration-2026-12-28-favorites.sql`，`CREATE TABLE IF NOT EXISTS`（唯一约束与 `user_id` 索引都写在建表语句内，无需额外 ALTER），**重复执行不报错**、不改已有数据；新装库无需执行 |
| 已有库升级（无 `book_review` 表） | `mysql -u <用户> -p bookstore < sql/migration-2026-12-28-reviews.sql`，`CREATE TABLE IF NOT EXISTS`（唯一约束与 `book_id` 索引都写在建表语句内，无需额外 ALTER），**重复执行不报错**、不改已有数据；新装库无需执行 |
| 已有库升级（无 `user_address` 表 / `orders` 快照三列） | `mysql -u <用户> -p bookstore < sql/migration-2026-12-28-addresses.sql`，`information_schema` 判断加三列 + `CREATE TABLE IF NOT EXISTS`（`user_id` 索引写在建表语句内），**重复执行不报错、不改已有数据**；三列可空，历史订单保持 NULL；新装库无需执行 |
| 已有库升级（无 `orders.status` / 流转时间戳） | `mysql -u <用户> -p bookstore < sql/migration-2026-12-28-order-status.sql`，`information_schema` 判断加四列（`status varchar(20)` + `shipped_at`/`completed_at`/`cancelled_at` 可空时间戳），仅对 `status` 为 NULL/空串的存量行回填 `state=true→SHIPPED`、其余→`PENDING` 并同步 `state` 布尔列，**重复执行不报错、不覆盖已流转的 CANCELLED/COMPLETED 状态**；新装库无需执行 |
| 已有库升级（无 `user_notification` 表） | `mysql -u <用户> -p bookstore < sql/migration-2026-12-28-notifications.sql`，`CREATE TABLE IF NOT EXISTS` 建表（`user_notification_user_unread_created_idx` 联合索引写在建表语句内，无需额外 ALTER），**重复执行不报错、不改已有数据**；不灌假通知行；新装库无需执行 |
| 已有库升级（无 `orders.idempotency_key` / 下单幂等唯一约束） | `mysql -u <用户> -p bookstore < sql/migration-2026-12-28-order-idempotency.sql`，用 `information_schema.COLUMNS` 判断加可空列 `idempotency_key varchar(64)`、用 `information_schema.STATISTICS` 判断加唯一约束 `orders_user_idempotency_UQ (user_id, idempotency_key)`，**重复执行不报错、不改已有数据**；存量行全为 NULL（InnoDB 唯一索引允许多行 NULL 共存，不会冲突），不灌假数据；新装库无需执行 |
| 已有库升级（无 `search_log` 表） | `mysql -u <用户> -p bookstore < sql/migration-2026-12-28-search-log.sql`，`CREATE TABLE IF NOT EXISTS` 建表（`keyword, created_at` 联合索引写在建表语句内，无需额外 ALTER），**重复执行不报错、不改已有数据**；只存规范化关键词/结果数/时间不存个人信息，不灌假日志；新装库无需执行 |
| 已有库升级（无 `book_preview_chapter` 表） | `mysql -u <用户> -p bookstore < sql/migration-2026-12-29-book-preview.sql`，`CREATE TABLE IF NOT EXISTS` 建表（`book_id` 外键 `ON DELETE CASCADE` + `book_preview_chapter_book_no_UQ` 唯一约束 + `book_id` 索引均在建表语句内一次建好，无需额外 ALTER），**重复执行不报错、不改已有数据、不灌演示正文**；新装库直接用 `sql/bookstore.sql` 无需执行 |
| 已有库升级（无 `stock_alert_subscription` 表） | `mysql -u <用户> -p bookstore < sql/migration-2026-12-29-stock-alert.sql`，`CREATE TABLE IF NOT EXISTS` 建第 17 张表（`(user_id, book_id)` 唯一约束与 `user_id`/`book_id` 索引均写在建表语句内，无需额外 ALTER，不改已有表结构），**重复执行不报错、不改动已有数据、不灌假订阅行**；新装库直接用 `sql/bookstore.sql` 无需执行 |
| 本地 H2 演示/测试 | `application-h2.yml` 用 Hibernate `ddl-auto: create-drop` 自动建 17 张表（含 `user_favorite`、`book_review`、`user_address`、`user_notification`、`search_log`、`book_preview_chapter` 与 `stock_alert_subscription`，`orders` 收货快照三列与 `idempotency_key` 及唯一约束由实体映射生成），`db/h2/data.sql` 用 `MERGE INTO ... KEY(id)` 灌入与 `demo-seed.sql` 等价的演示库存、8 条 demo FAQ 与 48 条演示试读导读（`char_count` 用 `CHAR_LENGTH(...)` 与正文同步；**不灌假审计数据、不灌假限流数据、不灌假收藏数据、不灌假评价数据、不灌假地址数据、不灌假通知数据、不灌假搜索日志数据、不灌假订阅数据**）；实体映射与索引名在 H2/MySQL 均成立 |

购物车表结构（`cart_item`）：`id varchar(40) PK`、`cart_token varchar(100) NOT NULL`、`book_id varchar(40) NOT NULL`、`quantity int NOT NULL`、`created_at datetime NOT NULL`、`updated_at datetime NOT NULL`，唯一约束 `(cart_token, book_id)` + `cart_token` 索引；`book_id` 为软引用（无外键），后台删书时同事务清理该书购物车行（见「后台删书依赖清理」），读取购物车时仍过滤历史失效行、清理残留并给出 `warnings` 人话提示。

收藏表结构（`user_favorite`，第 11 张表）：`id varchar(40) PK`、`user_id varchar(40) NOT NULL`（**软引用、无外键**，与 `cart_item.book_id` / `auth_session.user_id` 一致）、`book_id varchar(40) NOT NULL`（同为软引用）、`created_at datetime NOT NULL`，唯一约束 `(user_id, book_id)`（`user_favorite_user_book_UQ`）保证同一用户对同一本书最多一行，`user_id` 索引（`user_favorite_user_id_idx`）支撑按本人查列表。H2 profile 靠实体自动建表；`sql/migration-2026-12-28-favorites.sql` 用 `CREATE TABLE IF NOT EXISTS` 幂等迁移（索引与唯一约束都写在建表语句内，无需额外 ALTER，重复执行不报错、不改已有数据）；演示数据不灌任何假收藏行，空收藏是真实空状态。

**收藏接口契约**：四个接口统一 `ApiResponse`、类级 `@RequireAuth`，目标用户只从登录会话 `AuthContext` 取，控制器不接收请求体，请求体/参数里伪造 `userId` 一律无效。`GET /api/favorites` 为**服务端分页**：可选 `page`（默认 1）/`size`（默认 12）/`q`，钳制与订单一致（page≥1、size 1~50），非数字 400 人话；`q` trim 后按书名/作者不区分大小写模糊匹配（`escapeLike` 转义 `%`/`_`，与订单搜索同口径），空=不筛选；响应 `PageResponse<FavoriteDto>`，`totalElements` 为筛选后条数，排序 `created_at` 倒序（同一时刻用 id 兜底），筛选/分页全在数据库层（JOIN 图书表）。`GET /api/favorites/ids` 返回本人全部已收藏 `bookId` 数组（仅 id，供前端判断收藏按钮状态，分页后第 2 页的书在首页也显示已收藏）。每项 `FavoriteDto { book: BookDto, favoritedAt }` 的 `book` 复用完整 `BookDto`，每次实时查库，因此 `stock` 永远真实（null 未知 / 0 缺货 / >0 在售）、`averageRating` / `reviewCount` 也是真实汇总（本页一次 `GROUP BY` 批量查，无 N+1），不缓存、不编造。后台删除图书后软引用失效的收藏行在读取列表/ids 时被过滤并顺带 `delete` 清理（与购物车失效行处理一致），不 500、不返回幽灵书目。`POST /api/favorites/{bookId}` **返回该收藏项**（`data` 为 `FavoriteDto`，`message` 为「已收藏」），重复收藏不报错、不产生重复行、收藏时间不变（幂等）；bookId 不存在返回 404「图书不存在或已下架，无法收藏」。`DELETE /api/favorites/{bookId}` 幂等，未收藏过也返回成功（`message`「已取消收藏」，`data` 为 null）。未登录访问任一接口返回 401「请先登录后再操作」。缺货书可以收藏（收藏不是下单），但「我的收藏」页沿用现有库存口径禁用加入购物车按钮并给出人话提示。

评价表结构（`book_review`，第 12 张表）：`id varchar(40) PK`、`user_id varchar(40) NOT NULL`（**软引用、无外键**，与 `user_favorite.user_id` / `cart_item.book_id` 一致）、`username varchar(40) NOT NULL`（**展示名快照**，发表时从登录会话 `AuthContext` 取，公开接口只回显它）、`book_id varchar(40) NOT NULL`（同为软引用）、`rating int NOT NULL`（1~5）、`content varchar(1000) NOT NULL`（去首尾空白后落库）、`created_at / updated_at datetime NOT NULL`，唯一约束 `(user_id, book_id)`（`book_review_user_book_UQ`）保证一人一书一条评价，`book_id` 索引（`book_review_book_id_idx`）支撑公开列表。H2 profile 靠实体自动建表；`sql/migration-2026-12-28-reviews.sql` 用 `CREATE TABLE IF NOT EXISTS` 幂等迁移（唯一约束与索引都写在建表语句内，重复执行不报错、不改已有数据）；演示数据不灌任何假评价行，空评价是真实空状态。

**评价接口契约（一人一书 / 汇总口径）**：`GET /api/books/{bookId}/reviews` 公开，其余两个方法级 `@RequireAuth`（控制器类上不能加，否则公开 GET 也要登录）；目标用户只从登录会话 `AuthContext` 取 `userId` 与 `username` 快照，请求体只有 `{rating, content}` 且 `@JsonIgnoreProperties(ignoreUnknown = true)`，伪造 `userId` / `username` 一律忽略。`GET` 参数非法先 400（与 `page/size` 绑定失败口径一致），再 `requireBook`，bookId 不存在返回 404「这本书不存在或已下架」（含后台已删除图书）；`averageRating` 是库中真实行 `rating` 的算术平均、保留一位小数（`HALF_UP`），`reviewCount` 为真实条数，当前页列表按 `updated_at` 倒序（同一时刻用 id 兜底）；**无评价时 `averageRating=null`（不编造 0 分）、`reviewCount=0`、`reviews=[]`、`totalElements=0`、`totalPages=0`、`mine=null`、分布全 0**。每条只含 `id / username / rating / content / createdAt / updatedAt`，**绝不返回 `user_id` 等内部标识**。`POST` 校验 rating 为 1~5 整数、content 去空白后 1~1000 字，非法 400 人话提示；已评价过只更新原行的 `rating / content / updated_at`（id、展示名快照、创建时间不变），不产生第二行，返回该评价；未登录 401「请先登录后再操作」。`DELETE /api/books/{bookId}/reviews/mine` 幂等且只按 `(userId, bookId)` 定位本人行，绝不删他人，也不查书目（已删图书的残留行同样可清理）。软引用保证图书被后台删除后评价行不阻塞删书，公开接口对已删图书 404 即可。**分页/筛选/mine 口径**：`GET` 新增可选 `page`（默认 1）/ `size`（默认 10）/ `rating`（1~5，空=全部），钳制与图书/订单一致（`page≥1`、`size` 1~50、超限钳制不报错，非数字 400 人话），`rating` 非法（含 0/6/小数/非数字）400「星级筛选只能是 1 到 5 星，请重新选择」；筛选/排序/分页全在数据库层（`Pageable` + JPQL，count 与数据共用同一 WHERE，不全量拉内存切页），响应在原 `averageRating / reviewCount / reviews` 外新增 `page / size / totalElements / totalPages / mine / ratingDistribution`，原字段一个不少。`averageRating / reviewCount / ratingDistribution` 走全量聚合查询（`COUNT/SUM/GROUP BY rating`），**不受星级筛选与分页影响**，`totalElements` 才是筛选后条数、与全量 `reviewCount` 区分；`ratingDistribution` 键 `"1"`~`"5"` 为各星级真实条数（含 0 的星级也出现）。公开 GET 不经 `AuthInterceptor` 注入会话（无 `@RequireAuth` 时拦截器直接放行、不设 `AuthContext`），控制器与缺货提醒公开状态接口同一口径手动 `AuthService.authenticate(bearerToken)` 解析可选登录态：带有效 Bearer 且本人已评价时 `mine` 返回本人评价 DTO（不含 `userId`），未登录/无效或过期 token/未评价为 `null` 且不 401，他人评价绝不串入 `mine`；`mine` 不受筛选与分页影响。前端 `ReviewSection` 星级胶囊（全部/5→1 星，条数取全量分布）+ `PaginationBar` 分页（每页 10、「共 N 条」用筛选后 `totalElements`），切筛选回第 1 页、失败保留旧列表人话报错、空态区分「还没有评价」与「没有该星级的评价」（带清除筛选），发表/修改/删除后刷新当前筛选第 1 页并同步 `mine` 与汇总，编辑回填改用 `mine`（不再按 username 在当前页猜）；详情页评价数徽标仍用 `book.reviewCount` 全量口径。`PaginationBar` 页码窗口截断：总页数多时只渲染首尾页 + 当前页 ±2 + 省略号（间隔一页时补该页，省略号不可点且 `aria-hidden`，页码按钮带 `aria-label`/`aria-current`），首页/分类/我的订单/运营台等现有调用方兼容不破。新增集成测试 `BookReviewPaginationApiTest`（H2 + MockMvc，12 个用例）覆盖分页切分倒序/钳制/超页、非数字 400、rating 筛选与非法 400、筛选后 `totalElements` 与全量 `reviewCount`/`averageRating`/分布不变、`mine` 登录有/未登录与无效 token 为 null/他人不串/不受筛选分页影响、404、空评价汇总 null 与分布全 0、字段完整、同 `updated_at` 的 id 倒序兜底。后端校验仍是准绳，前端先做 rating/content 非空校验并人话提示。

**收货地址簿与下单快照契约**：地址簿表结构（`user_address`，第 13 张表）：`id varchar(40) PK`、`user_id varchar(40) NOT NULL`（**软引用、无外键**，与 `user_favorite.user_id` / `cart_item.book_id` 一致）、`receiver varchar(50)`、`phone varchar(20)`、`province/city/district varchar(50)`、`detail varchar(200)`、`label varchar(20)` 可空、`is_default boolean NOT NULL`、`created_at / updated_at datetime NOT NULL`，附 `user_id` 索引（`user_address_user_id_idx`）。H2 profile 靠实体自动建表；`sql/migration-2026-12-28-addresses.sql` 用 `CREATE TABLE IF NOT EXISTS` + `information_schema` 判断加列做幂等迁移；**演示数据不灌任何假地址行**，地址簿空状态是真实空状态（只由登录用户自行新增产生行），因此「没有地址簿地址 → 回退注册地址」的旧流程可真实演示。

五个接口统一 `ApiResponse`、类级 `@RequireAuth`，目标用户只从登录会话 `AuthContext` 取；`AddressRequest` 没有 `userId` 字段且 `@JsonIgnoreProperties(ignoreUnknown = true)`，请求体伪造 `userId` / `id` 一律忽略；`AddressDto` 也不下传 `userId`。`UserAddressRepository.findByIdAndUserId(id, userId)` 是唯一的按 id 定位方式，他人地址与不存在的 id 得到同一个空结果，服务层统一 404「收货地址不存在或不属于你，请检查后重试」，**不泄露他人地址存在性、绝不改到别人数据**；未登录访问任一接口 401「请先登录后再操作」。

**默认互斥与删默认升默认由同一个 `@Transactional` 事务保证**：`AddressService` 类级事务覆盖全部写操作。`POST`（`isDefault=true`）、`PUT`（`isDefault=true`）、`POST /{id}/default` 都先 `clearDefaults` 把本人其他默认行的 `is_default` 清为 false（只改真正被改的行及其 `updated_at`），再把目标行置 true——清旧默认与设新默认要么一起提交要么一起回滚，绝不会短暂/永久出现两个默认；`POST` 在本人地址数为 0 时无条件把第一条设为默认（无论传不传 `isDefault`）。`DELETE` 先删行，若删的是默认地址则在同一事务里把 `created_at` 最早（同刻用 id 升序兜底）的剩余行升为默认，保证「有地址就有默认」；没有剩余地址时不产生默认，是真实空状态。上限 10 条在 `POST` 入口用 `countByUserId` 判定，超限 400 人话提示先删旧地址。`GET /api/addresses` 的次序为：**默认地址第一，其余按 `created_at` 倒序，同一时刻用 id 倒序兜底**（README 记录该稳定次序，不依赖数据库默认顺序）。

**下单快照与回退逻辑**：`orders` 新增三个可空列 `receiver_name varchar(50)` / `receiver_phone varchar(20)` / `shipping_address varchar(500)`；`shipping_address` 是「省 市 区 详细地址」以单个空格拼好的文本。`OrderController` 在调用 `OrderService.createOrder` **之前**用只读的 `AddressService.snapshotForOrder(userId, addressId)` 解析 `ShippingSnapshot`：传了 `addressId` → 必须 `findByIdAndUserId` 命中本人地址，否则 400「选择的收货地址不存在或不属于你，请重新选择收货地址」且**整单不创建**（购物车、库存都不受影响）；不传 → 本人默认地址；没有地址簿地址（含无默认的异常情况）→ 回退 `user.address` 注册字符串，收货人用用户名、`receiver_phone` 为 null，保持旧流程不断。快照是纯文本拷贝写进订单行，与 `user_address` 行彻底解耦：之后改地址/删地址/设默认都**不影响历史订单**；本功能上线前的历史订单三列为 null，`OrderDto` 原样返回，前端订单详情显示「历史订单未记录收货信息」，不补填、不编造。库存原子校验 / 扣减 / 整单回滚逻辑完全沿用 `OrderService` 原实现（`createOrder` 新增重载接收 snapshot，旧两参入口保持不变）。前端「收货地址」页（`/addresses`，登录守卫）支持卡片列表（默认徽标 / 标签 / 收货人 / 电话 / 完整地址）、新增与编辑表单（前端人话校验 + 后端准绳）、设为默认、删除二次确认、空状态引导；购物车结算区登录后加载本人地址、默认选中默认地址、可切换并把 `addressId` 随下单请求送出；没有地址时提示去新增但**仍可按旧流程下单**，文案如实说明后端回退注册地址。

**卡片评分徽标与批量汇总（无 N+1）**：`BookDto` 新增 `averageRating`（`Double`，真实算术平均保留一位小数；无评价为 null，绝不编造 0 分）与 `reviewCount`（`long`，真实条数，无评价为 0）。`BookReviewRepository.aggregateByBookIds` 是一条 JPQL 聚合查询：

```sql
SELECT r.bookId, AVG(r.rating), COUNT(r)
FROM BookReviewEntity r
WHERE r.bookId IN :bookIds
GROUP BY r.bookId
```

`CatalogService` 在组装一页图书时先收集本页全部 id，**一次**调用该查询（`toDtos`；空集合直接返回，不生成 `IN ()`），再在内存里回填 `BookDto`；详情接口用 `toDto`（批量大小 1，同一路径），`FavoriteService.listPage` 把本页收藏的有效图书一次交给 `toDtos`，收藏成功响应与后台图书新增/修改也复用 `toDto`，口径完全统一。`withRatingSummaries` 供已组装好 DTO 的路径批量补汇总。汇总口径由 `common/BookRatings` 统一（一位小数 `HALF_UP`），详情页「读者评价」区改用它，因此卡片徽标与评价区数字一致；不改 `book_review` 表结构、不加表、不灌假评价，无评价图书的 `averageRating=null` 仍是真实空状态。

前端 `BookCard` 固定一行 24px 高的 `RatingBadge`：inline SVG 星形 + 平均分一位小数 + `（N 条评价）`；无评价显示弱化的「暂无评分」，所有卡片行高一致不跳动。首页 / 分类 / 搜索结果 / 我的收藏均复用 `BookCard`，自动生效；`api/types.ts` 的 `Book` 同步新增两个字段。详情页头部**不重复放徽标**：提交评价后评价区即时刷新，而头部书目 DTO 不重新拉取，重复展示会出现瞬时数字不一致，因此详情只保留「读者评价」区的汇总数字。

不带这两个字段的位置及原因：`CartDto.CartItemDto` 是购物车条目的扁平投影（只需价格 / 库存 / 数量 / 小计），**不含 `BookDto`**；`KbSearchResponse.BookHit`、`OrderDto` 的订单项同理是各自的独立投影，卡片也不在这些界面展示，故都不额外挂评分汇总，避免为每条条目再加聚合查询。

**列表排序与筛选（数据库层）**：`GET /api/books` 的 `sort` / `inStockOnly` / `minPrice` / `maxPrice` 全部可选，不传时 `sort=name`（书名升序）与旧版行为完全一致。参数在 `BookQuery.of`（`BookSort.parse`）集中校验：非法 sort 值 400「排序方式 sort 不合法，可选值：…」，负数 / 非有限数字 400「价格区间不能是负数或无效数字，请重新输入」，`minPrice > maxPrice` 400「最低价不能高于最高价，请重新输入」，都不静默忽略也不 500。`BookSearchCustomImpl`（`BookRepository` 的自定义查询片段）用一段 H2 / MySQL 8 通用的原生 SQL 完成全部工作：

```sql
select b.* from book b
left join (select r.book_id as book_id, avg(r.rating) as avg_rating,
                  count(*) as review_count
           from book_review r group by r.book_id) rs on rs.book_id = b.id
where 1=1
  [and b.category_id = :categoryId]
  [and (lower(b.name) like :pattern escape '!' or lower(b.author) ... or lower(b.description) ...)]
  [and b.stock > 0]                 -- inStockOnly：NULL 未知 / 0 缺货都排除
  [and b.price >= :minPrice] [and b.price <= :maxPrice]
order by <枚举白名单常量>
-- 例：ratingDesc
order by case when rs.avg_rating is null then 1 else 0 end asc,
         rs.avg_rating desc, b.name asc, b.id asc
```

- **排序 + 分页都在数据库**：`ORDER BY` 与 `setFirstResult/setMaxResults`（`LIMIT/OFFSET`）在同一条语句里，先排序再分页；`COUNT(*)` 用同一份 `WHERE` 返回真实 `totalElements`（筛选不依赖评价行，count 不带 JOIN）。绝不把全表拉进内存排序。
- **NULLS LAST 等价语义**：`ratingDesc` / `reviewCountDesc` 用 `case when 聚合列为 null then 1 else 0 end` 把无评价图书排在有评价之后；不依赖 MySQL 不支持的 `NULLS LAST` 语法，H2 与 MySQL 都成立。同分 / 同价一律以 `b.name, b.id` 兜底，翻页不抖。
- **注入面**：`ORDER BY` 片段是 `BookSort` 枚举白名单常量，SQL 骨架全是固定字符串；分类 / 关键词 / 价格只走命名参数绑定，关键词沿用 `escapeLike` + `escape '!'` 转义。
- **无 N+1**：一次列表请求 = 1 条排序分页 SQL + 1 条 `COUNT(*)` + 1 条 `aggregateByBookIds` 的 `GROUP BY` 批量回填（空页 0 条聚合，`CatalogServiceRatingTest` 单测证明）；评分徽标数字仍取真实评价行，不编造销量、不灌假评价。
- 前端 `CatalogToolbar` 用与分类胶囊同款 `pill` 排 5 个排序选项 + 「仅看有货」开关，价格区间是「两个数字输入 + 应用 / 清除」；状态全部写进 URL query（`sort` / `inStockOnly` / `minPrice` / `maxPrice`），刷新与分享链接可恢复，切换条件回第 1 页，加载沿用骨架屏，无结果沿用 `EmptyState` 并给「清除筛选」，移动端胶囊横向滚动、价格控件自动换行。

会话表结构（`auth_session`）：`id varchar(64) PK`、`token_hash varchar(64) NOT NULL UNIQUE`（随机令牌的 SHA-256 十六进制摘要，**明文绝不落库**）、`user_id varchar(40) NOT NULL`（**软引用、无外键**，与 `cart_item.book_id` 一致：会话清理与用户行解耦、旧库迁移无外键负担）、`username varchar(40) NOT NULL`、`is_admin boolean NOT NULL`（登录时按 `BOOKSTORE_ADMIN_USERS` 快照入行）、`expires_at / created_at / last_seen_at datetime NOT NULL`，附 `user_id`、`expires_at` 索引。

会话策略：登录/注册用 `SecureRandom` 生成 256 位 URL-safe 随机令牌发给前端（`Authorization: Bearer` 契约不变），库中只存其 SHA-256（256 位熵无需加盐）；校验时哈希后查库，过期即删行返回 null；**滑动续期节流**——仅当剩余有效期 ≤ TTL 的一半（默认 12h → 剩余 ≤6h）才更新 `expires_at` 与 `last_seen_at`，避免每次请求写库造成写放大；同一用户多端登录各自独立行、互不影响；`logout` 删对应行；登录时顺带删除该用户已过期会话，不引入定时任务框架。

**改密后的会话策略**：`POST /api/profile/password` 校验当前密码并用 `PasswordHasher.hash` 覆盖 `user.password`（仍是 `pbkdf2$...`，不新增明文字段、不写口令/令牌日志）后，按 `user_id` 查出该用户全部会话行，只删 `token_hash` 不等于当前会话哈希的行（当前会话由 `AuthContext` 里的令牌哈希定位，与前端传参无关）。因此其他设备/浏览器立刻 401，当前浏览器不必重新登录，其他用户的会话不受影响；旧密码随即无法登录，新密码可登录（含 `demo` 演示账号）。

FAQ 表结构（`faq`）：`id varchar(64) PK`、`question varchar(200) NOT NULL`、`answer varchar(2000) NOT NULL`、`keywords varchar(500) NOT NULL`（**英文逗号分隔纯文本**，不依赖 MySQL/H2 JSON 函数）、`sort_order int NOT NULL`、`enabled boolean NOT NULL`、`created_at / updated_at datetime NOT NULL`，附 `(enabled, sort_order)` 索引；仅 `enabled=true` 参与检索，空表时返回人话「没有找到」不 500；后台增删改查/启停即时生效，打分与排序规则保持与原 7 条种子一致。

审计表结构（`admin_audit_log`，第 9 张表）：`id varchar(64) PK`、`admin_username varchar(40) NOT NULL`（**只从登录会话 `AuthContext` 取，绝不接受请求体传入**）、`action varchar(40) NOT NULL`、`target_type varchar(40) NOT NULL`、`target_id varchar(64)` 可空（如封面上传无对象 id）、`summary varchar(500) NOT NULL`（人话摘要，含书名/订单号/FAQ 问题摘要；**绝不写入任何口令、令牌、密钥**）、`created_at datetime NOT NULL`，附 `created_at` 索引（`admin_audit_log_created_at_idx`）；软引用无外键，与 `cart_item` / `auth_session` 一致。动作枚举：`CATEGORY_CREATE` / `CATEGORY_UPDATE`（分类改名/改描述，摘要含旧名→新名或仅修改描述说明）/ `CATEGORY_DELETE` / `CATEGORY_MERGE`（合并分类，target_id 为目标分类 id，摘要含源名→目标名与迁移本数）/ `BOOK_CREATE` / `BOOK_UPDATE` / `BOOK_DELETE` / `BOOK_RESTOCK` / `COVER_UPLOAD` / `ORDER_CONFIRM` / `ORDER_CONFIRM_BATCH`（批量确认发货整批一条）/ `ORDER_EXPORT`（订单 CSV 导出留痕）/ `FAQ_CREATE` / `FAQ_UPDATE` / `FAQ_DELETE` / `FAQ_TOGGLE` / `PREVIEW_CREATE` / `PREVIEW_UPDATE` / `PREVIEW_DELETE`（试读章节增/改/删，`target_type=BOOK_PREVIEW`，由 `AdminPreviewController` 写入），覆盖 `AdminController` 与 `AdminPreviewController` 全部写操作及订单导出；前端 `AUDIT_ACTION_LABELS` 映射为「新增试读章节 / 修改试读章节 / 删除试读章节」、`AUDIT_TARGET_LABELS` 映射 `BOOK_PREVIEW → 试读章节`，未知动作原样显示不白屏。审计只读：只有 `GET /api/admin/audit-logs`（类级 `@RequireAdmin` 已覆盖鉴权），不提供任何删除/修改审计的接口。

**审计取舍（故障不拖垮后台）**：`AdminAuditService.record` 在业务操作成功后于控制器调用，用 `REQUIRES_NEW` 的独立 `TransactionTemplate` 写入，且整个写入（含提交）包在 `try/catch (Exception)` 内——审计表故障或写入异常只打 `warn` 日志，**不回滚已成功的业务操作、不让接口 500**；代价是极端情况下单次操作可能缺审计行，换取后台可用性。审计行只追加，不灌演示假数据，H2 空状态是真实空状态。

登录限流表结构（`login_attempt`，第 10 张表）：`username varchar(40) PK`（**软引用、无外键**，与 `cart_item.book_id` / `auth_session.user_id` 一致：用户行不存在也能记失败，删用户不阻塞）、`failure_count int NOT NULL`、`locked_until datetime` 可空（NULL=未锁定，到期后重新计数）、`last_failed_at datetime NOT NULL`（最近失败时间）、`created_at / updated_at datetime NOT NULL`，附 `locked_until` 索引（`login_attempt_locked_until_idx`）。**只存用户名 / 次数 / 时间，绝不存口令明文或口令哈希尝试值**，也不记录 IP（避免代理后误伤）。

**限流策略**：`LoginThrottleService` 在 `POST /api/auth/login` 前后包裹——校验前 `checkAllowed` 查锁定，登录成功 `onSuccess` 删行清零，401 失败 `onFailure` 累加。阈值默认 **5 次**、锁定默认 **15 分钟**，由 `BOOKSTORE_LOGIN_MAX_FAILURES` / `BOOKSTORE_LOGIN_LOCK_MINUTES` 配置（最小各 1）；达阈值写入 `locked_until`，锁定期内**即使口令正确**也返回 401「登录失败次数过多，账号已临时锁定，请约 N 分钟后再试」（N 为向上取整的大约等待分钟数）；锁定到期后首次请求丢弃旧行、从 1 重新计数。失败计数只在 **30 分钟窗口**内累积（`BOOKSTORE_LOGIN_FAILURE_WINDOW_MINUTES` 可调）：距上次失败超过窗口的旧计数作废，过期行在下一次失败时机会式清理（仍在锁定期内的行不删），随机用户名试错留下的行不会无限累积。状态落库，**服务重启不丢、多实例共享**，不引入定时任务框架。时钟通过 `Clock` Bean 注入，测试可调时钟或直接改库中 `locked_until` 模拟到期，无需真等 15 分钟。

**全站安全响应头**：`SecurityHeadersFilter` 覆盖全部响应（SPA 静态与 `/api/**`）统一设置 `X-Content-Type-Options: nosniff`、`X-Frame-Options: DENY`、`Referrer-Policy: strict-origin-when-cross-origin`（站内保留路径便于排查、跳外站只露 origin）、`Permissions-Policy`（关闭 camera/microphone/geolocation/payment 等本站用不到的能力）与 `Content-Security-Policy`（`default-src 'self'`、`script-src 'self'`、`style-src 'self' 'unsafe-inline'`——Vue 内联 `:style` 绑定需要、`img-src 'self' data: blob:`、`connect-src 'self'`、`font-src 'self' data:`、`object-src 'none'`、`base-uri 'self'`、`form-action 'self'`、`frame-ancestors 'none'`）。主题初始化脚本已外置为同源 `/theme-init.js` 以满足 `script-src 'self'`（首屏防闪烁行为不变）。HSTS 默认不发（`BOOKSTORE_SECURITY_HSTS_ENABLED=true` 才发），避免演示/本地 HTTP 被锁死。

**错误口径与范围**：用户名不存在与口令错误仍由 `AuthService` 抛同一句「用户名或密码不正确」（防用户名枚举），两种失败一视同仁地按用户名计数；锁定提示只在**该用户名确实被锁**时出现，且不含用户名、不泄露账号是否存在之外的信息。注册接口另有按 IP 限流（默认单 IP 10 次/10 分钟滑动窗口，全部进入业务层的尝试都计数、被拒不计数，超限 429「注册太频繁了，请约 N 分钟后再试」且不创建用户，`BOOKSTORE_REGISTER_RATE_LIMIT_*` 可调；内存计数不落库、重启清零、多实例各实例独立计数，客户端 IP 与 AI 限流共用 `ClientIpResolver` 口径）；`POST /api/profile/password` 校验当前密码失败**不计入**限流（最小改动）：该接口需有效 Bearer 会话、不是匿名爆破面，现有 400「当前密码不正确，请重新输入」口径不变。前端登录页沿用现有 `ApiError.message` 原样展示后端 `message`（冷灰系错误提示条、深浅色响应式样式不变），锁定提示不白屏、不吞错，本轮无需改前端。

**健康检查契约**：公开 `GET /api/health`（无鉴权、不引入 actuator 等新依赖），直接用现有 `DataSource` 执行 `select 1`；库通返回统一 `ApiResponse`（`code=0`、message「服务正常」），`data` 为 `{status:"UP", application:"bookstore-backend", time:<ISO-8601 当前时间>, database:"UP"}`；库不通返回 503「数据库暂时连不上，服务当前不健康，请稍后重试」，异常只在服务端记类名，**不回显连接串、账号或堆栈**。探库结果短缓存（默认 2 秒，`BOOKSTORE_HEALTH_CACHE_SECONDS` 钳制 0–60、0 为不缓存）：TTL 内多次探活只借一次连接、并发单飞，成功与失败都缓存（库挂时防探活洪水反复等超时，恢复最多延迟一个 TTL），`select 1` 带 2 秒语句超时；响应 `time` 每次生成当前时间。服务优雅停机（`server.shutdown=graceful`，在途请求最长等 `BOOKSTORE_SHUTDOWN_TIMEOUT` 默认 30s），Tomcat 线程/排队/连接超时/请求头上限与 Hikari 校验超时/连接寿命均显式配置、env 可调（见环境变量表）。

**HTTP 缓存与压缩口径**：Vite 哈希产物 `/assets/**` 返回 `Cache-Control: public, max-age=31536000, immutable`（内容变文件名必变，可长存）；`index.html`、SPA 路由、`theme-init.js`、`favicon.svg` 等无哈希文件返回 `no-cache`（每次回源校验，部署新版立刻生效）；`/api/**` 不由过滤器设缓存头、接口各自决定，封面 `GET /api/images/{filename}` 为 `max-age=1` 小时 + 强 ETag（字节 SHA-256），过期带 `If-None-Match` 校验未变返回 304 不传图、同名覆盖封面即刷新。服务端 gzip 默认开启（文本类、≥1KB，`BOOKSTORE_COMPRESSION_ENABLED` 可关）。

**请求追踪口径**：每个请求带唯一 `requestId`——响应头 `X-Request-Id` 与响应体 `ApiResponse.requestId` 同值（静态资源与 API 都带），服务端日志每行带 `[requestId=...]`（`application.yml` 日志 pattern 带 MDC `requestId`，无请求上下文时显示 `-`）。调用方传入的 `X-Request-Id` 仅在合法时沿用（长度 1–64、字符集 `[A-Za-z0-9._-]`，便于串联链路）；超长或含空格/换行等特殊字符一律重新生成 UUID，防日志注入。用户报障时提供 `requestId` 即可在服务端日志定位同一请求。

**接口错误口径**：所有 `/api/**` 错误统一返回 `ApiResponse` 结构（`code` 与 HTTP 状态一致、`message` 人话、`requestId` 可对日志），不回显堆栈/SQL/内部类名。400 参数或校验不通过、401 未登录或登录失效、403 无权限、404 接口或资源不存在、405 请求方法不允许（响应带 `Allow` 头列出支持的方法）、406 请求的响应格式不支持、409 数据冲突或状态不允许、413 上传文件超限（单文件上限 5MB）、415 请求内容格式不支持、429 触发限流、500 服务端异常（仅真正的服务器故障才返回 500，客户端请求写错不会误报 500）。

防超卖策略：`OrderService` 对 `stock != null` 的书执行原子条件更新 `UPDATE book SET stock = stock - qty WHERE id = ? AND stock >= qty`（单条 SQL 依赖数据库行锁串行化，未使用悲观锁），返回 0 行即抛「《书名》库存不足」并使整单事务回滚；`stock = null` 不拦截、不扣减。

**订单状态机契约**：`orders.status varchar(20)` 为状态准绳，枚举 `OrderStatus`（`domain/OrderStatus.java`，含中文 `label` 与旧布尔映射）对应四态；旧布尔列 `state` 保留并强制同步——`SHIPPED` / `COMPLETED` 时 `state=true`，`PENDING` / `CANCELLED` 时 `state=false`。下单写入 `status=PENDING, state=false` 与既有原子扣库存逻辑不变；旧行若 `status` 尚未回填，实体读取 `resolvedStatus()` 也会按 `state` 兜底推导（`true→SHIPPED`、其余→`PENDING`）。`OrderDto` 新增 `status`、`statusLabel`（待发货/已发货/已完成/已取消）与 `shippedAt`/`completedAt`/`cancelledAt`，保留 `state`，`stateLabel` 与真实 `status` 一致。

四态流转表（服务端强制，非法流转一律 `BusinessException.conflict` → HTTP **409** 人话，绝不只靠前端隐藏按钮）：

| 当前状态 | 触发动作（入口） | 目标状态 | 副作用与时间戳 | 同状态重复调用（幂等） | 其他状态进入 |
| --- | --- | --- | --- | --- | --- |
| （下单） | 提交订单 `POST /api/orders` | `PENDING` | 扣库存（沿用原子条件扣减）；`state=false` | — | — |
| `PENDING` | 用户取消 `POST /api/orders/{id}/cancel` | `CANCELLED` | 写 `cancelled_at`，`state=false`；**同一事务**对每个订单项回补库存 | 返回当前订单（200），**不改时间、不重复回补** | `SHIPPED`/`COMPLETED` → **409**、库存不变 |
| `PENDING` | 后台发货 `POST /api/admin/orders/{id}/confirm` | `SHIPPED` | 写 `shipped_at`，`state=true`；记 `ORDER_CONFIRM` 审计 | `SHIPPED` 再点发货 → 200 幂等返回，**不改 `shipped_at`** | `CANCELLED`/`COMPLETED` → **409**（已取消绝不能发货） |
| `SHIPPED` | 用户确认收货 `POST /api/orders/{id}/confirm-receipt` | `COMPLETED` | 写 `completed_at`，`state=true` | 返回当前订单（200），**不改 `completed_at`** | `PENDING`（未发货）/`CANCELLED` → **409** |

流转图（`CANCELLED` 为终态，`COMPLETED` 为正常履约终态）：

```text
下单 → PENDING（待发货, state=false）
          ├── 用户取消 ──→ CANCELLED（已取消, state=false，同事务回补库存，终态）
          └── 后台发货 ──→ SHIPPED（已发货, state=true，写 shipped_at）
                                └── 用户确认收货 ──→ COMPLETED（已完成, state=true，写 completed_at，终态）
```

- **幂等与并发防双回补**：取消、确认收货、后台发货的服务端状态流转全部走 `@Modifying` 单条**条件 UPDATE 抢占**（如 `cancelIfPending` 的 `WHERE id=? AND status='PENDING'`、`completeIfShipped` 的 `WHERE status='SHIPPED'`、`shipIfPending` 的 `WHERE status='PENDING'`，均同步写目标 `status`、`state` 与时间戳，`flushAutomatically=true, clearAutomatically=true` 避免一级缓存脏读）。**只有 UPDATE 命中 1 行（抢占成功）才执行后续副作用**：取消服务在同一 `@Transactional` 内遍历订单项调用 `BookRepository.restoreStock`（`UPDATE book SET stock = stock + qty WHERE id=? AND stock IS NOT NULL`——`book` 不存在命中 0 行不动，`stock=null` 也不动，无需先查库存），任一步异常整单回滚（含状态流转与已回补库存），绝不会出现「状态取消了但库存没回补」。若条件 UPDATE 命中 **0 行**（说明并发请求已抢先流转），重读最新行：已是目标状态（如另一取消请求已置 `CANCELLED`）则直接幂等返回、**绝不进入回补逻辑**；否则抛 409 人话。因此两个并发取消请求最多只有一个能回补一次库存。
- **越权与存在性保护**：`cancel` / `confirm-receipt` 为方法级 `@RequireAuth`（控制器类级也有），未登录 401「请先登录后再操作」；目标用户只从 `AuthContext.require().userId()` 取，不接受请求体 userId。`requireOwnedOrder` 先 `findById` 再核对 `order.getUserId()` 是否等于本人，**他人订单与不存在的订单抛同一句 404**（「订单不存在或不属于你，请核对订单号」），既不泄露他人订单存在性也绝不修改他人订单或库存（原有 `GET /api/orders/{id}` 的本人/管理员边界与 403 行为保持不变，供既有契约使用）。后台接口仍为类级 `@RequireAdmin`，非管理员 403、未登录 401。
- **后台筛选与 `state` 兼容语义**：`GET /api/admin/orders` 为服务端分页契约（`page` 默认 1、`size` 默认 10，钳制 `page≥1`/`size` 1~50，非数字 400 人话，响应 `PageResponse<OrderDto>`）。`status=` 仅接受四态精确值（空串视为不传），非法值由 `OrderStatus.parseFilter` 抛 400「订单状态 status 不合法，可选值：PENDING…/SHIPPED…/COMPLETED…/CANCELLED…」。旧 `state=false` 映射为只查有效状态 `PENDING`（不再用布尔列把 `CANCELLED` 混进待发货），`state=true` 映射为有效状态 `SHIPPED`/`COMPLETED`；两个参数同时给出时 `status` 优先。**历史行 `status=null`（或非四态）按旧 `state` 推导归类**（`true→SHIPPED`、`false/null→PENDING`，与 `resolvedStatus` 及我的订单同口径），`status` 与 `state` 两条筛选路径都含推导行。`q=` 关键词匹配订单号/任一书名/下单用户名子串（EXISTS 子查询、通配符转义、已删书不参与书名匹配），CSV 导出同口径支持 `q` 且不分页。**统计口径：运营台数据概览（`GET /api/admin/overview`）为独立全量聚合（`AdminOverviewService` 查全表），不依赖订单分页列表，分页不会把今日/累计订单、状态分布等数字算小。**
- **前端与文案边界**：`OrdersView` 与后台订单列表展示四态配色徽标（待发货雾灰底炭灰字 / 已发货冷白底细银边墨字 / 已完成墨黑实底冷白字 / 已取消弱化描边）；`OrderDetailView` 展示三步时间线（已完成节点显示对应 `ordertime`/`shippedAt`/`completedAt`，无时间戳的历史订单如实提示「未记录具体时间」，已取消单独显示 `cancelledAt` 与库存回补说明）与按状态显隐的「取消订单」「确认收货」按钮（均 `window.confirm` 二次确认，取消确认文案只说库存回补、不提退款）；操作成功用后端返回的最新 DTO 刷新状态，失败展示后端 `message` 并静默刷新订单以消除并发状态滞后。后台订单管理为 全部/待发货/已发货/已完成/已取消 五档可换行胶囊筛选 + 订单号/书名/用户名搜索框 + 服务端分页（每页 10 笔、「共 N 笔」用真实 total，批量发货只作用于当前页），「确认发货」仅 `PENDING` 显示，已取消订单有明确提示文案且无发货按钮。迁移与 demo 种子均不新增编造订单状态（`demo-order-01` 按既有 `state=1` 回填为 `SHIPPED`，`demo-order-02` 为 `PENDING`）。

### 站内通知中心契约（第 14 张表 `user_notification`）

**表结构**：`id varchar(40) PK`（UUID）、`user_id varchar(40) NOT NULL`（通知接收人=订单所属用户，**软引用无外键**）、`type varchar(30) NOT NULL`（订单通知 `ORDER_CREATED` / `ORDER_SHIPPED` / `ORDER_COMPLETED` / `ORDER_CANCELLED`，以及缺货到货提醒 `STOCK_ARRIVED`——`STOCK_ARRIVED` 为 14 字符，无需改列宽；`title` 为「订阅图书已到货」）、`title varchar(100) NOT NULL`、`content varchar(500) NOT NULL`（人话中文，含订单号短码=订单 id 前 8 位大写与状态说明，**绝不提退款/到账/运费/退换期限**）、`related_order_id varchar(40) NULL`（软引用无外键）、`is_read boolean NOT NULL DEFAULT false`、`created_at datetime NOT NULL`、`read_at datetime NULL`，附联合索引 `user_notification_user_unread_created_idx (user_id, is_read, created_at)` 同时支撑未读计数、`unreadOnly` 筛选与按 `created_at` 倒序分页。`sql/migration-2026-12-28-notifications.sql` 用 `CREATE TABLE IF NOT EXISTS` 幂等建表，重复执行不报错；demo 种子与 H2 `data.sql` 均不灌假通知，空通知是真实空状态。

**触发点与「幂等重复调用绝不重复发通知」如何保证**：通知全部由服务端 `OrderService` 写入（前端无法调用任意发通知接口，不存在伪造通知入口）：
1. **下单成功 → `ORDER_CREATED`「订单已提交，待发货」**：在购物车非空校验、原子扣库存、`orderRepository.save` / `orderItemRepository.saveAll` / 清空购物车全部成功之后调用一次。库存不足或地址非法在前序已抛异常回滚，不会产生通知。
2. **后台发货成功 → `ORDER_SHIPPED`「订单已发货」**：`confirmOrder` 只有 `orderRepository.shipIfPending`（条件 UPDATE `WHERE status='PENDING'`）**返回 1** 的主流程分支末尾才发送；方法开头的「已是 `SHIPPED` 直接幂等返回」分支与并发下「UPDATE 返回 0、重读已是 `SHIPPED` 幂等返回」分支都在通知调用点之前 `return`，因此重复点发货绝不产生第二条。
3. **确认收货成功 → `ORDER_COMPLETED`「订单已完成」**：同理，`confirmReceipt` 仅在 `completeIfShipped` 条件 UPDATE 返回 1（真正 `SHIPPED→COMPLETED`）后发送；已 `COMPLETED` 幂等返回与并发抢输后幂等返回分支均提前返回，绝不重复发。
4. **取消成功 → `ORDER_CANCELLED`「订单已取消，库存已回补」**：`cancelOrder` 仅在 `cancelIfPending` 条件 UPDATE 返回 1、且同事务库存回补循环全部完成后发送；已 `CANCELLED` 幂等返回与并发抢输重读已取消分支提前返回，绝不重复发；`SHIPPED`/`COMPLETED` 取消抛 409 也不会发通知。

**失败隔离与「同事务写入」的取舍说明（照 `admin_audit_log` 独立事务思路）**：需求要求通知写入失败不得拖垮订单主流程，因此 `NotificationService.sendOrderNotification` 采用与 `AdminAuditService.record` 完全一致的方案：用 `PROPAGATION_REQUIRES_NEW` 的独立 `TransactionTemplate` 执行插入（含提交），且整个 `execute` 包在 `try/catch (Exception)` 内——通知表缺表、SQL 异常或提交失败只打 `warn` 日志并吞掉，`OrderService.notifyOrderEvent` 还额外兜一层 `try/catch`（并兼容纯 Mockito 单测的 5 参无通知构造器），**已扣/已回补库存和订单状态流转照常提交返回，绝不因通知故障 500 或回滚**。`user_id` 与 `related_order_id` 均为软引用无外键，内层事务只写 `user_notification` 一张表，**不会等待或引用外层尚未提交的 `orders` 行**，避免内外事务互等死锁。代价与权衡：独立事务先于外层订单事务提交，若外层在通知提交后仍有后续数据库写失败回滚，理论上可能留下一条对应通知；当前四个触发点都放在订单事务所有数据库写入完成后的**最后一步**（其后仅做内存 `toDto` 组装），把该窗口压缩到最小，换取通知存储故障下订单主流程 100% 可用。

**越权与鉴权防护**：`NotificationController` 类级 `@RequireAuth` 覆盖全部 4 个接口，未登录/令牌失效一律 401「请先登录后再操作」；操作人 `userId` 只从 `AuthContext.require().userId()` 取，接口无 `userId` 入参（分页只有 `page/size/unreadOnly`）。`POST /{id}/read` 只通过 `findByIdAndUserId(id, userId)` 定位，**他人通知与不存在 id 得到同一个空结果、抛同一句 404**（「通知不存在或不属于你，请核对通知」），原通知的 `is_read` 与 `read_at` 完全不变；`read-all` 的 JPQL UPDATE 强制 `where n.userId = :userId`，绝不改他人行。`NotificationDto` 不输出 `userId`。单条标记已读幂等：仅当 `isRead != true` 时才写 `is_read=true` 与 `read_at`，重复标记直接返回原行，**首次 `read_at` 保持不变**。

**前端铃铛刷新策略（无定时轮询）与页面交互**：Pinia `stores/notifications.ts` 统一维护 `unreadCount` 与 `badgeText`（未读 0 时 `badgeText` 为空串不显示徽标，`>99` 显示 `99+`，接口并发请求合并为同一个在途 Promise 去重）。刷新时机只有四处：**应用挂载时（已登录）、登录/注册/登出导致 `auth.token` 变化时（登出/401 立即清零）、Vue Router 的 `route.path` 切换时**（刻意只监听 `path` 而非 `fullPath`，避免首页改筛选/搜索词改 query 时频繁刷未读数）以及**通知页标记已读/全部已读后**——不做任何 `setInterval` 轮询。导航栏登录后显示铃铛（桌面端、用户下拉菜单、移动端顶栏与折叠菜单均有入口），点击 `/notifications`（路由 `meta.requiresAuth = true`，沿用 `router.beforeEach` 未登录跳登录页并带 `redirect` 的守卫，生产单端口 `SpaController` 单段路由回退已覆盖）。消息通知页展示类型图标（下单雾灰浅底/发货雾灰底炭灰字/完成墨黑实底/取消弱化描边）/标题/正文/相对时间（最近 7 天内相对显示，悬停或宽屏见绝对时间）与未读圆点高亮；点击未读行调标记已读接口并立即刷新铃铛未读数，`relatedOrderId` 有值时跳转 `/orders/{id}`；支持「全部 / 未读」胶囊筛选（切换回第 1 页并处理未读页因全部已读变空的页码回退）、「全部已读」按钮（未读 0 时禁用，toast 显示本次标记条数）、与全站一致的翻页控件和 `EmptyState` 人话空状态；长文案 `break-words`、控件 `flex-wrap`、窄屏顶栏 `gap-1.5` 与紧凑内边距保证移动端不横向溢出。

### 缺货到货提醒订阅契约（第 17 张表 `stock_alert_subscription`）

- **表结构与迁移**：`id varchar(40) PK`（UUID）、`user_id varchar(40) NOT NULL`、`book_id varchar(40) NOT NULL`、`created_at datetime NOT NULL`、`notified_at datetime NULL`（NULL=等待通知，非空=已发出到货通知的时间），唯一约束 `stock_alert_subscription_user_book_UQ (user_id, book_id)` 保证一人一书至多一行，普通索引 `stock_alert_subscription_user_id_idx (user_id)`、`stock_alert_subscription_book_id_idx (book_id)`。`user_id` 与 `book_id` 均为**软引用无外键**（与 `user_favorite` 一致：删书/删用户不被订阅行外键阻塞，「我的到货提醒」读取前以 `deleteStaleByUserId` 清理已删图书残留行，不 500、不返回幽灵书目）。`sql/bookstore.sql` 已同步第 17 张表；旧库执行 `sql/migration-2026-12-29-stock-alert.sql`（`CREATE TABLE IF NOT EXISTS`，约束与索引写进建表语句，幂等可重复执行，不 ALTER 任何已有表）；H2 profile 由 JPA `ddl-auto: create-drop` 按 `StockAlertSubscriptionEntity` 自动建表。`demo-seed.sql` 与 H2 `data.sql` **均不灌假订阅行**（同步在 `sql/demo-cleanup.sql` 中按 `demo-%` 前缀清理），空列表是真实空状态。
- **状态查询为什么用独立 `GET /api/books/{id}/stock-alert` 而不是在 `BookDto` 里加 `subscribed`**：① 不改 `BookDto` record 构造器与详情/列表/相关推荐/收藏/后台列表共享的响应结构，不影响既有契约与测试；② `AuthInterceptor` 对无 `@RequireAuth` 的公开接口会提前放行、不填充 `AuthContext`，若在详情里塞本人 `subscribed` 反而需要改全局拦截器语义；独立接口在类上不标 `@RequireAuth`，控制器手动 `AuthService.authenticate(bearerToken)` 解析可选登录态——**匿名或无效 token 返回 200 `subscribed=false`，已登录返回本人真实 `subscribed`/`notified`/`notifiedAt`/`createdAt`**；书不存在统一 404「图书不存在或已下架」（先于匿名判断）。
- **四个接口契约汇总**：统一 `ApiResponse` 信封，控制器不接收请求体，因此请求里伪造 `userId` 字段完全被忽略。
  - `POST /api/books/{id}/stock-alert`（`@RequireAuth`，未登录 401「请先登录后再操作」）：书不存在 **404**；**`stock != null && stock > 0`（有货）抛 409「这本书现在有货，可以直接购买」，不建行**；缺货（`stock=0`）及库存未知（`stock=null`）允许订阅（库存字段原样返回真实值不编造为 0）。返回 `StockAlertSubscriptionDto { id, bookId, bookName, image, stock, subscribed: true, createdAt, notifiedAt, notified }`（不含 `userId`）。**幂等与重订口径**：无行新建（`notified_at=null`）；已有未通知行（`notified_at IS NULL`）重复 POST 严格幂等——原 `id`、原 `createdAt` 不变、仍只有一行；已有已通知行（`notified_at` 非空）在书再次缺货后 POST **重置 `notified_at=null` 并更新 `createdAt=now`**（复用原唯一行重新进入等待队列）。时间统一取注入 `Clock` 的上海墙钟并截断到微秒（与收藏/通知一致）。
  - `DELETE /api/books/{id}/stock-alert`（`@RequireAuth`）：按 `(会话 userId, bookId)` 定位删除，**未订阅过也返回 200**（message「已取消到货提醒」，`data` 为 `{ bookId, subscribed:false, notified:false, notifiedAt:null, createdAt:null }`），不查书目存在性（已删书的残留行也可清掉）。
  - `GET /api/profile/stock-alerts?page=&size=&q=`（`@RequireAuth`，服务端分页 + 关键词搜索，与收藏分页同一口径）：`page` 默认 1、`size` 默认 12，钳制 `page≥1`、`size` 1~50，非数字 400 人话；`q` trim 后非空才生效，小写 + `escapeLike` 转义（`!/%/_`）按书名/作者不区分大小写模糊匹配，空=不筛选。筛选/排序（`createdAt DESC, id DESC`）/分页全在 DB 层（仓储 EXISTS JOIN 图书表，count 同 WHERE），响应 `PageResponse<StockAlertSubscriptionDto>`，`totalElements` 为筛选后条数；读取前 `deleteStaleByUserId` 清理失效行（不进列表与 total、不 500），本页图书一次 `findAllById` 批量查书（无 N+1）组装实时书名/封面/库存与 `notified`/`notifiedAt`/`createdAt`，不含 `userId`。
- **到货触发位置与精确触发条件**：触发入口挂在 `AdminService` 的两条后台库存写路径——`updateBook`（`PUT /api/admin/books/{id}` 后台编辑库存）与 `restockBook`（`POST /api/admin/books/{id}/restock` 一键补货），在两处保存库存后调用私有 `notifyStockArrived(book, oldStock)` → `StockAlertSubscriptionService.notifyStockArrivedOnRestock(book, oldStock)`（加入调用方库存事务）。**只有 `newStock != null && newStock > 0` 且旧库存非正/未知（`oldStock == null || oldStock <= 0`）才触发**；有货变更多（如 5→9）、缺货仍缺货（0→0）、改书名/价格不动库存均直接返回不发通知。候选行只查 `findByBookIdAndNotifiedAtIsNull...`（`notified_at IS NULL`），因此已通知过的订阅即使用户没取消，后续库存反复波动也**绝不会重复发通知**；只有「再次缺货 + 用户主动重新订阅」重置 `notified_at` 后才会再次收到到货通知。订单取消回补库存（`OrderService`）与批量导入新增书（`BookImportService`）不在本次需求触发范围内，未改动。
- **通知写入、`notified_at` 置位与事务/失败隔离（沿用 `NotificationService` 惯例）**：复用 `user_notification` 表，新增 `NotificationType.STOCK_ARRIVED`（title「订阅图书已到货」），`related_order_id = NULL`、`is_read = false`，正文为 `你订阅的《<真实书名>》已到货，欢迎前往图书详情页查看当前库存并购买。`——**只含真实书名与「已到货」事实和查看提示，绝不编造价格、折扣、运费或到货/配送时效**。`NotificationService.sendStockArrivedNotification(userId, bookName)` 与 `sendOrderNotification` 同款用 `PROPAGATION_REQUIRES_NEW` 的 `notifyTransactionTemplate` 独立事务写入（内层只插 `user_notification` 一张软引用表，**不引用/不锁定外层尚未提交的 `book` 或 `stock_alert_subscription` 行**，避免内外事务互等死锁），整体 `try/catch (Exception)` 只 `log.warn` 并返回 `boolean`。**写成功（`true`）才在外层库存事务把该订阅行 `notified_at` 设为当前时间**；写失败（`false`）或单行抛异常时保留 `notified_at = NULL`（不阻塞其余订阅者继续处理），同时外层 `AdminService.notifyStockArrived` 再兜一层 `try/catch (Exception)`——**即便订阅表或通知表故障，库存修改本身照常提交成功，绝不回滚**。代价说明：通知行在独立事务中先于外层库存事务提交，若外层在其后极短窗口内异常回滚，理论上可能出现一条已发出的通知而订阅行 `notified_at` 未提交（触发点位于所有库存写入之后、仅余内存 `toDto` 组装，窗口已压到最小；且这条通知本身内容是真实的补货事实）。
- **通知中心跳转 `link`（不改 `user_notification` 表结构）**：`NotificationDto` 在末尾新增第 9 个字段 `link`（保留原 8 参构造器与 `from(e)` 兼容旧调用），`NotificationService.listMine` 对当前页的 `STOCK_ARRIVED` 行用正则外的固定字符解析提取正文 `《...》` 内真实书名，**一次 `bookRepository.findByNameIn` 批量查 id**（`book.name` 有唯一约束，无 N+1），把 `link` 填为 `/books/{bookId}`；图书已删除查不到时 `link=null`，订单通知 `link` 恒为 `null`（订单仍走原有 `relatedOrderId` 跳转，不会误把 bookId 当订单号跳 `/orders/{id}`）。`markRead` 返回的 DTO 同步填充 `link`。前端 `NotificationsView.vue` 在 `relatedOrderId` 之后判断 `n.link`（限 `/` 开头的站内路径防外链）跳转并显示「查看图书」，头部/空态文案顺带说明到货提醒；通知类型图标沿用默认铃铛样式。
- **前端落地（京东红 + 冷灰令牌，不做 UI 重做）**：
  - 详情购买区 `BookDetailView.vue` 使用新组件 `StockAlertButton.vue`（组件内部按 `stock === 0` 判断显隐，有货/库存未知均隐藏；父级传 `:key="book.id"` 保证切换图书时重置组件状态）：未订阅显示京东红浅底描边「到货提醒我」，已订阅显示红字白底「已订阅到货提醒（点击取消）」，带 `busy` 防连点与 toast 反馈（「已订阅到货提醒，补货后请留意消息通知」/「已取消到货提醒」）。匿名点击与 `FavoriteButton` 一致：toast「请先登录后再订阅到货提醒」并跳 `/login?redirect=<当前详情路径>`。登录后挂载与 `bookId`/`stock`/`auth.token` 变化时自动调 `GET` 状态接口同步按钮态；若订阅瞬间后台恰好补货返回 409，展示后端原文案并 `emit('refresh')` 重拉详情把按钮隐藏。购买按钮行下方仅加一行真实说明「站内提醒，不发送短信」。移动端底部固定购买栏保持原三键不挤压布局（移动端可滚动到购买区订阅）。
  - 个人中心 `AccountView.vue` 在资料/改密两列网格下方有全宽「到货提醒」`card-surface` 卡片（独立状态，不影响资料表单）：服务端分页（每页 12）+ 书名/作者搜索框（回车/按钮触发 + 清除）+ 复用 `PaginationBar`（unit「本」，与收藏页一致），搜索/页码同步 URL query（区块专名 `alertQ`/`alertPage`，避免与整页参数混淆）；每行展示 `BookCover`、可点击直达详情的书名、`StockBadge` 实时库存徽标、「已通知」或「等待中」状态徽标、订阅时间与已通知时间（`formatDateTime` 上海时区），右侧「取消提醒」按钮（防重、成功后刷新当前页，页空自动退一页）；空态区分「还没有订阅任何到货提醒」（带「去逛逛书目」引导）与「没有匹配的到货提醒」（带清除搜索），加载失败保留旧列表并人话报错、首次失败有独立重试按钮。

### 后台低库存预警与一键补货契约

**口径与数据来源（不改表结构、无新迁移）**：直接基于现有 `book.stock` 列计算，不新增表/列，因此无需执行迁移脚本。`stock` 三态语义保持不变：`NULL`=库存未知/未维护、`0`=缺货、`>0`=在售库存。`GET /api/admin/books/low-stock` 只把 **`stock IS NOT NULL AND stock <= threshold`** 的图书计入预警明细：`stock = 0` 计入 `outOfStockCount`（缺货），`0 < stock <= threshold` 计入 `lowStockCount`（低库存），`total = outOfStockCount + lowStockCount`（全量统计口径，不受 `q`/分页影响；`items` 只含当前页，`q` 命中数见 `filteredTotal`，分页参数与校验见接口表对应行）；`stock = null` 的图书**绝不混入 `items`、绝不当成 0**，只用 `unknownCount` 单独提示（同一 `countByStockIsNull` 查询，不逐本计数）。阈值优先级：查询参数 `threshold`（0~100 整数）> 配置 `bookstore.low-stock-threshold`（环境变量 `BOOKSTORE_LOW_STOCK_THRESHOLD`，默认 5）；参数为空/空白用默认阈值，非整数、负数、超 100 一律 **400**「库存预警阈值必须是 0 到 100 之间的整数，请重新输入」，不静默忽略也不 500。明细排序固定为 `stock ASC, name ASC, id ASC`（稳定可复现，最紧急的缺货排最前）；`items` 复用 `CatalogService.toDtos` 组装，与书目列表同口径带真实 `averageRating` / `reviewCount`（一次批量汇总，无 N+1）。

**一键补货的原子性与边界**：`POST /api/admin/books/{id}/restock` 请求体 `{ "quantity": 正整数 }`，Bean Validation 与 `AdminService` 双重校验 `1~9999`（`quantity` 缺失 400「请输入补货数量」、`0`/负数 400「补货数量必须大于 0」、超上限 400「单次补货数量不能超过 9999」），不把非法值当 0 或默认值处理。服务端执行单条 `@Modifying(flushAutomatically=true, clearAutomatically=true)` 条件 UPDATE：`UPDATE book SET stock = stock + :qty WHERE id = :id AND stock IS NOT NULL`（`BookRepository.increaseStockIfKnown`），**不先读后写**，并发多次补货由数据库行锁串行化、每次累加都不丢失；`clearAutomatically` 确保紧随其后的重读拿到补货后的最新库存（避免一级缓存返回旧值）。命中 0 行时区分两种原因：图书不存在 → **404「图书不存在」**；图书存在但 `stock IS NULL` → **409「《书名》库存未知（未维护），请先在编辑图书中填写库存后再补货」**，绝不把未知编造成 0 再加。成功返回最新 `BookDto`（`data.stock` 即补货后库存，message 为「补货成功，当前库存 N」），并由 `AdminController` 调用 `AdminAuditService.record("BOOK_RESTOCK", "BOOK", id, ...)` 写审计（`adminUsername` 只取登录会话，摘要含书名、`+数量`、补货后库存；失败操作不写审计；审计失败只 warn 不拖垮补货）。

**鉴权与前端交互**：两个接口都在类级 `@RequireAdmin` 的 `AdminController` 下，未登录 **401**「请先登录管理员账号」、已登录非管理员 **403**「没有后台管理权限」，不改动任何现有图书/订单编辑接口权限。前端 `AdminView.vue` 新增「库存预警」标签（有预警时标签带数量徽标）：顶部显示 缺货 / 低库存 / 库存未知 / 当前阈值 统计；列表每行展示封面、书名、作者/分类、库存徽标与缺货/低库存徽标，右侧是数量输入（默认 10，提交前前端先校验 1~9999 整数）与「一键补货」按钮（`window.confirm` 二次确认，成功后 toast 提示当前库存并刷新全量后台数据，失败 toast 展示后端人话 `message` 并刷新预警列表）；空状态区分「暂无低库存图书」（并单列库存未知数量）与搜索无匹配「没有匹配的低库存图书」；列表服务端分页每页 10 本 + 关键词搜索（书名/作者/分类）+ URL 同步 `lsQ/lsPage`，失败保留旧列表只 toast，补货后重拉当前页、页空自动回退最后一页。图书管理标签页顶部在 `total > 0` 时显示低库存预警横幅 + 「去处理」跳转按钮。`api/client.ts` 的 `lowStockAlerts({threshold,page,size,q})` / `restockBook(id, quantity)`，`AUDIT_ACTION_LABELS` 新增 `BOOK_RESTOCK: '图书补货'`（未知动作仍原样显示不白屏），`api/types.ts` 同步 `StockAlert` 类型；所有改动沿用全站统一设计令牌/深浅色/响应式样式（`flex-col sm:flex-row`、`flex-wrap`、`min-w-0`、`break-words`），窄屏不横向溢出。

### 下单幂等键契约（Idempotency-Key 防重复提交）

**数据模型与可空唯一约束语义**：复用第 7 张表 `orders`（不新增第 15 张表，迁移最简单）：新增可空 `idempotency_key varchar(64)` 与联合唯一约束 `orders_user_idempotency_UQ (user_id, idempotency_key)`（实体 `OrderEntity` 用 `@Table(uniqueConstraints = ...)` 声明，H2 `create-drop` 与 `sql/bookstore.sql` 同步生成）。MySQL 8 InnoDB（及 H2 的 `MODE=MySQL`）遵循 SQL 标准唯一索引 NULL 语义：**同一 `(user_id, NULL)` 可存在多行而不冲突**——存量历史订单迁移后 `idempotency_key` 全为 NULL，不带 `Idempotency-Key` 的旧下单也继续写 NULL，因此不会误伤旧调用、迁移不会因历史数据报唯一冲突。`sql/migration-2026-12-28-order-idempotency.sql` 用 `information_schema.COLUMNS` 与 `information_schema.STATISTICS` 分别判断列与索引是否存在再 `ALTER TABLE`，重复执行不报错。`OrderDto` 结构保持不变（幂等键是请求去重凭据，不暴露业务冗余字段）。

**协议与键格式校验**：`POST /api/orders` 接受可选请求头 `Idempotency-Key`（前端生成 UUID v4 随请求发送，`WebConfig` CORS `allowedHeaders` 已放行该头；请求头名大小写不敏感由 Servlet 容器处理）。`OrderController` 在解析地址前先用 `OrderService.normalizeIdempotencyKey` 校验：不传头（`null`）走原 3 参 `@Transactional` 下单入口，行为与旧版 100% 一致；非 null 去首尾空白后必须匹配 `^[A-Za-z0-9][A-Za-z0-9._:-]{0,63}$`（即 1-64 位、以字母或数字开头、仅含 ASCII 字母/数字与 `-_.:`），超长（65 位及以上）、纯空白、含内部空格/中文/引号/换行控制符一律 **400**「Idempotency-Key 格式不正确…」，不会落库或扣库存。用户身份只从登录会话 `AuthContext` 取，未登录 401，幂等键绝不跨用户命中。

**核心语义与冲突/失败口径**：
1. **同用户 + 同键同体重放 → 返回首单**：先 `findByUser_IdAndIdempotencyKey(userId, key)` 查首单；命中则进入只读一致性核对，核对通过后直接 `toDto` 返回原订单（**HTTP 200、同一订单号**），**不进入下单写流程**——绝不新建订单、绝不二次扣库存、绝不重复发 `ORDER_CREATED` 通知（重放路径根本不调用 `notifyOrderEvent`）、绝不清购物车（用户下单后又往购物车加回相同商品再重放旧键，购物车也不被清空）。
2. **同键异体 → 选 409 冲突口径**（遵循幂等键规范）：比较当前请求解析出的收货快照三列（`receiver_name` / `receiver_phone` / `shipping_address`）与首单是否完全一致（因此同 `addressId` 或等价默认地址快照视为一致），以及**当前购物车非空时**其 `bookId→quantity` 映射与首单订单项聚合是否一致——任一不一致返回 **409**「该幂等键已用于另一笔下单请求（收货信息/购物车商品或数量与首次不一致），请查看原订单或使用新幂等键重新下单」，首单与库存均不变。为何「购物车为空」不算异体：首单成功时已按设计清空购物车，真实客户端同键重发同一请求体时购物车已是空的，把空购物车判异体会误伤正常重放，因此明确规定购物车为空直接返回首单（边界说明：若请求显式指定的 `addressId` 在重放前已被删除，地址解析按既有契约先返回 400，不新建订单也不改首单）。
3. **失败不占幂等键**：库存不足、购物车为空、显式 `addressId` 非本人/不存在（在下单事务前即抛 400）等业务失败发生时，要么尚未进入订单事务，要么 `TransactionTemplate` 内的独立物理事务**整体回滚**（已扣库存、已删购物车行全部回滚恢复，`orders` 行不提交，`ORDER_CREATED` 通知也不发），幂等键在库中无记录，用户补货/调整数量/换地址后用**同一个键**重试即可正常下单。
4. **不同用户同键互不影响**：查询条件与唯一约束都带 `user_id`，两个用户用同一个 UUID 下单各自成功、各得一笔独立订单、各扣各库存、各发各的通知。

**唯一约束与并发兜底（不 500、不扣两次库存）**：4 参幂等入口本身不挂外层 `@Transactional`，而是用 `TransactionTemplate` 执行独立的物理事务（`CartService` 与库存扣减 `@Transactional(REQUIRED)` 都加入该事务），事务内对订单调用 `orderRepository.saveAndFlush(order)` 立即触发 `(user_id, idempotency_key)` 唯一约束校验，且 `ORDER_CREATED` 通知放在 `TransactionTemplate.execute` **返回（即数据库提交成功）之后**才发送——下单回滚不会残留通知。两个并发同键请求同时通过预查询进入事务时，数据库唯一索引串行化后只允许一笔提交；后到者在 `saveAndFlush` 处收到 `DataIntegrityViolationException`（其事务已被 Spring 整体回滚，**先前扣的库存与购物车删除一并回滚**），且 InnoDB 唯一索引插入冲突在持锁方提交后才报错，因此随后重查 `(userId, key)` 必能看到首单并幂等返回首单；极端查不到（如对方异常回滚或主键之外其他约束冲突）则返回 **409**「相同幂等键的请求正在处理中，请稍后重试」供客户端安全重试，绝不抛 500、绝不产生两单。纯 Mockito 旧单测仍走 5/6 参构造器（`createTxTemplate` 为 null 时同步直跑、原 3 参 `@Transactional` 方法与 `orderRepository.save` 调用保持不变），原 130 个测试无需改动。

**前端配合（`CartView.vue` + `api/client.ts`）**：`api.createOrder(cartToken, addressId, idempotencyKey?)` 在传入键时带 `Idempotency-Key` 请求头。结算页（购物车页）组件实例创建时生成 UUID v4 键（优先 `crypto.randomUUID()`，非安全上下文回退 RFC4122 v4 随机模板，保证在 `http://` 局域网访问等非 HTTPS 场景也能生成合法 UUID）；提交按钮原有 `submitting` 禁用保留并加函数入口防重入；**下单成功后立即生成新键**再跳订单详情，下一次结算必用新键；**下单失败保留同一键**（失败 toast 展示后端人话 message），用户重试继续带同键——若首次是库存不足失败则服务端未占键可重新成交，若首次其实已在网络超时前提交成功则服务端幂等返回首单而不重复建单。

### 相关推荐契约（排序 / reason / 评分真实性）

**接口与参数**：`GET /api/books/{id}/related?limit=` 公开（`CatalogController` 无 `@RequireAuth`，与 `GET /api/books/{id}` 同口径）。`limit` 在 `CatalogService` 用 `String` 接参校验：不传（`null`）默认 6；传入值去空白后必须全为数字且解析为 1~12 的整数，`0`、负数、大于 12、`abc`、`1.5`、超长溢出数字、空串一律 `BusinessException.badRequest` 返回 **400**「limit 必须是 1–12 之间的整数（不传默认 6），请检查后重试」，不依赖 Spring 类型转换报错、绝不 500。先 `requireBook(id)` 定位目标书，不存在返回 **404**「这本书不存在或已下架」。

**数据库层候选池（不拉全表）**：三个来源各以 `PageRequest.of(0, 50)` 在数据库层 `setMaxResults` 限流：
1. **同作者池**：`findByAuthorAndIdNotOrderByNameAscIdAsc`（`author = 本书作者 AND id <> 本书id`，按 `name, id` 稳定排序）；
2. **同分类池**：`findByCategory_IdAndIdNotOrderByNameAscIdAsc`（目标 `categoryId` 非 null 时查询，排除自身，按 `name, id` 稳定排序）；
3. **热门补齐池**：原生 SQL `book LEFT JOIN book_review` 按 `book_id` 聚合，排除自身后 `ORDER BY case when avg(r.rating) is null then 1 else 0 end asc, avg(r.rating) desc, count(r.id) desc, b.name asc, b.id asc`（不用 `NULLS LAST` 关键字以兼容 MySQL 8 与 H2），由数据库先取口碑最好的前 50 本再参与合并。

三池用 `LinkedHashMap` 按 id 合并去重并再次剔除自身（候选总量 ≤150 本，外加同作者/同分类池内的高分同分类书不会因只取热门补齐池而漏掉同分类候选）。

**排序与 `reason` 枚举口径**：
- 先按推荐理由档位排序：`SAME_AUTHOR`（目标与候选 `author` 相同，**无论分类是否相同**；同作者且同分类也归此档）> `SAME_CATEGORY`（非同作者但 `categoryId` 相同且非空）> `POPULAR`（其余补齐项）。档位与 `reason` 一一对应，因此同分类候选绝不会排到 `POPULAR` 补齐项之后，补齐项也绝不冒充同分类。
- 同档位内排序：`averageRating` 降序（`Comparator.nullsLast`，无评价 `null` 严格排在所有有分书之后）→ `reviewCount` 降序 → `name` 升序 → `id` 升序，保证结果可复现。
- 返回项 `RelatedBookDto` 扁平包含 `BookDto` 全部现有字段（`id/name/author/price/image/description/categoryId/categoryName/stock/averageRating/reviewCount`）加 `reason`，不改动 `BookDto` 原 record（避免列表/详情/收藏等旧接口多出 `reason` 字段）。

**评分与库存真实性、无 N+1**：候选合并去重后整批交给现有 `CatalogService.toDtos` 一次调用 `BookReviewRepository.aggregateByBookIds`（`GROUP BY book_id` 的 `AVG`/`COUNT`）回填，再按 `BookRatings.roundOneDecimal` 保留一位小数（HALF_UP）；**无评价图书 `averageRating=null`、`reviewCount=0`**，绝不拿 0 分或默认 5 分参与展示。库存直接取 `book.stock` 三态（null 未知 / 0 缺货 / >0 在售），不缓存、不编造；不改表结构，无需数据库迁移。

**前端与测试**：详情页 `BookDetailView.vue` 底部新增「相关推荐」区，复用现有 `card-surface` / `BookCover` / `RatingBadge` / `StockBadge` 与 `formatPrice`，卡片左上角与封面同层显示人话小标签（`SAME_AUTHOR`→「同作者」、`SAME_CATEGORY`→「同分类」、`POPULAR`→「热门推荐」）。点击卡片跳 `/books/{id}`，`watch(() => route.params.id)` 同时触发详情与相关推荐重新拉取，`<ReviewSection :key="book.id" :book-id="book.id">` 随新 `book.id` 重新挂载并拉取评价，并用请求序号忽略过期响应防快切竞态；有骨架屏加载态、`related=[]` 友好空状态（全店仅一本书时）、失败内联人话提示 + 重试按钮（不白屏、不影响当前书详情）。`api/types.ts` 增 `RelatedBookReason`/`RelatedBook`，`api/client.ts` 增 `api.relatedBooks(id, limit = 6)`。测试 `BookRelatedApiTest`（真实 H2 + MockMvc，6 个用例，自建 UUID 分类/作者/图书/评价行并 `@AfterEach` 清理，不碰 demo 数据）覆盖：同分类在前且排除自身、`POPULAR` 如实标注不冒充同分类、同作者跨分类无评价也加权排五星同分类之前且同作者同分类归 `SAME_AUTHOR`、无评价 `averageRating=null` 排在有分之后且组内按真实平均分排序、默认 limit=6 与 1/4/12 生效、非法 limit（含 0/-1/13/非数字/小数/空串/溢出）全 400 人话、图书不存在 404 人话、未带令牌公开 200。

### 旧 JSP 退役路线

1. **当前阶段（并行）**：`BookStore/` 原样保留，CI 仍执行 JDK 8 + GBK 编译与旧测试；新功能只在 `backend/` + `frontend/` 开发。
2. **灰度切换**：将 Nginx / 网关流量切到新后端单端口（或 `/api` 代理），旧 Tomcat 仅在内网保留回滚入口；旧库执行 `sql/migration-2026-12-28-stock-cart.sql`、`sql/migration-2026-12-28-session-faq.sql`、`sql/migration-2026-12-28-admin-audit.sql`、`sql/migration-2026-12-28-login-throttle.sql`、`sql/migration-2026-12-28-favorites.sql`、`sql/migration-2026-12-28-reviews.sql`、`sql/migration-2026-12-28-addresses.sql`、`sql/migration-2026-12-28-order-status.sql`、`sql/migration-2026-12-28-notifications.sql` 、`sql/migration-2026-12-28-order-idempotency.sql` 与 `sql/migration-2026-12-29-stock-alert.sql` 后与新库共用（`stock_alert_subscription` 同样被旧代码忽略），旧代码忽略新增的 `book.stock` 列、`orders.status` 与流转时间戳、订单收货快照三列、`orders.idempotency_key` 与 `cart_item` / `auth_session` / `faq` / `admin_audit_log` / `login_attempt` / `user_favorite` / `book_review` / `user_address` / `user_notification` 表，无需数据迁移（注意旧代码只读 `state` 布尔列，已同步维护）。
3. **下线条件**：新架构覆盖全部运营功能、购物车落库与会话持久化均落地、**后台鉴权已落地且后台操作审计日志已落地并验证通过**（`admin_audit_log` + 只读查询 + 审计测试）后，停止部署旧 WAR，将 `BookStore/` 归档或删除，并移除 CI 中的 legacy job（其余下线条件不变）。
4. **兼容提示**：旧后台原先无登录鉴权，切勿公网暴露 `BookStore/`；新后台必须配置 `BOOKSTORE_ADMIN_USERS`。

## 图书免费试读前 10% 契约（口径 / 表结构 / 接口 / 演示试读标注）

### 1. 公开试读 10% 严格口径（代码与文档同源，唯一实现 `BookPreviewCalculator`）
公开接口与知识库检索共用 `BookPreviewCalculator.compute(List<SourceChapter>)` 纯函数计算，口径如下（代码 Javadoc 同步声明）：

1. **字数定义**：按 Java 字符数 `content.length()` 计（含标点与换行，中文一字算 1，不换算词数），种子落库的 `char_count` 在 Java 侧取 `content.length()`、SQL 脚本中用 `CHAR_LENGTH(content)` 计算；计算前先把全部试读章节按 `chapter_no` 升序排列（相同章序由 id 升序兜底）。
2. **总字数与公开上限**：
   - `totalChars = Σ 各章完整正文字数`；
   - **`previewLimitChars = floor(totalChars × 10%) = totalChars / 10`**（向下取整，确保累计返回正文字数严格 `≤ totalChars × 10%`，绝不多给）。
   - **不设「强制保留第一章全文」的兜底例外**：若第一章本身就超过 10% 上限，也只返回它的前 `previewLimitChars` 个字并标 `truncated=true`，绝不越过总上限；若 `totalChars < 10` 导致整除后 `previewLimitChars == 0`，按「无可公开试读」处理：`hasPreview=false, chapters=[]`。
3. **逐章顺序消耗额度**（剩余额度 `remaining` 初始为 `previewLimitChars`）：
   - `remaining > 0` 且本章非空：`take = min(本章完整字数, remaining)`，`content = full.substring(0, take)`；若 `take == full.length()` 则 `readable=true, truncated=false`（完整可读）；若跨界截断则 `readable=true, truncated=true`（正文末尾即止，购买卡提示解锁完整章）；`remaining -= take`。
   - 额度耗尽后（`remaining == 0`）的所有章节：**目录保留章序与标题**，但 **`content=""`、`readable=false`、`truncated=false`**，前端标「购买后解锁」。公开 JSON 从服务端源头就不含上限外正文——不是「前端隐藏」，而是后端根本不返回。
4. **字段语义区分**：`chapters[].charCount` 是该章**完整篇幅元数据**（与 `totalChars` 口径一致，用于展示「本章共 N 字」），`content.length()` 才是本次实际下发的安全正文字数；任何展示、检索、AI grounding 都只用 `content` 拼接正文。前端阅读抽屉的进度条「已读 / 上限」按当前已读安全章节累计字数（不超过 `previewLimitChars`）除以 `previewLimitChars` 计算。
5. **空态与 404 不编造**：图书 id 不存在（或已删除）→ HTTP **404** 人话「图书不存在或已下架」；图书存在但没有试读章节行、或总字数不足 10 → HTTP 200 `hasPreview=false, totalChapters=<实际行数或0>, chapters=[]`，前端显示「这本书暂未开放试读内容」人话空态，绝不拼凑假章节。

**演算示例**：某书维护 3 章正文，长度分别为 40、300、300 字（含锁定章第 3 章尾部的专有句子）。
- `totalChars = 640`，`previewLimitChars = 64`。
- 第 1 章（40 字）完整返回：`readable=true, truncated=false`，消耗后 `remaining=24`。
- 第 2 章（300 字）跨界截断：返回 `substring(0, 24)` 共 24 字，`readable=true, truncated=true`，`remaining=0`。
- 第 3 章：仅返回标题，`content=""`、`readable=false`（「购买后解锁」）。
- 三章下发 `content` 长度之和 `40 + 24 + 0 = 64`，严格等于上限；响应体任意位置（含 JSON 转义后的字符串）都找不到第 3 章独有尾句。

### 2. 数据表 `book_preview_chapter`（第 16 张表）与删书级联
- 列：`id varchar(40) PK`、`book_id varchar(40) NOT NULL`（真实外键 `book_preview_chapter_book_FK` 引用 `book(id)`，**`ON DELETE CASCADE`**，实体配 `@OnDelete(action = OnDeleteAction.CASCADE)`：删书自动清理试读行，既不改 `AdminService` 删书流程也不留孤儿数据）、`chapter_no int NOT NULL`、`title varchar(200) NOT NULL`、`content mediumtext NOT NULL`（JPA `length=20000` 业务上限）、`char_count int NOT NULL`、`created_at / updated_at datetime NOT NULL`。
- 约束与索引：唯一约束 `book_preview_chapter_book_no_UQ (book_id, chapter_no)` 在数据库层兜底同书章序唯一（防并发重复创建），普通索引 `book_preview_chapter_book_idx (book_id)` 加速按书查章。
- 建表与迁移：`sql/bookstore.sql` 已含第 16 张表；旧库执行 `sql/migration-2026-12-29-book-preview.sql`（`CREATE TABLE IF NOT EXISTS`，约束与索引写在建表语句内，**幂等可重复执行**，脚本本身只建表不灌演示正文）；H2 profile 靠实体 `ddl-auto: create-drop` 自动建表。
- Repository 查询全部走 `book.id` / `chapterNo` 参数绑定：`findByBook_IdOrderByChapterNoAscIdAsc`、`existsByBook_IdAndChapterNo(AndIdNot)`、`findByIdAndBook_Id`、`findSourceRowsByBookIds`（JPQL `Object[]` 投影 `[bookId, chapterNo, title, content]`，不触发懒加载 `BookEntity`）等。

### 3. 后台 CRUD、鉴权与审计口径
- **控制器**：`AdminPreviewController`（`/api/admin/books/{id}/preview-chapters`）**类级与方法级双标 `@RequireAdmin`**——未登录 401「请先登录管理员账号」、已登录非管理员 403「没有后台管理权限」。`AdminKnowledgeController`（`/api/admin/knowledge/overview`）同样类级+方法级双标 `@RequireAdmin`。公开接口 `BookPreviewController` 不加鉴权注解，匿名读者可直接试读。
- **校验顺序与人话 message**：先查图书存在（不存在 404）→ `chapterNo >= 1`（否则 400「章序必须是大于等于 1 的整数」）→ `title` trim 非空且 `≤200`（400「请输入章节标题」/「章节标题不能超过 200 个字」）→ `content` trim 非空且 `≤20000`（400「请输入章节正文」/「章节正文不能超过 20000 个字」）→ 章序唯一性（新增查 `existsByBook_IdAndChapterNo`，修改查 `existsByBook_IdAndChapterNoAndIdNot`，命中抛 **409**「第 N 章试读章节已存在，请更换章序或直接编辑原章节」/「…再保存」；并发下撞唯一约束 `DataIntegrityViolationException` 也翻译为同文案 **409**，绝不 500）。
- **归属隔离**：`PUT` / `DELETE` 用 `findByIdAndBook_Id(chapterId, bookId)` 定位，跨书路径里的 `{chapterId}` 与路径 `{id}` 不一致或章节已删 → 统一 404「试读章节不存在或不属于这本书」，不会误改别书的章节。
- **审计**：控制器在 Service 事务方法**成功返回后**调用 `AdminAuditService.record`：`PREVIEW_CREATE` / `PREVIEW_UPDATE` / `PREVIEW_DELETE`，`targetType = "BOOK_PREVIEW"`，`targetId = 章节 id`，摘要含书名、章序、标题（创建时含字数），操作者取登录会话；400/401/403/404/409 失败分支不写审计，沿用审计独立事务失败只 warn 不拖垮业务的既有取舍。前端 `AUDIT_ACTION_LABELS` / `AUDIT_TARGET_LABELS` 与 `AUDIT_ACTION_OPTIONS` 已同步中文标签。

### 4. 演示试读种子与「绝不冒充原著」标注规则
- **规模与覆盖**：12 本演示书（`demo-book-01` ~ `demo-book-12`）每本 4 章，共 **48 条**演示试读章节，固定主键 **`demo-preview-XX-YY`**（`XX` 为两位书序号 01–12，`YY` 为两位章序 01–04）。
- **内容性质**：全部内容都是基于各书公开简介改写的**导读、看点拆解、阅读方法与节奏建议**，**绝不照抄或伪造原著段落**。每章**标题都包含「演示试读」字样**（形如 `演示试读 · 核心看点：…`），且**每章正文都以 `【演示试读】` 开头**，正文内亦多次自然点明这是导读示例而非原著原文。缺货书（如 `demo-book-06`《三体》库存 0）与库存未知书（`demo-book-10`）照常提供试读——试读不受库存影响，购买卡则如实显示真实库存状态并禁用缺货购买按钮。
- **幂等策略**：
  - MySQL `sql/demo-seed.sql`：使用固定 id + `INSERT INTO book_preview_chapter (...) VALUES (...) ON DUPLICATE KEY UPDATE book_id=VALUES(book_id), chapter_no=VALUES(chapter_no), title=VALUES(title), content=VALUES(content), char_count=VALUES(char_count), updated_at=VALUES(updated_at)`，重复执行不重复插入；`char_count` 由 SQL `CHAR_LENGTH('正文')` 与写入正文同源计算。
  - H2 `backend/src/main/resources/db/h2/data.sql`：同样 48 条固定 id 的 `MERGE INTO book_preview_chapter (...) KEY(id) VALUES (...)`，与 `demo-seed.sql` 标题/正文一致，应用启动自动幂等写入。
  - `sql/demo-cleanup.sql`：先删 `demo-%` 前缀的试读行再清理演示书与关联数据，避免外键约束阻塞清理。
- **前台明示**：详情页目录与试读区对含「演示试读」标识的内容显示醒目的「演示导读内容（非原著原文）」说明条；阅读抽屉（`PreviewDrawer`）头部显示「演示试读内容」徽标并在正文上方展示冷青蓝提示横幅，确保读者一眼知道这是演示导读而非原书正文。

### 5. 前端详情页试读体验（三入口 + 阅读抽屉 + 移动固定栏）
- **三入口**：① 左侧封面画廊下方的冷青蓝长条「免费试读前10%」（无公开试读时不显示，改显人话提示或禁用）；② 中间购买区描边按钮「试读」（`btn-preview`）；③ 下方吸顶 Tab「目录与试读」里的章节目录（每章右侧明确标 `试读` 或 `购买后解锁`）。
- **阅读抽屉 `PreviewDrawer.vue`**（`<Teleport to="body">` 挂到 body，避免祖先 transform 影响 `fixed` 定位；ESC / 点遮罩关闭、打开时锁 body 滚动）：
  - 顶栏显示「免费试读前10%」、`已读 N / 上限 M 字` 进度条；左侧目录（移动端横排/置顶）展示全部章节标题与 `试读` / `购买后解锁` 标签；正文区锁定章只显示锁图标与「本章节购买后解锁」提示（不渲染任何正文）。
  - 读到跨界截断章、锁定章或最后一章可读章时，抽屉内出现**真实购买卡**：真实价格（红色 `¥price`）、真实库存文案，`加入购物车` 与 `立即购买` 复用 `useCartStore.add(book.id, 1)` 与跳购物车结算逻辑；**`stock === 0` 缺货时两个购买按钮均禁用**，`stock === null` 如实标注库存未知。
- **移动端固定底栏**：详情页底部固定 `试读 | 加入购物车 | 立即购买`（仅 `lg:hidden`），主内容与页脚底部预留 padding 不被遮挡；右下角 AI 聊天悬浮按钮在详情页路径下自动上移到 `bottom-20`（桌面恢复 `bottom-5`），避免与移动底栏重叠。
- **书卡「可试读」标签**：Pinia `stores/preview.ts` 在应用启动时一次性拉取 `/api/books/previewable-ids` 缓存为 `Set`（并发调用合并同一 Promise，后台增删改试读后调 `refresh()` 立即同步），`BookCard` 只在集合命中时显示冷青蓝 `可试读` 标签与封面角标，绝不「没有试读也挂标签」，也避免了逐卡请求详情的 N+1。

## 知识库维护与试读纳入检索契约

### 1. 后台「知识库」维护页签（`AdminView.vue` → `tabs` 新增 `knowledge`）
切到「知识库」页签时通过 `watch(tab)` 自动加载概览与试读候选书（互不阻塞），包含四个区块：
1. **概览统计**：调用 `GET /api/admin/knowledge/overview`，以白卡网格展示书目数、分类数、FAQ 总数（附「启用中 N 条」）、试读章节数（附覆盖图书数）、近 30 天零结果去重词数，并列出 Top 10 零结果搜索词胶囊（点击胶囊直接把该词送入下方检索测试框）；接口失败独立显示错误条 + 重试按钮，不影响其它后台页签。
2. **检索测试框**：输入关键词调用现有公开接口 `GET /api/kb/search?q=<词>&limit=10`（与读者端 AI 助手完全同一检索源），展示接口返回的真实 `message` 以及三栏命中结果：**命中图书**（书名链接跳详情、真实价格、真实 `StockBadge`）、**命中常见问题**（Q/A 折叠展示）、**命中试读章节**（`来源 preview · 前10%` 冷青蓝标签、书名与第 N 章标题、安全 `snippet`；若仅标题命中无安全正文则如实说明「仅标题命中（该章正文不在公开试读上限内，不返回正文）」）。
3. **FAQ 管理入口保留**：原「FAQ 管理」页签的增删改查/启停逻辑一行未删；知识库页签内提供「前往 FAQ 管理 →」按钮直接 `tab = 'faqs'` 切换。
4. **试读章节维护**：支持按书名/作者关键词调用 `api.books({ q, size: 50 })` 搜索候选图书（或下拉选择，选中变化自动重拉章节列表并建议下一个未占用章序 `max+1`），左侧表单完成新增/编辑（前端预校验章序整数 ≥1、标题非空 ≤200、正文非空 ≤20000 并实时显示字数，后端仍为最终准绳），右侧列表展示每章完整字数、正文摘要与编辑/删除（删除带 `window.confirm` 二次确认，删除中防重）。任何增删改成功后自动刷新章节列表、知识库概览统计，并调用 `previewStore.refresh()` 让首页/分类页书卡的「可试读」徽标立即同步；409 章序冲突等错误通过 toast 原样展示后端人话 `message` 且保留已输入内容。

### 2. `GET /api/admin/knowledge/overview` 聚合查询与无 N+1 保证
`KnowledgeOverviewService.getOverview()` 在只读事务内只执行 **7 条聚合/TopN 查询**（无任何按书或按 FAQ 循环查询）：
- `bookRepository.count()` → `bookCount`；`categoryRepository.count()` → `categoryCount`；
- `faqRepository.count()` → `faqCount`；`faqRepository.countByEnabledTrue()` → `enabledFaqCount`；
- `previewRepository.count()` → `previewChapterCount`；`previewRepository.countDistinctBookIds()`（`count(distinct p.book.id)`）→ `previewCoveredBookCount`；
- `searchLogRepository.countDistinctZeroResultKeywords(since)`（`select count(distinct s.keyword) ... where s.resultCount = 0 and s.createdAt >= :since`，窗口固定近 30 天 `LocalDateTime.now(clock).minusDays(30)`）→ `zeroResultKeywordCount`；外加复用 `SearchLogService.zeroResultKeywords("30", "10")` 一次数据库层 `GROUP BY` + `Pageable` Top 10 查询返回 `zeroResultKeywords`（供前端展示高频词）。

### 3. 试读纳入 `KnowledgeSearchService` 检索且「绝不泄露上限外正文」的实现
- **响应与兼容**：`KbSearchResponse` 规范构造器新增第 5 个字段 `previews: List<PreviewHit>`（`PreviewHit` 字段为 `source, bookId, bookName, chapterNo, chapterTitle, snippet, previewPercent, score`，`source` 固定 `"preview"`，`previewPercent` 固定 `10`），同时保留 **4 参旧构造器**（自动补 `previews=[]`）并在紧凑构造器里把 `null` 归一化为 `List.of()`，Jackson 序列化稳定输出 `previews` 数组。
- **候选预筛与「打分只用安全正文」的两阶段隔离（防泄露核心）**：
  1. **预筛只圈 bookId**：对每个检索词用 `findCandidateBookIds`（`lower(title) like :pattern escape '!'` 或 `lower(content) like :pattern escape '!'`）在数据库层以 `PageRequest.of(0, 30)` 最多圈出 30 个候选 `bookId`。这一步**只取 `p.book.id`**，SQL 匹配到的正文原文绝不进入内存打分或返回。
  2. **批量取行 + 统一截断**：候选非空时，用 `findSourceRowsByBookIds` **一次** JPQL `Object[]` 投影批量取出这些书的 `[bookId, chapterNo, title, content]` 源行，用 `bookRepository.findAllById(candidateIds)` **一次**批量取图书名称（不触碰懒加载代理、无逐书查询），按书分组后逐本调用 `BookPreviewCalculator.compute(...)` 算出公开 10% 截断结果（顺带过滤 `!preview.hasPreview()` 的书）。
  3. **打分与摘要只读 `ComputedChapter`**：标题命中加 `+4` 分（标题本身就是公开目录信息），**`ComputedChapter.content()`（已截断的安全正文）** 命中加 `+2` 分；锁定章的 `ComputedChapter.content()` 是空串 `""`，因此即使用户搜索的关键词只出现在第 3 章锁定正文里，得分也只会是 `0`（不进入 `score > 0` 结果集），`snippet` 也绝不从原始全文生成——`safeSnippet(content, terms)` 对空 `content` 直接返回 `""`，非空时只在 `content` 内定位关键词截取约 80 字窗口。
  4. **排序与限额**：按 `score` 降序 → `bookId` 升序 → `chapterNo` 升序稳定排序后 `.limit(limit)` 截断。
- **向后兼容旧单测**：保留 `KnowledgeSearchService` **2 参构造器**（内部委托给 3 参 `@Autowired` 构造器并把 `previewRepository` 置 `null`，此时 `searchPreviews` 直接返回空列表），因此既有 `KnowledgeSearchServiceTest` 等 Mockito 单测的构造与打分断言完全不受影响。无试读命中时 `message` 保持原有「找到 X 本相关图书、Y 条常见问题。」/「没有找到...」文案逐字不变；有试读命中时 `message` 变为「找到 X 本相关图书、Y 条常见问题、Z 处试读章节（可免费试读前10%）。」。

### 4. AI 回答纳入试读提示且不编造
- `AiChatService.chat` 把 `hits.previews()`（非空安全列表）贯穿到 `rag`、本地知识库回答与异常降级三个 `ChatResponse` 分支；`ChatResponse` 规范 record 增加第 7 个组件 `previews` 并保留 6 参重载构造器兼容旧调用。
- **零命中判定**：仅当 `books.isEmpty() && faqs.isEmpty() && previews.isEmpty()` 三者同时为空才算知识库零命中，走原有「没找到」+ 真实 `recommendations`（店内图书推荐）分支；只有试读命中而书名/FAQ 未命中时不算零命中，`recommendations` 为空，避免把推荐书冒充搜索命中。
- **本地知识库模式文案**（默认未配置 `ALI-KEY` 等密钥）：在原有「相关图书 / 常见问题」之后追加「相关试读章节：」段，每行形如 `- 《书名》第 N 章「章节标题」可免费试读前10%，到该书详情页点击「试读」即可阅读。`——**只引用书名、公开章名与固定 10% 提示，不把 snippet 拼进回答正文**，从而既不会泄露截断边界附近的语境，也不含 `未调用大模型/大模型/兜底/retrieval-fallback/null/API/Key/RAG/rag` 任何禁用词，结尾仍严格以 `以上来自本店书目与常见问题，价格和库存以图书页面为准。` 收束。
- **配置 Key 的模型模式**：发给模型的 grounding JSON 新增 `"previews"`（其内同样只有截断后的 `title` 与不超限的 `snippet`），`SYSTEM_PROMPT` 增加规则：`previews` 仅含全书试读内容前 10% 的公开部分，可提示读者「可免费试读前10%」，但严禁推测、复述或编造未解锁的后续试读内容。
- **前端 `ChatWidget.vue`**：回答下方新增「相关试读章节（可免费试读前10%）」卡片组（冷青蓝描边与标签、书名、第 N 章标题、安全 `snippet`），点击跳 `/books/{bookId}` 并收起聊天窗；头部副标题与底部状态标签在知识库模式下显示「知识库模式 · 只查本店书目、FAQ 与试读」，价格显示为京东红文字。

### 5. 自然语言问法理解与试读 FAQ（不加依赖、不改接口）
- **支持自然语言整句提问**：如「三体可以试读吗」可同时命中《三体》书目、公开试读章节与试读 FAQ，「请问怎么退货」可命中退换 FAQ，「三体能试看吗」在无 Key 知识库模式下给出真实书目与「可免费试读前10%」试读引导；无意义查询仍返回零结果与原有人话提示。`KbSearchResponse` 结构、`/api/kb/search` 与 `/api/ai/chat` 路径/参数均不变，`AiChatService` 无 Key 不外呼口径不变（复用既有试读引导与 FAQ 原文引用）。
- **确定性派生词规则（`KnowledgeSearchService.deriveTerms`）**：先保留 `splitTerms` 原始切词（分隔符补 `？?！!` 与全角空格），再对每个原始词按最长优先多轮（上限 8 轮）剥离疑问套话（请问/可以/有没有/能/吗/的书/多少钱/怎么 等固定表）；剥离串长度 ≥2 时加入派生，并继续按固定意图词（试读/试看/预览/退货/换货/运费/发货/库存/价格/推荐/订单/注册/登录/密码）切出意图词本身与前后长度 ≥2 的片段。同义词只补一组：原句含「试看/预览/免费看」时补「试读」（「邮费」不另补，FAQ 关键词已含且双向子串匹配可命中）。单字派生词一律不加，去重且顺序稳定；总词数上限 12，超限只截断派生部分、原始词一个不删，书名含「能/吗」等字时原始词仍保底参与检索，打分仍按原 `score` 口径。
- **试读 FAQ 种子 `demo-faq-08`**：问题「可以试读吗？怎么试读？」，关键词 `试读,试看,预览,免费看,前10%`，`sort_order=8`、`enabled=true`，如实说明详情页「试读」/「目录与试读」入口、全书试读章节总字数前 10% 免费上限、上限外目录可见正文购买后解锁、未维护试读时详情页如实提示；MySQL `demo-seed.sql` 与 H2 `data.sql` 同步，demo FAQ 总数为 **8 条**。

## 旧视觉设计档案（「墨石冷灰编辑风」，已被下方电商风准则替代）

> **历史说明（2026-12-29 起被下方「电商风设计准则与色值」替代）**：本节记录上一版「墨石冷灰编辑风」的色卡与映射，仅作变更追溯保留。当前全站画布/白卡/主按钮/价格/选中态已切换为淘宝京东电商风（京东红 `#E1251B` 用于价格与主 CTA、冷青蓝 `#0E7C86` 用于试读，背景 `#F5F6F8`），**玻璃轮播 `HeroCarousel` 的 `.glass-*` 变量与 `BrandLogo` 双页 Logo 变量原样保留**。下文旧表中的墨黑按钮/墨字价格规则不再适用于新组件。

上一轮冷色配色说明：当时只做全站换冷色配色与样式令牌映射，不改任何业务逻辑、接口参数、文案口径与页面板块结构（首页轮播、搜索常驻栏等保留）。

灵感来源（Pinterest 调研已完成）：

- Minimalist Industrial Gray & Charcoal Palette（色卡原值 `#3C4449` / `#8D9295` / `#62676B` / `#CED3D6` / `#151618`）：https://jp.pinterest.com/pin/708754060184552311/
- Luxury Editorial（冷灰编辑排版与留白灵感）：https://jp.pinterest.com/pin/1147643917697738665/

### 色板与变量映射（`frontend/src/style.css` + `frontend/tailwind.config.js`）

色卡原始 CSS 变量全部以 **RGB 三元组**精确定义（不掺自创相近色），同时保留既有语义变量名作为模板映射层；Tailwind 颜色统一用 `rgb(var(--token) / <alpha-value>)` 映射，支持 `/90`、`/25` 等透明度修饰。

**色卡原始变量（14 个，值严格等于调研结论）**：

| 色卡变量 | RGB 三元组 | 精确 Hex | 定位 |
| --- | --- | --- | --- |
| `--bg` | `238 240 241` | `#EEF0F1` | 页面冷灰底 |
| `--card` | `248 249 249` | `#F8F9F9` | 卡片冷白 |
| `--surface-dark` | `21 22 24` | `#151618` | 深色段落 / 轮播深色底 |
| `--card-dark` | `30 33 36` | `#1E2124` | 深色模式面板 |
| `--primary` | `21 22 24` | `#151618` | 墨黑主色（按钮实底/选中态） |
| `--secondary` | `60 68 73` | `#3C4449` | 次级炭灰（主按钮 hover、标签字） |
| `--muted` | `98 103 107` | `#62676B` | 次级文字（浅色） |
| `--accent` | `141 146 149` | `#8D9295` | 冷银灰（星级/细线） |
| `--accent-silver` | `168 176 180` | `#A8B0B4` | 冷银（深色段眉题/细线/链接下划线/深底次级字） |
| `--mist` | `206 211 214` | `#CED3D6` | 雾灰（标签底、浅分割线） |
| `--text` | `21 22 24` | `#151618` | 正文墨黑 |
| `--text-secondary` | `98 103 107` | `#62676B` | 次级文字（浅色，不更浅） |
| `--text-on-dark` | `238 240 241` | `#EEF0F1` | 深底冷白字 |
| `--border` | `206 211 214`（浅色）/ `60 68 73`（深色 `#3C4449`） | `#CED3D6` / `#3C4449` | 浅底细分割线 / 深底细分割线 |

**既有语义令牌映射表（模板类名沿用，值全部来自上述色卡）**：

| 模板语义变量 | 浅色模式 RGB → Hex | 深色模式（`.dark`）RGB → Hex | 对应 Tailwind 类 | 用途 |
| --- | --- | --- | --- | --- |
| `--canvas`（=`--bg`） | `238 240 241` → `#EEF0F1` | `21 22 24` → `#151618` | `bg-canvas` | 全站页面画布、`.glass-nav` 88% 半透明导航底 |
| `--surface`（=`--card` / `--card-dark`） | `248 249 249` → `#F8F9F9` | `30 33 36` → `#1E2124` | `bg-surface` / `card-surface` | 书卡、表单卡、聊天气泡、后台面板、输入框底 |
| `--ink`（=`--text`） | `21 22 24` → `#151618` | `238 240 241` → `#EEF0F1` | `text-ink` | 正文、标题、价格加粗字 |
| `--muted` | `98 103 107` → `#62676B` | `168 176 180` → `#A8B0B4` | `text-muted` | 次级说明文字、表单标签、未选中胶囊字 |
| `--line` | `206 211 214` → `#CED3D6` | `60 68 73` → `#3C4449` | `border-line` | 全站 1px 细边框与分割线（无暖驼预混） |
| `--camel`（兼容旧类名，值已切冷灰） | `206 211 214` → `#CED3D6` | `60 68 73` → `#3C4449` | `bg-camel` / `border-camel`（均带透明度） | 历史提示浅底/分隔块兼容映射，渲染为雾灰/深冷灰 |
| `--primary` | `21 22 24` → `#151618` | `21 22 24` → `#151618` | `bg-primary` / `border-primary` | 主按钮实底、选中胶囊、页脚、高评分榜墨黑块 |
| `--primary-deep`（=`--secondary` 于浅色） | `60 68 73` → `#3C4449` | `30 33 36` → `#1E2124` | `bg-primary-deep` / `hover:bg-primary-deep` | 浅色主按钮 hover 精确 `#3C4449`；深底轮播玻璃控件衬底 |
| `secondary` 新增令牌（=`--secondary`） | `60 68 73` → `#3C4449` | `60 68 73` → `#3C4449` | `text-secondary` | 雾灰标签 `#3C4449` 字（配 `bg-mist` 对比度约 7.4:1） |
| `mist` 新增令牌（=`--mist`） | `206 211 214` → `#CED3D6` | `206 211 214` → `#CED3D6` | `bg-mist` / `border-mist` | 标签 `#CED3D6` 底、库存「在售」徽标底 |
| `--accent` | `141 146 149` → `#8D9295` | `141 146 149` → `#8D9295` | `text-accent` / `border-accent` | 冷银灰星级 SVG、评分徽标星图标、细描边与选中指示 |
| `accent-silver` 新增令牌（=`--accent-silver`） | `168 176 180` → `#A8B0B4` | `168 176 180` → `#A8B0B4` | `text-accent-silver` / `bg-accent-silver` | 轮播墨黑段冷银眉题、眉题细线与顶部细线、冷白选中条 |
| `--accent-muted` | `98 103 107` → `#62676B` | `168 176 180` → `#A8B0B4` | `text-accent-muted` | 链接与选中态、浅色眉题小字；深色切冷银 `#A8B0B4` |
| `--accent-soft` | `238 240 241` → `#EEF0F1` | `21 22 24` → `#151618` | `bg-accent-soft` | 内衬浅底（浅 `#EEF0F1` / 深 `#151618`），与 `text-accent-muted` 组合对比度均 >5:1 |
| `--on-primary`（=`--text-on-dark`） | `238 240 241` → `#EEF0F1` | `238 240 241` → `#EEF0F1` | `text-on-primary` / `bg-on-primary` | 墨黑实底上的冷白字、轮播主按钮冷白底（配 `text-primary` 墨黑字） |

### 旧版使用规则存档（已被下方「电商风设计准则与色值」覆盖，请以电商风章节为准）

1. **严禁暖色与大面积强调色底**：全站不得出现暖酒红、暖棕、米黄、驼色、黄铜金、琥珀或橙色系底色/文字/图标（这一条在新电商风中继续严格执行）。旧版强调色用冷银（`#8D9295` / `#A8B0B4`），新版改用受控的小面积京东红与试读冷青蓝。
2. **按钮与胶囊（新版规则）**：`.btn-primary` 浅色与深色均为京东红 `#E1251B` 实底 + 白字、hover `#C41E16`（深色不再反白底，保证主 CTA 识别一致）；新增 `.btn-preview`（冷青蓝 `#0E7C86` 描边 + 青蓝字，hover 浅青蓝底）与 `.btn-preview-solid`。`.btn-wine-line`（类名保留兼容模板）改为中性白底细灰边按钮、hover 京东红字；`.pill` 未选中白底灰边墨字，`.pill-active` 选中浅红底（`--jd-red-soft`）+ 红描边 + 红字。页脚 `AppFooter` 保持中性深色 `--primary`（`#1F2329`）不随主按钮变红，避免满屏红色。
3. **标签、链接与价格（新版规则）**：分类等真实标签用中性浅灰底（`bg-canvas`/`bg-mist`），试读标签用 `bg-preview-teal-soft text-preview-teal-text`；**价格统一 `text-jd-red-text` 加粗红字**（浅色 `#E1251B`，深色 `#FF6B5E` 保证深底可读），不使用划线原价、不做满减角标；选中态统一红色系。
4. **星级与状态徽标**：`StarRating.vue` 实心星与 `.rating-badge` 星形图标走 `--accent` = 冷银灰 `#8D9295`（非金色），空星为低透明冷灰。库存三态（`.stock-badge.in` 雾灰底炭灰字 / `.out` 细银边墨字 / `.unknown` 细线弱化字）、订单四态（`orderBadgeClass` 见上）、通知四类型图标、FAQ 启停开关与徽标、地址开关、低库存横幅、收藏心形与 toast 全部为低饱和冷灰体系，零暖黄暖棕底。
5. **封面占位**：`HeroCarousel.vue` 轮播底改用现有真实书封同图全幅模糊氛围底（叠冷灰 slate 渐变罩），无封面/加载失败回退 slate 冷灰蓝渐变 `#0F172A→#1E293B`，文案卡/箭头/指示点/书封卡共用 `.glass-surface` 玻璃三件套（不改动导航与全站配色）；`BookCover.vue` 无真实封面占位色板为 6 组仅由 `#151618` / `#1E2124` / `#3C4449` 组成的冷灰阶渐变（文字统一 `text-on-primary` 冷白 `#EEF0F1`），彻底去掉暖棕/酒红/彩色占位。真实封面图片不受限制，是页面唯一彩色来源。
6. **深色模式（`.dark`）**：画布 `#151618`、面板 `#1E2124`、正文与价格 `#EEF0F1`、次级字 `#A8B0B4`、细边框 `#3C4449`（`--line`）、骨架屏深冷灰微光；深底链接/选中/眉题小字为冷银 `#A8B0B4`；页脚与高评分榜维持墨黑 `#151618` + 冷白 `#EEF0F1` 不加暖色。`tailwind.config.js` 的 `soft`/`lift`/`glass` 阴影也已改为 `rgba(21, 22, 24, ...)` 中性冷黑微影。
7. **排版与可读性保留**：衬线标题栈 `font-display` 不变（不引外部字体 CDN），`.eyebrow` 保持 `text-[11px] tracking-[0.24em]` 宽字距眉题，`.dark-section-eyebrow` 为冷银 `#A8B0B4`；细边框弱阴影、小圆角（`rounded-lg`/`rounded-md`，`2xl`/`3xl` 收敛映射）全部保留。正文 `#151618` on `#EEF0F1` 对比度约 16:1、次级 `#62676B` on `#EEF0F1` 对比度约 5.3:1、深底 `#EEF0F1` on `#151618` 对比度约 16:1；移动端 `flex-wrap` / `min-w-0` / 自适应宽度保持不变，无横向溢出。

## 电商风设计准则与色值（淘宝 / 京东结构，当前全站生效）

> **2026-12-29 晚浩哥定版覆盖**：**不要红色配色**——全站去红，主色墨黑 `#151618`（价格大数字/主 CTA 胶囊/选中下划线）、强调钢蓝灰 `#3C5A6B`、试读冷青蓝 `#0E7C86`，错误提示深灰玻璃胶囊+文案不用红；令牌 `--brand/--brand-text/--brand-hover/--brand-soft/--on-brand`。**液态玻璃**（参考手机控制中心）：导航/搜索胶囊/购买区/试读抽屉/后台侧栏/聊天窗/toast 用大圆角磨砂透光+亮边内发光（`.liquid-glass/.liquid-capsule/.liquid-circle`），不套娃、backdrop 不支持回退实底。下方历史章节中的京东红规则已被本定版替代，仅作追溯。

> **设计规范入口：仓库根目录 [DESIGN.md](DESIGN.md)**（2026-12-29 去 AI 味轮新增，仿 VoltAgent/awesome-design-md 结构：frontmatter token + 正文规范 + Do/Don't + Known Gaps；借 Apple 留白层级、Stripe/Linear 克制组件的数值逻辑，不照抄品牌资产）。改 UI 前先读 DESIGN.md：删分割线乱框留白拉大、砍杂乱小字红绿标签留核心大数字、侧边栏折叠分组卡片对齐；禁紫色渐变/超大标题/满屏圆角卡/英文眉题/胶囊泛滥。本节色值与 DESIGN.md token 同步维护。**流动纹理渐变（2026-12-30 参考图定版）**：冷蓝青+墨黑缓慢流动大面（`FlowGradient.vue`，CSS 动画渐变网格+SVG 颗粒噪点，reduced-motion 静止）只落首页轮播背景与登录页两处大胆面，玻璃卡浮其上、黑胶囊按钮；不用红不用紫，其余页面克制，例外边界见 DESIGN.md。

本轮按淘宝 / 京东成熟电商范式重做前台视觉（保留液态玻璃首页轮播 `HeroCarousel` 与纸间双页 `BrandLogo`），Pinterest 参考调研**只借布局与信息层级原则、不照搬具体素材或促销字样**：

- Clonify 电商参考：https://www.pinterest.com/pin/1079034391964428868/
- Brieflane 电商参考：https://www.pinterest.com/pin/771663717436367433/

### 1. 色板（精确 Hex 与 CSS 变量）
全站颜色以 RGB 三元组 CSS 变量 + Tailwind `<alpha-value>` 令牌定义（`frontend/src/style.css` + `frontend/tailwind.config.js`）：

| 角色 | 浅色模式（Hex） | 深色模式 `.dark`（Hex） | Tailwind 类 / 变量 | 用途约束 |
| --- | --- | --- | --- | --- |
| 页面画布 | `#F5F6F8` | `#14161A` | `bg-canvas` / `--canvas` | 全站浅冷灰底，衬托白卡 |
| 卡片 / 表面 | `#FFFFFF` | `#1E2127` | `bg-surface` / `card-surface` / `--surface` | 书卡、购买区、抽屉、后台面板 |
| 主文字 / 墨色 | `#1F2329` | `#EEF0F3` | `text-ink` / `--ink` | 标题、正文、规格参数值 |
| 次级文字 | `#646A73`（`100 106 115`） | `#A5ABB4`（`165 171 180`） | `text-muted` | 作者、说明、辅助计数 |
| 边框 / 细线 | `#E5E7EB` | `#373C44`（`55 60 68`） | `border-line` / `--line` | 1px 细边框与分隔线 |
| 中性深主色 | `#1F2329` | `#14161A` | `--primary` / `bg-primary` | **只用于页脚等中性深色块**（`.btn-primary` 已独立指向红，不绑 `--primary`） |
| **京东红（实底/描边）** | `#E1251B`（`225 37 27`） | `#E1251B`（`225 37 27`） | `bg-jd-red` / `border-jd-red` / `--jd-red` | 主 CTA（加购、立即购买、搜索按钮）、选中描边、实底标签；实底按钮深浅色统一 `#E1251B` 保证白字对比度 |
| **京东红文字（可读色）** | `#E1251B`（`225 37 27`） | `#FF6B5E`（`255 107 94`） | `text-jd-red-text` / `--jd-red-text` | 价格大字、文字链接、红字标签（深色提亮防发暗） |
| 京东红 hover 深红 | `#C41E16`（`196 30 22`） | `#C41E16`（`196 30 22`） | `hover:bg-jd-red-dark` / `--jd-red-dark` | 红色实心按钮 hover |
| 京东红浅底 | `#FDECEA`（`253 236 234`） | `#3E1D1B`（`62 29 27`） | `bg-jd-red-soft` / `--jd-red-soft` | 选中胶囊浅底、真实标签浅底 |
| **试读冷青蓝（实底）** | `#0E7C86`（`14 124 134`） | `#0E7C86`（`14 124 134`） | `bg-preview-teal` / `border-preview-teal` / `--preview-teal` | 试读进度条、实底「可试读」角标、试读入口描边 |
| **试读冷青蓝文字** | `#0E7C86`（`14 124 134`） | `#5CD2DC`（`92 210 220`） | `text-preview-teal-text` / `--preview-teal-text` | 试读按钮文字、试读徽章字 |
| 试读冷青蓝浅底 | `#E6F5F6`（`230 245 246`） | `#183237`（`24 50 55`） | `bg-preview-teal-soft` / `--preview-teal-soft` | 试读徽章浅底、演示导读提示条、进度轨道 |

### 2. 比例、圆角、阴影与促销禁令（必须遵守）
1. **京东红占比约 5%，拒绝满屏红**：红只出现在四处——**价格数字**、**主行动按钮（主 CTA：加入购物车/立即购买/搜索按钮）**、**选中态（激活胶囊/页签/搜索框红描边）**、**真实小标签（如「可试读」之外的商品属性标签少量点缀）**。书籍封面本身已是彩色来源，榜单/专题/服务楼层全部使用白卡 + 局部小竖条红点缀，不使用大块红底；页脚保留中性深灰黑 `#1F2329`。
2. **试读专属色冷青蓝 `#0E7C86`**：所有试读相关识别（封面「可试读」角标、卡片与详情「可试读」标签、试读按钮、进度条、知识库试读命中标签）统一用冷青蓝，与京东红价格/购买按钮形成清晰视觉分工（免费试读 = 青蓝，购买决策 = 红）。
3. **底色与材质**：底 `#F5F6F8`、白卡 `#FFFFFF`、文字 `#1F2329`、边框 `#E5E7EB`；卡片内边距与楼层间距以 **12–16px**（`gap-3 sm:gap-4`、`p-3 sm:p-4`、`mt-6 sm:mt-8`）为基准；圆角 **8–12px**（`rounded-lg` = 8px、`rounded-xl` = 12px，大圆角胶囊仅用于分类胶囊/标签）；阴影统一弱阴影 `shadow-soft`（`card-surface` = `bg-surface border border-line rounded-xl shadow-soft`）。
4. **严禁暖色与旧墨石底色残留**：严禁米黄、暖棕、驼色、酒红暖调；`--camel` 旧兼容变量已映射为中性灰 `229 231 235`，模板里旧 `bg-camel` 不会再渲染暖色。新增代码不使用 `amber` / `orange` / `yellow` / `rose` / `brown` 等暖色 Tailwind 类。Logo 的冷灰蓝 `--logo-*` 与轮播 `.glass-*` 玻璃参数原样保留。
5. **绝不编造促销信息（真实性红线）**：**严禁出现 618、双 11 等活动字样、满减/立减文案、划线原价（`line-through` 虚构原价）、编造「销量 XX」或「已售 XX」**。没有真实字段就不展示：价格只显示数据库真实 `price`（不附 `<del>` 划线价），标签只显示真实 `categoryName`、真实库存三态（`StockBadge`）和真实存在的试读（`可试读`），评分与评价条数只显示后端真实 `averageRating`（无评价显示「暂无评分」，不画假五星）与 `reviewCount`。服务说明只写已实现的功能（免费试读前10%、知识库荐书、收藏、站内通知、地址簿），不写包邮/运费承诺/退换期限。
6. **字体**：标题与正文回到清晰的无衬线电商字体栈（`sans-serif`），商品卡片标题 2 行截断（`line-clamp-2`），价格数字放大加粗（`text-jd-red-text font-bold`）形成一眼可扫的货价信息层级，不再用大面积衬线文学标题与宽字距英文眉题占据首屏（后台与页脚保留既有组件结构兼容）。

### 3. 页面结构落地对照
- **顶部导航 `AppNav.vue`**：固定 `h-16` 白底细线导航（`fixed top-0`），左 Logo + 中文店名；中间大号搜索框（`border-2 border-jd-red` 红描边 + 京东红实心「搜索」按钮，桌面与移动端搜索框均保留原有防抖联想、键盘上下/Enter/Esc 逻辑与唯一 `id`），右侧购物车入口带红色未读数量角标 + 主题切换 + 通知铃铛 + 用户菜单。
- **首页 `HomeView.vue`**：从上到下依次为 **类目胶囊横排（含真实分类计数）→ 玻璃轮播（保留）→ 常驻搜索条（红描边）→ 核心商品流 `#catalog`** → 高评分榜（白卡）→ 热门书单横滑 → 分类精选 → 真实服务说明。商品流桌面 `grid-cols-2 md:grid-cols-4 lg:grid-cols-5 xl:grid-cols-6 gap-3 sm:gap-4`（移动 2 列、平板 4 列、桌面 5–6 列），每页 `size=24`（在后端 1~50 钳制范围内）。书卡 `BookCard.vue` 为紧凑白卡：封面（左上青蓝「可试读」仅在有试读时出现 + 右上收藏心形）→ 两行截断标题 → 真实评分/评价数（或「暂无评分」）→ 真实分类标签与「可试读」青蓝标签 → 大红价格与真实库存徽标 → 整宽红实心加购按钮（`stock === 0` 禁用）。URL 带 `q` 或 `categoryId` 的筛选视图仍隐藏发现楼层、保留顶部紧凑搜索与筛选工具栏，原有 URL 同步筛选逻辑不变。
- **分类页 `CategoryView.vue`**：白卡分类标题头 + 分类胶囊 + 工具栏，商品流 `grid-cols-2 md:grid-cols-4 lg:grid-cols-5 gap-3 sm:gap-4`（移动 2 列），每页 `size=20`。
- **详情页 `BookDetailView.vue`**（桌面 `lg:grid-cols-12` 三栏）：
  - 左 `lg:col-span-3`：封面画廊卡（大图 + 封面/试读两个缩略切换，试读缩略图点选后左侧展示 10% 试读导引卡；下方冷青蓝「免费试读前10%」入口条）。
  - 中 `lg:col-span-6`：购买区（分类/可试读/演示导读标签、标题、作者、真实评分徽标与库存徽标、浅灰底价格面板红色大价格（无划线价）、简介、按真实库存限幅的数量步进器、青蓝描边「试读」+ 红实心「加入购物车」+ 红实心「立即购买」+ 缺货时的「到货提醒我 / 已订阅到货提醒（点击取消）」+ 收藏按钮、4 条真实功能服务说明）。
  - 右 `lg:col-span-3`：「同类推荐」侧栏（复用 `relatedBooks` 接口前 4 项，展示封面、书名、推荐理由/作者、红价，独立加载/失败重试/空态）。
  - 下方吸顶 Tab 栏（`sticky top-16`）：`商品详情 | 目录与试读 | 规格参数 | 评价 | 相关推荐`，点击平滑滚动到对应锚点区（`scroll-mt-*` 避开固定导航与吸顶栏），其中「目录与试读」承载完整目录、`试读` / `购买后解锁` 标记与试读抽屉入口；「规格参数」**只展示真实字段**（商品名称、作者、所属分类、商品价格、库存状态、读者评分、评价条数、商品编号 `book.id`——**没有 ISBN 字段就绝不编 ISBN**）；「评价」区仍内嵌原 `<ReviewSection :key="book.id" :book-id="book.id">` 完整功能。
  - 移动端底部固定栏 `试读 | 加入购物车 | 立即购买`（`lg:hidden`），购买按钮缺货禁用。
- **深色模式可读性**：`.dark` 独立提供画布 `#14161A`、表面 `#1E2127`、正文 `#EEF0F3`、边框 `#373C44`（`55 60 68`），并用独立的 `--jd-red-text`（`#FF6B5E`）与 `--preview-teal-text`（`#5CD2DC`）承担文字色，避免把实底按钮变量调亮后导致白字看不清；`.dark .btn-primary` 与 `.dark .btn-preview` 显式覆盖确保深色下红 CTA 白字、青蓝按钮高对比可读。



品牌 LOGO 由浩哥点名方向设计，Pinterest 调研首选概念「纸间双页」；只借鉴参考案例的开本负空间与单字母结构原则，不照抄造型。可复用组件为 `frontend/src/components/BrandLogo.vue`，favicon 实心版为 `frontend/public/favicon.svg`。

参考 Pin（仅借原则）：

- Retale 开本双页负空间灵感：https://jp.pinterest.com/pin/232779874477999297/
- B 字母双页结构灵感：https://jp.pinterest.com/pin/1148910555085179294/

### 1. 概念与几何规格

- **概念**：展开书页的开本双页，中央间隙负空间即「间」；外轮廓近方形。
- **画布**：`viewBox="0 0 64 64"`，`fill="none"`，`stroke-linecap="round"`、`stroke-linejoin="round"`。
- **左页路径**：`M30 17 C24.5 12.8 17.5 11.8 11 14.5 V45.5 C17.5 42.8 24.5 43.8 30 48`，外框 `stroke-width="4.6"`。
- **右页镜像**：`M34 17 C39.5 12.8 46.5 11.8 53 14.5 V45.5 C46.5 42.8 39.5 43.8 34 48`，外框 `stroke-width="4.6"`。
- **中央「间」**：`x=30..34` 之间 4 单位空档**不画中脊线**，负空间本身就是品牌语义。
- **内页线**：`stroke-width="3"`，左 `M17 23.5 C21 22.2 25.5 22.8 28.5 25`；右镜像 `M47 23.5 C43 22.2 38.5 22.8 35.5 25`。

### 2. 配色与深色模式

双页两色通过 `style.css` 中的 CSS 变量 `--logo-stroke`（外框）与 `--logo-inner`（内页线）纯 CSS 切换，无需 JS 监听主题：

| 场景 | 外框 `--logo-stroke` | 内页线 `--logo-inner` |
| --- | --- | --- |
| 浅底（`:root` 默认） | `#232A31`（墨石灰） | `#7FA3B5`（冷灰蓝） |
| 深底（`.dark` 或 `variant="onDark"`） | `#EEF3F6`（冷白） | `#A9BCC7`（冷银蓝灰） |

`variant="onDark"` 固定在组件内覆盖上述两个变量，用于墨黑底页脚等不随全站主题变化的深色区域。

### 3. 三种变体与玻璃底托

`BrandLogo.vue` 的 `variant` 支持 `glass` / `plain` / `onDark`（另兼容 `'auto'` 走主题变量）：

- **`glass`（玻璃应用版，默认）**：`<rect x="5" y="5" width="54" height="54" rx="15">`，线性渐变 `#F4F8FA`（88% 不透明）→ `#CBD8E0`（38% 不透明），白色 65% 不透明描边；CSS 在 SVG rect 上实现 `backdrop-filter: blur(14px)`，外层伪元素叠加左上斜高光（`::after` 线性渐变）。多实例通过 Vue `useId()` 生成唯一渐变 id，避免 `url(#...)` 冲突。深色模式（`.dark`）下底托自动切为深灰蓝半透明玻璃（`#33424F` 86% → `#222C36` 58%）+ 低透明白描边（22%），双页同步切换为深底配色。
- **`plain`（无底托版）**：不绘制底托 rect，仅双页线条，描边颜色随 `.dark` 自动切换，适合小尺寸或已有容器底的场景（如 AI 聊天窗标题栏）。
- **`onDark`（固定深底版）**：无底托，外框恒 `#EEF3F6`、内页恒 `#A9BCC7`，用于固定墨黑底页脚。
- **favicon 实心版（`frontend/public/favicon.svg`）**：全幅 `<rect width="64" height="64" rx="14" fill="#232A31" />`；双页 `stroke="#EEF3F6"`、线宽加粗至 `5.2`，删去内页线，保证 16px 小尺寸下中央中缝（4 单位负空间）与双页结构清晰可辨。在 `frontend/index.html` 通过 `<link rel="icon" type="image/svg+xml" href="/favicon.svg" />` 引入，站点标题统一为「纸间书店」。

### 4. 字标与落地位置

- **中文字标**：「纸间书店」，衬线 `font-display`（`Noto Serif SC` / `Source Han Serif SC` / `Songti SC` 栈），字重 `600`，字距 `0.18em`。
- **英文字标**：`ZHIJIAN BOOKS` 全大写，字距 `0.32em` 小字，**仅出现在页脚**（导航只放中文「纸间书店」，不塞英文小字）。
- **组件 Props**：`size`（图标边长 px，默认 32）、`variant`（默认 `glass`）、`showText`（默认 `false`，为 `true` 时显示中文衬线字标，根元素 `role="img" aria-label="纸间书店"`；为 `false` 时整体 `aria-hidden="true"` 作装饰）、`textClass`（可选，追加字标类名）。图标与中文间距固定 `gap-2.5`（10px）。
- **落地位置清单**：
  - `AppNav.vue`：替换旧「纸」字方块 + 「纸间 / Bookstore」，使用 `variant="glass"`、`size=32`、中文 17px 字距 `0.18em`，移动端收紧行间距并给搜索框 `min-w-0`，不挤压按钮。
  - `AppFooter.vue`：`variant="onDark"` 深底 Logo + 「纸间书店」+ `ZHIJIAN BOOKS`（`tracking-[0.32em]` 小字），保留原有演示数据说明文案。
  - `LoginView.vue` / `RegisterView.vue`：标题上方居中玻璃大 Logo（`variant="glass"`，`size=60`），保留原标题、表单与 redirect 逻辑。
  - `ChatWidget.vue`：聊天窗标题栏原「AI」方块替换为 `variant="plain"`、`size=32` 双页标。
  - `EmptyState.vue`（含 `NotFoundView.vue` 等复用方）：原 📚 占位替换为 `variant="glass"`、`size=48` 玻璃 Logo。
  - 未改动：`AdminView.vue` 标题区本为纯文字眉题无品牌占位；订单打印清单标题保留纯文字；首页轮播 `HeroCarousel.vue` 完全不改。

### 5. 禁忌

- **严禁暖色**：不得引入棕色、金色、黄铜、朱红、橙红或任何暖色系描边/底色。
- **严禁花体与细放射线**：字标只用既有衬线栈 `font-display`，不用花体/手写体；不添加光芒、放射线、书页内细碎装饰线。
- **不画中央中脊线**：`x=30..34` 空档必须留白，不得加竖线封口，也不得为凑密度缩小中缝。
- 保持墨石冷灰与冷灰蓝体系，与全站「墨石冷灰编辑风」一致。

## 构建与验证

```bash
# 后端（含核心业务单元测试 + H2 端到端 MockMvc 测试）
cd backend && mvn -B test

# 前端（vue-tsc 类型检查 + Vite 生产构建）
cd frontend && npm install && npm run build
```

测试覆盖：PBKDF2 哈希校验与 demo 种子哈希兼容、旧明文登录自动升级、登录/注册边界、会话落库持久化（新 AuthService 实例重读、仅存 SHA-256 哈希、logout 失效、过期删行、多端互不影响、续期节流与登录顺带清理）、购物车金额计算与落库持久化（新服务实例重读、增删改、失效书过滤）、库存校验与下单原子扣减/整单回滚/null 库存放行、FAQ 种子检索与后台增删改查/启停/鉴权/校验、知识库检索返回真实 stock、AI 兜底回答区分「库存 N / 缺货 / 库存未知」、订单归属与管理员校验、本人资料修改（未登录 401、伪造 userId/username/admin 被忽略、另一用户行不变、字段校验人话报错）、改密（当前密码错被拒、短密码/相同密码人话报错、旧密码失效新密码可登录含 demo、其他会话失效当前会话与其他用户会话保留、口令仍为 PBKDF2 且不回显）、后台操作审计（图书新增/订单确认/FAQ 启停后审计行的 `admin_username` / `action` / `target` 正确、操作者取自会话不接收请求体伪造、非管理员与未登录查审计被拒、非法分页人话报错、`summary` 不含口令/令牌/密钥字样）、登录失败限流（连续失败达阈值后被锁、锁定期内正确口令也被拒且提示含等待分钟、成功登录清零计数、改库中 `locked_until` 模拟到期后可正常登录、可调时钟单位测试、不存在用户名与口令错误提示一致）、`GET /api/health` 返回 UP、收藏/心愿单（列表可见且含真实 stock 与 favoritedAt、按收藏时间倒序、重复收藏幂等只有一行且收藏时间不变、取消收藏后列表消失且重复取消不报错、收藏不存在图书 404、三个接口未登录 401、两用户收藏互不可见且伪造 userId 无效、图书被删后列表过滤并清理残留不 500；收藏分页/搜索/ids 见 `FavoritePaginationApiTest`：分页切分倒序/钳制/超页、非数字 400、书名与作者命中/无匹配/`%_` 转义、筛选后 total、ids 全量与未登录 401、两用户隔离、失效行不返回、收藏/取消同步 ids、字段完整）、单端口 SPA 嵌套路由回退（/books/:id、/category/:id、/orders/:id 刷新转发 index.html，/api 不被吞）、图书评价/评分（发表后公开列表可见且 averageRating/reviewCount 真实、同用户重复发表只更新一行不新增、两用户平均分正确、rating 越界与 content 空白 400、未登录发表/删除 401、评价不存在图书 404、删除我的评价后列表消失且重复删除不报错、删我的不影响他人评价、无评价时 averageRating=null 且 reviewCount=0、公开响应不含 userId）、图书卡片评分徽标批量汇总（列表中已评价图书 5.0/1、其余图书 null/0、两用户 5+4=4.5、详情与评价区口径一致、分类/搜索结果同样带汇总、收藏列表与收藏响应内 BookDto 带汇总、删除评价后列表立即变化；Mockito 单元级证明一页只发 1 条批量聚合查询且空页 0 条，杜绝 N+1）、图书列表排序与筛选（`priceAsc` 首本为全场最低价且严格非递减、`priceDesc` 首本为全场最高价且严格非递增、给一本书打 5 星后 `ratingDesc` 该书排第一并验证高分在前 / 无评价在后、`reviewCountDesc` 真实 3/2/1 条顺序、`inStockOnly` 只剩 `stock>0` 且 total=10、价格区间含 58/68 边界、非法 sort 与 min>max 与负价格 400 人话、`sort`+`categoryId`/`q`/有货/价格区间组合、价格与评分排序下 3 页不重不漏且 total 正确、不传新参数与旧版书名升序一致）、完整核心动线 MockMvc 集成测试；收货地址簿与下单快照（`AddressApiTest`：地址 CRUD 全流程、默认排第一且只有一个默认、新增/修改/设默认接口后的默认互斥、第一个地址无论传不传 `isDefault` 都自动默认、删默认后创建时间最早一条自动升默认（含删到空）、越权改/删/设默认他人地址 404 且他人数据不变、五个接口未登录 401、非法字段 400 人话与合法边界（含 + - 空格电话 / 去空白落库）、超 10 条上限 400、请求体伪造 `userId` 被忽略、H2 演示真跑动线（两条地址→默认在前→选第一条下单→改地址后快照不变→删默认后另一条升默认）、下单带他人 `addressId` 整单失败且订单数/库存/购物车不变、不传 `addressId` 用默认地址、没地址回退注册地址（收货人=用户名、电话 null）、历史订单三快照为 null 且明细照常返回）、订单生命周期状态机（`OrderLifecycleApiTest`：取消 PENDING 库存精确回补且 `stock=null` 不动、重复取消幂等库存只回补一次且 `cancelled_at` 不变、取消已发货 409 且库存不变、确认收货 SHIPPED→COMPLETED 与重复确认幂等及 `completed_at` 不变、PENDING 确认收货 409、COMPLETED 取消 409、后台对已取消发货 409 且库存状态不变、后台重复发货幂等不改 `shipped_at`、他人取消/确认收货统一 404 且文案与不存在订单一致、订单与库存不变、未登录 401、admin `status` 四值筛选与非法值 400、`state=false` 只含 PENDING 不混已取消、`state=true` 含 SHIPPED+COMPLETED、四态下 `state` 布尔列与 DTO/中文标签同步）。

站内通知中心测试（`NotificationApiTest` + `NotificationFailureIsolationTest` + `SpaRoutingTest` 扩展）：下单恰好产生 1 条 `ORDER_CREATED` 且接收人为订单所属用户（其他用户不受影响、新用户空列表/未读 0 为真实空状态）、正文含订单号短码与状态说明且不含退款/到账/运费/退换字样；H2 完整演示动线（下单→未读 +1→后台发货→出现已发货通知→标记已读并查订单详情→确认收货→出现已完成通知→全部已读返回本次标记条数且未读归 0→重复全读返回 0）；重复取消（连调 3 次）/重复确认收货/重复发货均只产生 1 条对应通知、已发货后取消 409 不发取消通知；标记已读幂等且重复标记 `read_at` 不变；他人通知标记已读与不存在 id 返回同一句 404 且原通知 `is_read`/`read_at` 不变、他人 `read-all` 不影响本人；4 个接口未登录全部 401；`created_at` 倒序分页跨页不重不漏与 `unreadOnly=true` 筛选及非法分页 400；纯 Mockito 单测证明通知仓储抛异常或 `NotificationService` 抛异常时 `sendOrderNotification`、`createOrder`、`cancelOrder`（含库存回补）照常成功不抛错；`/notifications` SPA 路由刷新转发 `index.html`。

下单幂等键测试（`OrderIdempotencyApiTest`，真实 H2 + MockMvc）：H2 完整演示动线（登录 demo 带 `Idempotency-Key` 下单 → 同键连发两次均返回同一订单号，订单列表只多一单、库存只扣一次、未读通知只 +1 且 `ORDER_CREATED` 仅 1 条 → 重新加购相同商品后重放仍返回首单且不清购物车 → 换新键下单是新订单并再扣一次库存）；同用户同键重放返回首单、同键异收货地址与同键异非空购物车内容均返回 409 且原单/库存/购物车不变；不带键两次下单各自建新单且两行 `idempotency_key` 均为 NULL（多 NULL 不冲突）；不同用户相同键互不影响（各自成单、各自只查到自己的订单）；首次库存不足 400 后订单/库存/购物车/通知均回滚不变且键未被占用、补货后用同一键重试成功（非法 `addressId` 400 失败同样不占键）；超长 65 位、内部空格、中文、引号、纯空白、换行符等非法键全部 400 人话且不落库，64 位合法边界键可正常下单；带幂等键未登录 401 且不建单；绕过服务直接 `saveAndFlush` 验证数据库层唯一约束拒绝同 `(user_id, idempotency_key)` 重复行但允许多行 NULL 共存（测试结束自动恢复库存并清理测试订单/通知/地址/会话/用户数据，不污染既有 130 个测试）。

相关推荐测试（`BookRelatedApiTest`，真实 H2 + MockMvc，6 个用例，全部不带登录令牌）：同分类排前且排除自身与去重、同分类不足时其他分类以 `reason=POPULAR` 如实补齐不冒充同分类；同作者跨分类无评价也排在 5 星同分类之前、同作者且同分类归 `SAME_AUTHOR`；无评价书 `averageRating=null`、`reviewCount=0` 排在有真实分（4.5/3.0）的书之后且同组内按平均分降序、书名/id 稳定排序；默认 `limit=6` 与 `1/4/12` 生效；`0/-1/-5/13/99/abc/1.5/超长数字/空串` 全返回 400 且 message 为含 `limit` 的人话不 500；不存在图书返回 404「这本书不存在或已下架」。测试自建带随机 UUID 后缀的分类/书名/作者与软引用评价行并在 `@AfterEach` 按 id 删除清理，不污染 demo 书目与既有测试。

低库存预警与一键补货测试（`LowStockAlertApiTest`，真实 H2 + MockMvc）：默认阈值 5 只返回 `stock` 非 null 且 ≤ 5 的图书（含自建 0/2 库存书，排除 9 库存书与 `stock=null` 的《穷查理宝典》），明细库存非递减、`total = outOfStockCount + lowStockCount = items.size()`、`unknownCount ≥ 1`；`threshold=3` 只留 ≤3、`threshold=0` 只留缺货（`lowStockCount=0`）；`abc` / `-1` / `101` / `1.5` 全部 400 且提示含「阈值」；补货 +5、+3 原子累加到 7、10，库中库存同步、高于阈值后从预警列表消失，并生成两条 `BOOK_RESTOCK` 审计（操作者 `demo`、targetType `BOOK`、摘要含数量与当前库存），可按 `action=BOOK_RESTOCK` 查到；对 `stock=null` 的《穷查理宝典》补货 409「库存未知」且库存仍为 null、不写补货审计；补货不存在图书 404「图书不存在」；`quantity` 为 0/-1/10000/缺失均 400 且库存不变；低库存列表与补货接口未登录 401、非管理员 403 且库存不变。测试结束清理自建图书/审计/用户/会话并恢复演示库存，不污染既有测试。

本轮「试读前 10% + 知识库维护 + 电商风 UI」新增后端测试（全部为新文件，未删除/修改/弱化任何既有测试）：
- **`BookPreviewCalculatorTest`**（纯 JUnit 单元测试，无需 Spring 上下文）：验证 40+300+300=640 字算得上限 64、第 1 章全读、第 2 章精确截断 24 字且 `truncated=true`、第 3 章 `readable=false` 且 `content=""` 而 `charCount=300`，三章下发正文字数之和严格等于 64；`totalChars < 10` 导致整除上限为 0 时 `hasPreview=false, chapters=[]`；空列表与乱序输入按 `chapterNo` 升序稳定处理。
- **`BookPreviewApiTest`**（`@SpringBootTest` + MockMvc + H2，自建 UUID 图书与章节并在 `@AfterEach` 清理预览行、审计行、会话与注册用户）：公开试读 10% 截断且响应体不含锁定章专有尾句与超长前缀；`previewable-ids` 包含目标书；图书不存在 404 人话；无试读书 `hasPreview=false`、`chapters=[]`；后台 CRUD 鉴权（未登录 401、注册普通用户 403）与参数校验（章序 0 400、空白标题/正文 400）、书不存在 404、同书章序冲突 409 含章序与「已存在」人话且失败 409 不产生审计、`PUT` 改章序与跨书路径章节 id 404、`DELETE` 成功、三种操作各恰好写 1 条 `PREVIEW_CREATE/UPDATE/DELETE`（`targetType=BOOK_PREVIEW`）审计；12 本演示书全部 `hasPreview=true` 且 4 章、标题均含「演示试读」、第 1 章可读、第 4 章锁定 `content=""`，缺货 `demo-book-06` 试读正常。
- **`KnowledgePreviewIntegrationTest`**（`@SpringBootTest` + MockMvc + H2）：自建图书在第 1 章前部放入安全关键词、第 2 章（锁定区）深处放入秘密标记词、第 3 章标题放标题词——断言公开试读 JSON 不含秘密标记词；`GET /api/kb/search` 搜安全词返回 `source="preview"`、`previewPercent=10` 与只含安全词的 `snippet`，`message` 含「可免费试读前10%」；搜秘密标记词原始响应体完全不含该词且 `previews/books/faqs` 全空；搜第 3 章标题词仅标题命中且 `snippet=""`；`POST /api/ai/chat` 搜安全词在知识库模式下 `mode="retrieval-fallback"`、`previews` 非空、`answer` 含「可免费试读前10%」且无 `recommendations`，搜零命中词 `previews` 为空；`GET /api/admin/knowledge/overview` 未登录 401、非管理员 403、管理员 200 且各计数字段与数据库真实 count 一致。

> 验证记录（当前版本）：已在 JDK 21 / Maven 3.9.16 / Node 24 / npm 11 环境下执行 `mvn -B test`，531 个用例全部通过；前端 `npm run build`（`vue-tsc --noEmit && vite build`）通过。H2 演示实例已完成首页、图书详情、AI 荐书助手与后台运营台的真实链路验证，界面截图见上方「界面预览」。

缺货到货提醒订阅新增测试（全部为新文件，未修改/弱化任何既有测试，共 **15 个用例**：11 个真实 H2 + MockMvc 集成测试 + 4 个纯 Mockito 单元测试）：
- **`StockAlertSubscriptionApiTest`**（`@SpringBootTest` + MockMvc + H2，11 个用例；自建 UUID 书名与用户并在 `@AfterEach` 清理订阅/通知/审计/会话/用户并恢复原书库存）：① 缺货订阅成功且字段完整（`stock=0`/`notified=false`/`notifiedAt=null`）+ 连发 3 次重复订阅同 `id`/同 `createdAt`/库中仅 1 行严格幂等；② 有货（`stock=7`）订阅返回 **409** 且 message 精确等于「这本书现在有货，可以直接购买」、不建行、库存不变；③ 不存在图书订阅与状态查询均 **404** 人话；④ 匿名 POST/DELETE/我的列表均 **401**「请先登录后再操作」，匿名及伪造无效 token GET 状态 **200 `subscribed=false`**；⑤ 取消订阅幂等（重复取消也 200）且状态与列表同步消失；⑥ 两用户状态互不可见 + 图书被删除后列表过滤失效行并顺带清理不 500；⑦ 我的列表按 `createdAt` 倒序、含真实书名/封面/库存与 `notified` 字段、不含 `userId`、请求体伪造 `userId` 被完全忽略、他人列表为空；⑧ 库存 0→0 不通知、0→5 两个订阅者各收 1 条 `STOCK_ARRIVED`（含书名与「已到货」、`link=/books/{id}`、`relatedOrderId=null`、不含退款/到账/运费/退换/折扣/优惠字样）且 `notified_at` 置位，5→9、9→0 均不重发，随后 0→4（一键补货）对未重新订阅的已通知用户也不重发；⑨ 到货后再次缺货并重新订阅：复用原行 `notified_at` 重置 null、`createdAt` 刷新，再次补货收到第 2 条通知；⑩ 一键补货 `restock` 接口 0→>0 同样触发且重复补货不重发；⑪ **H2 全链路集成**：真实缺货演示书《三体》（`demo-book-06`）匿名查状态 false → 登录订阅 → GET 状态 true → 管理员 PUT 库存 0→8 → 用户 `GET /api/notifications` 看到含「三体」「已到货」与 `link` 的 `STOCK_ARRIVED` 通知并成功 `POST /read` 标已读 → `GET /api/profile/stock-alerts` 显示 `notified=true` 与 `stock=8` → 取消订阅状态回 false（结束自动恢复演示库存并清理测试行）。
- **`StockAlertNotificationIsolationTest`**（纯 Mockito 单元测试，4 个用例，不启 Spring）：`sendStockArrivedNotification` 在仓储抛异常时吞掉异常返回 `false`（空参直接 false 不写库）；`notifyStockArrivedOnRestock` 在第一个订阅者发送抛异常时不置其 `notified_at`、仍继续给第二个订阅者发通知并置位，且有货加库存/缺货仍缺货不查表不发通知；`AdminService.updateBook` 在 `StockAlertSubscriptionService` 抛异常时照常保存库存成功并返回最新库存 DTO；`book` 为 null 的安全边界不查库不抛错。既有 5 参 `AdminService` 构造与 2/3 参 `NotificationService` 构造全部保留兼容。

## 许可证

[MIT](LICENSE) © 2026 陈浩
