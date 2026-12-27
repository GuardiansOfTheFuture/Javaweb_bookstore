-- Javaweb_bookstore 数据库建表脚本
-- 来源：由 BookStore/readme.txt（GBK 编码）中的建表 SQL 抽取转码为 UTF-8，
-- 表结构与原文件保持一致，仅统一缩进，并为建库语句补了 IF NOT EXISTS 与 USE。
-- 用法：mysql -u <用户名> -p < sql/bookstore.sql
-- 注意：脚本不含任何真实账号口令；数据库连接信息请改 BookStore/src/c3p0-config.xml。
-- 口令列存 PBKDF2 哈希（utils.PasswordHasher），需 varchar(255)；已有旧库先执行：
--   ALTER TABLE user MODIFY password varchar(255) NOT NULL;
-- 旧明文行会在用户下次登录成功后自动升级为哈希，无需手工改数据。
-- 2026-12-28 新增 book.stock（可空整数：NULL=未维护/未知，0=缺货，>0=在售库存）与 cart_item 表；
-- 已有旧库请执行幂等迁移脚本 sql/migration-2026-12-28-stock-cart.sql。

CREATE DATABASE IF NOT EXISTS bookstore;
USE bookstore;

create table category
(
    id varchar(40) primary key,
    name varchar(100) not null unique,
    description varchar(255)
);

create table book
(
    id varchar(40) primary key,
    name varchar(100) not null unique,
    author varchar(100) not null,
    price double not null,
    image varchar(100),
    description varchar(255),
    category_id varchar(40),
    stock int null comment 'NULL=未维护/未知, 0=缺货, >0=在售库存',
    constraint category_id_FK foreign key(category_id) references category(id)
);

create table cart_item
(
    id varchar(40) primary key,
    cart_token varchar(100) not null,
    book_id varchar(40) not null,
    quantity int not null,
    created_at datetime not null,
    updated_at datetime not null,
    constraint cart_item_token_book_UQ unique(cart_token, book_id)
);
-- book_id 采用软引用（不建外键）：后台删除图书时不会因购物车残留而失败；
-- CartService 读取购物车时会过滤失效书并给出人话提示、顺带清理残留行。
create index cart_item_cart_token_idx on cart_item(cart_token);

create table user
(
    id varchar(40) primary key,
    username varchar(40) not null unique,
    password varchar(255) not null,
    phone varchar(40) not null,
    cellphone varchar(40) not null,
    email varchar(40) not null,
    address varchar(255) not null
);

create table orders
(
    id varchar(40) primary key,
    ordertime datetime not null,
    price double not null,
    state boolean,
    user_id varchar(40),
    constraint user_id_FK foreign key(user_id) references user(id)
);

create table orderitem
(
    id varchar(40) primary key,
    quantity int,
    price double,
    order_id varchar(40),
    book_id varchar(40),
    constraint order_id_FK foreign key(order_id) references orders(id),
    constraint book_id_FK foreign key(book_id) references book(id)
);
