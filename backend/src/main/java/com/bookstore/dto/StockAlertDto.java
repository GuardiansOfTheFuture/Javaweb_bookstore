package com.bookstore.dto;

import java.util.List;

/**
 * 后台低库存预警响应：统计 + 明细（明细复用 BookDto，含真实 stock 与评分汇总口径）。
 * 口径：仅统计 stock 非 null 且 stock <= threshold 的图书（0 为缺货单独计数）；
 * stock = null（库存未知/未维护）不计入预警，只单独统计数量，绝不编造库存。
 */
public record StockAlertDto(
        /** 本次使用的预警阈值（默认取 bookstore.low-stock-threshold，可由查询参数覆盖）。 */
        int threshold,
        /** 预警总数 = outOfStockCount + lowStockCount。 */
        int total,
        /** 缺货数量（stock == 0）。 */
        int outOfStockCount,
        /** 低库存数量（0 < stock <= threshold）。 */
        int lowStockCount,
        /** 库存未知数量（stock == null，不计入预警）。 */
        int unknownCount,
        /** 预警明细：按 stock 升序、同库存按书名升序、再按 id 升序。 */
        List<BookDto> items
) {}
