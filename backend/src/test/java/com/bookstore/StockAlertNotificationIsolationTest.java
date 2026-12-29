package com.bookstore;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.bookstore.domain.BookEntity;
import com.bookstore.domain.CategoryEntity;
import com.bookstore.domain.StockAlertSubscriptionEntity;
import com.bookstore.dto.AdminRequests.BookRequest;
import com.bookstore.dto.BookDto;
import com.bookstore.repository.BookRepository;
import com.bookstore.repository.CategoryRepository;
import com.bookstore.repository.StockAlertSubscriptionRepository;
import com.bookstore.repository.UserNotificationRepository;
import com.bookstore.service.AdminService;
import com.bookstore.service.CatalogService;
import com.bookstore.service.NotificationService;
import com.bookstore.service.StockAlertSubscriptionService;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.SimpleTransactionStatus;

/** 纯 Mockito 单元测试（不启 Spring）：证明到货通知故障/单订阅者异常绝不回滚库存更新，且触发条件严格。 */
class StockAlertNotificationIsolationTest {

    private PlatformTransactionManager stubTransactionManager() {
        PlatformTransactionManager tm = mock(PlatformTransactionManager.class);
        when(tm.getTransaction(any(TransactionDefinition.class))).thenReturn(new SimpleTransactionStatus());
        return tm;
    }

    @Test
    void sendStockArrivedNotificationSwallowsRepositoryFailureAndReturnsFalse() {
        UserNotificationRepository repo = mock(UserNotificationRepository.class);
        when(repo.save(any())).thenThrow(new RuntimeException("simulated missing user_notification table"));
        NotificationService service = new NotificationService(repo, stubTransactionManager());

        boolean sent = assertDoesNotThrow(() -> service.sendStockArrivedNotification("u1", "三体"));
        assertFalse(sent, "写库失败返回 false，调用方不置 notified_at");

        // 非法入参直接返回 false，不触碰数据库
        assertFalse(service.sendStockArrivedNotification(null, "三体"));
        assertFalse(service.sendStockArrivedNotification("u1", " "));
        verify(repo, times(1)).save(any());
    }

    @Test
    void notifyStockArrivedContinuesOtherSubscribersWhenOneSendFailsAndSkipsNonRestock() {
        StockAlertSubscriptionRepository subRepo = mock(StockAlertSubscriptionRepository.class);
        BookRepository bookRepo = mock(BookRepository.class);
        NotificationService notifier = mock(NotificationService.class);
        Clock clock = Clock.fixed(Instant.parse("2026-12-29T04:00:00Z"), ZoneId.of("Asia/Shanghai"));

        StockAlertSubscriptionEntity r1 = pendingRow("s1", "u1", "b1");
        StockAlertSubscriptionEntity r2 = pendingRow("s2", "u2", "b1");
        when(subRepo.findByBookIdAndNotifiedAtIsNullOrderByCreatedAtAscIdAsc("b1"))
                .thenReturn(List.of(r1, r2));
        when(notifier.sendStockArrivedNotification(eq("u1"), any()))
                .thenThrow(new RuntimeException("simulated notifier outage"));
        when(notifier.sendStockArrivedNotification(eq("u2"), any())).thenReturn(true);

        StockAlertSubscriptionService service =
                new StockAlertSubscriptionService(subRepo, bookRepo, notifier, clock);

        BookEntity book = new BookEntity();
        book.setId("b1");
        book.setName("容错到货书");
        book.setStock(5);

        assertDoesNotThrow(() -> service.notifyStockArrivedOnRestock(book, 0));
        assertNull(r1.getNotifiedAt(), "通知写入失败的订阅不置位 notified_at，下次仍可重试");
        assertNotNull(r2.getNotifiedAt(), "单个订阅者失败不影响后续订阅者正常通知与置位");

        // 有货 → 更多货 与 缺货 → 仍缺货 均不查订阅表、不发通知
        book.setStock(10);
        service.notifyStockArrivedOnRestock(book, 5);
        book.setStock(0);
        service.notifyStockArrivedOnRestock(book, 0);
        verify(subRepo, times(1)).findByBookIdAndNotifiedAtIsNullOrderByCreatedAtAscIdAsc(any());
    }

    @Test
    void adminUpdateBookStockStillSucceedsWhenStockAlertTriggerThrows() {
        BookRepository bookRepo = mock(BookRepository.class);
        CategoryRepository catRepo = mock(CategoryRepository.class);
        CatalogService catalogService = mock(CatalogService.class);
        StockAlertSubscriptionService stockAlertService = mock(StockAlertSubscriptionService.class);

        CategoryEntity category = new CategoryEntity();
        category.setId("cat-1");
        category.setName("测试分类");
        BookEntity book = new BookEntity();
        book.setId("b-1");
        book.setName("库存更新容错书");
        book.setAuthor("作者");
        book.setPrice(49.0);
        book.setStock(0);
        book.setCategory(category);

        when(bookRepo.findById("b-1")).thenReturn(Optional.of(book));
        when(catRepo.findById("cat-1")).thenReturn(Optional.of(category));
        when(bookRepo.save(any(BookEntity.class))).thenAnswer(inv -> inv.getArgument(0));
        when(catalogService.toDto(any(BookEntity.class))).thenAnswer(inv -> BookDto.from(inv.getArgument(0)));
        org.mockito.Mockito.doThrow(new RuntimeException("simulated stock-alert table outage"))
                .when(stockAlertService).notifyStockArrivedOnRestock(any(), any());

        AdminService adminService = new AdminService(
                bookRepo, catRepo, catalogService, "./target/test-images", 5, stockAlertService);
        BookRequest request = new BookRequest(
                "库存更新容错书", "作者", 49.0, null, null, "cat-1", 12);

        BookDto result = assertDoesNotThrow(() -> adminService.updateBook("b-1", request));
        assertEquals(12, result.stock(), "到货提醒触发异常时库存修改照常提交成功");
        verify(bookRepo).save(book);
        verify(stockAlertService).notifyStockArrivedOnRestock(book, 0);
    }

    private static StockAlertSubscriptionEntity pendingRow(String id, String userId, String bookId) {
        StockAlertSubscriptionEntity row = new StockAlertSubscriptionEntity();
        row.setId(id);
        row.setUserId(userId);
        row.setBookId(bookId);
        row.setCreatedAt(java.time.LocalDateTime.of(2026, 12, 29, 11, 0));
        row.setNotifiedAt(null);
        return row;
    }

    @Test
    void notifyStockArrivedIgnoresNullBookSafely() {
        StockAlertSubscriptionRepository subRepo = mock(StockAlertSubscriptionRepository.class);
        StockAlertSubscriptionService service = new StockAlertSubscriptionService(
                subRepo, mock(BookRepository.class), mock(NotificationService.class), Clock.systemUTC());
        service.notifyStockArrivedOnRestock(null, 0);
        verify(subRepo, never()).findByBookIdAndNotifiedAtIsNullOrderByCreatedAtAscIdAsc(any());
    }
}
