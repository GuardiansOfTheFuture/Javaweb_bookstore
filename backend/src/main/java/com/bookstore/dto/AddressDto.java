package com.bookstore.dto;

import com.bookstore.domain.UserAddressEntity;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.LocalDateTime;

/**
 * 本人地址簿列表 / 写操作响应。刻意不含 userId：目标用户只从登录会话取，
 * 前端拿到的是自己那一行的完整可展示字段；isDefault 显式标注属性名避免 boolean isXxx 命名歧义。
 */
public record AddressDto(
        String id,
        String receiver,
        String phone,
        String province,
        String city,
        String district,
        String detail,
        String label,
        @JsonProperty("isDefault") boolean isDefault,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
) {
    public static AddressDto from(UserAddressEntity e) {
        return new AddressDto(e.getId(), e.getReceiver(), e.getPhone(), e.getProvince(),
                e.getCity(), e.getDistrict(), e.getDetail(), e.getLabel(),
                Boolean.TRUE.equals(e.getIsDefault()), e.getCreatedAt(), e.getUpdatedAt());
    }
}
