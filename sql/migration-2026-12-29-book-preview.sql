-- Javaweb_bookstore 幂等迁移脚本（2026-12-29，MySQL 8）
-- 面向已有旧库：新增第 16 张表 book_preview_chapter（图书试读章节）。
-- 用法：mysql -u <用户> -p bookstore < sql/migration-2026-12-29-book-preview.sql
-- 幂等：CREATE TABLE IF NOT EXISTS，唯一约束与索引在建表语句内一次建好；
--       重复执行不报错、不改动已有业务数据；新装库直接用 sql/bookstore.sql（已含此表），无需执行本脚本。
-- 本脚本只建表结构，不往生产库灌演示正文；演示试读种子见 sql/demo-seed.sql（demo- 前缀，幂等可重复执行）。
-- 外键与删书：book_id 引用 book(id) ON DELETE CASCADE，删除图书时其试读章节随之删除，不阻塞后台删书。

USE bookstore;

CREATE TABLE IF NOT EXISTS book_preview_chapter
(
    id varchar(40) NOT NULL PRIMARY KEY,
    book_id varchar(40) NOT NULL,
    chapter_no int NOT NULL,
    title varchar(200) NOT NULL,
    content mediumtext NOT NULL,
    char_count int NOT NULL,
    created_at datetime NOT NULL,
    updated_at datetime NOT NULL,
    CONSTRAINT book_preview_chapter_book_FK FOREIGN KEY (book_id) REFERENCES book(id) ON DELETE CASCADE,
    CONSTRAINT book_preview_chapter_book_no_UQ UNIQUE (book_id, chapter_no),
    KEY book_preview_chapter_book_idx (book_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
