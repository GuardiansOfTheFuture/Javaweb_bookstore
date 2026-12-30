package com.bookstore.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.LocalDateTime;

@Entity
@Table(name = "orders", uniqueConstraints = {
        @UniqueConstraint(name = "orders_user_idempotency_UQ", columnNames = {"user_id", "idempotency_key"})
}, indexes = {
        // 我的订单分页：user_id 过滤 + ordertime 倒序（幂等唯一约束只覆盖 user_id 前缀、帮不了排序）
        @Index(name = "orders_user_ordertime_idx", columnList = "user_id, ordertime"),
        // 后台按状态列表 + 数据概览近 7 日 ordertime 范围聚合
        @Index(name = "orders_status_ordertime_idx", columnList = "status, ordertime")
})
public class OrderEntity {
    @Id
    @Column(name = "id", length = 40, nullable = false)
    private String id;

    @Column(name = "ordertime", nullable = false)
    private LocalDateTime ordertime;

    /** Sum of orderitem.price (each item price = unit price * quantity), matching legacy schema semantics. */
    @Column(name = "price", nullable = false)
    private double price;

    /** 旧兼容布尔列：与 status 保持同步（SHIPPED/COMPLETED=true，PENDING/CANCELLED=false）。 */
    @Column(name = "state")
    private Boolean state;

    /** PENDING / SHIPPED / COMPLETED / CANCELLED；老行未回填时读取按 state 推导。 */
    @Column(name = "status", length = 20)
    private String status;

    @Column(name = "shipped_at")
    private LocalDateTime shippedAt;

    @Column(name = "completed_at")
    private LocalDateTime completedAt;

    @Column(name = "cancelled_at")
    private LocalDateTime cancelledAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id")
    private UserEntity user;

    /** 下单时收货快照（纯文本拷贝，可空）：地址簿之后改/删都不影响历史订单；历史订单为 null。 */
    @Column(name = "receiver_name", length = 50)
    private String receiverName;

    @Column(name = "receiver_phone", length = 20)
    private String receiverPhone;

    @Column(name = "shipping_address", length = 500)
    private String shippingAddress;

    /** 下单幂等键（可空，最长 64）：NULL=旧流程不带键（MySQL/H2 唯一约束允许多行 NULL 互不冲突）。 */
    @Column(name = "idempotency_key", length = 64, nullable = true)
    private String idempotencyKey;

    /** 买家下单备注（选填，最长 200，trim 后存；未填/历史订单为 null）。只给商家看，不进通知与搜索。 */
    @Column(name = "buyer_remark", length = 200)
    private String buyerRemark;

    /** 本单使用的优惠券模板 id（可空，CouponService.applyToOrder 写入）；具体核销的用户券经 user_coupon.order_id 绑定，取消时只回退仍绑定本单的那张。 */
    @Column(name = "coupon_id", length = 40)
    private String couponId;

    @Column(name = "coupon_name", length = 100)
    private String couponName;

    @Column(name = "discount_amount")
    private Double discountAmount;

    /** NORMAL=普通购物车下单；SECKILL=秒杀活动异步落单（不重复扣数据库活动库存之外的书库存）。 */
    @Column(name = "source", length = 20)
    private String source;

    /** 秒杀请求 id（可空，唯一），用于 MQ 至少一次投递下的落单幂等。 */
    @Column(name = "seckill_request_id", length = 64, unique = true)
    private String seckillRequestId;

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }
    public LocalDateTime getOrdertime() { return ordertime; }
    public void setOrdertime(LocalDateTime ordertime) { this.ordertime = ordertime; }
    public double getPrice() { return price; }
    public void setPrice(double price) { this.price = price; }
    public Boolean getState() { return state; }
    public void setState(Boolean state) { this.state = state; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public LocalDateTime getShippedAt() { return shippedAt; }
    public void setShippedAt(LocalDateTime shippedAt) { this.shippedAt = shippedAt; }
    public LocalDateTime getCompletedAt() { return completedAt; }
    public void setCompletedAt(LocalDateTime completedAt) { this.completedAt = completedAt; }
    public LocalDateTime getCancelledAt() { return cancelledAt; }
    public void setCancelledAt(LocalDateTime cancelledAt) { this.cancelledAt = cancelledAt; }

    public OrderStatus resolvedStatus() { return OrderStatus.fromStored(status, state); }

    /** 同步写 status 与旧 state 布尔列，保证两列不漂移。 */
    public void applyStatus(OrderStatus target) {
        this.status = target.name();
        this.state = target.legacyStateValue();
    }
    public UserEntity getUser() { return user; }
    public void setUser(UserEntity user) { this.user = user; }
    public String getReceiverName() { return receiverName; }
    public void setReceiverName(String receiverName) { this.receiverName = receiverName; }
    public String getReceiverPhone() { return receiverPhone; }
    public void setReceiverPhone(String receiverPhone) { this.receiverPhone = receiverPhone; }
    public String getShippingAddress() { return shippingAddress; }
    public void setShippingAddress(String shippingAddress) { this.shippingAddress = shippingAddress; }
    public String getIdempotencyKey() { return idempotencyKey; }
    public void setIdempotencyKey(String idempotencyKey) { this.idempotencyKey = idempotencyKey; }
    public String getBuyerRemark() { return buyerRemark; }
    public void setBuyerRemark(String buyerRemark) { this.buyerRemark = buyerRemark; }
    public String getCouponId() { return couponId; }
    public void setCouponId(String couponId) { this.couponId = couponId; }
    public String getCouponName() { return couponName; }
    public void setCouponName(String couponName) { this.couponName = couponName; }
    public double getDiscountAmount() { return discountAmount == null ? 0.0 : discountAmount; }
    public void setDiscountAmount(Double discountAmount) { this.discountAmount = discountAmount; }
    public String getSource() { return source == null || source.isBlank() ? "NORMAL" : source; }
    public void setSource(String source) { this.source = source; }
    public String getSeckillRequestId() { return seckillRequestId; }
    public void setSeckillRequestId(String seckillRequestId) { this.seckillRequestId = seckillRequestId; }
    public String getUserId() { return user == null ? null : user.getId(); }
}
