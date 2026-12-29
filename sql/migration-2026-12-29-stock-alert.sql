-- Javaweb_bookstore 幂等迁移脚本（2026-12-29，MySQL 8）
-- 面向已有旧库：新增第 17 张表 stock_alert_subscription（缺货到货提醒订阅）。
-- 用法：mysql -u <用户> -p bookstore < sql/migration-2026-12-29-stock-alert.sql
-- 幂等：CREATE TABLE IF NOT EXISTS（唯一约束与两个索引都写在建表语句内，无需额外 ALTER），
--       重复执行不报错、不改动既有表结构与已有业务数据；
--       新装库直接用 sql/bookstore.sql（已含此表），无需执行本脚本。
-- 取舍：user_id / book_id 均为软引用（无外键），与 user_favorite / cart_item 风格一致：
--       后台删除图书不因订阅行外键阻塞，「我的到货提醒」读取列表时过滤失效行并顺带清理残留。
-- 本表不灌任何假数据：空表表示当前无人订阅，是真实空状态；只由登录用户在缺货时点击「到货提醒我」产生行。

USE bookstore;

CREATE TABLE IF NOT EXISTS stock_alert_subscription
(
    id varchar(40) NOT NULL PRIMARY KEY,
    user_id varchar(40) NOT NULL,
    book_id varchar(40) NOT NULL,
    created_at datetime NOT NULL,
    notified_at datetime NULL,
    CONSTRAINT stock_alert_subscription_user_book_UQ UNIQUE (user_id, book_id),
    KEY stock_alert_subscription_user_id_idx (user_id),
    KEY stock_alert_subscription_book_id_idx (book_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
