package com.bookstore;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;

import com.bookstore.common.BusinessException;
import com.bookstore.domain.LoginAttemptEntity;
import com.bookstore.repository.LoginAttemptRepository;
import com.bookstore.security.LoginThrottleService;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/** 可调时钟的限流单元测试：阈值、锁定时长、成功清零、锁定到期，无需真等 15 分钟。 */
@ExtendWith(MockitoExtension.class)
class LoginThrottleServiceTest {
    @Mock private LoginAttemptRepository repository;
    private final Map<String, LoginAttemptEntity> rows = new HashMap<>();
    private MutableClock clock;
    private LoginThrottleService throttle;

    @BeforeEach
    void setUp() {
        rows.clear();
        clock = new MutableClock(Instant.parse("2026-12-28T00:00:00Z"));
        lenient().when(repository.findById(anyString()))
                .thenAnswer(inv -> Optional.ofNullable(rows.get(inv.getArgument(0))));
        lenient().when(repository.save(any(LoginAttemptEntity.class))).thenAnswer(inv -> {
            LoginAttemptEntity row = inv.getArgument(0);
            rows.put(row.getUsername(), row);
            return row;
        });
        lenient().doAnswer(inv -> {
            LoginAttemptEntity row = inv.getArgument(0);
            rows.remove(row.getUsername());
            return null;
        }).when(repository).delete(any(LoginAttemptEntity.class));
        // deleteStale 桩按真实 JPQL 语义删行：上次失败已出窗口且不在锁定期内才删
        lenient().when(repository.deleteStale(any(), any())).thenAnswer(inv -> {
            java.time.LocalDateTime cutoff = inv.getArgument(0);
            java.time.LocalDateTime now = inv.getArgument(1);
            int before = rows.size();
            rows.values().removeIf(row -> row.getLastFailedAt().isBefore(cutoff)
                    && (row.getLockedUntil() == null || !row.getLockedUntil().isAfter(now)));
            return before - rows.size();
        });
        throttle = new LoginThrottleService(repository, 5, 15, clock);
    }

    @Test
    void locksAtThresholdAndReportsApproximateWaitMinutes() {
        for (int i = 0; i < 4; i++) {
            throttle.onFailure("demo");
        }
        assertEquals(4, rows.get("demo").getFailureCount());
        assertDoesNotThrow(() -> throttle.checkAllowed("demo"));

        throttle.onFailure("demo"); // 5th failure triggers the lock
        LoginAttemptEntity row = rows.get("demo");
        assertEquals(5, row.getFailureCount());
        assertNotNull(row.getLockedUntil());
        assertNotNull(row.getLastFailedAt());
        assertNotNull(row.getCreatedAt());
        assertNotNull(row.getUpdatedAt());

        BusinessException e = assertThrows(BusinessException.class, () -> throttle.checkAllowed("demo"));
        assertEquals(401, e.getStatus());
        assertTrue(e.getMessage().contains("锁定"));
        assertTrue(e.getMessage().contains("15 分钟"), e.getMessage());
        assertFalse(e.getMessage().contains("demo"), "锁定提示不含用户名，不泄露账号是否存在之外的信息");
    }

    @Test
    void successClearsFailureCount() {
        throttle.onFailure("demo");
        throttle.onFailure("demo");
        assertEquals(2, rows.get("demo").getFailureCount());

        throttle.onSuccess("demo");
        assertTrue(rows.isEmpty(), "成功登录清零（删行）");

        assertDoesNotThrow(() -> throttle.checkAllowed("demo"));
        throttle.onFailure("demo");
        assertEquals(1, rows.get("demo").getFailureCount(), "从 1 重新开始计数");
        assertNull(rows.get("demo").getLockedUntil());
    }

    @Test
    void lockExpiresWithAdjustableClockWithoutWaitingFifteenMinutes() {
        for (int i = 0; i < 5; i++) {
            throttle.onFailure("demo");
        }
        assertThrows(BusinessException.class, () -> throttle.checkAllowed("demo"));

        clock.advance(Duration.ofMinutes(16));
        assertDoesNotThrow(() -> throttle.checkAllowed("demo"), "锁定到期后放行");
        assertTrue(rows.isEmpty(), "到期的旧行被丢弃");

        throttle.onFailure("demo");
        assertEquals(1, rows.get("demo").getFailureCount());
        assertNull(rows.get("demo").getLockedUntil());
    }

    @Test
    void thresholdAndLockMinutesAreConfigurable() {
        throttle = new LoginThrottleService(repository, 2, 3, clock);
        throttle.onFailure("user-a");
        throttle.onFailure("user-a");
        BusinessException e = assertThrows(BusinessException.class, () -> throttle.checkAllowed("user-a"));
        assertTrue(e.getMessage().contains("3 分钟"), e.getMessage());

        clock.advance(Duration.ofMinutes(2));
        e = assertThrows(BusinessException.class, () -> throttle.checkAllowed("user-a"));
        assertTrue(e.getMessage().contains("1 分钟"), e.getMessage());
    }

    @Test
    void failuresOutsideWindowAreDiscardedAndCountRestarts() {
        for (int i = 0; i < 4; i++) {
            throttle.onFailure("demo");
        }
        assertEquals(4, rows.get("demo").getFailureCount());

        clock.advance(Duration.ofMinutes(31)); // 超过默认 30 分钟失败窗口
        throttle.onFailure("demo");
        assertEquals(1, rows.get("demo").getFailureCount(),
                "窗口外旧失败作废，从 1 重新计数，不因陈年旧账被锁");
        assertNull(rows.get("demo").getLockedUntil());
        assertDoesNotThrow(() -> throttle.checkAllowed("demo"));
    }

    @Test
    void failuresInsideWindowStillAccumulateToLock() {
        for (int i = 0; i < 4; i++) {
            throttle.onFailure("demo");
        }
        clock.advance(Duration.ofMinutes(29)); // 仍在 30 分钟窗口内
        throttle.onFailure("demo");
        assertEquals(5, rows.get("demo").getFailureCount());
        assertNotNull(rows.get("demo").getLockedUntil(), "窗口内第 5 次失败照常锁定");
        assertThrows(BusinessException.class, () -> throttle.checkAllowed("demo"));
    }

    @Test
    void entityHasNoPasswordOrAttemptValueField() {
        assertTrue(Arrays.stream(LoginAttemptEntity.class.getDeclaredFields())
                        .noneMatch(f -> f.getName().toLowerCase().contains("password")),
                "只存用户名/次数/时间，绝不存口令明文或哈希尝试值");
        assertFalse(Arrays.stream(LoginAttemptEntity.class.getDeclaredFields())
                .anyMatch(f -> f.getName().toLowerCase().contains("ip")));
    }

    /** 可手动推进的测试时钟，避免测试真的睡 15 分钟。 */
    private static final class MutableClock extends Clock {
        private Instant instant;
        private final ZoneId zone = ZoneId.of("UTC");

        MutableClock(Instant instant) {
            this.instant = instant;
        }

        void advance(Duration duration) {
            instant = instant.plus(duration);
        }

        @Override public ZoneId getZone() { return zone; }
        @Override public Clock withZone(ZoneId zoneId) { return this; }
        @Override public Instant instant() { return instant; }
    }
}
