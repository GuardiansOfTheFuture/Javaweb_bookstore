-- Javaweb_bookstore 数据库建表脚本
-- 来源：由 BookStore/readme.txt（GBK 编码）中的建表 SQL 抽取转码为 UTF-8，
-- 表结构与原文件保持一致，仅统一缩进，并为建库语句补了 IF NOT EXISTS 与 USE。
-- 用法：mysql -u <用户名> -p < sql/bookstore.sql
-- 注意：脚本不含任何真实账号口令；数据库连接信息请改 BookStore/src/c3p0-config.xml。
-- 口令列存 PBKDF2 哈希（utils.PasswordHasher），需 varchar(255)；已有旧库先执行：
--   ALTER TABLE user MODIFY password varchar(255) NOT NULL;
-- 旧明文行会在用户下次登录成功后自动升级为哈希，无需手工改数据。
-- 2026-12-28 新增 book.stock（可空整数：NULL=未维护/未知，0=缺货，>0=在售库存）与 cart_item 表；
-- 已有旧库请执行幂等迁移脚本 sql/migration-2026-12-28-stock-cart.sql。
-- 2026-12-28 新增 auth_session（Bearer 会话落库，仅存令牌 SHA-256 哈希）与 faq（知识库 FAQ 入库）；
-- 已有旧库请执行幂等迁移脚本 sql/migration-2026-12-28-session-faq.sql。
-- 2026-12-28 新增第 9 张表 admin_audit_log（后台操作审计，只追加/只读查询）；
-- 已有旧库请执行幂等迁移脚本 sql/migration-2026-12-28-admin-audit.sql。
-- 2026-12-28 新增第 10 张表 login_attempt（登录失败限流，按用户名计失败次数与锁定到期时间）；
-- 已有旧库请执行幂等迁移脚本 sql/migration-2026-12-28-login-throttle.sql。
-- 2026-12-28 新增第 11 张表 user_favorite（登录用户收藏/心愿单，幂等收藏 + 失效行清理）；
-- 已有旧库请执行幂等迁移脚本 sql/migration-2026-12-28-favorites.sql。
-- 2026-12-28 新增第 12 张表 book_review（读者评价/评分，一人一书一条 + 真实汇总）；
-- 已有旧库请执行幂等迁移脚本 sql/migration-2026-12-28-reviews.sql。
-- 2026-12-28 新增第 13 张表 user_address（收货地址簿，增删改/设默认，软引用无外键）
-- 与 orders 的 receiver_name / receiver_phone / shipping_address 三个可空收货快照列；
-- 已有旧库请执行幂等迁移脚本 sql/migration-2026-12-28-addresses.sql。
-- 2026-12-28 orders 新增 status（PENDING/SHIPPED/COMPLETED/CANCELLED）与 shipped_at / completed_at / cancelled_at，
-- state 布尔列保留并同步（SHIPPED/COMPLETED=true，PENDING/CANCELLED=false）；
-- 已有旧库请执行幂等迁移脚本 sql/migration-2026-12-28-order-status.sql。
-- 2026-12-28 新增第 14 张表 user_notification（站内通知：订单状态变更自动通知、未读徽标、标记已读）；
-- 已有旧库请执行幂等迁移脚本 sql/migration-2026-12-28-notifications.sql。
-- 2026-12-28 orders 新增可空 idempotency_key varchar(64)（下单幂等键）及 (user_id, idempotency_key) 唯一约束，
-- 多行 NULL 在 MySQL/InnoDB 唯一索引下互不冲突，不带键旧下单行为完全不变；
-- 已有旧库请执行幂等迁移脚本 sql/migration-2026-12-28-order-idempotency.sql。
-- 2026-12-28 新增第 15 张表 search_log（搜索日志：只存规范化关键词/结果数/时间，不存任何个人信息）；
-- 已有旧库请执行幂等迁移脚本 sql/migration-2026-12-28-search-log.sql。
-- 2026-12-29 category 新增 sort_order int not null default 0（分类展示排序：sort_order 升序、同值按名称升序）；
-- 已有旧库请执行幂等迁移脚本 sql/migration-2026-12-29-category-sort.sql。
-- 2026-12-29 新增第 16 张表 book_preview_chapter（图书试读章节，公开只按全书试读总字数 10% 截断开放）；
-- 已有旧库请执行幂等迁移脚本 sql/migration-2026-12-29-book-preview.sql。
-- 2026-12-29 新增第 17 张表 stock_alert_subscription（缺货到货提醒订阅，唯一约束 (user_id, book_id)）；
-- 已有旧库请执行幂等迁移脚本 sql/migration-2026-12-29-stock-alert.sql。
-- 2026-12-31 orders 新增可空 buyer_remark varchar(200)（买家下单备注，选填 trim 后存，历史订单为 null）；
-- 已有旧库请执行幂等迁移脚本 sql/migration-2026-12-31-order-remark.sql。

CREATE DATABASE IF NOT EXISTS bookstore;
USE bookstore;

create table category
(
    id varchar(40) primary key,
    name varchar(100) not null unique,
    description varchar(255),
    sort_order int not null default 0 comment '分类展示排序值，越小越靠前；同值按名称升序'
);

create table book
(
    id varchar(40) primary key,
    name varchar(100) not null unique,
    author varchar(100) not null,
    price double not null,
    image varchar(100),
    description varchar(255),
    category_id varchar(40),
    stock int null comment 'NULL=未维护/未知, 0=缺货, >0=在售库存',
    constraint category_id_FK foreign key(category_id) references category(id)
);

create table cart_item
(
    id varchar(40) primary key,
    cart_token varchar(100) not null,
    book_id varchar(40) not null,
    quantity int not null,
    created_at datetime not null,
    updated_at datetime not null,
    constraint cart_item_token_book_UQ unique(cart_token, book_id)
);
-- book_id 采用软引用（不建外键）：后台删除图书时不会因购物车残留而失败；
-- CartService 读取购物车时会过滤失效书并给出人话提示、顺带清理残留行。
create index cart_item_cart_token_idx on cart_item(cart_token);
-- 废弃购物车全局清理按整车 max(updated_at) 分组判定（加购成功后机会式触发），无此索引全表扫。
create index cart_item_updated_at_idx on cart_item(updated_at);

create table user
(
    id varchar(40) primary key,
    username varchar(40) not null unique,
    password varchar(255) not null,
    phone varchar(40) not null,
    cellphone varchar(40) not null,
    email varchar(40) not null,
    address varchar(255) not null
);

create table orders
(
    id varchar(40) primary key,
    ordertime datetime not null,
    price double not null,
    state boolean,
    status varchar(20) null comment 'PENDING 待发货 / SHIPPED 已发货 / COMPLETED 已完成 / CANCELLED 已取消',
    shipped_at datetime null,
    completed_at datetime null,
    cancelled_at datetime null,
    user_id varchar(40),
    -- 下单收货快照（纯文本拷贝，可空）：地址簿之后改/删都不影响历史订单；历史订单为 null。
    receiver_name varchar(50) null,
    receiver_phone varchar(20) null,
    shipping_address varchar(500) null,
    idempotency_key varchar(64) null comment '下单幂等键（可空，同用户内唯一；NULL=不带键旧流程，多行 NULL 不冲突）',
    buyer_remark varchar(200) null comment '买家下单备注（选填，最多200字；NULL=未填/历史订单）',
    coupon_id varchar(40) null comment '使用的用户优惠券 id（可空；取消订单回退）',
    coupon_name varchar(100) null comment '优惠券名称快照',
    discount_amount double null default 0 comment '优惠金额（0/历史订单为 0）',
    source varchar(20) null default 'NORMAL' comment 'NORMAL=普通下单 / SECKILL=秒杀异步落单',
    seckill_request_id varchar(64) null comment '秒杀请求 id（可空、唯一；MQ 幂等落单）',
    constraint user_id_FK foreign key(user_id) references user(id),
    constraint orders_user_idempotency_UQ unique(user_id, idempotency_key),
    constraint orders_seckill_request_UQ unique(seckill_request_id),
    -- 我的订单分页（user_id 过滤 + ordertime 倒序）；幂等唯一约束只覆盖 user_id 前缀、帮不了排序。
    key orders_user_ordertime_idx (user_id, ordertime),
    -- 后台按状态列表（status + ordertime 倒序）与数据概览近 7 日 ordertime 范围聚合。
    key orders_status_ordertime_idx (status, ordertime)
);

create table orderitem
(
    id varchar(40) primary key,
    quantity int,
    price double,
    order_id varchar(40),
    book_id varchar(40),
    constraint order_id_FK foreign key(order_id) references orders(id),
    constraint book_id_FK foreign key(book_id) references book(id)
);

-- Bearer 会话落库：前端持有 256 位随机令牌明文，token_hash 仅存其 SHA-256 十六进制摘要（64 位）。
-- user_id 为软引用（不建外键，与 cart_item.book_id 一致）：会话清理与用户行解耦、旧库迁移无外键负担；
-- is_admin 在登录时按 BOOKSTORE_ADMIN_USERS 快照存入行内，后续配置变更不影响已发令牌。
create table if not exists auth_session
(
    id varchar(64) not null primary key,
    token_hash varchar(64) not null,
    user_id varchar(40) not null,
    username varchar(40) not null,
    is_admin boolean not null default false,
    expires_at datetime not null,
    created_at datetime not null,
    last_seen_at datetime not null,
    constraint auth_session_token_hash_UQ unique(token_hash),
    key auth_session_user_id_idx (user_id),
    key auth_session_expires_at_idx (expires_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 知识库 FAQ：keywords 用英文逗号分隔（纯文本，不依赖 MySQL/H2 的 JSON 函数）；
-- 只有 enabled=true 的行参与 /api/kb/search 与 /api/ai/chat 检索，sort_order 控制展示与同分顺序。
create table if not exists faq
(
    id varchar(64) not null primary key,
    question varchar(200) not null,
    answer varchar(2000) not null,
    keywords varchar(500) not null default '',
    sort_order int not null default 0,
    enabled boolean not null default true,
    created_at datetime not null,
    updated_at datetime not null,
    key faq_enabled_sort_idx (enabled, sort_order)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 后台操作审计（第 9 张表）：只追加、后台只读分页查询，不提供删除/修改接口。
-- target_type / target_id 为软引用（无外键），与 cart_item.book_id、auth_session.user_id 一致，
-- 后台删除图书/FAQ 不因审计行阻塞，审计行也不影响业务表。
-- summary 仅含书名/订单号/FAQ 问题摘要等人话关键信息，绝不写口令、令牌或密钥。
create table if not exists admin_audit_log
(
    id varchar(64) not null primary key,
    admin_username varchar(40) not null,
    action varchar(40) not null,
    target_type varchar(40) not null,
    target_id varchar(64) null,
    summary varchar(500) not null,
    created_at datetime not null,
    key admin_audit_log_created_at_idx (created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 登录失败限流（第 10 张表）：只按用户名计数，username 为主键（软引用、无外键，
-- 与 cart_item.book_id / auth_session.user_id / admin_audit_log.target_id 一致）。
-- 只存用户名 / 失败次数 / 锁定到期时间 / 最近失败时间 / 行时间戳，绝不存口令明文或哈希尝试值；
-- 用户行不存在也能记失败（防用户名枚举），删用户不因外键阻塞；状态落库，重启不丢、多实例共享。
create table if not exists login_attempt
(
    username varchar(40) not null primary key,
    failure_count int not null default 0,
    locked_until datetime null,
    last_failed_at datetime not null,
    created_at datetime not null,
    updated_at datetime not null,
    key login_attempt_locked_until_idx (locked_until)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 登录用户收藏 / 心愿单（第 11 张表）：user_id 与 book_id 均为软引用（不建外键），
-- 与 cart_item.book_id / auth_session.user_id 一致：后台删除图书不阻塞，读取列表时过滤失效行、
-- 顺带清理残留；唯一约束保证同一用户对同一本书最多一行（重复收藏幂等）。
-- 演示数据不灌任何假收藏行：空收藏列表是真实空状态。
create table if not exists user_favorite
(
    id varchar(40) not null primary key,
    user_id varchar(40) not null,
    book_id varchar(40) not null,
    created_at datetime not null,
    constraint user_favorite_user_book_UQ unique(user_id, book_id),
    key user_favorite_user_id_idx (user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 读者评价 / 评分（第 12 张表）：user_id 与 book_id 均为软引用（不建外键），
-- 与 user_favorite / cart_item.book_id / auth_session.user_id 一致：后台删书不被评价行阻塞。
-- username 为发表时从登录会话取的展示名快照，公开接口只回显它，绝不返回 user_id。
-- 唯一约束保证一人一书一条评价（重复发表只更新原行，不产生第二行）；book_id 索引支撑公开列表。
-- 演示数据不灌任何假评价行：无评价时 averageRating=null、reviewCount=0 是真实空状态。
create table if not exists book_review
(
    id varchar(40) not null primary key,
    user_id varchar(40) not null,
    username varchar(40) not null,
    book_id varchar(40) not null,
    rating int not null,
    content varchar(1000) not null,
    created_at datetime not null,
    updated_at datetime not null,
    constraint book_review_user_book_UQ unique(user_id, book_id),
    key book_review_book_id_idx (book_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 收货地址簿（第 13 张表）：user_id 为软引用（无外键），与 user_favorite.user_id /
-- cart_item.book_id / auth_session.user_id 一致；地址簿行不阻塞删用户，旧库迁移无外键负担。
-- is_default 由 AddressService 在同一事务内维护「有地址就有且只有一个默认」；
-- user_id 索引支撑按本人查列表；created_at 用于列表稳定排序与删默认后升默认。
-- 演示数据不灌任何假地址行：地址簿空状态是真实空状态，只由登录用户自行新增产生行。
create table if not exists user_address
(
    id varchar(40) not null primary key,
    user_id varchar(40) not null,
    receiver varchar(50) not null,
    phone varchar(20) not null,
    province varchar(50) not null,
    city varchar(50) not null,
    district varchar(50) not null,
    detail varchar(200) not null,
    label varchar(20) null,
    is_default boolean not null default false,
    created_at datetime not null,
    updated_at datetime not null,
    key user_address_user_id_idx (user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 站内通知（第 14 张表）：user_id 与 related_order_id 均为软引用（不建外键），
-- 与 user_favorite.user_id / admin_audit_log.target_id 一致：删订单/用户不被外键阻塞，
-- 独立事务写通知也不引用外层未提交的 orders 行。联合索引 (user_id, is_read, created_at)
-- 同时支撑「本人未读计数 / unreadOnly 筛选」与「本人通知按创建时间倒序分页」。
-- type 取值：ORDER_CREATED / ORDER_SHIPPED / ORDER_COMPLETED / ORDER_CANCELLED（varchar(30) 足够）。
-- 演示数据不灌任何假通知行：空通知列表与 0 未读是真实空状态，只由真实订单事件产生行。
create table if not exists user_notification
(
    id varchar(40) not null primary key,
    user_id varchar(40) not null,
    type varchar(30) not null,
    title varchar(100) not null,
    content varchar(500) not null,
    related_order_id varchar(40) null,
    is_read boolean not null default false,
    created_at datetime not null,
    read_at datetime null,
    key user_notification_user_unread_created_idx (user_id, is_read, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 搜索日志（第 15 张表）：只存规范化关键词 / 本次搜索总结果数 / 搜索时间。
-- 绝不存 user_id、IP、User-Agent、session、referer 等任何个人信息，表里根本没有这些列。
-- (keyword, created_at) 联合索引同时支撑 60 秒去重预查与按词分组统计；无外键、只追加。
-- 演示数据不灌任何假搜索日志：空表 = 没人搜过，是真实空状态，热门词只由真实搜索产生。
create table if not exists search_log
(
    id varchar(64) not null primary key,
    keyword varchar(50) not null,
    result_count int not null,
    created_at datetime not null,
    key search_log_keyword_created_at_idx (keyword, created_at),
    -- 90 天保留期清理按 created_at 纯时间范围删除，(keyword, created_at) 前缀是 keyword 帮不上。
    key search_log_created_at_idx (created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 图书试读章节（第 16 张表）：book_id 为真实外键引用 book(id)，ON DELETE CASCADE 保证删书时级联清理试读行。
-- 同书章序由 (book_id, chapter_no) 唯一约束保证不重复；char_count 与正文长度一致（content.length()）。
-- 公开接口只开放全书试读章节总字数 10%（向下取整）以内的正文，上限外正文绝不返回；
-- 演示种子正文均为明确标注「演示试读」的导读式示例内容，非原著正文。
create table if not exists book_preview_chapter
(
    id varchar(40) not null primary key,
    book_id varchar(40) not null,
    chapter_no int not null,
    title varchar(200) not null,
    content mediumtext not null,
    char_count int not null,
    created_at datetime not null,
    updated_at datetime not null,
    constraint book_preview_chapter_book_FK foreign key(book_id) references book(id) on delete cascade,
    constraint book_preview_chapter_book_no_UQ unique(book_id, chapter_no),
    key book_preview_chapter_book_idx (book_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 缺货到货提醒订阅（第 17 张表）：user_id 与 book_id 均为软引用（无外键），与 user_favorite 一致：
-- 后台删书/删用户不被订阅行阻塞，「我的到货提醒」读取时过滤失效行并顺带清理。
-- notified_at 为空表示等待通知（到货通知发出后写当前时间，记录保留展示「已通知」）；
-- 再次缺货后重新订阅会重置 notified_at=null 并更新 created_at。不灌任何假订阅行。
create table if not exists stock_alert_subscription
(
    id varchar(40) not null primary key,
    user_id varchar(40) not null,
    book_id varchar(40) not null,
    created_at datetime not null,
    notified_at datetime null,
    constraint stock_alert_subscription_user_book_UQ unique(user_id, book_id),
    key stock_alert_subscription_user_id_idx (user_id),
    key stock_alert_subscription_book_id_idx (book_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 秒杀活动（软引用 book_id；创建时从 book.stock 一次性预扣 total_stock 作为活动库存）：
-- available_stock 只在数据库事务扣减/异步落单时变化；Redis 模式额外在 Lua 中预扣一份权威库存，
-- 订单落库事务内再同步递减本字段。status=ACTIVE/INACTIVE，开始/结束由时间字段推导。
create table if not exists seckill_activity
(
    id varchar(40) not null primary key,
    title varchar(100) not null,
    description varchar(500),
    book_id varchar(40) not null,
    original_price double not null,
    seckill_price double not null,
    total_stock int not null,
    available_stock int not null,
    per_user_limit int not null,
    starts_at datetime not null,
    ends_at datetime not null,
    status varchar(20) not null default 'ACTIVE',
    created_at datetime not null,
    updated_at datetime not null,
    key seckill_activity_time_idx (starts_at, ends_at),
    key seckill_activity_status_idx (status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 秒杀请求/异步落单记录：id 即客户端 requestId（主键幂等），QUEUED → SUCCESS/FAILED。
create table if not exists seckill_request
(
    id varchar(64) not null primary key,
    activity_id varchar(40) not null,
    user_id varchar(40) not null,
    book_id varchar(40) not null,
    quantity int not null,
    unit_price double not null,
    status varchar(20) not null,
    order_id varchar(40),
    message varchar(255),
    channel varchar(40),
    created_at datetime not null,
    updated_at datetime not null,
    key seckill_request_activity_user_idx (activity_id, user_id),
    key seckill_request_order_idx (order_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 优惠券模板（满减 FIXED / 折扣 PERCENT，折扣券 value 为折后比例 0.85=8.5折）。
create table if not exists coupon
(
    id varchar(40) not null primary key,
    name varchar(100) not null,
    description varchar(255),
    type varchar(20) not null,
    threshold_amount double not null,
    discount_value double not null,
    total_count int not null,
    issued_count int not null default 0,
    per_user_limit int not null,
    valid_from datetime not null,
    valid_until datetime not null,
    status varchar(20) not null default 'ACTIVE',
    created_at datetime not null,
    updated_at datetime not null,
    key coupon_status_time_idx (status, valid_from, valid_until)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 用户券包：UNUSED → USED（下单核销，取消订单回退）/ EXPIRED。
create table if not exists user_coupon
(
    id varchar(40) not null primary key,
    coupon_id varchar(40) not null,
    user_id varchar(40) not null,
    status varchar(20) not null,
    received_at datetime not null,
    used_at datetime,
    order_id varchar(40),
    expires_at datetime not null,
    key user_coupon_user_status_idx (user_id, status),
    key user_coupon_coupon_user_idx (coupon_id, user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- AI 大对话：登录用户归属 user:<id>，匿名访客归属 guest:<guestId>；owner_key 隔离会话访问。
create table if not exists ai_conversation
(
    id varchar(40) not null primary key,
    owner_key varchar(100) not null,
    title varchar(120) not null,
    created_at datetime not null,
    updated_at datetime not null,
    key ai_conversation_owner_updated_idx (owner_key, updated_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- AI 消息：metadata_json 保存来源书目/FAQ/试读/推荐的结构化信息。
create table if not exists ai_message
(
    id varchar(40) not null primary key,
    conversation_id varchar(40) not null,
    role varchar(20) not null,
    content longtext not null,
    mode varchar(30),
    metadata_json longtext,
    created_at datetime not null,
    key ai_message_conversation_created_idx (conversation_id, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
