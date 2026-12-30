package com.bookstore;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.bookstore.domain.BookEntity;
import com.bookstore.domain.OrderEntity;
import com.bookstore.domain.OrderItemEntity;
import com.bookstore.dto.AdminOverviewDto;
import com.bookstore.repository.BookRepository;
import com.bookstore.repository.OrderItemRepository;
import com.bookstore.repository.OrderRepository;
import com.bookstore.service.AdminOverviewService;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

/**
 * 后台数据概览数据库聚合真实 H2 验证：聚合 JPQL 在真库上跑通且口径与旧内存聚合一致。
 * 用「种子前后概览增量」断言，不依赖演示种子数据；自建随机 id 隔离，用例后清理。
 * 覆盖：已取消计单数不计营收/热销、status=null 老行按 state 推导、窗口外订单只进累计、
 * 热销件数合计与金额（price 为 null 只计件数）、今日桶与近 7 日最后一桶同源。
 */
@SpringBootTest
@ActiveProfiles("h2")
class AdminOverviewAggregationApiTest {

    @Autowired AdminOverviewService overviewService;
    @Autowired OrderRepository orderRepository;
    @Autowired OrderItemRepository orderItemRepository;
    @Autowired BookRepository bookRepository;
    @Autowired Clock clock;

    private final String marker = UUID.randomUUID().toString().substring(0, 8);
    private final List<String> orderIds = new ArrayList<>();
    private final List<String> itemIds = new ArrayList<>();
    private String bookId;

    @AfterEach
    void cleanup() {
        itemIds.forEach(orderItemRepository::deleteById);
        orderIds.forEach(orderRepository::deleteById);
        if (bookId != null) {
            bookRepository.deleteById(bookId);
        }
    }

    private OrderEntity seedOrder(String suffix, LocalDateTime time, String status, Boolean state, double price) {
        OrderEntity order = new OrderEntity();
        order.setId("ovw-" + marker + "-" + suffix);
        order.setOrdertime(time);
        order.setStatus(status);
        order.setState(state);
        order.setPrice(price);
        orderIds.add(order.getId());
        return orderRepository.save(order);
    }

    private void seedItem(OrderEntity order, BookEntity book, int quantity, Double price) {
        OrderItemEntity item = new OrderItemEntity();
        item.setId("ovwi-" + marker + "-" + itemIds.size());
        item.setOrder(order);
        item.setBook(book);
        item.setQuantity(quantity);
        item.setPrice(price);
        itemIds.add(item.getId());
        orderItemRepository.save(item);
    }

    @Test
    void databaseAggregationMatchesLegacySemanticsOnRealH2() {
        LocalDate today = LocalDate.now(clock.withZone(AdminOverviewService.SHANGHAI_ZONE));
        AdminOverviewDto before = overviewService.getOverview();

        BookEntity book = new BookEntity();
        bookId = "ovw-book-" + marker;
        book.setId(bookId);
        book.setName("概览聚合测试书-" + marker);
        book.setAuthor("测试作者");
        book.setPrice(10.0);
        book.setStock(5);
        book = bookRepository.save(book);

        // 今日：PENDING 30.10（热销 100000 件 + price=null 的 7 件）、CANCELLED 99.99（热销不计 50000 件）
        OrderEntity pending = seedOrder("p", today.atTime(9, 0), "PENDING", false, 30.10);
        seedOrder("x", today.atTime(10, 0), "CANCELLED", false, 99.99);
        // 今日老行：status=null, state=true → SHIPPED 20.20
        seedOrder("ls", today.atTime(11, 0), null, true, 20.20);
        // 昨日老行：status=null, state=false → PENDING 50.50
        seedOrder("lp", today.minusDays(1).atTime(18, 0), null, false, 50.50);
        // 窗口外（8 天前）COMPLETED 10.00：只进累计与状态分布，不进近 7 日
        seedOrder("old", today.minusDays(8).atTime(12, 0), "COMPLETED", true, 10.00);

        OrderEntity cancelled = orderRepository.findById(orderIds.get(1)).orElseThrow();
        seedItem(pending, book, 100_000, 30.10);
        seedItem(pending, book, 7, null);
        seedItem(cancelled, book, 50_000, 99.99);

        AdminOverviewDto after = overviewService.getOverview();

        assertEquals(5, after.totalOrderCount() - before.totalOrderCount(), "累计订单数含已取消与老行");
        assertEquals(new BigDecimal("110.80"),
                after.totalRevenue().subtract(before.totalRevenue()),
                "累计营收不含已取消 99.99：30.10+20.20+50.50+10.00");
        assertEquals(2, after.statusCounts().get("PENDING") - before.statusCounts().get("PENDING"),
                "PENDING 含老行 state=false 推导");
        assertEquals(1, after.statusCounts().get("SHIPPED") - before.statusCounts().get("SHIPPED"),
                "SHIPPED 含老行 state=true 推导");
        assertEquals(1, after.statusCounts().get("COMPLETED") - before.statusCounts().get("COMPLETED"));
        assertEquals(1, after.statusCounts().get("CANCELLED") - before.statusCounts().get("CANCELLED"));

        assertEquals(3, after.todayOrderCount() - before.todayOrderCount(), "今日订单数含已取消");
        assertEquals(new BigDecimal("50.30"), after.todayRevenue().subtract(before.todayRevenue()),
                "今日营收不含已取消");
        AdminOverviewDto.DailySummary todayBucket = after.last7Days().get(6);
        AdminOverviewDto.DailySummary todayBucketBefore = before.last7Days().get(6);
        assertEquals(after.todayOrderCount() - before.todayOrderCount(),
                todayBucket.orderCount() - todayBucketBefore.orderCount(), "今日与近 7 日最后一桶同源");
        assertEquals(1, after.last7Days().get(5).orderCount() - before.last7Days().get(5).orderCount(),
                "昨日老行进近 7 日昨日桶");

        assertEquals(bookId, after.topBooks().get(0).bookId(), "100007 件必居热销第一");
        assertEquals(100_007, after.topBooks().get(0).quantitySold(),
                "热销件数不含已取消 50000，含 price=null 的 7 件");
        assertEquals(new BigDecimal("30.10"), after.topBooks().get(0).revenue(),
                "热销金额不含已取消，price=null 只计件数");
    }
}
