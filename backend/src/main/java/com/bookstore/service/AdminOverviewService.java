package com.bookstore.service;

import com.bookstore.domain.BookEntity;
import com.bookstore.domain.OrderEntity;
import com.bookstore.domain.OrderItemEntity;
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
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 后台数据概览只读聚合：全部数字来自真实 orders / orderitem / book / user 表，绝不编造销量与金额。
 *
 * <p>口径定死（与 DTO 注释、README 一致）：
 * <ul>
 *   <li>订单数（今日 / 累计 / 近 7 日 orderCount / 状态分布）含全部状态（含已取消）。</li>
 *   <li>营收（今日 / 累计 / 近 7 日 revenue）与热销 Top5 只算未取消订单（resolvedStatus != CANCELLED）。</li>
 *   <li>状态一律走 OrderEntity.resolvedStatus()，status=null 的老行按 state 推导，绝不漏行。</li>
 *   <li>「今天」取注入 Clock 在 Asia/Shanghai 下的墙钟日期（不用 LocalDate.now() 无参）。</li>
 *   <li>聚合方式：1 次 findAll 订单 + 1 次 join fetch 明细（含订单与图书）+ count 查询，内存聚合，无逐单 N+1。</li>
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

        // 预建四态 0 计数与近 7 日 7 天 0 桶（LinkedHashMap 保证日期升序），空数据天然为 0。
        Map<String, Long> statusCounts = new LinkedHashMap<>();
        for (OrderStatus s : OrderStatus.values()) {
            statusCounts.put(s.name(), 0L);
        }
        Map<LocalDate, DayAccumulator> days = new LinkedHashMap<>();
        for (int i = 0; i < RECENT_DAYS; i++) {
            LocalDate date = windowStart.plusDays(i);
            days.put(date, new DayAccumulator());
        }

        long totalOrderCount = 0L;
        long todayOrderCount = 0L;
        BigDecimal totalRevenue = ZERO_MONEY;
        BigDecimal todayRevenue = ZERO_MONEY;

        for (OrderEntity order : orderRepository.findAll()) {
            if (order == null) continue;
            OrderStatus status = order.resolvedStatus();
            statusCounts.merge(status.name(), 1L, Long::sum);
            totalOrderCount++;

            BigDecimal amount = money(order.getPrice());
            boolean active = status != OrderStatus.CANCELLED;
            if (active) {
                totalRevenue = totalRevenue.add(amount);
            }

            LocalDateTime ordertime = order.getOrdertime();
            if (ordertime == null) continue;
            LocalDate date = ordertime.toLocalDate();
            if (date.equals(today)) {
                todayOrderCount++;
                if (active) todayRevenue = todayRevenue.add(amount);
            }
            DayAccumulator bucket = days.get(date);
            if (bucket != null) {
                bucket.orderCount++;
                if (active) bucket.revenue = bucket.revenue.add(amount);
            }
        }

        List<AdminOverviewDto.DailySummary> last7Days = new ArrayList<>(RECENT_DAYS);
        for (Map.Entry<LocalDate, DayAccumulator> entry : days.entrySet()) {
            DayAccumulator acc = entry.getValue();
            last7Days.add(new AdminOverviewDto.DailySummary(
                    entry.getKey().format(DATE_FORMAT), acc.orderCount, acc.revenue));
        }

        List<AdminOverviewDto.TopBook> topBooks = aggregateTopBooks();

        long outOfStock = bookRepository.countByStock(0);
        long lowStock = bookRepository.countByStockGreaterThanAndStockLessThanEqual(0, LOW_STOCK_THRESHOLD);
        long unknownStock = bookRepository.countByStockIsNull();

        return new AdminOverviewDto(
                todayOrderCount, todayRevenue, totalOrderCount, totalRevenue,
                bookRepository.count(), userRepository.count(),
                statusCounts, last7Days, topBooks,
                new AdminOverviewDto.StockSummary(outOfStock, lowStock, unknownStock));
    }

    private List<AdminOverviewDto.TopBook> aggregateTopBooks() {
        Map<String, BookAccumulator> byBook = new HashMap<>();
        for (OrderItemEntity item : orderItemRepository.findAllWithOrderAndBook()) {
            if (item == null || item.getOrder() == null
                    || item.getOrder().resolvedStatus() == OrderStatus.CANCELLED) {
                continue;
            }
            BookEntity book = item.getBook();
            if (book == null || book.getId() == null || book.getId().isBlank()) {
                // 图书已删或关联为空的行直接跳过，不报错、不编造书名。
                continue;
            }
            int qty = item.getQuantity() == null ? 0 : item.getQuantity();
            if (qty <= 0) continue;
            BookAccumulator acc = byBook.computeIfAbsent(book.getId(),
                    id -> new BookAccumulator(id, book.getName()));
            acc.quantitySold += qty;
            if (item.getPrice() != null) {
                acc.revenue = acc.revenue.add(money(item.getPrice()));
            }
        }

        return byBook.values().stream()
                .sorted(Comparator.comparingLong((BookAccumulator b) -> b.quantitySold).reversed()
                        .thenComparing(b -> b.bookId))
                .limit(TOP_BOOK_LIMIT)
                .map(b -> new AdminOverviewDto.TopBook(
                        b.bookId, b.bookName, b.quantitySold, b.revenue))
                .toList();
    }

    private static BigDecimal money(double value) {
        return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP);
    }

    private static final class DayAccumulator {
        private long orderCount;
        private BigDecimal revenue = ZERO_MONEY;
    }

    private static final class BookAccumulator {
        private final String bookId;
        private final String bookName;
        private long quantitySold;
        private BigDecimal revenue = ZERO_MONEY;

        private BookAccumulator(String bookId, String bookName) {
            this.bookId = bookId;
            this.bookName = bookName;
        }
    }
}
