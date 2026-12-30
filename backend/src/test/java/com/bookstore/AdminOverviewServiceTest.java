package com.bookstore;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.bookstore.dto.AdminOverviewDto;
import com.bookstore.repository.BookRepository;
import com.bookstore.repository.OrderItemRepository;
import com.bookstore.repository.OrderRepository;
import com.bookstore.repository.UserRepository;
import com.bookstore.service.AdminOverviewService;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Pageable;

/** 后台数据概览数据库聚合组装单测：仓储聚合行桩验证跨日/已取消/status=null 老行口径数值、Top5、补零升序、库存三计数与空店真实 0；聚合 JPQL 本身由 AdminOverviewAggregationApiTest 真实 H2 验证。 */
@ExtendWith(MockitoExtension.class)
class AdminOverviewServiceTest {
    @Mock private OrderRepository orderRepository;
    @Mock private OrderItemRepository orderItemRepository;
    @Mock private BookRepository bookRepository;
    @Mock private UserRepository userRepository;

    private AdminOverviewService service;

    @BeforeEach
    void setUp() {
        // 固定时刻 2026-12-28T12:00 Asia/Shanghai
        Clock clock = Clock.fixed(Instant.parse("2026-12-28T04:00:00Z"), ZoneId.of("Asia/Shanghai"));
        service = new AdminOverviewService(orderRepository, orderItemRepository,
                bookRepository, userRepository, clock);
        lenient().when(bookRepository.count()).thenReturn(12L);
        lenient().when(userRepository.count()).thenReturn(4L);
        lenient().when(bookRepository.countByStock(0)).thenReturn(2L);
        lenient().when(bookRepository.countByStockGreaterThanAndStockLessThanEqual(0, 5)).thenReturn(3L);
        lenient().when(bookRepository.countByStockIsNull()).thenReturn(1L);
        lenient().when(orderRepository.aggregateOverviewTotals())
                .thenReturn(List.<Object[]>of(new Object[]{0L, 0L, 0L, 0L, 0L, 0.0}));
        lenient().when(orderRepository.aggregateOverviewDaily(any(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(List.<Object[]>of(new Object[14]));
        lenient().when(orderItemRepository.findTopBooksByQuantity(any(Pageable.class)))
                .thenReturn(List.of());
    }

    /** 累计聚合行桩：[累计订单数, PENDING, SHIPPED, COMPLETED, CANCELLED, 累计未取消营收]。 */
    private void stubTotals(long total, long pending, long shipped, long completed, long cancelled, double revenue) {
        when(orderRepository.aggregateOverviewTotals())
                .thenReturn(List.<Object[]>of(new Object[]{total, pending, shipped, completed, cancelled, revenue}));
    }

    /** 近 7 日聚合行桩：每天 [订单数, 未取消营收]，入参为 7 组数。 */
    private void stubDaily(Object... fourteen) {
        when(orderRepository.aggregateOverviewDaily(any(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(List.<Object[]>of(fourteen));
    }

    @Test
    void countsAllStatusesSeparatelyFromNonCancelledRevenueAndLegacyRows() {
        // 聚合行对应场景：今日 PENDING 30.10 + 今日 CANCELLED 99.99（计单数不计营收）
        // + 今日老行 state=true→SHIPPED 20.20 + 昨日老行 state=false→PENDING 50.50
        // + 8 天前 COMPLETED 10.00（窗口外）+ 窗口首日 COMPLETED 11.00 + 窗口前一秒 COMPLETED 12.00。
        stubTotals(7, 2, 1, 3, 1, 133.80);
        stubDaily(1L, 11.00, 0L, 0.0, 0L, 0.0, 0L, 0.0, 0L, 0.0, 1L, 50.50, 3L, 50.30);

        AdminOverviewDto d = service.getOverview();

        assertEquals(3, d.todayOrderCount(), "今日下单数含已取消与 status=null 老行");
        assertEquals(new BigDecimal("50.30"), d.todayRevenue(), "今日营收不含已取消且精确到分");
        assertEquals(7, d.totalOrderCount());
        assertEquals(new BigDecimal("133.80"), d.totalRevenue());

        assertEquals(4, d.statusCounts().size());
        assertEquals(2L, d.statusCounts().get("PENDING"), "老行 state=false 必须计入 PENDING");
        assertEquals(1L, d.statusCounts().get("SHIPPED"), "老行 state=true 必须计入 SHIPPED 而非漏掉");
        assertEquals(3L, d.statusCounts().get("COMPLETED"));
        assertEquals(1L, d.statusCounts().get("CANCELLED"));

        List<AdminOverviewDto.DailySummary> days = d.last7Days();
        assertEquals(7, days.size());
        String[] expectedDates = {
                "2026-12-22", "2026-12-23", "2026-12-24", "2026-12-25", "2026-12-26", "2026-12-27", "2026-12-28"
        };
        for (int i = 0; i < 7; i++) {
            assertEquals(expectedDates[i], days.get(i).date(), "近 7 日必须日期升序");
        }
        assertEquals(1, days.get(0).orderCount());
        assertEquals(new BigDecimal("11.00"), days.get(0).revenue());
        assertEquals(0, days.get(1).orderCount(), "无订单日必须补 0");
        assertEquals(new BigDecimal("0.00"), days.get(1).revenue());
        assertEquals(0, days.get(2).orderCount());
        assertEquals(1, days.get(5).orderCount());
        assertEquals(new BigDecimal("50.50"), days.get(5).revenue());
        assertEquals(3, days.get(6).orderCount(), "近 7 日订单数同样含全部状态");
        assertEquals(new BigDecimal("50.30"), days.get(6).revenue());

        assertEquals(12L, d.totalBookCount());
        assertEquals(4L, d.totalUserCount());
        assertEquals(2L, d.stock().outOfStockCount());
        assertEquals(3L, d.stock().lowStockCount());
        assertEquals(1L, d.stock().unknownStockCount());

        verify(orderRepository, never()).findAll();
        verify(orderItemRepository, never()).findAll();
    }

    @Test
    void topBooksUsesOnlyNonCancelledQuantitiesTop5AndSkipsMissingBook() {
        // 热销聚合行对应场景：已取消订单的大件数不计入（b1 只剩 2、b2 不含已取消 99）、
        // 老行计入（b2 合计 6 件 30.30、b3 4 件）、第 6 名 b6 不进 Top5（数据库 LIMIT）。
        stubTotals(4, 1, 0, 1, 2, 3.0);
        when(orderItemRepository.findTopBooksByQuantity(any(Pageable.class))).thenReturn(List.of(
                new Object[]{"b4", "《图书b4》", 9L, 90.00},
                new Object[]{"b2", "《图书b2》", 6L, 30.30},
                new Object[]{"b5", "《图书b5》", 5L, 55.55},
                new Object[]{"b3", "《图书b3》", 4L, 40.00},
                new Object[]{"b1", "《图书b1》", 2L, 20.00}));

        AdminOverviewDto d = service.getOverview();
        List<AdminOverviewDto.TopBook> top = d.topBooks();
        ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
        verify(orderItemRepository).findTopBooksByQuantity(pageable.capture());
        assertEquals(5, pageable.getValue().getPageSize(), "Top5 必须数据库层 LIMIT 5，不全量拉明细");

        assertEquals(5, top.size());
        assertEquals(List.of("b4", "b2", "b5", "b3", "b1"),
                top.stream().map(AdminOverviewDto.TopBook::bookId).toList(), "按未取消 quantity 合计降序取前 5");
        assertEquals(9, top.get(0).quantitySold());
        assertEquals(new BigDecimal("90.00"), top.get(0).revenue());
        assertEquals(6, top.get(1).quantitySold());
        assertEquals(new BigDecimal("30.30"), top.get(1).revenue());
        assertEquals("《图书b3》", top.get(3).bookName());
        assertEquals(4, top.get(3).quantitySold());
        assertEquals(2, top.get(4).quantitySold(), "已取消的 100 本不能计入 b1");
        assertEquals(new BigDecimal("20.00"), top.get(4).revenue());
    }

    @Test
    void shanghaiWallDateComesFromInjectedClockEvenWhenClockZoneIsUtc() {
        Clock utcClock = Clock.fixed(Instant.parse("2026-12-27T16:30:00Z"), ZoneOffset.UTC); // 上海已是 12-28 00:30
        AdminOverviewService utcClockService = new AdminOverviewService(orderRepository, orderItemRepository,
                bookRepository, userRepository, utcClock);
        stubTotals(2, 2, 0, 0, 0, 85.00);
        stubDaily(0L, 0.0, 0L, 0.0, 0L, 0.0, 0L, 0.0, 0L, 0.0, 1L, 60.00, 1L, 25.00);

        AdminOverviewDto d = utcClockService.getOverview();
        assertEquals(1, d.todayOrderCount(), "「今天」按注入 Clock 的 Asia/Shanghai 墙钟日期算");
        assertEquals(new BigDecimal("25.00"), d.todayRevenue());
        assertEquals("2026-12-28", d.last7Days().get(6).date());
        assertEquals("2026-12-22", d.last7Days().get(0).date());
    }

    @Test
    void emptyStoreReturnsRealZerosAndEmptyListsWithoutFabricating() {
        when(bookRepository.count()).thenReturn(0L);
        when(userRepository.count()).thenReturn(0L);
        when(bookRepository.countByStock(0)).thenReturn(0L);
        when(bookRepository.countByStockGreaterThanAndStockLessThanEqual(0, 5)).thenReturn(0L);
        when(bookRepository.countByStockIsNull()).thenReturn(0L);

        AdminOverviewDto d = service.getOverview();
        assertEquals(0, d.todayOrderCount());
        assertEquals(0, d.totalOrderCount());
        assertEquals(new BigDecimal("0.00"), d.todayRevenue());
        assertEquals(new BigDecimal("0.00"), d.totalRevenue());
        assertEquals(0, d.totalBookCount());
        assertEquals(0, d.totalUserCount());
        assertEquals(4, d.statusCounts().size());
        assertTrue(d.statusCounts().values().stream().allMatch(v -> v == 0L));
        assertEquals(7, d.last7Days().size());
        assertTrue(d.last7Days().stream().allMatch(day -> day.orderCount() == 0
                && day.revenue().compareTo(new BigDecimal("0.00")) == 0));
        assertTrue(d.topBooks().isEmpty());
        assertEquals(0, d.stock().outOfStockCount());
        assertEquals(0, d.stock().lowStockCount());
        assertEquals(0, d.stock().unknownStockCount());
    }
}
