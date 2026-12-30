package com.bookstore;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.bookstore.config.AuthContext;
import com.bookstore.domain.AdminAuditLogEntity;
import com.bookstore.repository.AdminAuditLogRepository;
import com.bookstore.security.AuthSession;
import com.bookstore.service.AdminAuditService;
import java.lang.reflect.Field;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

/**
 * 后台审计日志 365 天保留期机会式清理测试（真实 H2）：写新审计成功后删除
 * created_at 严格早于 now-365 天的行，保留期内行绝不删。
 * 不测恰好 365 天边界（种子时间与服务 now 之间存在时钟竞态，口径为严格小于）。
 * 自建随机 targetId 隔离数据，用例后清理，不影响其他测试类。
 */
@SpringBootTest
@ActiveProfiles("h2")
class AdminAuditRetentionApiTest {

    @Autowired AdminAuditLogRepository auditRepository;
    @Autowired AdminAuditService auditService;
    @Autowired Clock clock;

    private final String marker = "audit-retention-" + UUID.randomUUID().toString().substring(0, 8);

    @AfterEach
    void cleanup() throws Exception {
        setSession(null);
        auditRepository.findAll().stream()
                .filter(row -> marker.equals(row.getTargetId()))
                .forEach(auditRepository::delete);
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

    private AdminAuditLogEntity seed(long daysAgo) {
        AdminAuditLogEntity row = new AdminAuditLogEntity();
        row.setId(UUID.randomUUID().toString());
        row.setAdminUsername("demo");
        row.setAction("RETENTION_TEST");
        row.setTargetType("TEST");
        row.setTargetId(marker);
        row.setSummary("保留期测试审计行");
        row.setCreatedAt(LocalDateTime.now(clock).minusDays(daysAgo));
        return auditRepository.save(row);
    }

    @Test
    void recordDeletesExpiredAuditRowsAndKeepsRecentOnes() throws Exception {
        AdminAuditLogEntity expired = seed(400);
        AdminAuditLogEntity recent = seed(364);
        setSession(new AuthSession("token", "u1", "demo", true,
                Instant.now().plusSeconds(3600)));

        auditService.record("RETENTION_TEST", "TEST", marker, "触发保留期清理的新审计行");

        assertFalse(auditRepository.findById(expired.getId()).isPresent(),
                "400 天前的审计行应在下一次 record 后被清理");
        assertTrue(auditRepository.findById(recent.getId()).isPresent(),
                "364 天前的审计行仍在 365 天保留期内，绝不删");
        long markerRows = auditRepository.findAll().stream()
                .filter(row -> marker.equals(row.getTargetId())).count();
        assertTrue(markerRows >= 2, "新写入的审计行与保留期内的旧行都应在");
    }

    @Test
    void recordWithoutSessionDoesNotTriggerCleanup() throws Exception {
        AdminAuditLogEntity expired = seed(400);
        setSession(null);

        auditService.record("RETENTION_TEST", "TEST", marker, "无会话跳过记录");

        assertTrue(auditRepository.findById(expired.getId()).isPresent(),
                "没有登录会话跳过记录时不触发清理，超期行保留到下一次真写入");
    }
}
