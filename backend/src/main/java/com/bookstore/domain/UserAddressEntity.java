package com.bookstore.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import java.time.LocalDateTime;

/**
 * 收货地址簿行（第 13 张表）。user_id 为软引用（无外键），与 user_favorite.user_id /
 * cart_item.book_id / auth_session.user_id 风格一致：用户行缺失不影响地址行，旧库迁移无外键负担。
 *
 * is_default 由 AddressService 在同一事务内维护：有地址就有且只有一个默认地址
 * （新增设默认 / 修改设默认 / 设默认接口先清其他默认，删掉默认后最早一条自动升默认）。
 * user_id 索引支撑按本人查列表；created_at 用于「默认排第一，其余按创建时间倒序」与删默认后升默认。
 */
@Entity
@Table(name = "user_address",
        indexes = @Index(name = "user_address_user_id_idx", columnList = "user_id"))
public class UserAddressEntity {
    @Id
    @Column(name = "id", length = 40, nullable = false)
    private String id;

    @Column(name = "user_id", length = 40, nullable = false)
    private String userId;

    @Column(name = "receiver", length = 50, nullable = false)
    private String receiver;

    @Column(name = "phone", length = 20, nullable = false)
    private String phone;

    @Column(name = "province", length = 50, nullable = false)
    private String province;

    @Column(name = "city", length = 50, nullable = false)
    private String city;

    @Column(name = "district", length = 50, nullable = false)
    private String district;

    @Column(name = "detail", length = 200, nullable = false)
    private String detail;

    @Column(name = "label", length = 20)
    private String label;

    @Column(name = "is_default", nullable = false)
    private Boolean isDefault;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    /** 下单快照用：省 / 市 / 区 / 详细地址以单个空格拼成一段文本（各段均已去空白）。 */
    public String shippingText() {
        StringBuilder sb = new StringBuilder();
        for (String part : new String[]{province, city, district, detail}) {
            if (part != null && !part.isBlank()) {
                if (sb.length() > 0) sb.append(' ');
                sb.append(part);
            }
        }
        return sb.toString();
    }

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }
    public String getUserId() { return userId; }
    public void setUserId(String userId) { this.userId = userId; }
    public String getReceiver() { return receiver; }
    public void setReceiver(String receiver) { this.receiver = receiver; }
    public String getPhone() { return phone; }
    public void setPhone(String phone) { this.phone = phone; }
    public String getProvince() { return province; }
    public void setProvince(String province) { this.province = province; }
    public String getCity() { return city; }
    public void setCity(String city) { this.city = city; }
    public String getDistrict() { return district; }
    public void setDistrict(String district) { this.district = district; }
    public String getDetail() { return detail; }
    public void setDetail(String detail) { this.detail = detail; }
    public String getLabel() { return label; }
    public void setLabel(String label) { this.label = label; }
    public Boolean getIsDefault() { return isDefault; }
    public void setIsDefault(Boolean isDefault) { this.isDefault = isDefault; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
