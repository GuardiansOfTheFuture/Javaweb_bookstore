-- Javaweb_bookstore 幂等迁移脚本（2026-12-28，MySQL 8）
-- 面向已有旧库：新增第 12 张表 book_review（读者评价 / 评分）。
-- 用法：mysql -u <用户> -p bookstore < sql/migration-2026-12-28-reviews.sql
-- 幂等：CREATE TABLE IF NOT EXISTS（唯一约束与 book_id 索引都写在建表语句内，无需额外 ALTER），
--       重复执行不报错、不改动已有业务数据或已有评价行；
--       新装库直接用 sql/bookstore.sql（已含此表），无需执行本脚本。
-- 评价表不灌任何假数据：空表表示还没有人评价，是真实空状态；只由登录用户发表评价产生行。
-- 取舍：user_id / book_id 均为软引用（无外键），与 user_favorite / cart_item / auth_session
--       风格一致；后台删除图书不因评价行阻塞，公开接口对已删除图书返回 404。

USE bookstore;

CREATE TABLE IF NOT EXISTS book_review
(
    id varchar(40) NOT NULL PRIMARY KEY,
    user_id varchar(40) NOT NULL,
    username varchar(40) NOT NULL,
    book_id varchar(40) NOT NULL,
    rating int NOT NULL,
    content varchar(1000) NOT NULL,
    created_at datetime NOT NULL,
    updated_at datetime NOT NULL,
    CONSTRAINT book_review_user_book_UQ UNIQUE (user_id, book_id),
    KEY book_review_book_id_idx (book_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
