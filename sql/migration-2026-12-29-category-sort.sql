-- Javaweb_bookstore 幂等迁移脚本（2026-12-29，MySQL 8）
-- 面向已有旧库：category 新增 sort_order INT NOT NULL DEFAULT 0（分类展示排序值，越小越靠前，同值按名称升序兜底）。
-- 用法：mysql -u <用户> -p bookstore < sql/migration-2026-12-29-category-sort.sql
-- 幂等：用 information_schema 判断列是否已存在，重复执行不报错、不覆盖已调整的排序值；
--       新装库直接用 sql/bookstore.sql（已含该列），演示排序值见 sql/demo-seed.sql。
-- 说明：存量分类加列后 sort_order 均为默认 0，列表同值按 name 升序展示（与旧版按名升序体验一致）；
--       管理员首次执行「上移/下移」时后端会自动按当前展示顺序把全部 sort_order 规范化为 1..n 再交换；
--       新建分类 sort_order 取当前 max+1（存量全 0 时新分类为 1，自然排到末尾）。不改动任何图书/订单业务规则。

USE bookstore;

SET @sort_order_exists := (
    SELECT COUNT(*)
    FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE()
      AND TABLE_NAME = 'category'
      AND COLUMN_NAME = 'sort_order'
);
SET @add_sort_order_sql := IF(
    @sort_order_exists = 0,
    'ALTER TABLE category ADD COLUMN sort_order INT NOT NULL DEFAULT 0 COMMENT ''分类展示排序值，越小越靠前；同值按名称升序'' AFTER description',
    'SELECT ''category.sort_order already exists, skipped'' AS info'
);
PREPARE stmt FROM @add_sort_order_sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
