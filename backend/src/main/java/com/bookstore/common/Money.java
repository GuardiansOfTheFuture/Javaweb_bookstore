package com.bookstore.common;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** Deterministic 2-decimal rounding compatible with the double columns in sql/bookstore.sql. */
public final class Money {
    private Money() {}

    public static double round2(double value) {
        return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP).doubleValue();
    }

    /** Legacy orderitem.price semantics: line subtotal = unit price * quantity. */
    public static double subtotal(double unitPrice, int quantity) {
        return round2(BigDecimal.valueOf(unitPrice)
                .multiply(BigDecimal.valueOf(quantity)).doubleValue());
    }

    public static double sum(Iterable<Double> values) {
        BigDecimal total = BigDecimal.ZERO;
        for (Double v : values) {
            total = total.add(BigDecimal.valueOf(v == null ? 0.0 : v));
        }
        return round2(total.doubleValue());
    }
}
