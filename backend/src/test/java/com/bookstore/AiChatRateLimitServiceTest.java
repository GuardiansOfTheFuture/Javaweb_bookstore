package com.bookstore;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.bookstore.common.BusinessException;
import com.bookstore.security.AiChatRateLimitService;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

/**
 * AI 对话限流单元测试：可控 Clock 覆盖单 IP 超限、IP 隔离、全局上限、
 * 窗口滑动过期恢复、配置钳制、等待秒数，以及 X-Forwarded-For 信任开关
 * 两种口径（默认不信任防伪造绕过、开启后取第一跳）。
 */
class AiChatRateLimitServiceTest {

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

    private AiChatRateLimitService service(int perIp, int global, boolean trustProxy,
                                           MutableClock clock) {
        return new AiChatRateLimitService(perIp, global, trustProxy, clock);
    }

    @Test
    void singleIpExceedingLimitGets429WithWaitSeconds() {
        MutableClock clock = new MutableClock(1_000_000L);
        AiChatRateLimitService limiter = service(3, 100, false, clock);
        limiter.checkAllowed("1.2.3.4");
        clock.advanceMillis(10_000);
        limiter.checkAllowed("1.2.3.4");
        limiter.checkAllowed("1.2.3.4");
        BusinessException e = assertThrows(BusinessException.class,
                () -> limiter.checkAllowed("1.2.3.4"));
        assertEquals(429, e.getStatus());
        // 最早一条在 50 秒后过期，提示约 50 秒
        assertTrue(e.getMessage().contains("50 秒"), e.getMessage());
    }

    @Test
    void differentIpsDoNotAffectEachOther() {
        MutableClock clock = new MutableClock(1_000_000L);
        AiChatRateLimitService limiter = service(2, 100, false, clock);
        limiter.checkAllowed("1.1.1.1");
        limiter.checkAllowed("1.1.1.1");
        assertThrows(BusinessException.class, () -> limiter.checkAllowed("1.1.1.1"));
        limiter.checkAllowed("2.2.2.2");
        limiter.checkAllowed("2.2.2.2");
    }

    @Test
    void globalLimitBlocksEvenFreshIp() {
        MutableClock clock = new MutableClock(1_000_000L);
        AiChatRateLimitService limiter = service(100, 3, false, clock);
        limiter.checkAllowed("1.1.1.1");
        limiter.checkAllowed("2.2.2.2");
        limiter.checkAllowed("3.3.3.3");
        BusinessException e = assertThrows(BusinessException.class,
                () -> limiter.checkAllowed("4.4.4.4"));
        assertEquals(429, e.getStatus());
    }

    @Test
    void windowSlidesAndRecoversAfterExpiry() {
        MutableClock clock = new MutableClock(1_000_000L);
        AiChatRateLimitService limiter = service(2, 100, false, clock);
        limiter.checkAllowed("1.2.3.4");
        limiter.checkAllowed("1.2.3.4");
        assertThrows(BusinessException.class, () -> limiter.checkAllowed("1.2.3.4"));
        clock.advanceMillis(60_001);
        limiter.checkAllowed("1.2.3.4");
        limiter.checkAllowed("1.2.3.4");
    }

    @Test
    void rejectedRequestsDoNotExtendWindow() {
        MutableClock clock = new MutableClock(1_000_000L);
        AiChatRateLimitService limiter = service(1, 100, false, clock);
        limiter.checkAllowed("1.2.3.4");
        clock.advanceMillis(30_000);
        assertThrows(BusinessException.class, () -> limiter.checkAllowed("1.2.3.4"));
        // 被拒不计数：再过 31 秒（距首条 61 秒）即恢复，不被 30 秒处那次拒绝顶满
        clock.advanceMillis(31_000);
        limiter.checkAllowed("1.2.3.4");
    }

    @Test
    void nonPositiveConfigClampedToOne() {
        MutableClock clock = new MutableClock(1_000_000L);
        AiChatRateLimitService limiter = service(0, -5, false, clock);
        limiter.checkAllowed("1.2.3.4");
        assertThrows(BusinessException.class, () -> limiter.checkAllowed("1.2.3.4"));
        assertThrows(BusinessException.class, () -> limiter.checkAllowed("5.6.7.8"));
    }

    @Test
    void forwardedForIgnoredByDefault() {
        MutableClock clock = new MutableClock(1_000_000L);
        AiChatRateLimitService limiter = service(20, 120, false, clock);
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr("9.9.9.9");
        request.addHeader("X-Forwarded-For", "1.1.1.1, 2.2.2.2");
        assertEquals("9.9.9.9", limiter.resolveClientIp(request));
    }

    @Test
    void forwardedForFirstHopUsedWhenTrustProxyEnabled() {
        MutableClock clock = new MutableClock(1_000_000L);
        AiChatRateLimitService limiter = service(20, 120, true, clock);
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr("9.9.9.9");
        request.addHeader("X-Forwarded-For", "1.1.1.1, 2.2.2.2");
        assertEquals("1.1.1.1", limiter.resolveClientIp(request));

        MockHttpServletRequest noHeader = new MockHttpServletRequest();
        noHeader.setRemoteAddr("9.9.9.9");
        assertEquals("9.9.9.9", limiter.resolveClientIp(noHeader));
    }
}
