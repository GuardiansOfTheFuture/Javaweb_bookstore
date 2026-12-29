package com.bookstore;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.bookstore.common.BusinessException;
import com.bookstore.security.RegisterRateLimitService;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import org.junit.jupiter.api.Test;

/**
 * 注册限流单元测试：可控 Clock 覆盖单 IP 超限 429+等待提示、IP 隔离、
 * 窗口滑动过期恢复、被拒不顶满窗口、配置钳制（≤0 钳为 1）。
 */
class RegisterRateLimitServiceTest {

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
    void exceedingLimitGets429WithWaitHint() {
        MutableClock clock = new MutableClock(1_000_000L);
        RegisterRateLimitService limiter = new RegisterRateLimitService(3, 10, clock);
        limiter.checkAllowed("1.2.3.4");
        clock.advanceMillis(60_000);
        limiter.checkAllowed("1.2.3.4");
        limiter.checkAllowed("1.2.3.4");
        BusinessException e = assertThrows(BusinessException.class,
                () -> limiter.checkAllowed("1.2.3.4"));
        assertEquals(429, e.getStatus());
        // 最早一条在 9 分钟后过期，提示约 9 分钟
        assertTrue(e.getMessage().contains("注册太频繁了"), e.getMessage());
        assertTrue(e.getMessage().contains("9 分钟"), e.getMessage());
    }

    @Test
    void differentIpsDoNotAffectEachOther() {
        MutableClock clock = new MutableClock(1_000_000L);
        RegisterRateLimitService limiter = new RegisterRateLimitService(2, 10, clock);
        limiter.checkAllowed("1.1.1.1");
        limiter.checkAllowed("1.1.1.1");
        assertThrows(BusinessException.class, () -> limiter.checkAllowed("1.1.1.1"));
        limiter.checkAllowed("2.2.2.2");
        limiter.checkAllowed("2.2.2.2");
    }

    @Test
    void windowSlidesAndRecoversAfterExpiry() {
        MutableClock clock = new MutableClock(1_000_000L);
        RegisterRateLimitService limiter = new RegisterRateLimitService(2, 10, clock);
        limiter.checkAllowed("1.2.3.4");
        limiter.checkAllowed("1.2.3.4");
        assertThrows(BusinessException.class, () -> limiter.checkAllowed("1.2.3.4"));
        clock.advanceMillis(600_001);
        limiter.checkAllowed("1.2.3.4");
        limiter.checkAllowed("1.2.3.4");
    }

    @Test
    void rejectedRequestsDoNotExtendWindow() {
        MutableClock clock = new MutableClock(1_000_000L);
        RegisterRateLimitService limiter = new RegisterRateLimitService(1, 10, clock);
        limiter.checkAllowed("1.2.3.4");
        clock.advanceMillis(300_000);
        assertThrows(BusinessException.class, () -> limiter.checkAllowed("1.2.3.4"));
        // 被拒不计数：再过 301 秒（距首条 601 秒）即恢复
        clock.advanceMillis(301_000);
        limiter.checkAllowed("1.2.3.4");
    }

    @Test
    void nonPositiveConfigClampedToOne() {
        MutableClock clock = new MutableClock(1_000_000L);
        RegisterRateLimitService limiter = new RegisterRateLimitService(0, -5, clock);
        limiter.checkAllowed("1.2.3.4");
        assertThrows(BusinessException.class, () -> limiter.checkAllowed("1.2.3.4"));
        // 窗口钳为 1 分钟：61 秒后恢复
        clock.advanceMillis(61_000);
        limiter.checkAllowed("1.2.3.4");
    }
}
