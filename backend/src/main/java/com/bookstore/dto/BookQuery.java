package com.bookstore.dto;

import com.bookstore.common.BusinessException;

/**
 * 书目列表查询条件（前台 GET /api/books 与后台列表共用搜索实现；lowStockOnly 仅后台按需开启，缺省 false）。
 * 校验集中在 of(...)：非法 sort、负价格、非有限数、min&gt;max 一律 400 人话报错，
 * 不静默忽略、不把异常抛成 500。
 */
public record BookQuery(
        String categoryId,
        String q,
        BookSort sort,
        boolean inStockOnly,
        Double minPrice,
        Double maxPrice,
        boolean lowStockOnly
) {
    /** 后台低库存筛选阈值：仅 stock 非 null 且 ≤ 5 算低库存；库存未知（null）与 >5 都不算。 */
    public static final int LOW_STOCK_THRESHOLD = 5;

    /** 兼容旧 6 参构造：默认不启用低库存筛选。 */
    public BookQuery(String categoryId, String q, BookSort sort, boolean inStockOnly,
                     Double minPrice, Double maxPrice) {
        this(categoryId, q, sort, inStockOnly, minPrice, maxPrice, false);
    }

    /** 旧版四参数列表接口的入口：不传任何新参数，lowStockOnly=false，行为保持不变。 */
    public static BookQuery defaults(String categoryId, String q) {
        return new BookQuery(categoryId, q, BookSort.NAME, false, null, null, false);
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
        return new BookQuery(categoryId, q, parsed, inStockOnly, minPrice, maxPrice, false);
    }

    /** 后台列表低库存开关：前台不调用；传 false 时字段与 defaults/of 原路径完全一致。 */
    public BookQuery withLowStock(boolean lowStockOnly) {
        return new BookQuery(categoryId, q, sort, inStockOnly, minPrice, maxPrice, lowStockOnly);
    }
}
