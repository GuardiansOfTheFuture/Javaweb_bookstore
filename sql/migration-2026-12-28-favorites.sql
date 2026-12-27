-- Javaweb_bookstore 幂等迁移脚本（2026-12-28，MySQL 8）
-- 面向已有旧库：新增第 11 张表 user_favorite（登录用户收藏 / 心愿单）。
-- 用法：mysql -u <用户> -p bookstore < sql/migration-2026-12-28-favorites.sql
-- 幂等：CREATE TABLE IF NOT EXISTS（索引与唯一约束都写在建表语句内，无需额外 ALTER），
--       重复执行不报错、不改动已有业务数据或已有收藏行；
--       新装库直接用 sql/bookstore.sql（已含此表），无需执行本脚本。
-- 收藏表不灌任何假数据：空表表示没人收藏过书，是真实空状态；只由用户点击收藏产生行。
-- 取舍：user_id / book_id 均为软引用（无外键），与 cart_item / auth_session / admin_audit_log
--       风格一致；后台删除图书不因收藏行阻塞，GET /api/favorites 读取时过滤失效行并顺带清理残留。

USE bookstore;

CREATE TABLE IF NOT EXISTS user_favorite
(
    id varchar(40) NOT NULL PRIMARY KEY,
    user_id varchar(40) NOT NULL,
    book_id varchar(40) NOT NULL,
    created_at datetime NOT NULL,
    CONSTRAINT user_favorite_user_book_UQ UNIQUE (user_id, book_id),
    KEY user_favorite_user_id_idx (user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
