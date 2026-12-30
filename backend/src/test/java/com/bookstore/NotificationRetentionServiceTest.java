package com.bookstore;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.bookstore.domain.NotificationType;
import com.bookstore.repository.UserNotificationRepository;
import com.bookstore.service.NotificationService;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.SimpleTransactionStatus;

/** 纯单元测试（不启 Spring）：已读保留期配置钳制与清理故障隔离。 */
class NotificationRetentionServiceTest {

    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private static final Clock FIXED = Clock.fixed(
            Instant.parse("2026-12-30T05:00:00Z"), ZONE); // 上海墙钟 2026-12-30 13:00

    private PlatformTransactionManager stubTransactionManager() {
        PlatformTransactionManager tm = mock(PlatformTransactionManager.class);
        when(tm.getTransaction(any(TransactionDefinition.class))).thenReturn(new SimpleTransactionStatus());
        return tm;
    }

    @Test
    void retentionDaysZeroOrNegativeClampsToOneDay() {
        UserNotificationRepository repo = mock(UserNotificationRepository.class);
        NotificationService service = new NotificationService(
                repo, stubTransactionManager(), FIXED, null, 0);

        service.sendOrderNotification("u1", NotificationType.ORDER_CREATED, "order-clamp-1");

        ArgumentCaptor<LocalDateTime> cutoff = ArgumentCaptor.forClass(LocalDateTime.class);
        verify(repo).deleteExpiredReadByUserId(eq("u1"), cutoff.capture());
        assertEquals(LocalDateTime.of(2026, 12, 29, 13, 0), cutoff.getValue(),
                "保留期 ≤0 应钳制为 1 天，cutoff = now-1 天，没有关闭档");
    }

    @Test
    void cleanupFailureNeverBreaksNotificationWrite() {
        UserNotificationRepository repo = mock(UserNotificationRepository.class);
        when(repo.deleteExpiredReadByUserId(any(), any()))
                .thenThrow(new RuntimeException("simulated cleanup failure"));
        NotificationService service = new NotificationService(
                repo, stubTransactionManager(), FIXED, null, 180);

        assertDoesNotThrow(() -> service.sendOrderNotification(
                "u1", NotificationType.ORDER_CREATED, "order-cleanup-fail-1"),
                "清理失败只 warn，绝不抛给订单主流程");
        assertTrue(service.sendStockArrivedNotification("u1", "三体"),
                "清理失败不影响到货通知的成功判定（返回只取决于写入）");
        verify(repo, org.mockito.Mockito.times(2)).save(any());
    }
}
