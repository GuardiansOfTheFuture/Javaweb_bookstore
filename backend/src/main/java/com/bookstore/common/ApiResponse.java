package com.bookstore.common;

import java.time.Instant;
import org.slf4j.MDC;

/**
 * Unified JSON envelope for every API endpoint.
 *
 * requestId 与响应头 X-Request-Id 同值（RequestIdFilter 写入 MDC 后
 * 这里取出），用户报障时报这个值即可对服务端日志；无请求上下文时
 * （如单元测试直调）为 null，不报错。这是新增字段，向后兼容。
 */
public record ApiResponse<T>(int code, String message, T data, Instant timestamp, String requestId) {

    // 与 RequestIdFilter.MDC_KEY 保持一致
    private static final String MDC_REQUEST_ID = "requestId";

    public static <T> ApiResponse<T> ok(T data) {
        return new ApiResponse<>(0, "ok", data, Instant.now(), MDC.get(MDC_REQUEST_ID));
    }

    public static <T> ApiResponse<T> ok(String message, T data) {
        return new ApiResponse<>(0, message, data, Instant.now(), MDC.get(MDC_REQUEST_ID));
    }

    public static <T> ApiResponse<T> fail(int code, String message) {
        return new ApiResponse<>(code, message, null, Instant.now(), MDC.get(MDC_REQUEST_ID));
    }
}
