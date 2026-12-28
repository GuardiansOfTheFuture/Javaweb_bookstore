-- Javaweb_bookstore 幂等迁移脚本（2026-12-28，MySQL 8）
-- 面向已有旧库：新增第 13 张表 user_address（收货地址簿）+ orders 三个可空收货快照列
--   （receiver_name / receiver_phone / shipping_address）。
-- 用法：mysql -u <用户> -p bookstore < sql/migration-2026-12-28-addresses.sql
-- 幂等：用 information_schema 判断加列、CREATE TABLE IF NOT EXISTS 建表（user_id 索引写在建表语句内，
--       无需额外 ALTER），重复执行不报错、不改动已有业务数据或已有地址行；
--       新装库直接用 sql/bookstore.sql（已含三列与此表），无需执行本脚本。
-- 地址簿不灌任何假数据：空表表示用户还没维护收货地址，是真实空状态；
--   orders 三个新列为可空快照，历史订单保持 NULL（前端显示「历史订单未记录收货信息」）。
-- 取舍：user_id 为软引用（无外键），与 user_favorite / cart_item / auth_session 风格一致；
--       收货快照是下单当时的纯文本拷贝，之后地址簿改/删不影响历史订单。

USE bookstore;

SET @receiver_name_exists := (
    SELECT COUNT(*)
    FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE()
      AND TABLE_NAME = 'orders'
      AND COLUMN_NAME = 'receiver_name'
);
SET @add_receiver_name_sql := IF(
    @receiver_name_exists = 0,
    'ALTER TABLE orders ADD COLUMN receiver_name varchar(50) NULL',
    'SELECT ''orders.receiver_name already exists, skipped'' AS info'
);
PREPARE stmt FROM @add_receiver_name_sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @receiver_phone_exists := (
    SELECT COUNT(*)
    FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE()
      AND TABLE_NAME = 'orders'
      AND COLUMN_NAME = 'receiver_phone'
);
SET @add_receiver_phone_sql := IF(
    @receiver_phone_exists = 0,
    'ALTER TABLE orders ADD COLUMN receiver_phone varchar(20) NULL',
    'SELECT ''orders.receiver_phone already exists, skipped'' AS info'
);
PREPARE stmt FROM @add_receiver_phone_sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @shipping_address_exists := (
    SELECT COUNT(*)
    FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE()
      AND TABLE_NAME = 'orders'
      AND COLUMN_NAME = 'shipping_address'
);
SET @add_shipping_address_sql := IF(
    @shipping_address_exists = 0,
    'ALTER TABLE orders ADD COLUMN shipping_address varchar(500) NULL',
    'SELECT ''orders.shipping_address already exists, skipped'' AS info'
);
PREPARE stmt FROM @add_shipping_address_sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

CREATE TABLE IF NOT EXISTS user_address
(
    id varchar(40) NOT NULL PRIMARY KEY,
    user_id varchar(40) NOT NULL,
    receiver varchar(50) NOT NULL,
    phone varchar(20) NOT NULL,
    province varchar(50) NOT NULL,
    city varchar(50) NOT NULL,
    district varchar(50) NOT NULL,
    detail varchar(200) NOT NULL,
    label varchar(20) NULL,
    is_default boolean NOT NULL DEFAULT false,
    created_at datetime NOT NULL,
    updated_at datetime NOT NULL,
    KEY user_address_user_id_idx (user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
