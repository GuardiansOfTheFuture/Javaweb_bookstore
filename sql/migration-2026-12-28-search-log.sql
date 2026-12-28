-- Javaweb_bookstore 幂等迁移脚本（2026-12-28，MySQL 8）
-- 面向已有旧库：新增第 15 张表 search_log（搜索日志，用于首页「热门搜索词」近 7 天真实聚合）。
-- 用法：mysql -u <用户> -p bookstore < sql/migration-2026-12-28-search-log.sql
-- 幂等：CREATE TABLE IF NOT EXISTS（索引写在建表语句内，无需额外 ALTER），
--       重复执行不报错、不改动已有业务数据或已有搜索日志行；
--       新装库直接用 sql/bookstore.sql（已含此表），无需执行本脚本。
-- 隐私口径：本表只存规范化关键词（keyword）、本次搜索总结果数（result_count）、搜索时间（created_at），
--       绝不存 user_id、IP、User-Agent、session、referer 等任何个人信息，表里根本没有这些列。
-- 空表 = 没人搜过，是真实空状态；sql/demo-seed.sql 不灌任何假搜索日志，热门词只由真实搜索产生。
-- 取舍：无外键、只追加；联合索引 (keyword, created_at) 支撑 60 秒去重预查与按词分组统计。

USE bookstore;

CREATE TABLE IF NOT EXISTS search_log
(
    id varchar(64) NOT NULL PRIMARY KEY,
    keyword varchar(50) NOT NULL,
    result_count int NOT NULL,
    created_at datetime NOT NULL,
    KEY search_log_keyword_created_at_idx (keyword, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
