-- Javaweb_bookstore 幂等迁移脚本（2026-12-28，MySQL 8）
-- 面向已有旧库：新增第 14 张表 user_notification（站内通知：订单状态变更自动通知、未读徽标、标记已读）。
-- 用法：mysql -u <用户> -p bookstore < sql/migration-2026-12-28-notifications.sql
-- 幂等：CREATE TABLE IF NOT EXISTS（联合索引 (user_id, is_read, created_at) 写在建表语句内，无需额外 ALTER），
--       重复执行不报错、不改动已有业务数据或已有通知行；
--       新装库直接用 sql/bookstore.sql（已含此表），无需执行本脚本。
-- 通知表不灌任何假数据：空表 / 未读数 0 表示当前没有通知，是真实空状态；只由真实订单流转产生行。
-- 取舍：user_id / related_order_id 均为软引用（无外键），与 admin_audit_log.target_id / user_address.user_id
--       风格一致；后台删除订单或用户不被通知行外键阻塞，站内通知写入独立事务也不依赖未提交订单行。
--       本功能只写订单状态通知文案，不涉及支付/退款/运费/退换期限承诺，也不接短信/邮件外部渠道。

USE bookstore;

CREATE TABLE IF NOT EXISTS user_notification
(
    id varchar(40) NOT NULL PRIMARY KEY,
    user_id varchar(40) NOT NULL,
    type varchar(30) NOT NULL,
    title varchar(100) NOT NULL,
    content varchar(500) NOT NULL,
    related_order_id varchar(40) NULL,
    is_read boolean NOT NULL DEFAULT false,
    created_at datetime NOT NULL,
    read_at datetime NULL,
    KEY user_notification_user_unread_created_idx (user_id, is_read, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
