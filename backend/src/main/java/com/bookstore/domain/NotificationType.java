package com.bookstore.domain;

/** 站内通知类型（落库 user_notification.type varchar(30)，只存枚举名）。 */
public enum NotificationType {
    ORDER_CREATED("订单已提交，待发货"),
    ORDER_SHIPPED("订单已发货"),
    ORDER_COMPLETED("订单已完成"),
    ORDER_CANCELLED("订单已取消，库存已回补");

    private final String title;

    NotificationType(String title) {
        this.title = title;
    }

    public String title() {
        return title;
    }
}
