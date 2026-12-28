-- Javaweb_bookstore 幂等迁移脚本（2026-12-28，MySQL 8）
-- 面向已有旧库：orders 新增可空 idempotency_key varchar(64)（下单幂等键），
-- 并新增联合唯一约束 orders_user_idempotency_UQ (user_id, idempotency_key)。
-- 用法：mysql -u <用户> -p bookstore < sql/migration-2026-12-28-order-idempotency.sql
-- 幂等：用 information_schema.COLUMNS / STATISTICS 判断列与唯一索引是否存在，重复执行不报错、不改已有业务数据；
--       新装库直接用 sql/bookstore.sql（已含该列与唯一约束），无需执行本脚本。
-- 可空列唯一约束语义：MySQL 8 InnoDB（与 H2 MySQL 模式一致）在 UNIQUE 索引中允许多行 NULL 共存（NULL 不等于 NULL），
-- 因此存量历史订单（idempotency_key 全为 NULL）与后续不带 Idempotency-Key 的旧调用都不会触发唯一冲突，迁移与旧行为零风险。
-- 说明：不新增/编造任何演示订单或通知数据，也不涉及在线支付/退款/运费规则。

USE bookstore;

SET @idempotency_key_exists := (
    SELECT COUNT(*)
    FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE()
      AND TABLE_NAME = 'orders'
      AND COLUMN_NAME = 'idempotency_key'
);
SET @add_idempotency_key_sql := IF(
    @idempotency_key_exists = 0,
    'ALTER TABLE orders ADD COLUMN idempotency_key varchar(64) NULL COMMENT ''下单幂等键（可空，同用户内唯一；NULL=不带键旧流程）'' AFTER shipping_address',
    'SELECT ''orders.idempotency_key already exists, skipped'' AS info'
);
PREPARE stmt FROM @add_idempotency_key_sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @idempotency_uq_exists := (
    SELECT COUNT(*)
    FROM information_schema.STATISTICS
    WHERE TABLE_SCHEMA = DATABASE()
      AND TABLE_NAME = 'orders'
      AND INDEX_NAME = 'orders_user_idempotency_UQ'
);
SET @add_idempotency_uq_sql := IF(
    @idempotency_uq_exists = 0,
    'ALTER TABLE orders ADD CONSTRAINT orders_user_idempotency_UQ UNIQUE (user_id, idempotency_key)',
    'SELECT ''orders_user_idempotency_UQ already exists, skipped'' AS info'
);
PREPARE stmt FROM @add_idempotency_uq_sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
