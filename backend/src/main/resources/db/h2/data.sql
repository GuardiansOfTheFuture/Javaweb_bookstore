-- H2 演示数据：与 sql/demo-seed.sql 内容一致（4 分类 / 12 本演示书 / demo 账号 / 2 笔订单 / 3 条明细 / 7 条 demo FAQ）。
-- 演示库存同为 demo 假数据：demo-book-06（三体）=0 缺货，demo-book-10（穷查理宝典）=NULL 未知，其余 >0。
-- demo FAQ 为从旧版 KnowledgeBase 原样迁入的 7 条种子（id 全 demo-faq- 前缀）；运费/退换两条仍保留
-- 「暂未维护固定标准」的口径，未编造任何运费或退换期限。
-- 仅由 application-h2.yml 加载；显式标注 demo，禁止用于生产。
-- 差异：demo-seed.sql 使用 MySQL 的 ON DUPLICATE KEY UPDATE，这里改用 H2 的 MERGE INTO KEY(id)。
-- 分类 sort_order 与 demo-seed.sql 一致：商业财经(1) → 文学小说(2) → 生活成长(3) → 计算机与AI(4)。

MERGE INTO category (id, name, description, sort_order) KEY(id) VALUES ('demo-cat-biz', '商业财经', '商业、投资与管理', 1);
MERGE INTO category (id, name, description, sort_order) KEY(id) VALUES ('demo-cat-lit', '文学小说', '中外文学与故事', 2);
MERGE INTO category (id, name, description, sort_order) KEY(id) VALUES ('demo-cat-life', '生活成长', '心理、习惯与人生', 3);
MERGE INTO category (id, name, description, sort_order) KEY(id) VALUES ('demo-cat-tech', '计算机与AI', '编程、算法与人工智能', 4);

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
-- 只按既有 state 回填 status 与迁移规则一致（true→SHIPPED，false→PENDING），不新增/编造任何演示订单状态。
UPDATE orders SET status = CASE WHEN state = TRUE THEN 'SHIPPED' ELSE 'PENDING' END
WHERE id IN ('demo-order-01', 'demo-order-02') AND (status IS NULL OR status = '');
MERGE INTO orderitem (id, quantity, price, order_id, book_id) KEY(id) VALUES ('demo-item-01', 1, 89.0, 'demo-order-01', 'demo-book-01');
MERGE INTO orderitem (id, quantity, price, order_id, book_id) KEY(id) VALUES ('demo-item-02', 1, 58.0, 'demo-order-01', 'demo-book-03');
MERGE INTO orderitem (id, quantity, price, order_id, book_id) KEY(id) VALUES ('demo-item-03', 1, 79.0, 'demo-order-02', 'demo-book-12');

-- 7 条 demo FAQ（从旧版代码内种子原样迁入，内容未改写；keywords 逗号分隔）
MERGE INTO faq (id, question, answer, keywords, sort_order, enabled, created_at, updated_at) KEY(id) VALUES ('demo-faq-01', '怎么买书？下单流程是什么？', '先注册并登录账号，在首页或分类里找到想买的书，加入购物车后到购物车页面确认数量，再提交订单即可。提交后可以在「我的订单」里查看订单状态。', '买书,下单,购买,购物车,流程,怎么买', 1, TRUE, TIMESTAMP '2026-12-28 00:00:00', TIMESTAMP '2026-12-28 00:00:00');
MERGE INTO faq (id, question, answer, keywords, sort_order, enabled, created_at, updated_at) KEY(id) VALUES ('demo-faq-02', '运费怎么算？多久发货？', '运费和发货时效以提交订单时页面显示为准，本店暂未在知识库里维护固定运费标准；如果页面没有显示，请先不要付款，联系店主确认。', '运费,邮费,发货,快递,配送,多久', 2, TRUE, TIMESTAMP '2026-12-28 00:00:00', TIMESTAMP '2026-12-28 00:00:00');
MERGE INTO faq (id, question, answer, keywords, sort_order, enabled, created_at, updated_at) KEY(id) VALUES ('demo-faq-03', '可以退货或换货吗？', '退换货规则以订单页面和店主确认为准，本店暂未在知识库里维护固定的退换期限。收到书后如有破损或错发，请保留订单信息联系店主处理。', '退货,换货,退款,破损,错发', 3, TRUE, TIMESTAMP '2026-12-28 00:00:00', TIMESTAMP '2026-12-28 00:00:00');
MERGE INTO faq (id, question, answer, keywords, sort_order, enabled, created_at, updated_at) KEY(id) VALUES ('demo-faq-04', '怎么注册和登录？忘记密码怎么办？', '点击首页的注册入口填写用户名、密码和联系方式即可注册，注册后用用户名和密码登录。当前版本还没有自助找回密码功能，忘记密码请联系店主重置。', '注册,登录,账号,密码,忘记', 4, TRUE, TIMESTAMP '2026-12-28 00:00:00', TIMESTAMP '2026-12-28 00:00:00');
MERGE INTO faq (id, question, answer, keywords, sort_order, enabled, created_at, updated_at) KEY(id) VALUES ('demo-faq-05', '怎么查看我的订单？', '登录后进入「我的订单」即可查看自己提交过的订单和明细；未登录时看不到订单，请先登录再查看。', '订单,我的订单,查看订单,订单状态', 5, TRUE, TIMESTAMP '2026-12-28 00:00:00', TIMESTAMP '2026-12-28 00:00:00');
MERGE INTO faq (id, question, answer, keywords, sort_order, enabled, created_at, updated_at) KEY(id) VALUES ('demo-faq-06', '书的价格和库存准确吗？', '价格以书目页面和提交订单时显示的为准。库存以书目页、购物车和知识库检索结果中显示的为准：「库存 N」表示当前在售 N 本，「缺货」表示暂时无货，「库存未知」表示尚未维护库存数据；未维护库存的书如需要确认，下单前可联系店主。', '价格,库存,有货,缺货,多少钱', 6, TRUE, TIMESTAMP '2026-12-28 00:00:00', TIMESTAMP '2026-12-28 00:00:00');
MERGE INTO faq (id, question, answer, keywords, sort_order, enabled, created_at, updated_at) KEY(id) VALUES ('demo-faq-07', '能推荐几本书吗？', '可以告诉 AI 助手你喜欢的作者、题材或书名关键词，它会先在本店书目里检索再推荐；只会推荐书目里真实存在的书，不会编造书名和价格。', '推荐,荐书,好看,书单', 7, TRUE, TIMESTAMP '2026-12-28 00:00:00', TIMESTAMP '2026-12-28 00:00:00');
