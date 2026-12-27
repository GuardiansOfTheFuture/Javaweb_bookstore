package com.bookstore.controller;

import com.bookstore.common.ApiResponse;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Instant;
import javax.sql.DataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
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
 */
@RestController
@RequestMapping("/api")
public class HealthController {
    public record HealthData(String status, String application, String time, String database) {}

    private static final Logger log = LoggerFactory.getLogger(HealthController.class);

    private final DataSource dataSource;
    private final String applicationName;

    public HealthController(DataSource dataSource,
                            @Value("${spring.application.name:bookstore-backend}") String applicationName) {
        this.dataSource = dataSource;
        this.applicationName = applicationName;
    }

    @GetMapping("/health")
    public ResponseEntity<ApiResponse<HealthData>> health() {
        String time = Instant.now().toString();
        try (Connection connection = dataSource.getConnection();
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery("select 1")) {
            if (!result.next()) {
                throw new IllegalStateException("empty probe result");
            }
            return ResponseEntity.ok(ApiResponse.ok("服务正常",
                    new HealthData("UP", applicationName, time, "UP")));
        } catch (Exception e) {
            // JDBC 异常消息常含 URL / 账号，只记类名，绝不回显给调用方。
            log.warn("Health check database probe failed: {}", e.getClass().getSimpleName());
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(ApiResponse.<HealthData>fail(503, "数据库暂时连不上，服务当前不健康，请稍后重试"));
        }
    }
}
