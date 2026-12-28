package com.bookstore;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.bookstore.config.TimeConfig;
import java.time.Clock;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;

/** 全站业务时钟契约：默认上海时区、可配置时区、非法时区快速失败与固定时刻墙钟换算。 */
class TimeConfigTest {

    @Test
    void defaultClockZoneIsAsiaShanghai() {
        try (var context = new AnnotationConfigApplicationContext(TimeConfig.class)) {
            assertEquals(ZoneId.of("Asia/Shanghai"), context.getBean(Clock.class).getZone());
        }
    }

    @Test
    void configuredTimeZoneIsApplied() {
        var context = new AnnotationConfigApplicationContext();
        context.getEnvironment().getPropertySources().addFirst(
                new MapPropertySource("test-time-zone", Map.of("bookstore.time-zone", "America/New_York")));
        context.register(TimeConfig.class);
        try (context) {
            context.refresh();
            assertEquals(ZoneId.of("America/New_York"), context.getBean(Clock.class).getZone());
        }
    }

    @Test
    void invalidTimeZoneFailsFastWithoutFallback() {
        assertThrows(DateTimeException.class, () -> new TimeConfig().clock("Invalid/BookstoreZone"));
    }

    @Test
    void localDateTimeNowUsesClockZoneRatherThanJvmDefaultZone() {
        Instant instant = Instant.parse("2026-12-28T12:17:00Z");
        Clock shanghaiFixed = Clock.fixed(instant, ZoneId.of("Asia/Shanghai"));
        Clock utcFixed = Clock.fixed(instant, ZoneId.of("UTC"));

        assertEquals(LocalDateTime.of(2026, 12, 28, 20, 17), LocalDateTime.now(shanghaiFixed));
        assertEquals(LocalDateTime.of(2026, 12, 28, 12, 17), LocalDateTime.now(utcFixed));
    }
}
