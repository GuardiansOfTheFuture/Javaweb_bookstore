package com.bookstore.controller;

import com.bookstore.common.ApiResponse;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import javax.sql.DataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 公开探活接口：不鉴权、不引入 actuator 等新依赖，直接用现有 DataSource 执行 select 1。
 * 库通：统一 ApiResponse，data 含 status=UP / 应用名 / ISO 时间 / 数据库状态；
 * 库不通：503 + 人话提示，异常只在服务端记类名，不回显连接串、账号或堆栈。
 *
 * 探库结果短缓存（默认 2 秒，BOOKSTORE_HEALTH_CACHE_SECONDS 可调，钳制 0–60）：
 * 本接口公开无鉴权，每次真探都要从 Hikari 池借连接，高频刷探活可占满连接池
 * 拖垮正常业务，故 TTL 内只探一次。成功与失败都缓存——库挂时失败缓存可避免
 * 探活洪水反复借连接等超时，代价是恢复最多延迟一个 TTL。并发单飞：同一时刻
 * 多线程探活只有一个真探库，其余等它完成读缓存，不各自借连接。
 * TTL=0 表示不缓存每次真探（探活专用口径：排障时可关缓存看实时状态，与限流
 * 「无关闭档」不同，关缓存只增加自身探活成本、不放大攻击面）。
 * 响应 time 每次生成当前时间：状态可滞后 TTL，时间不造假。
 */
@RestController
@RequestMapping("/api")
public class HealthController {
    public record HealthData(String status, String application, String time, String database) {}

    private static final Logger log = LoggerFactory.getLogger(HealthController.class);
    /** select 1 语句超时（秒）：探活不该比正常请求等得更久。 */
    private static final int PROBE_QUERY_TIMEOUT_SECONDS = 2;

    private final DataSource dataSource;
    private final String applicationName;
    private final long cacheMillis;
    private final Clock clock;

    // 缓存的探库结果：up + 探得时刻（clock 毫秒）。只在 synchronized 块内读写。
    private Boolean cachedUp;
    private long cachedAtMillis;

    @Autowired
    public HealthController(DataSource dataSource,
                            @Value("${spring.application.name:bookstore-backend}") String applicationName,
                            @Value("${bookstore.health.cache-seconds:2}") long cacheSeconds,
                            Clock clock) {
        this.dataSource = dataSource;
        this.applicationName = applicationName;
        this.cacheMillis = clampCacheSeconds(cacheSeconds) * 1000L;
        this.clock = clock;
    }

    /** 缓存 TTL 钳制 0–60 秒：负数按 0（不缓存），过大按 60（状态滞后上限）。 */
    static long clampCacheSeconds(long cacheSeconds) {
        return Math.max(0, Math.min(60, cacheSeconds));
    }

    @GetMapping("/health")
    public ResponseEntity<ApiResponse<HealthData>> health() {
        String time = Instant.now(clock).toString();
        if (probeDatabaseUp()) {
            return ResponseEntity.ok(ApiResponse.ok("服务正常",
                    new HealthData("UP", applicationName, time, "UP")));
        }
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(ApiResponse.<HealthData>fail(503, "数据库暂时连不上，服务当前不健康，请稍后重试"));
    }

    /**
     * 单飞探库：synchronized 保证同一时刻只有一个线程真借连接探库，
     * 其余线程等它完成、随后命中刚写入的缓存。TTL=0 时不读不写缓存。
     */
    private synchronized boolean probeDatabaseUp() {
        long now = clock.millis();
        if (cacheMillis > 0 && cachedUp != null && now - cachedAtMillis < cacheMillis) {
            return cachedUp;
        }
        boolean up = doProbe();
        if (cacheMillis > 0) {
            cachedUp = up;
            cachedAtMillis = clock.millis();
        }
        return up;
    }

    private boolean doProbe() {
        try (Connection connection = dataSource.getConnection();
             Statement statement = connection.createStatement()) {
            statement.setQueryTimeout(PROBE_QUERY_TIMEOUT_SECONDS);
            try (ResultSet result = statement.executeQuery("select 1")) {
                if (!result.next()) {
                    throw new IllegalStateException("empty probe result");
                }
            }
            return true;
        } catch (Exception e) {
            // JDBC 异常消息常含 URL / 账号，只记类名，绝不回显给调用方。
            log.warn("Health check database probe failed: {}", e.getClass().getSimpleName());
            return false;
        }
    }
}
