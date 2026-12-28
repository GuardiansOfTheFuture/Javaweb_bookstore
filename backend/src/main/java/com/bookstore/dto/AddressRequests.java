package com.bookstore.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * 地址新增/修改请求体。没有 userId 字段且未知属性一律忽略，请求体里伪造 userId 无效；
 * 校验统一在 AddressService.clean 里做（去空白后按人话报错），不依赖 Bean Validation 的默认英文措辞。
 */
public final class AddressRequests {
    private AddressRequests() {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record AddressRequest(
            String receiver,
            String phone,
            String province,
            String city,
            String district,
            String detail,
            String label,
            @JsonProperty("isDefault") Boolean isDefault
    ) {}
}
