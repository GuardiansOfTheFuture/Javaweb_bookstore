package com.bookstore;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.bookstore.domain.BookEntity;
import com.bookstore.domain.OrderEntity;
import com.bookstore.domain.OrderItemEntity;
import com.bookstore.dto.AdminOverviewDto;
import com.bookstore.repository.BookRepository;
import com.bookstore.repository.OrderItemRepository;
import com.bookstore.repository.OrderRepository;
import com.bookstore.repository.UserRepository;
import com.bookstore.service.AdminOverviewService;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/** 后台数据概览内存聚合单测：跨日、已取消、status=null 老行、Top5、补零升序、库存三计数与空店真实 0。 */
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
        lenient().when(orderItemRepository.findAllWithOrderAndBook()).thenReturn(List.of());
    }

    private OrderEntity order(String id, String time, String status, Boolean state, double price) {
        OrderEntity o = new OrderEntity();
        o.setId(id);
        o.setOrdertime(LocalDateTime.parse(time));
        o.setStatus(status);
        o.setState(state);
        o.setPrice(price);
        return o;
    }

    private BookEntity book(String id) {
        BookEntity b = new BookEntity();
        b.setId(id);
        b.setName("《图书" + id + "》");
        b.setPrice(20.0);
        return b;
    }

    private OrderItemEntity item(OrderEntity order, BookEntity book, int qty, Double subtotal) {
        OrderItemEntity it = new OrderItemEntity();
        it.setOrder(order);
        it.setBook(book);
        it.setQuantity(qty);
        it.setPrice(subtotal);
        return it;
    }

    @Test
    void countsAllStatusesSeparatelyFromNonCancelledRevenueAndLegacyRows() {
        List<OrderEntity> orders = List.of(
                order("o1", "2026-12-28T09:00:00", "PENDING", false, 30.10),
                order("o2", "2026-12-28T10:00:00", "CANCELLED", false, 99.99), // 今日已取消：计入单数、不计营收
                order("o3", "2026-12-28T23:59:00", null, true, 20.20),        // 老行 status=null, state=true → SHIPPED
                order("o4", "2026-12-27T18:00:00", null, false, 50.50),       // 老行 status=null, state=false → PENDING
                order("o5", "2026-12-20T12:00:00", "COMPLETED", true, 10.00), // 窗口外（8 天前）
                order("o6", "2026-12-22T00:00:00", "COMPLETED", true, 11.00), // 7 日窗口首日边界
                order("o7", "2026-12-21T23:59:00", "COMPLETED", true, 12.00)  // 7 日窗口前一秒
        );
        when(orderRepository.findAll()).thenReturn(orders);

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

        verify(orderItemRepository, never()).findByOrderIdOrderById(anyString());
    }

    @Test
    void topBooksUsesOnlyNonCancelledQuantitiesTop5AndSkipsMissingBook() {
        OrderEntity pending = order("p1", "2026-12-28T09:00:00", "PENDING", false, 1.0);
        OrderEntity completed = order("c1", "2026-12-28T10:00:00", "COMPLETED", true, 1.0);
        OrderEntity legacy = order("l1", "2026-12-27T10:00:00", null, false, 1.0);
        OrderEntity cancelled = order("x1", "2026-12-28T11:00:00", "CANCELLED", false, 1.0);

        BookEntity b1 = book("b1");
        BookEntity b2 = book("b2");
        BookEntity b3 = book("b3");
        BookEntity b4 = book("b4");
        BookEntity b5 = book("b5");
        BookEntity b6 = book("b6");

        when(orderRepository.findAll()).thenReturn(List.of(pending, completed, legacy, cancelled));
        when(orderItemRepository.findAllWithOrderAndBook()).thenReturn(List.of(
                item(pending, b1, 2, 20.00),
                item(cancelled, b1, 100, 1000.00),       // 已取消不计入热销
                item(pending, b2, 3, 10.10),
                item(legacy, b2, 3, 20.20),               // 老行未取消计入：合计 qty=6, rev=30.30（非 30.30000004）
                item(cancelled, b2, 99, 990.00),
                item(legacy, b3, 4, 40.00),               // status=null 老行计入
                item(completed, b4, 9, 90.00),
                item(cancelled, b4, 50, 500.00),
                item(pending, b5, 5, 55.55),
                item(pending, b6, 1, 12.34),              // 第 6 名，不进 Top5
                item(pending, null, 100, 999.00)          // 关联图书为空的行跳过不报错
        ));

        AdminOverviewDto d = service.getOverview();
        List<AdminOverviewDto.TopBook> top = d.topBooks();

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
        when(orderRepository.findAll()).thenReturn(List.of(
                order("today-sh", "2026-12-28T00:10:00", "PENDING", false, 25.00),
                order("yesterday-sh", "2026-12-27T23:50:00", "PENDING", false, 60.00)
        ));

        AdminOverviewDto d = utcClockService.getOverview();
        assertEquals(1, d.todayOrderCount(), "「今天」按注入 Clock 的 Asia/Shanghai 墙钟日期算");
        assertEquals(new BigDecimal("25.00"), d.todayRevenue());
        assertEquals("2026-12-28", d.last7Days().get(6).date());
        assertEquals("2026-12-22", d.last7Days().get(0).date());
    }

    @Test
    void emptyStoreReturnsRealZerosAndEmptyListsWithoutFabricating() {
        when(orderRepository.findAll()).thenReturn(List.of());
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
