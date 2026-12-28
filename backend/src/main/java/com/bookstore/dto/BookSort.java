package com.bookstore.dto;

import com.bookstore.common.BusinessException;

/** GET /api/books 的排序方式；只接受下面 5 个值，非法值一律 400 人话报错，不静默忽略。 */
public enum BookSort {
    NAME("name"),
    PRICE_ASC("priceAsc"),
    PRICE_DESC("priceDesc"),
    RATING_DESC("ratingDesc"),
    REVIEW_COUNT_DESC("reviewCountDesc");

    private final String value;

    BookSort(String value) {
        this.value = value;
    }

    public String value() {
        return value;
    }

    /** 不传 / 空串 / name 都是默认「书名升序」，与旧版行为完全一致。 */
    public static BookSort parse(String raw) {
        if (raw == null || raw.isBlank()) return NAME;
        for (BookSort sort : values()) {
            if (sort.value.equals(raw)) return sort;
        }
        throw BusinessException.badRequest("排序方式 sort 不合法，可选值：name（综合/书名）、priceAsc（价格从低到高）、"
                + "priceDesc（价格从高到低）、ratingDesc（评分最高）、reviewCountDesc（评价最多）");
    }
}
