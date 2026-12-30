-- Folio Bookstore 营销演示数据（MySQL，可选导入）：3 张优惠券，不预置秒杀活动/不改动图书库存。
-- 用法：mysql -u <用户> -p bookstore < sql/demo-marketing-seed.sql
-- 幂等：ON DUPLICATE KEY UPDATE 只更新模板展示字段，不重置 issued_count，重复导入不影响已发券。

USE bookstore;

INSERT INTO coupon(id,name,description,type,threshold_amount,discount_value,total_count,issued_count,per_user_limit,valid_from,valid_until,status,created_at,updated_at)
VALUES('demo-coupon-01','满 100 减 20','全场图书可用，每人限领 2 张；与秒杀订单不叠加。','FIXED',100.0,20.0,500,0,2,'2026-01-01 00:00:00','2027-12-31 23:59:59','ACTIVE','2026-12-30 00:00:00','2026-12-30 00:00:00')
ON DUPLICATE KEY UPDATE name=VALUES(name),description=VALUES(description),type=VALUES(type),threshold_amount=VALUES(threshold_amount),discount_value=VALUES(discount_value),total_count=VALUES(total_count),per_user_limit=VALUES(per_user_limit),valid_from=VALUES(valid_from),valid_until=VALUES(valid_until),status=VALUES(status),updated_at=VALUES(updated_at);

INSERT INTO coupon(id,name,description,type,threshold_amount,discount_value,total_count,issued_count,per_user_limit,valid_from,valid_until,status,created_at,updated_at)
VALUES('demo-coupon-02','满 60 减 10','全场图书可用，每人限领 1 张；适合凑单买两本好书。','FIXED',60.0,10.0,300,0,1,'2026-01-01 00:00:00','2027-12-31 23:59:59','ACTIVE','2026-12-30 00:01:00','2026-12-30 00:01:00')
ON DUPLICATE KEY UPDATE name=VALUES(name),description=VALUES(description),type=VALUES(type),threshold_amount=VALUES(threshold_amount),discount_value=VALUES(discount_value),total_count=VALUES(total_count),per_user_limit=VALUES(per_user_limit),valid_from=VALUES(valid_from),valid_until=VALUES(valid_until),status=VALUES(status),updated_at=VALUES(updated_at);

INSERT INTO coupon(id,name,description,type,threshold_amount,discount_value,total_count,issued_count,per_user_limit,valid_from,valid_until,status,created_at,updated_at)
VALUES('demo-coupon-03','满 80 享 8.5 折','全场图书可用，每人限领 1 张；结算时按折后比例自动重算。','PERCENT',80.0,0.85,200,0,1,'2026-01-01 00:00:00','2027-12-31 23:59:59','ACTIVE','2026-12-30 00:02:00','2026-12-30 00:02:00')
ON DUPLICATE KEY UPDATE name=VALUES(name),description=VALUES(description),type=VALUES(type),threshold_amount=VALUES(threshold_amount),discount_value=VALUES(discount_value),total_count=VALUES(total_count),per_user_limit=VALUES(per_user_limit),valid_from=VALUES(valid_from),valid_until=VALUES(valid_until),status=VALUES(status),updated_at=VALUES(updated_at);
