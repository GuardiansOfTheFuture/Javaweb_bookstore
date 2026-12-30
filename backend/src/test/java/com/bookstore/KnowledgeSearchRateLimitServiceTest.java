package com.bookstore;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.bookstore.common.BusinessException;
import com.bookstore.security.KnowledgeSearchRateLimitService;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import org.junit.jupiter.api.Test;

/**
 * 知识库搜索限流单元测试：可控 Clock 覆盖单 IP 超限 429 人话、窗口滑动
 * 过期恢复、被拒请求不计数（不把窗口顶满）、全局上限、≤0 钳制为 1。
 */
class KnowledgeSearchRateLimitServiceTest {

    private static final class MutableClock extends Clock {
        private long millis;
        MutableClock(long startMillis) { this.millis = startMillis; }
        void advanceMillis(long delta) { millis += delta; }
        @Override public ZoneId getZone() { return ZoneId.of("Asia/Shanghai"); }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return Instant.ofEpochMilli(millis); }
    }

    @Test
    void exceedingPerIpLimitGets429HumanMessage() {
        MutableClock clock = new MutableClock(1_000_000L);
        KnowledgeSearchRateLimitService limiter =
                new KnowledgeSearchRateLimitService(3, 100, false, clock);
        limiter.checkAllowed("1.2.3.4");
        limiter.checkAllowed("1.2.3.4");
        limiter.checkAllowed("1.2.3.4");
        BusinessException e = assertThrows(BusinessException.class,
                () -> limiter.checkAllowed("1.2.3.4"));
        assertEquals(429, e.getStatus());
        assertTrue(e.getMessage().contains("搜索太频繁了"), e.getMessage());
    }

    @Test
    void windowSlidesAndRecoversAfter60Seconds() {
        MutableClock clock = new MutableClock(1_000_000L);
        KnowledgeSearchRateLimitService limiter =
                new KnowledgeSearchRateLimitService(2, 100, false, clock);
        limiter.checkAllowed("1.2.3.4");
        clock.advanceMillis(30_000);
        limiter.checkAllowed("1.2.3.4");
        assertThrows(BusinessException.class, () -> limiter.checkAllowed("1.2.3.4"));
        // 再过 31 秒：最早一条出窗口，恢复一个名额
        clock.advanceMillis(31_000);
        limiter.checkAllowed("1.2.3.4");
        assertThrows(BusinessException.class, () -> limiter.checkAllowed("1.2.3.4"));
    }

    @Test
    void rejectedRequestsDoNotCount() {
        MutableClock clock = new MutableClock(1_000_000L);
        KnowledgeSearchRateLimitService limiter =
                new KnowledgeSearchRateLimitService(1, 100, false, clock);
        limiter.checkAllowed("1.2.3.4");
        clock.advanceMillis(50_000);
        // 被拒多次不应把窗口顶满：原始命中 60 秒过期后立即恢复
        assertThrows(BusinessException.class, () -> limiter.checkAllowed("1.2.3.4"));
        assertThrows(BusinessException.class, () -> limiter.checkAllowed("1.2.3.4"));
        clock.advanceMillis(11_000);
        limiter.checkAllowed("1.2.3.4");
    }

    @Test
    void globalLimitBlocksAcrossIps() {
        MutableClock clock = new MutableClock(1_000_000L);
        KnowledgeSearchRateLimitService limiter =
                new KnowledgeSearchRateLimitService(100, 2, false, clock);
        limiter.checkAllowed("1.1.1.1");
        limiter.checkAllowed("2.2.2.2");
        assertThrows(BusinessException.class, () -> limiter.checkAllowed("3.3.3.3"));
    }

    @Test
    void nonPositiveLimitsClampedToOne() {
        MutableClock clock = new MutableClock(1_000_000L);
        KnowledgeSearchRateLimitService limiter =
                new KnowledgeSearchRateLimitService(0, -5, false, clock);
        limiter.checkAllowed("1.2.3.4");
        assertThrows(BusinessException.class, () -> limiter.checkAllowed("1.2.3.4"));
        assertThrows(BusinessException.class, () -> limiter.checkAllowed("5.6.7.8"));
    }
}
