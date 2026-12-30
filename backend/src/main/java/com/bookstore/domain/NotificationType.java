package com.bookstore.domain;

/** 站内通知类型（落库 user_notification.type varchar(30)，只存枚举名）。 */
public enum NotificationType {
    ORDER_CREATED("订单已提交，待发货"),
    ORDER_SHIPPED("订单已发货"),
    ORDER_COMPLETED("订单已完成"),
    ORDER_CANCELLED("订单已取消，库存已回补"),
    /** 缺货到货提醒：复用 user_notification 表（related_order_id 为 null，不改动既有表结构）。 */
    STOCK_ARRIVED("订阅图书已到货"),
    /** 收藏降价提醒：后台单本改价调低时发给收藏者，同样复用 user_notification 表。 */
    PRICE_DROP("收藏图书已降价");

    private final String title;

    NotificationType(String title) {
        this.title = title;
    }

    public String title() {
        return title;
    }
}
