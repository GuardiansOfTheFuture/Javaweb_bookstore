package com.bookstore.dto;

import com.bookstore.common.BusinessException;

/**
 * GET /api/books 的查询条件（全部可选，缺省时与旧版行为一致）。
 * 校验集中在 of(...)：非法 sort、负价格、非有限数、min&gt;max 一律 400 人话报错，
 * 不静默忽略、不把异常抛成 500。
 */
public record BookQuery(
        String categoryId,
        String q,
        BookSort sort,
        boolean inStockOnly,
        Double minPrice,
        Double maxPrice
) {
    /** 旧版四参数列表接口的入口：不传任何新参数，行为保持不变。 */
    public static BookQuery defaults(String categoryId, String q) {
        return new BookQuery(categoryId, q, BookSort.NAME, false, null, null);
    }

    public static BookQuery of(String categoryId, String q, String sort, boolean inStockOnly,
                               Double minPrice, Double maxPrice) {
        BookSort parsed = BookSort.parse(sort);
        if ((minPrice != null && (!Double.isFinite(minPrice) || minPrice < 0))
                || (maxPrice != null && (!Double.isFinite(maxPrice) || maxPrice < 0))) {
            throw BusinessException.badRequest("价格区间不能是负数或无效数字，请重新输入");
        }
        if (minPrice != null && maxPrice != null && minPrice > maxPrice) {
            throw BusinessException.badRequest("最低价不能高于最高价，请重新输入");
        }
        return new BookQuery(categoryId, q, parsed, inStockOnly, minPrice, maxPrice);
    }
}
