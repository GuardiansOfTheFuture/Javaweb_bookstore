package com.bookstore.config;

import java.time.Clock;
import java.time.ZoneId;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** 全站统一业务时钟：默认 Asia/Shanghai 墙钟，不随服务器系统时区漂移；测试可注入固定/可调时钟。 */
@Configuration
public class TimeConfig {
    @Bean
    public Clock clock(@Value("${bookstore.time-zone:Asia/Shanghai}") String timeZone) {
        // ZoneId.of 对非法时区名直接抛异常，让应用启动失败，不静默回退掩盖配置错误。
        return Clock.system(ZoneId.of(timeZone));
    }
}
