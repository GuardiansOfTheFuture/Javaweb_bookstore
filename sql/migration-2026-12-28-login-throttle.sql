-- Javaweb_bookstore 幂等迁移脚本（2026-12-28，MySQL 8）
-- 面向已有旧库：新增第 10 张表 login_attempt（登录失败限流，只按用户名计失败次数与锁定到期时间）。
-- 用法：mysql -u <用户> -p bookstore < sql/migration-2026-12-28-login-throttle.sql
-- 幂等：CREATE TABLE IF NOT EXISTS，重复执行不报错、不改动已有业务数据或已有失败计数行；
--       新装库直接用 sql/bookstore.sql（已含此表），无需执行本脚本。
-- 限流表不灌任何假数据：空表表示无人连续登录失败，是真实空状态；仅由登录失败/锁定产生行。
-- 取舍：username 为主键、软引用无外键，与 cart_item / auth_session / admin_audit_log 风格一致；
--       只存用户名/次数/时间，绝不存口令明文或口令哈希尝试值；落库后重启不丢、多实例共享。

USE bookstore;

CREATE TABLE IF NOT EXISTS login_attempt
(
    username varchar(40) NOT NULL PRIMARY KEY,
    failure_count int NOT NULL DEFAULT 0,
    locked_until datetime NULL,
    last_failed_at datetime NOT NULL,
    created_at datetime NOT NULL,
    updated_at datetime NOT NULL,
    KEY login_attempt_locked_until_idx (locked_until)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
