-- Javaweb_bookstore 幂等迁移脚本（2026-12-28，MySQL 8）
-- 面向已有旧库：新增 book.stock 列 + 建 cart_item 表（购物车落库持久化）。
-- 用法：mysql -u <用户> -p bookstore < sql/migration-2026-12-28-stock-cart.sql
-- 幂等：重复执行不报错、不改动已有业务数据；新装库直接用 sql/bookstore.sql 即可。
-- 说明：book.stock 为 NULL 表示未维护/未知，0 表示缺货，>0 表示在售库存；
--       cart_item.book_id 不建外键（软引用），后台删除图书时购物车不会阻塞删除，
--       CartService 读取时会过滤失效书、清理残留并给出人话提示。

USE bookstore;

SET @stock_col_exists := (
    SELECT COUNT(*)
    FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE()
      AND TABLE_NAME = 'book'
      AND COLUMN_NAME = 'stock'
);
SET @add_stock_sql := IF(
    @stock_col_exists = 0,
    'ALTER TABLE book ADD COLUMN stock INT NULL COMMENT ''NULL=未维护/未知, 0=缺货, >0=在售库存''',
    'SELECT ''book.stock already exists, skipped'' AS info'
);
PREPARE stmt FROM @add_stock_sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

CREATE TABLE IF NOT EXISTS cart_item
(
    id varchar(40) NOT NULL PRIMARY KEY,
    cart_token varchar(100) NOT NULL,
    book_id varchar(40) NOT NULL,
    quantity int NOT NULL,
    created_at datetime NOT NULL,
    updated_at datetime NOT NULL,
    CONSTRAINT cart_item_token_book_UQ UNIQUE (cart_token, book_id),
    KEY cart_item_cart_token_idx (cart_token)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
