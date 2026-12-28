package com.bookstore.dto;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/**
 * 后台数据概览（只读真实聚合，空数据如实为 0 / 空列表，绝不编造）。
 *
 * <p>统一口径：
 * <ul>
 *   <li>订单数（todayOrderCount / totalOrderCount / last7Days.orderCount / statusCounts）含全部状态（含 CANCELLED）。</li>
 *   <li>营收（todayRevenue / totalRevenue / last7Days.revenue）与热销（topBooks）只统计未取消订单（resolvedStatus != CANCELLED）。</li>
 *   <li>「今天」按注入 Clock 换算到 Asia/Shanghai 的墙钟日期；订单 ordertime 本身即上海墙钟 LocalDateTime。</li>
 *   <li>金额均为 BigDecimal 四舍五入保留 2 位小数，避免 double 累加误差。</li>
 * </ul>
 */
public record AdminOverviewDto(
        /** 今日下单数（Asia/Shanghai 当日，含已取消）。 */
        long todayOrderCount,
        /** 今日未取消订单 price 合计（保留 2 位小数，不含已取消）。 */
        BigDecimal todayRevenue,
        /** 累计下单数（含已取消）。 */
        long totalOrderCount,
        /** 累计未取消订单 price 合计（保留 2 位小数）。 */
        BigDecimal totalRevenue,
        long totalBookCount,
        long totalUserCount,
        /** 四态计数：PENDING / SHIPPED / COMPLETED / CANCELLED（老行按 resolvedStatus 从 state 推导）。 */
        Map<String, Long> statusCounts,
        /** 近 7 日（6 天前至今天共 7 项，日期升序，无订单日补 0）。 */
        List<DailySummary> last7Days,
        /** 未取消订单按 quantity 合计降序前 5（图书关联为空的明细跳过）。 */
        List<TopBook> topBooks,
        /** 库存三计数（低库存阈值固定 5，与默认预警口径一致）。 */
        StockSummary stock
) {
    public record DailySummary(String date, long orderCount, BigDecimal revenue) {}

    public record TopBook(String bookId, String bookName, long quantitySold, BigDecimal revenue) {}

    public record StockSummary(long outOfStockCount, long lowStockCount, long unknownStockCount) {}
}
