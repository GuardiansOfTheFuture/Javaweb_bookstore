package com.bookstore.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import java.time.LocalDateTime;

/**
 * 优惠券模板（运营发放）：FIXED=满 thresholdAmount 减 value 元；PERCENT=满 thresholdAmount 后按 value（0–1 的折后比例，如 0.85=8.5折）计价。
 * issued_count 由数据库条件 UPDATE 原子递增，绝不超发；领券的具体归属见 user_coupon。
 */
@Entity
@Table(name = "coupon", indexes = {
        @Index(name = "coupon_status_time_idx", columnList = "status, valid_from, valid_until")
})
public class CouponEntity {
    @Id
    @Column(name = "id", length = 40, nullable = false)
    private String id;

    @Column(name = "name", length = 100, nullable = false)
    private String name;

    @Column(name = "description", length = 255)
    private String description;

    @Column(name = "type", length = 20, nullable = false)
    private String type;

    @Column(name = "threshold_amount", nullable = false)
    private double thresholdAmount;

    @Column(name = "discount_value", nullable = false)
    private double value;

    @Column(name = "total_count", nullable = false)
    private int totalCount;

    @Column(name = "issued_count", nullable = false)
    private int issuedCount;

    @Column(name = "per_user_limit", nullable = false)
    private int perUserLimit;

    @Column(name = "valid_from", nullable = false)
    private LocalDateTime validFrom;

    @Column(name = "valid_until", nullable = false)
    private LocalDateTime validUntil;

    @Column(name = "status", length = 20, nullable = false)
    private String status;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public String getType() { return type; }
    public void setType(String type) { this.type = type; }
    public double getThresholdAmount() { return thresholdAmount; }
    public void setThresholdAmount(double thresholdAmount) { this.thresholdAmount = thresholdAmount; }
    public double getValue() { return value; }
    public void setValue(double value) { this.value = value; }
    public int getTotalCount() { return totalCount; }
    public void setTotalCount(int totalCount) { this.totalCount = totalCount; }
    public int getIssuedCount() { return issuedCount; }
    public void setIssuedCount(int issuedCount) { this.issuedCount = issuedCount; }
    public int getPerUserLimit() { return perUserLimit; }
    public void setPerUserLimit(int perUserLimit) { this.perUserLimit = perUserLimit; }
    public LocalDateTime getValidFrom() { return validFrom; }
    public void setValidFrom(LocalDateTime validFrom) { this.validFrom = validFrom; }
    public LocalDateTime getValidUntil() { return validUntil; }
    public void setValidUntil(LocalDateTime validUntil) { this.validUntil = validUntil; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
