-- Javaweb_bookstore 幂等迁移脚本（2026-12-28，MySQL 8）
-- 面向已有旧库：新增第 9 张表 admin_audit_log（后台操作审计，只追加 / 后台只读查询）。
-- 用法：mysql -u <用户> -p bookstore < sql/migration-2026-12-28-admin-audit.sql
-- 幂等：CREATE TABLE IF NOT EXISTS，重复执行不报错、不改动已有业务数据或已有审计行；
--       新装库直接用 sql/bookstore.sql（已含此表），无需执行本脚本。
-- 审计表不灌任何假数据：空状态要真实，仅由后台写操作产生行。
-- 取舍：审计写入失败只打 warn 日志，不回滚已成功的业务操作、不让接口 500；
--       target_type / target_id 为软引用（无外键），与 cart_item / auth_session 一致；
--       summary 绝不写口令、令牌或密钥。

USE bookstore;

CREATE TABLE IF NOT EXISTS admin_audit_log
(
    id varchar(64) NOT NULL PRIMARY KEY,
    admin_username varchar(40) NOT NULL,
    action varchar(40) NOT NULL,
    target_type varchar(40) NOT NULL,
    target_id varchar(64) NULL,
    summary varchar(500) NOT NULL,
    created_at datetime NOT NULL,
    KEY admin_audit_log_created_at_idx (created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
