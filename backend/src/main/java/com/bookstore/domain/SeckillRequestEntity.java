package com.bookstore.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import java.time.LocalDateTime;

/**
 * 秒杀请求/异步落单记录：主键是客户端生成的 requestId，天然幂等。
 * QUEUED → SUCCESS（关联 orders.id）或 FAILED（message 记录人话原因）。
 */
@Entity
@Table(name = "seckill_request", indexes = {
        @Index(name = "seckill_request_activity_user_idx", columnList = "activity_id, user_id"),
        @Index(name = "seckill_request_order_idx", columnList = "order_id")
})
public class SeckillRequestEntity {
    @Id
    @Column(name = "id", length = 64, nullable = false)
    private String id;

    @Column(name = "activity_id", length = 40, nullable = false)
    private String activityId;

    @Column(name = "user_id", length = 40, nullable = false)
    private String userId;

    @Column(name = "book_id", length = 40, nullable = false)
    private String bookId;

    @Column(name = "quantity", nullable = false)
    private int quantity;

    @Column(name = "unit_price", nullable = false)
    private double unitPrice;

    @Column(name = "status", length = 20, nullable = false)
    private String status;

    @Column(name = "order_id", length = 40)
    private String orderId;

    @Column(name = "message", length = 255)
    private String message;

    /** 实际承接渠道：redis+rabbitmq / redis+local / db+rabbitmq / db+local，用于排障与运营观测。 */
    @Column(name = "channel", length = 40)
    private String channel;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }
    public String getActivityId() { return activityId; }
    public void setActivityId(String activityId) { this.activityId = activityId; }
    public String getUserId() { return userId; }
    public void setUserId(String userId) { this.userId = userId; }
    public String getBookId() { return bookId; }
    public void setBookId(String bookId) { this.bookId = bookId; }
    public int getQuantity() { return quantity; }
    public void setQuantity(int quantity) { this.quantity = quantity; }
    public double getUnitPrice() { return unitPrice; }
    public void setUnitPrice(double unitPrice) { this.unitPrice = unitPrice; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getOrderId() { return orderId; }
    public void setOrderId(String orderId) { this.orderId = orderId; }
    public String getMessage() { return message; }
    public void setMessage(String message) { this.message = message; }
    public String getChannel() { return channel; }
    public void setChannel(String channel) { this.channel = channel; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
