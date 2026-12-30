package com.bookstore;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.bookstore.config.AuthContext;
import com.bookstore.repository.AdminAuditLogRepository;
import com.bookstore.security.AuthSession;
import com.bookstore.service.AdminAuditService;
import java.lang.reflect.Field;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.SimpleTransactionStatus;

/** 纯单元测试（不启 Spring）：审计保留期下限钳制与清理故障隔离。 */
class AdminAuditRetentionServiceTest {

    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private static final Clock FIXED = Clock.fixed(
            Instant.parse("2026-12-30T05:00:00Z"), ZONE); // 上海墙钟 2026-12-30 13:00

    @BeforeEach
    void setUpSession() throws Exception {
        setSession(new AuthSession("token", "u1", "demo", true,
                Instant.now().plusSeconds(3600)));
    }

    @AfterEach
    void clearSession() throws Exception {
        setSession(null);
    }

    /** AuthContext.set 为包内可见，测试经反射注入/清除登录会话。 */
    @SuppressWarnings("unchecked")
    private void setSession(AuthSession session) throws Exception {
        Field field = AuthContext.class.getDeclaredField("CURRENT");
        field.setAccessible(true);
        ThreadLocal<AuthSession> current = (ThreadLocal<AuthSession>) field.get(null);
        if (session == null) {
            current.remove();
        } else {
            current.set(session);
        }
    }

    private PlatformTransactionManager stubTransactionManager() {
        PlatformTransactionManager tm = mock(PlatformTransactionManager.class);
        when(tm.getTransaction(any(TransactionDefinition.class))).thenReturn(new SimpleTransactionStatus());
        return tm;
    }

    @Test
    void retentionDaysBelowThirtyClampsToThirty() {
        AdminAuditLogRepository repo = mock(AdminAuditLogRepository.class);
        AdminAuditService service = new AdminAuditService(
                repo, stubTransactionManager(), FIXED, 1);

        service.record("BOOK_UPDATE", "BOOK", "b1", "钳制测试");

        ArgumentCaptor<LocalDateTime> cutoff = ArgumentCaptor.forClass(LocalDateTime.class);
        verify(repo).deleteExpiredBefore(cutoff.capture());
        assertEquals(LocalDateTime.of(2026, 11, 30, 13, 0), cutoff.getValue(),
                "保留期小于 30 应钳制为 30 天（审计下限保护），cutoff = now-30 天");
    }

    @Test
    void cleanupFailureNeverBreaksAuditWrite() {
        AdminAuditLogRepository repo = mock(AdminAuditLogRepository.class);
        when(repo.deleteExpiredBefore(any()))
                .thenThrow(new RuntimeException("simulated cleanup failure"));
        AdminAuditService service = new AdminAuditService(
                repo, stubTransactionManager(), FIXED, 365);

        assertDoesNotThrow(() -> service.record("BOOK_UPDATE", "BOOK", "b1", "隔离测试"),
                "清理失败只 warn，绝不抛给后台业务");
        verify(repo).save(any());
    }
}
