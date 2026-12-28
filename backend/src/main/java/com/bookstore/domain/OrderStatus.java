package com.bookstore.domain;

import com.bookstore.common.BusinessException;

/** 订单状态机四态：落库 orders.status varchar(20)，旧 state 布尔列同步维护。 */
public enum OrderStatus {
    PENDING("待发货"),
    SHIPPED("已发货"),
    COMPLETED("已完成"),
    CANCELLED("已取消");

    private final String label;

    OrderStatus(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    /** 旧布尔列语义：SHIPPED / COMPLETED 为 true，PENDING / CANCELLED 为 false。 */
    public boolean legacyStateValue() {
        return this == SHIPPED || this == COMPLETED;
    }

    /** 后台 status 筛选参数解析：空视为不筛选，非法值 400 人话提示可选值。 */
    public static OrderStatus parseFilter(String raw) {
        if (raw == null || raw.isBlank()) return null;
        String value = raw.trim();
        for (OrderStatus s : values()) {
            if (s.name().equals(value)) return s;
        }
        throw BusinessException.badRequest("订单状态 status 不合法，可选值："
                + "PENDING（待发货）、SHIPPED（已发货）、COMPLETED（已完成）、CANCELLED（已取消）");
    }

    /** 读取兼容：status 未回填的老行按旧 state 推导（true→SHIPPED，其余→PENDING）。 */
    public static OrderStatus fromStored(String stored, Boolean legacyState) {
        if (stored != null) {
            for (OrderStatus s : values()) {
                if (s.name().equals(stored)) return s;
            }
        }
        return Boolean.TRUE.equals(legacyState) ? SHIPPED : PENDING;
    }
}
