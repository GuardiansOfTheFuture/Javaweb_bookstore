-- 一键清理全部 demo 演示数据（只删 id 以 demo- 开头的行，不动真实数据）
USE bookstore;
DELETE FROM cart_item WHERE book_id LIKE 'demo-%';
DELETE FROM orderitem WHERE id LIKE 'demo-%';
DELETE FROM orders WHERE id LIKE 'demo-%';
DELETE FROM book_preview_chapter WHERE id LIKE 'demo-%' OR book_id LIKE 'demo-%';
DELETE FROM stock_alert_subscription WHERE user_id LIKE 'demo-%' OR book_id LIKE 'demo-%';
DELETE FROM book WHERE id LIKE 'demo-%';
DELETE FROM user WHERE id LIKE 'demo-%';
DELETE FROM category WHERE id LIKE 'demo-%';
DELETE FROM faq WHERE id LIKE 'demo-%';
