-- Javaweb_bookstore 演示假数据（demo seed，2026-12-27）
-- 明确标注 demo：所有 id 以 demo- 开头，与真实数据隔离；不含真实个人信息/密钥。
-- 幂等：可重复执行（INSERT ... ON DUPLICATE KEY UPDATE）。
-- 用法：先执行 sql/bookstore.sql 建表，再 mysql -u <用户> -p bookstore < sql/demo-seed.sql
-- 演示账号：demo / demo123456（口令以 PBKDF2 哈希存储；仅演示，勿用于生产）
-- 清理：执行 sql/demo-cleanup.sql 一键删除全部 demo 数据。
USE bookstore;
SET NAMES utf8mb4;

INSERT INTO category(id,name,description) VALUES('demo-cat-tech','计算机与AI','编程、算法与人工智能') ON DUPLICATE KEY UPDATE name=VALUES(name),description=VALUES(description);
INSERT INTO category(id,name,description) VALUES('demo-cat-lit','文学小说','中外文学与故事') ON DUPLICATE KEY UPDATE name=VALUES(name),description=VALUES(description);
INSERT INTO category(id,name,description) VALUES('demo-cat-life','生活成长','心理、习惯与人生') ON DUPLICATE KEY UPDATE name=VALUES(name),description=VALUES(description);
INSERT INTO category(id,name,description) VALUES('demo-cat-biz','商业财经','商业、投资与管理') ON DUPLICATE KEY UPDATE name=VALUES(name),description=VALUES(description);

INSERT INTO book(id,name,author,price,image,description,category_id) VALUES('demo-book-01','深入理解计算机系统','演示作者·陈晓',89.0,'demo-book-01.svg','从程序员视角讲透计算机系统，适合打基础。','demo-cat-tech') ON DUPLICATE KEY UPDATE name=VALUES(name),author=VALUES(author),price=VALUES(price),image=VALUES(image),description=VALUES(description),category_id=VALUES(category_id);
INSERT INTO book(id,name,author,price,image,description,category_id) VALUES('demo-book-02','人工智能导论','演示作者·李想',76.5,'demo-book-02.svg','机器学习与深度学习入门，含知识库与检索增强生成章节。','demo-cat-tech') ON DUPLICATE KEY UPDATE name=VALUES(name),author=VALUES(author),price=VALUES(price),image=VALUES(image),description=VALUES(description),category_id=VALUES(category_id);
INSERT INTO book(id,name,author,price,image,description,category_id) VALUES('demo-book-03','算法图解','演示作者·王岚',58.0,'demo-book-03.svg','用图讲清常用算法，面试与课程都适用。','demo-cat-tech') ON DUPLICATE KEY UPDATE name=VALUES(name),author=VALUES(author),price=VALUES(price),image=VALUES(image),description=VALUES(description),category_id=VALUES(category_id);
INSERT INTO book(id,name,author,price,image,description,category_id) VALUES('demo-book-04','Java Web 开发实战','演示作者·赵工',69.0,'demo-book-04.svg','Servlet、JSP 与 MVC 分层实战，正是本项目技术栈。','demo-cat-tech') ON DUPLICATE KEY UPDATE name=VALUES(name),author=VALUES(author),price=VALUES(price),image=VALUES(image),description=VALUES(description),category_id=VALUES(category_id);
INSERT INTO book(id,name,author,price,image,description,category_id) VALUES('demo-book-05','活着','演示作者·余华风',39.8,'demo-book-05.svg','演示书目：一个普通人的一生，命运与韧性。','demo-cat-lit') ON DUPLICATE KEY UPDATE name=VALUES(name),author=VALUES(author),price=VALUES(price),image=VALUES(image),description=VALUES(description),category_id=VALUES(category_id);
INSERT INTO book(id,name,author,price,image,description,category_id) VALUES('demo-book-06','三体（演示版）','演示作者·刘慈欣风',68.0,'demo-book-06.svg','演示书目：地球文明与三体文明的相遇。','demo-cat-lit') ON DUPLICATE KEY UPDATE name=VALUES(name),author=VALUES(author),price=VALUES(price),image=VALUES(image),description=VALUES(description),category_id=VALUES(category_id);
INSERT INTO book(id,name,author,price,image,description,category_id) VALUES('demo-book-07','小王子（演示版）','演示作者·圣埃克苏佩里风',32.0,'demo-book-07.svg','演示书目：写给大人的童话。','demo-cat-lit') ON DUPLICATE KEY UPDATE name=VALUES(name),author=VALUES(author),price=VALUES(price),image=VALUES(image),description=VALUES(description),category_id=VALUES(category_id);
INSERT INTO book(id,name,author,price,image,description,category_id) VALUES('demo-book-08','原子习惯','演示作者·詹姆斯风',54.0,'demo-book-08.svg','微小习惯复利成长的实操方法。','demo-cat-life') ON DUPLICATE KEY UPDATE name=VALUES(name),author=VALUES(author),price=VALUES(price),image=VALUES(image),description=VALUES(description),category_id=VALUES(category_id);
INSERT INTO book(id,name,author,price,image,description,category_id) VALUES('demo-book-09','被讨厌的勇气','演示作者·岸见风',45.0,'demo-book-09.svg','阿德勒心理学入门，课题分离。','demo-cat-life') ON DUPLICATE KEY UPDATE name=VALUES(name),author=VALUES(author),price=VALUES(price),image=VALUES(image),description=VALUES(description),category_id=VALUES(category_id);
INSERT INTO book(id,name,author,price,image,description,category_id) VALUES('demo-book-10','穷查理宝典','演示作者·芒格风',88.0,'demo-book-10.svg','多元思维模型与投资智慧。','demo-cat-biz') ON DUPLICATE KEY UPDATE name=VALUES(name),author=VALUES(author),price=VALUES(price),image=VALUES(image),description=VALUES(description),category_id=VALUES(category_id);
INSERT INTO book(id,name,author,price,image,description,category_id) VALUES('demo-book-11','从0到1','演示作者·蒂尔风',49.0,'demo-book-11.svg','创业与创新：从无到有创造价值。','demo-cat-biz') ON DUPLICATE KEY UPDATE name=VALUES(name),author=VALUES(author),price=VALUES(price),image=VALUES(image),description=VALUES(description),category_id=VALUES(category_id);
INSERT INTO book(id,name,author,price,image,description,category_id) VALUES('demo-book-12','检索增强生成实战','演示作者·浩哥同行',79.0,'demo-book-12.svg','RAG、知识库构建与可信生成，演示书目。','demo-cat-tech') ON DUPLICATE KEY UPDATE name=VALUES(name),author=VALUES(author),price=VALUES(price),image=VALUES(image),description=VALUES(description),category_id=VALUES(category_id);

INSERT INTO user(id,username,password,phone,cellphone,email,address) VALUES('demo-user-01','demo','pbkdf2$120000$ZGVtby1zYWx0LTIwMjYhIQ==$CQGAmHOI/LXFSnyxhHjY8qUGDDkx6s567tg0NT2LZU4=','010-00000000','13800000000','demo@example.com','演示地址·书店路 1 号') ON DUPLICATE KEY UPDATE password=VALUES(password),phone=VALUES(phone),cellphone=VALUES(cellphone),email=VALUES(email),address=VALUES(address);
INSERT INTO orders(id,ordertime,price,state,user_id) VALUES('demo-order-01','2026-12-20 10:30:00',147.0,1,'demo-user-01') ON DUPLICATE KEY UPDATE price=VALUES(price),state=VALUES(state);
INSERT INTO orders(id,ordertime,price,state,user_id) VALUES('demo-order-02','2026-12-26 15:00:00',79.0,0,'demo-user-01') ON DUPLICATE KEY UPDATE price=VALUES(price),state=VALUES(state);
INSERT INTO orderitem(id,quantity,price,order_id,book_id) VALUES('demo-item-01',1,89.0,'demo-order-01','demo-book-01') ON DUPLICATE KEY UPDATE quantity=VALUES(quantity),price=VALUES(price);
INSERT INTO orderitem(id,quantity,price,order_id,book_id) VALUES('demo-item-02',1,58.0,'demo-order-01','demo-book-03') ON DUPLICATE KEY UPDATE quantity=VALUES(quantity),price=VALUES(price);
INSERT INTO orderitem(id,quantity,price,order_id,book_id) VALUES('demo-item-03',1,79.0,'demo-order-02','demo-book-12') ON DUPLICATE KEY UPDATE quantity=VALUES(quantity),price=VALUES(price);
