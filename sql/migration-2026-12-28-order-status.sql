-- Javaweb_bookstore 幂等迁移脚本（2026-12-28，MySQL 8）
-- 面向已有旧库：orders 新增 status varchar(20) 与 shipped_at / completed_at / cancelled_at 三个可空时间戳，
-- 并按旧 state 布尔列回填存量行：state=true → SHIPPED，其余 → PENDING；
-- 旧 state 布尔列保留并同步（SHIPPED/COMPLETED=true，PENDING/CANCELLED=false）。
-- 用法：mysql -u <用户> -p bookstore < sql/migration-2026-12-28-order-status.sql
-- 幂等：用 information_schema 判断加列，重复执行不报错；状态回填仅针对 status 为 NULL/空串的行，
--       不会覆盖已经流转的 CANCELLED / COMPLETED 等状态；新装库直接用 sql/bookstore.sql（已含四列），无需执行本脚本。
-- 说明：不新增/编造任何演示订单状态，也不做支付/退款相关变更（本店未接入在线支付）。

USE bookstore;

SET @status_exists := (
    SELECT COUNT(*)
    FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE()
      AND TABLE_NAME = 'orders'
      AND COLUMN_NAME = 'status'
);
SET @add_status_sql := IF(
    @status_exists = 0,
    'ALTER TABLE orders ADD COLUMN status varchar(20) NULL COMMENT ''PENDING 待发货 / SHIPPED 已发货 / COMPLETED 已完成 / CANCELLED 已取消'' AFTER state',
    'SELECT ''orders.status already exists, skipped'' AS info'
);
PREPARE stmt FROM @add_status_sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @shipped_at_exists := (
    SELECT COUNT(*)
    FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE()
      AND TABLE_NAME = 'orders'
      AND COLUMN_NAME = 'shipped_at'
);
SET @add_shipped_at_sql := IF(
    @shipped_at_exists = 0,
    'ALTER TABLE orders ADD COLUMN shipped_at datetime NULL AFTER status',
    'SELECT ''orders.shipped_at already exists, skipped'' AS info'
);
PREPARE stmt FROM @add_shipped_at_sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @completed_at_exists := (
    SELECT COUNT(*)
    FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE()
      AND TABLE_NAME = 'orders'
      AND COLUMN_NAME = 'completed_at'
);
SET @add_completed_at_sql := IF(
    @completed_at_exists = 0,
    'ALTER TABLE orders ADD COLUMN completed_at datetime NULL AFTER shipped_at',
    'SELECT ''orders.completed_at already exists, skipped'' AS info'
);
PREPARE stmt FROM @add_completed_at_sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @cancelled_at_exists := (
    SELECT COUNT(*)
    FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE()
      AND TABLE_NAME = 'orders'
      AND COLUMN_NAME = 'cancelled_at'
);
SET @add_cancelled_at_sql := IF(
    @cancelled_at_exists = 0,
    'ALTER TABLE orders ADD COLUMN cancelled_at datetime NULL AFTER completed_at',
    'SELECT ''orders.cancelled_at already exists, skipped'' AS info'
);
PREPARE stmt FROM @add_cancelled_at_sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 存量回填：仅填未回填行（NULL 或空串），state=true → SHIPPED，其余 → PENDING；重复执行不覆盖已流转状态。
UPDATE orders SET status = 'SHIPPED' WHERE (status IS NULL OR status = '') AND state = 1;
UPDATE orders SET status = 'PENDING' WHERE status IS NULL OR status = '';

-- 旧 state 布尔列同步：SHIPPED/COMPLETED=true，PENDING/CANCELLED=false。
UPDATE orders SET state = 1 WHERE status IN ('SHIPPED', 'COMPLETED') AND (state IS NULL OR state = 0);
UPDATE orders SET state = 0 WHERE status IN ('PENDING', 'CANCELLED') AND (state IS NULL OR state = 1);
