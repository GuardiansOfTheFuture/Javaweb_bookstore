-- H2 演示优惠券（仅演示/测试 profile 加载）：不预置秒杀活动，避免影响既有图书库存测试；
-- 秒杀活动可由运营台在运行时创建（创建时会在同一事务预扣 book.stock）。
MERGE INTO coupon (id, name, description, type, threshold_amount, discount_value, total_count, issued_count, per_user_limit, valid_from, valid_until, status, created_at, updated_at) KEY(id)
VALUES ('demo-coupon-01', '满 100 减 20', '全场图书可用，每人限领 2 张；与秒杀订单不叠加。', 'FIXED', 100.0, 20.0, 500, 0, 2, TIMESTAMP '2026-01-01 00:00:00', TIMESTAMP '2027-12-31 23:59:59', 'ACTIVE', TIMESTAMP '2026-12-30 00:00:00', TIMESTAMP '2026-12-30 00:00:00');
MERGE INTO coupon (id, name, description, type, threshold_amount, discount_value, total_count, issued_count, per_user_limit, valid_from, valid_until, status, created_at, updated_at) KEY(id)
VALUES ('demo-coupon-02', '满 60 减 10', '全场图书可用，每人限领 1 张；适合凑单买两本好书。', 'FIXED', 60.0, 10.0, 300, 0, 1, TIMESTAMP '2026-01-01 00:00:00', TIMESTAMP '2027-12-31 23:59:59', 'ACTIVE', TIMESTAMP '2026-12-30 00:01:00', TIMESTAMP '2026-12-30 00:01:00');
MERGE INTO coupon (id, name, description, type, threshold_amount, discount_value, total_count, issued_count, per_user_limit, valid_from, valid_until, status, created_at, updated_at) KEY(id)
VALUES ('demo-coupon-03', '满 80 享 8.5 折', '全场图书可用，每人限领 1 张；结算时按折后比例自动重算。', 'PERCENT', 80.0, 0.85, 200, 0, 1, TIMESTAMP '2026-01-01 00:00:00', TIMESTAMP '2027-12-31 23:59:59', 'ACTIVE', TIMESTAMP '2026-12-30 00:02:00', TIMESTAMP '2026-12-30 00:02:00');
