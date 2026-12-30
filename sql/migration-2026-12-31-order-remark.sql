-- Javaweb_bookstore 幂等迁移脚本（2026-12-31，MySQL 8）
-- 面向已有旧库：orders 新增可空 buyer_remark varchar(200)（买家下单备注，选填、trim 后存，最多 200 字）。
-- 用法：mysql -u <用户> -p bookstore < sql/migration-2026-12-31-order-remark.sql
-- 幂等：用 information_schema.COLUMNS 判断列是否存在，重复执行不报错、不改已有业务数据；
--       新装库直接用 sql/bookstore.sql（已含该列），无需执行本脚本。
-- 说明：历史订单 buyer_remark 全为 NULL（未填），不回填、不编造；不涉及在线支付/退款/运费规则。

USE bookstore;

SET @buyer_remark_exists := (
    SELECT COUNT(*)
    FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE()
      AND TABLE_NAME = 'orders'
      AND COLUMN_NAME = 'buyer_remark'
);
SET @add_buyer_remark_sql := IF(
    @buyer_remark_exists = 0,
    'ALTER TABLE orders ADD COLUMN buyer_remark varchar(200) NULL COMMENT ''买家下单备注（选填，最多200字；NULL=未填/历史订单）'' AFTER idempotency_key',
    'SELECT ''orders.buyer_remark already exists, skipped'' AS info'
);
PREPARE stmt FROM @add_buyer_remark_sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
