package com.bookstore;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.bookstore.common.BusinessException;
import com.bookstore.security.LoginIpFailureRateLimitService;
import com.bookstore.security.PasswordHasher;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import org.junit.jupiter.api.Test;

/**
 * 登录失败 IP 限流单元测试：可控 Clock 覆盖超限 429+等待提示、IP 隔离、
 * 窗口滑动恢复、被拒不计数（checkAllowed 只读）、配置钳制（≤0 钳为 1）；
 * 另覆盖时序对齐的 dummy 校验恒为 false（含空口令不快速返回的入参处理）。
 */
class LoginIpFailureRateLimitServiceTest {

    private static final class MutableClock extends Clock {
        private long millis;

        MutableClock(long startMillis) {
            this.millis = startMillis;
        }

        void advanceMillis(long delta) {
            millis += delta;
        }

        @Override
        public ZoneId getZone() {
            return ZoneId.of("Asia/Shanghai");
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return Instant.ofEpochMilli(millis);
        }
    }

    @Test
    void exceedingFailureLimitGets429WithWaitHint() {
        MutableClock clock = new MutableClock(1_000_000L);
        LoginIpFailureRateLimitService limiter = new LoginIpFailureRateLimitService(3, 10, clock);
        for (int i = 0; i < 3; i++) {
            limiter.checkAllowed("1.2.3.4");
            limiter.recordFailure("1.2.3.4");
        }
        BusinessException e = assertThrows(BusinessException.class,
                () -> limiter.checkAllowed("1.2.3.4"));
        assertEquals(429, e.getStatus());
        assertTrue(e.getMessage().contains("登录失败次数过多"), e.getMessage());
        assertTrue(e.getMessage().contains("分钟"), e.getMessage());
    }

    @Test
    void checkAllowedAloneNeverCounts() {
        MutableClock clock = new MutableClock(1_000_000L);
        LoginIpFailureRateLimitService limiter = new LoginIpFailureRateLimitService(2, 10, clock);
        // 只查不记（对应成功登录路径）：查多少次都不该把自己查到超限
        for (int i = 0; i < 20; i++) {
            limiter.checkAllowed("1.2.3.4");
        }
        limiter.recordFailure("1.2.3.4");
        limiter.checkAllowed("1.2.3.4");
    }

    @Test
    void otherIpNotAffected() {
        MutableClock clock = new MutableClock(1_000_000L);
        LoginIpFailureRateLimitService limiter = new LoginIpFailureRateLimitService(1, 10, clock);
        limiter.recordFailure("1.2.3.4");
        assertThrows(BusinessException.class, () -> limiter.checkAllowed("1.2.3.4"));
        limiter.checkAllowed("5.6.7.8");
    }

    @Test
    void windowSlidesAndRecovers() {
        MutableClock clock = new MutableClock(1_000_000L);
        LoginIpFailureRateLimitService limiter = new LoginIpFailureRateLimitService(2, 10, clock);
        limiter.recordFailure("1.2.3.4");
        clock.advanceMillis(9 * 60_000L);
        limiter.recordFailure("1.2.3.4");
        assertThrows(BusinessException.class, () -> limiter.checkAllowed("1.2.3.4"));
        // 最早一次失败滑出 10 分钟窗口后恢复（被拒本身不计数、不顶满窗口）
        clock.advanceMillis(60_001L);
        limiter.checkAllowed("1.2.3.4");
    }

    @Test
    void nonPositiveConfigClampedToOne() {
        MutableClock clock = new MutableClock(1_000_000L);
        LoginIpFailureRateLimitService limiter = new LoginIpFailureRateLimitService(0, 0, clock);
        limiter.checkAllowed("1.2.3.4");
        limiter.recordFailure("1.2.3.4");
        assertThrows(BusinessException.class, () -> limiter.checkAllowed("1.2.3.4"));
    }

    @Test
    void dummyVerifyAlwaysFalse() {
        assertFalse(PasswordHasher.verifyAgainstDummy("demo123456"));
        assertFalse(PasswordHasher.verifyAgainstDummy(""));
        assertFalse(PasswordHasher.verifyAgainstDummy(null));
    }
}
