package com.bookstore.security;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 客户端 IP 解析（AI 对话限流与注册限流共用，避免两份 IP 逻辑漂移）。
 *
 * 默认只认 remoteAddr；仅当 BOOKSTORE_TRUST_PROXY_HEADERS=true（部署在可信
 * 反向代理之后）才读 X-Forwarded-For 第一跳，否则伪造该头即可绕过单 IP 限流。
 */
@Component
public class ClientIpResolver {
    private final boolean trustProxyHeaders;

    public ClientIpResolver(
            @Value("${bookstore.trust-proxy-headers:false}") boolean trustProxyHeaders) {
        this.trustProxyHeaders = trustProxyHeaders;
    }

    /** 解析客户端 IP：默认 remoteAddr；信任代理时取 X-Forwarded-For 第一跳（空/空白回退 remoteAddr）。 */
    public String resolve(HttpServletRequest request) {
        if (trustProxyHeaders) {
            String forwarded = request.getHeader("X-Forwarded-For");
            if (forwarded != null && !forwarded.isBlank()) {
                String first = forwarded.split(",", 2)[0].trim();
                if (!first.isEmpty()) {
                    return first;
                }
            }
        }
        String remote = request.getRemoteAddr();
        return remote == null || remote.isBlank() ? "unknown" : remote;
    }
}
