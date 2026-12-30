package com.bookstore.service;

import com.bookstore.domain.OrderStatus;
import com.bookstore.dto.AdminOverviewDto;
import com.bookstore.repository.BookRepository;
import com.bookstore.repository.OrderItemRepository;
import com.bookstore.repository.OrderRepository;
import com.bookstore.repository.UserRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 后台数据概览只读聚合：全部数字来自真实 orders / orderitem / book / user 表，绝不编造销量与金额。
 *
 * <p>口径定死（与 DTO 注释、README 一致）：
 * <ul>
 *   <li>订单数（今日 / 累计 / 近 7 日 orderCount / 状态分布）含全部状态（含已取消）。</li>
 *   <li>营收（今日 / 累计 / 近 7 日 revenue）与热销 Top5 只算未取消订单（resolvedStatus != CANCELLED）。</li>
 *   <li>状态一律走 OrderStatus.fromStored 口径，status=null 的老行按 state 推导，绝不漏行
 *       （推导条件写在仓储聚合 JPQL 里，与订单列表筛选同口径）。</li>
 *   <li>「今天」取注入 Clock 在 Asia/Shanghai 下的墙钟日期（不用 LocalDate.now() 无参）。</li>
 *   <li>聚合方式：累计/四态/近 7 日/热销 Top5 全部在数据库层聚合（仓储 JPQL），
 *       服务层只组装结果，不再 findAll 把全部订单与明细拉进内存——订单只增不减，
 *       概览耗时不再随历史行数线性膨胀。金额先数据库求和、再 BigDecimal 两位 HALF_UP
 *       取整到分（正常两位小数价格下与旧逐单取整结果一致，无浮点尾巴）。</li>
 * </ul>
 */
@Service
public class AdminOverviewService {
    public static final ZoneId SHANGHAI_ZONE = ZoneId.of("Asia/Shanghai");
    private static final DateTimeFormatter DATE_FORMAT = DateTimeFormatter.ISO_LOCAL_DATE;
    private static final int RECENT_DAYS = 7;
    private static final int TOP_BOOK_LIMIT = 5;
    /** 与默认低库存预警阈值一致：0 缺货、0 < stock <= 5 低库存、null 库存未知。 */
    private static final int LOW_STOCK_THRESHOLD = 5;
    private static final BigDecimal ZERO_MONEY = new BigDecimal("0.00");

    private final OrderRepository orderRepository;
    private final OrderItemRepository orderItemRepository;
    private final BookRepository bookRepository;
    private final UserRepository userRepository;
    private final Clock clock;

    public AdminOverviewService(OrderRepository orderRepository,
                                OrderItemRepository orderItemRepository,
                                BookRepository bookRepository,
                                UserRepository userRepository,
                                Clock clock) {
        this.orderRepository = orderRepository;
        this.orderItemRepository = orderItemRepository;
        this.bookRepository = bookRepository;
        this.userRepository = userRepository;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public AdminOverviewDto getOverview() {
        LocalDate today = LocalDate.now(clock.withZone(SHANGHAI_ZONE));
        LocalDate windowStart = today.minusDays(RECENT_DAYS - 1L);

        // 累计行：[累计订单数, PENDING, SHIPPED, COMPLETED, CANCELLED, 累计未取消营收]
        Object[] totals = firstRow(orderRepository.aggregateOverviewTotals(), 6);
        long totalOrderCount = toLong(totals[0]);
        Map<String, Long> statusCounts = new LinkedHashMap<>();
        OrderStatus[] statuses = OrderStatus.values();
        for (int i = 0; i < statuses.length; i++) {
            statusCounts.put(statuses[i].name(), toLong(totals[1 + i]));
        }
        BigDecimal totalRevenue = toMoney(totals[5]);

        // 近 7 日行：每天 [订单数, 未取消营收] 共 14 列；日界由上海墙钟日期算好传参。
        LocalDateTime[] bounds = new LocalDateTime[RECENT_DAYS + 1];
        for (int i = 0; i <= RECENT_DAYS; i++) {
            bounds[i] = windowStart.plusDays(i).atStartOfDay();
        }
        Object[] daily = firstRow(orderRepository.aggregateOverviewDaily(
                bounds[0], bounds[1], bounds[2], bounds[3],
                bounds[4], bounds[5], bounds[6], bounds[7]), RECENT_DAYS * 2);
        List<AdminOverviewDto.DailySummary> last7Days = new ArrayList<>(RECENT_DAYS);
        for (int i = 0; i < RECENT_DAYS; i++) {
            last7Days.add(new AdminOverviewDto.DailySummary(
                    windowStart.plusDays(i).format(DATE_FORMAT),
                    toLong(daily[i * 2]), toMoney(daily[i * 2 + 1])));
        }
        // 今日即近 7 日最后一桶，与逐日聚合同源，不另算一遍防口径漂移。
        AdminOverviewDto.DailySummary todaySummary = last7Days.get(RECENT_DAYS - 1);

        List<AdminOverviewDto.TopBook> topBooks = aggregateTopBooks();

        long outOfStock = bookRepository.countByStock(0);
        long lowStock = bookRepository.countByStockGreaterThanAndStockLessThanEqual(0, LOW_STOCK_THRESHOLD);
        long unknownStock = bookRepository.countByStockIsNull();

        return new AdminOverviewDto(
                todaySummary.orderCount(), todaySummary.revenue(), totalOrderCount, totalRevenue,
                bookRepository.count(), userRepository.count(),
                statusCounts, last7Days, topBooks,
                new AdminOverviewDto.StockSummary(outOfStock, lowStock, unknownStock));
    }

    /** 热销 Top5：数据库层 group by + LIMIT 5，服务层只做金额取整组装。 */
    private List<AdminOverviewDto.TopBook> aggregateTopBooks() {
        List<Object[]> rows = orderItemRepository
                .findTopBooksByQuantity(PageRequest.of(0, TOP_BOOK_LIMIT));
        if (rows == null || rows.isEmpty()) {
            return List.of();
        }
        List<AdminOverviewDto.TopBook> top = new ArrayList<>(rows.size());
        for (Object[] row : rows) {
            if (row == null || row.length < 4 || row[0] == null) {
                continue;
            }
            top.add(new AdminOverviewDto.TopBook(
                    String.valueOf(row[0]),
                    row[1] == null ? null : String.valueOf(row[1]),
                    toLong(row[2]), toMoney(row[3])));
        }
        return top;
    }

    /** 聚合查询恒返回一行；防御性兜底空结果/短行，按全 0 处理不 500。 */
    private static Object[] firstRow(List<Object[]> rows, int columns) {
        if (rows == null || rows.isEmpty() || rows.get(0) == null) {
            return new Object[columns];
        }
        Object[] row = rows.get(0);
        if (row.length >= columns) {
            return row;
        }
        Object[] padded = new Object[columns];
        System.arraycopy(row, 0, padded, 0, row.length);
        return padded;
    }

    private static long toLong(Object value) {
        return value instanceof Number number ? number.longValue() : 0L;
    }

    private static BigDecimal toMoney(Object value) {
        if (!(value instanceof Number number)) {
            return ZERO_MONEY;
        }
        return BigDecimal.valueOf(number.doubleValue()).setScale(2, RoundingMode.HALF_UP);
    }
}
