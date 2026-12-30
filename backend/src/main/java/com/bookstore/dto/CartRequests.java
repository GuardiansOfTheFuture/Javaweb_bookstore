package com.bookstore.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;

public final class CartRequests {
    private CartRequests() {}

    public record CartItemRequest(
            @NotBlank(message = "请选择图书")
            String bookId,
            @Min(value = 1, message = "数量至少为 1")
            @Max(value = 99, message = "单次最多购买 99 本")
            int quantity
    ) {}

    public record CartUpdateRequest(
            @Min(value = 0, message = "数量不能为负数")
            @Max(value = 99, message = "单次最多购买 99 本")
            int quantity
    ) {}

    /**
     * 下单可选 addressId：不传则后端用默认地址 / 回退注册地址；不接受 userId 等字段。
     * buyerRemark 为买家备注（选填，最多 200 字，归一化见 OrderService.normalizeBuyerRemark）。
     */
    @com.fasterxml.jackson.annotation.JsonIgnoreProperties(ignoreUnknown = true)
    public record CreateOrderRequest(String cartToken, String addressId, String buyerRemark, String couponId) {}
}
