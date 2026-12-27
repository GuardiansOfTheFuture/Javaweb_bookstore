-- H2 演示数据：与 sql/demo-seed.sql 内容一致（4 分类 / 12 本演示书 / demo 账号 / 2 笔订单 / 3 条明细）。
-- 演示库存同为 demo 假数据：demo-book-06（三体）=0 缺货，demo-book-10（穷查理宝典）=NULL 未知，其余 >0。
-- 仅由 application-h2.yml 加载；显式标注 demo，禁止用于生产。
-- 差异：demo-seed.sql 使用 MySQL 的 ON DUPLICATE KEY UPDATE，这里改用 H2 的 MERGE INTO KEY(id)。

MERGE INTO category (id, name, description) KEY(id) VALUES ('demo-cat-tech', '计算机与AI', '编程、算法与人工智能');
MERGE INTO category (id, name, description) KEY(id) VALUES ('demo-cat-lit', '文学小说', '中外文学与故事');
MERGE INTO category (id, name, description) KEY(id) VALUES ('demo-cat-life', '生活成长', '心理、习惯与人生');
MERGE INTO category (id, name, description) KEY(id) VALUES ('demo-cat-biz', '商业财经', '商业、投资与管理');

MERGE INTO book (id, name, author, price, image, description, category_id, stock) KEY(id) VALUES ('demo-book-01', '深入理解计算机系统', 'Randal E. Bryant / David R. O''Hallaron', 89.0, 'demo-book-01.jpg', '从程序员视角讲透计算机系统，适合打基础。封面来源 Open Library。', 'demo-cat-tech', 12);
MERGE INTO book (id, name, author, price, image, description, category_id, stock) KEY(id) VALUES ('demo-book-02', '人工智能：一种现代方法', 'Stuart Russell / Peter Norvig', 76.5, 'demo-book-02.jpg', '人工智能经典教材，搜索、推理与机器学习。封面来源 Open Library。', 'demo-cat-tech', 8);
MERGE INTO book (id, name, author, price, image, description, category_id, stock) KEY(id) VALUES ('demo-book-03', '算法导论', 'Thomas H. Cormen 等', 58.0, 'demo-book-03.jpg', '算法设计与分析经典教材。封面来源 Open Library。', 'demo-cat-tech', 5);
MERGE INTO book (id, name, author, price, image, description, category_id, stock) KEY(id) VALUES ('demo-book-04', '数据密集型应用系统设计', 'Martin Kleppmann', 69.0, 'demo-book-04.jpg', '分布式系统、存储与数据流设计。封面来源 Open Library。', 'demo-cat-tech', 3);
MERGE INTO book (id, name, author, price, image, description, category_id, stock) KEY(id) VALUES ('demo-book-05', '人类简史', 'Yuval Noah Harari', 39.8, 'demo-book-05.jpg', '从认知革命到科学革命的人类叙事。封面来源 Open Library。', 'demo-cat-lit', 20);
MERGE INTO book (id, name, author, price, image, description, category_id, stock) KEY(id) VALUES ('demo-book-06', '三体', '刘慈欣', 68.0, 'demo-book-06.jpg', '地球文明与三体文明的相遇。封面来源 Open Library。', 'demo-cat-lit', 0);
MERGE INTO book (id, name, author, price, image, description, category_id, stock) KEY(id) VALUES ('demo-book-07', '小王子', 'Antoine de Saint-Exupéry', 32.0, 'demo-book-07.jpg', '写给大人的童话。封面来源 Open Library。', 'demo-cat-lit', 15);
MERGE INTO book (id, name, author, price, image, description, category_id, stock) KEY(id) VALUES ('demo-book-08', '原子习惯', 'James Clear', 54.0, 'demo-book-08.jpg', '微小习惯复利成长的实操方法。封面来源 Open Library。', 'demo-cat-life', 6);
MERGE INTO book (id, name, author, price, image, description, category_id, stock) KEY(id) VALUES ('demo-book-09', '被讨厌的勇气', '岸见一郎 / 古贺史健', 45.0, 'demo-book-09.jpg', '阿德勒心理学入门，课题分离。封面来源 Open Library。', 'demo-cat-life', 4);
MERGE INTO book (id, name, author, price, image, description, category_id, stock) KEY(id) VALUES ('demo-book-10', '穷查理宝典', 'Charlie Munger', 88.0, 'demo-book-10.jpg', '多元思维模型与投资智慧。封面来源 Open Library。', 'demo-cat-biz', NULL);
MERGE INTO book (id, name, author, price, image, description, category_id, stock) KEY(id) VALUES ('demo-book-11', '从0到1', 'Peter Thiel', 49.0, 'demo-book-11.jpg', '创业与创新：从无到有创造价值。封面来源 Open Library。', 'demo-cat-biz', 9);
MERGE INTO book (id, name, author, price, image, description, category_id, stock) KEY(id) VALUES ('demo-book-12', '代码整洁之道', 'Robert C. Martin', 79.0, 'demo-book-12.jpg', '写可读、可维护代码的实践。封面来源 Open Library。', 'demo-cat-tech', 7);

MERGE INTO "user" (id, username, password, phone, cellphone, email, address) KEY(id) VALUES ('demo-user-01', 'demo', 'pbkdf2$120000$ZGVtby1zYWx0LTIwMjYhIQ==$CQGAmHOI/LXFSnyxhHjY8qUGDDkx6s567tg0NT2LZU4=', '010-00000000', '13800000000', 'demo@example.com', '演示地址·书店路 1 号');
MERGE INTO orders (id, ordertime, price, state, user_id) KEY(id) VALUES ('demo-order-01', TIMESTAMP '2026-12-20 10:30:00', 147.0, TRUE, 'demo-user-01');
MERGE INTO orders (id, ordertime, price, state, user_id) KEY(id) VALUES ('demo-order-02', TIMESTAMP '2026-12-26 15:00:00', 79.0, FALSE, 'demo-user-01');
MERGE INTO orderitem (id, quantity, price, order_id, book_id) KEY(id) VALUES ('demo-item-01', 1, 89.0, 'demo-order-01', 'demo-book-01');
MERGE INTO orderitem (id, quantity, price, order_id, book_id) KEY(id) VALUES ('demo-item-02', 1, 58.0, 'demo-order-01', 'demo-book-03');
MERGE INTO orderitem (id, quantity, price, order_id, book_id) KEY(id) VALUES ('demo-item-03', 1, 79.0, 'demo-order-02', 'demo-book-12');
