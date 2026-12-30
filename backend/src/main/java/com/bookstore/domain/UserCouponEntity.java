package com.bookstore.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import java.time.LocalDateTime;

/** 用户已领取的优惠券：UNUSED → USED（下单占用，取消订单回退）/ EXPIRED（到期作废）。 */
@Entity
@Table(name = "user_coupon", indexes = {
        @Index(name = "user_coupon_user_status_idx", columnList = "user_id, status"),
        @Index(name = "user_coupon_coupon_user_idx", columnList = "coupon_id, user_id")
})
public class UserCouponEntity {
    @Id
    @Column(name = "id", length = 40, nullable = false)
    private String id;

    @Column(name = "coupon_id", length = 40, nullable = false)
    private String couponId;

    @Column(name = "user_id", length = 40, nullable = false)
    private String userId;

    @Column(name = "status", length = 20, nullable = false)
    private String status;

    @Column(name = "received_at", nullable = false)
    private LocalDateTime receivedAt;

    @Column(name = "used_at")
    private LocalDateTime usedAt;

    @Column(name = "order_id", length = 40)
    private String orderId;

    @Column(name = "expires_at", nullable = false)
    private LocalDateTime expiresAt;

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }
    public String getCouponId() { return couponId; }
    public void setCouponId(String couponId) { this.couponId = couponId; }
    public String getUserId() { return userId; }
    public void setUserId(String userId) { this.userId = userId; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public LocalDateTime getReceivedAt() { return receivedAt; }
    public void setReceivedAt(LocalDateTime receivedAt) { this.receivedAt = receivedAt; }
    public LocalDateTime getUsedAt() { return usedAt; }
    public void setUsedAt(LocalDateTime usedAt) { this.usedAt = usedAt; }
    public String getOrderId() { return orderId; }
    public void setOrderId(String orderId) { this.orderId = orderId; }
    public LocalDateTime getExpiresAt() { return expiresAt; }
    public void setExpiresAt(LocalDateTime expiresAt) { this.expiresAt = expiresAt; }
}
