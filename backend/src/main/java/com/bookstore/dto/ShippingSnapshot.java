package com.bookstore.dto;

import com.bookstore.domain.UserAddressEntity;
import com.bookstore.domain.UserEntity;

/**
 * 下单时写进 orders 的收货快照：一份纯文本拷贝，之后地址簿改地址 / 删地址都不影响历史订单。
 * 三个字段可空，历史订单（本功能上线前下的单）为 null，前端显示「历史订单未记录收货信息」。
 */
public record ShippingSnapshot(String receiverName, String receiverPhone, String shippingAddress) {

    public static ShippingSnapshot of(UserAddressEntity a) {
        return new ShippingSnapshot(a.getReceiver(), a.getPhone(), a.shippingText());
    }

    /** 没有地址簿地址时回退旧流程：收货人用用户名，电话可空，地址用 user.address 注册字符串。 */
    public static ShippingSnapshot fallback(UserEntity u) {
        return new ShippingSnapshot(u.getUsername(), null, u.getAddress());
    }
}
