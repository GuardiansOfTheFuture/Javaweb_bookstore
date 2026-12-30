-- Javaweb_bookstore 幂等迁移脚本（2026-12-30，MySQL 8）
-- 面向已有旧库：给核心热路径补四个索引（生产 ddl-auto=none，实体 @Index 不会自动落到 MySQL）：
--   orders_user_ordertime_idx (user_id, ordertime)      我的订单分页（user_id 过滤 + ordertime 倒序）
--   orders_status_ordertime_idx (status, ordertime)     后台按状态列表 + 数据概览近 7 日范围聚合
--   cart_item_updated_at_idx (updated_at)               废弃购物车全局清理按整车 max(updated_at) 分组判定
--   search_log_created_at_idx (created_at)              搜索日志 90 天保留期按 created_at 范围删除
-- 用法：mysql -u <用户> -p bookstore < sql/migration-2026-12-30-hot-path-indexes.sql
-- 幂等：用 information_schema.STATISTICS 判断索引是否存在，重复执行不报错、不改已有业务数据；
--       新装库直接用 sql/bookstore.sql（已含四索引），无需执行本脚本。
-- 说明：只加索引、不改表结构与业务口径；外键列（book.category_id、orders.user_id、
--       orderitem.order_id/book_id）InnoDB 已自动建索引，不在此重复添加。

USE bookstore;

SET @idx_exists := (
    SELECT COUNT(*)
    FROM information_schema.STATISTICS
    WHERE TABLE_SCHEMA = DATABASE()
      AND TABLE_NAME = 'orders'
      AND INDEX_NAME = 'orders_user_ordertime_idx'
);
SET @add_idx_sql := IF(
    @idx_exists = 0,
    'ALTER TABLE orders ADD INDEX orders_user_ordertime_idx (user_id, ordertime)',
    'SELECT ''orders_user_ordertime_idx already exists, skipped'' AS info'
);
PREPARE stmt FROM @add_idx_sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @idx_exists := (
    SELECT COUNT(*)
    FROM information_schema.STATISTICS
    WHERE TABLE_SCHEMA = DATABASE()
      AND TABLE_NAME = 'orders'
      AND INDEX_NAME = 'orders_status_ordertime_idx'
);
SET @add_idx_sql := IF(
    @idx_exists = 0,
    'ALTER TABLE orders ADD INDEX orders_status_ordertime_idx (status, ordertime)',
    'SELECT ''orders_status_ordertime_idx already exists, skipped'' AS info'
);
PREPARE stmt FROM @add_idx_sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @idx_exists := (
    SELECT COUNT(*)
    FROM information_schema.STATISTICS
    WHERE TABLE_SCHEMA = DATABASE()
      AND TABLE_NAME = 'cart_item'
      AND INDEX_NAME = 'cart_item_updated_at_idx'
);
SET @add_idx_sql := IF(
    @idx_exists = 0,
    'ALTER TABLE cart_item ADD INDEX cart_item_updated_at_idx (updated_at)',
    'SELECT ''cart_item_updated_at_idx already exists, skipped'' AS info'
);
PREPARE stmt FROM @add_idx_sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @idx_exists := (
    SELECT COUNT(*)
    FROM information_schema.STATISTICS
    WHERE TABLE_SCHEMA = DATABASE()
      AND TABLE_NAME = 'search_log'
      AND INDEX_NAME = 'search_log_created_at_idx'
);
SET @add_idx_sql := IF(
    @idx_exists = 0,
    'ALTER TABLE search_log ADD INDEX search_log_created_at_idx (created_at)',
    'SELECT ''search_log_created_at_idx already exists, skipped'' AS info'
);
PREPARE stmt FROM @add_idx_sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
