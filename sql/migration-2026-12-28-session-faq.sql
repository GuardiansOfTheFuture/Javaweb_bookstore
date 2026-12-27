-- Javaweb_bookstore 幂等迁移脚本（2026-12-28，MySQL 8）
-- 面向已有旧库：新增 auth_session（Bearer 会话落库）与 faq（知识库 FAQ 入库）两表。
-- 用法：mysql -u <用户> -p bookstore < sql/migration-2026-12-28-session-faq.sql
-- 幂等：CREATE TABLE IF NOT EXISTS，重复执行不报错、不改动已有业务数据；
--       新装库直接用 sql/bookstore.sql（已含这两张表），演示 FAQ 见 sql/demo-seed.sql。
-- 安全：auth_session.token_hash 仅存随机令牌的 SHA-256 十六进制摘要，绝不存令牌明文；
--       user_id 为软引用（无外键），与 cart_item.book_id 策略一致。

USE bookstore;

CREATE TABLE IF NOT EXISTS auth_session
(
    id varchar(64) NOT NULL PRIMARY KEY,
    token_hash varchar(64) NOT NULL,
    user_id varchar(40) NOT NULL,
    username varchar(40) NOT NULL,
    is_admin boolean NOT NULL DEFAULT FALSE,
    expires_at datetime NOT NULL,
    created_at datetime NOT NULL,
    last_seen_at datetime NOT NULL,
    CONSTRAINT auth_session_token_hash_UQ UNIQUE (token_hash),
    KEY auth_session_user_id_idx (user_id),
    KEY auth_session_expires_at_idx (expires_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS faq
(
    id varchar(64) NOT NULL PRIMARY KEY,
    question varchar(200) NOT NULL,
    answer varchar(2000) NOT NULL,
    keywords varchar(500) NOT NULL DEFAULT '',
    sort_order int NOT NULL DEFAULT 0,
    enabled boolean NOT NULL DEFAULT TRUE,
    created_at datetime NOT NULL,
    updated_at datetime NOT NULL,
    KEY faq_enabled_sort_idx (enabled, sort_order)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
