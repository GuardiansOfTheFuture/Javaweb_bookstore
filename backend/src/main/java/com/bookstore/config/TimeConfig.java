package com.bookstore.config;

import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** 可替换的时钟：限流服务用它判断锁定是否到期，测试可注入固定/可调时钟而无需真等 15 分钟。 */
@Configuration
public class TimeConfig {
    @Bean
    public Clock clock() {
        return Clock.systemDefaultZone();
    }
}
