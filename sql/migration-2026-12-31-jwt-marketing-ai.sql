-- Folio Bookstore 幂等迁移脚本（2026-12-31，MySQL 8）
-- 内容：JWT 沿用 auth_session（无需改表）；新增秒杀活动/秒杀请求/优惠券/用户券/AI 对话表，
--       orders 增加优惠券与秒杀来源字段。用法：
--       mysql -u <用户> -p bookstore < sql/migration-2026-12-31-jwt-marketing-ai.sql
-- 全部 DDL 幂等：按 information_schema 判断列/索引是否存在，重复执行不报错、不改已有业务数据。
-- 新装库直接使用 sql/bookstore.sql，不需要本脚本。

USE bookstore;

SET @c := (SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'orders' AND COLUMN_NAME = 'coupon_id');
SET @sql := IF(@c = 0, 'ALTER TABLE orders ADD COLUMN coupon_id varchar(40) NULL COMMENT ''使用的用户优惠券 id（可空）'' AFTER buyer_remark', 'SELECT ''orders.coupon_id already exists, skipped'' AS info');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @c := (SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'orders' AND COLUMN_NAME = 'coupon_name');
SET @sql := IF(@c = 0, 'ALTER TABLE orders ADD COLUMN coupon_name varchar(100) NULL COMMENT ''优惠券名称快照'' AFTER coupon_id', 'SELECT ''orders.coupon_name already exists, skipped'' AS info');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @c := (SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'orders' AND COLUMN_NAME = 'discount_amount');
SET @sql := IF(@c = 0, 'ALTER TABLE orders ADD COLUMN discount_amount double NULL DEFAULT 0 COMMENT ''优惠金额'' AFTER coupon_name', 'SELECT ''orders.discount_amount already exists, skipped'' AS info');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @c := (SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'orders' AND COLUMN_NAME = 'source');
SET @sql := IF(@c = 0, 'ALTER TABLE orders ADD COLUMN source varchar(20) NULL DEFAULT ''NORMAL'' COMMENT ''NORMAL/SECKILL'' AFTER discount_amount', 'SELECT ''orders.source already exists, skipped'' AS info');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @c := (SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'orders' AND COLUMN_NAME = 'seckill_request_id');
SET @sql := IF(@c = 0, 'ALTER TABLE orders ADD COLUMN seckill_request_id varchar(64) NULL COMMENT ''秒杀请求 id（唯一，MQ 幂等落单）'' AFTER source', 'SELECT ''orders.seckill_request_id already exists, skipped'' AS info');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @c := (SELECT COUNT(*) FROM information_schema.STATISTICS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'orders' AND INDEX_NAME = 'orders_seckill_request_UQ');
SET @sql := IF(@c = 0, 'ALTER TABLE orders ADD CONSTRAINT orders_seckill_request_UQ UNIQUE (seckill_request_id)', 'SELECT ''orders_seckill_request_UQ already exists, skipped'' AS info');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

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

create table if not exists ai_conversation
(
    id varchar(40) not null primary key,
    owner_key varchar(100) not null,
    title varchar(120) not null,
    created_at datetime not null,
    updated_at datetime not null,
    key ai_conversation_owner_updated_idx (owner_key, updated_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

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
