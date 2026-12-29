package com.bookstore.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * 全站安全响应头：覆盖全部响应（SPA 静态资源与 /api/**），在 Filter 层统一
 * 收口，Controller 不再各自设置（ImageController 原有的 nosniff 已移除，
 * 避免重复头）。
 *
 * CSP 口径：站内资源全部同源（无外部字体/CDN/脚本），故 default-src 'self'；
 * style-src 保留 'unsafe-inline' 是因为 Vue 组件大量使用内联 style 绑定
 * （:style 动态宽高/渐变），去掉会让这些样式被浏览器拦截；script-src 只认
 * 'self'，主题初始化脚本已外置为 /theme-init.js 同源文件。img-src 放行
 * data:/blob:（占位图与前端生成图），font-src 放行 data:（内嵌字体回退）。
 * frame-ancestors 'none' + X-Frame-Options DENY 双保险防点击劫持（本站
 * 不需要被任何页面内嵌）。Referrer-Policy 选 strict-origin-when-cross-origin：
 * 站内跳转保留完整路径便于排查问题，跳外站只露 origin、不泄露路径与查询串。
 * Permissions-Policy 关闭本站用不到的摄像头/麦克风/定位/支付等能力。
 *
 * HSTS 默认关（BOOKSTORE_SECURITY_HSTS_ENABLED=true 才发）：演示与本地是
 * HTTP，无条件发 HSTS 会把浏览器锁死在 HTTPS 上、本地 HTTP 再也打不开；
 * 确认全站 HTTPS（或可信反向代理终止 TLS）后再开启。
 */
@Component
// 排在 RequestIdFilter（HIGHEST_PRECEDENCE）之后、StaticCacheHeadersFilter（+10）之前
@Order(Ordered.HIGHEST_PRECEDENCE + 5)
public class SecurityHeadersFilter extends OncePerRequestFilter {

    static final String CONTENT_SECURITY_POLICY = String.join("; ",
            "default-src 'self'",
            "script-src 'self'",
            // Vue 内联 :style 绑定需要 unsafe-inline，否则动态宽高/渐变被拦
            "style-src 'self' 'unsafe-inline'",
            "img-src 'self' data: blob:",
            "connect-src 'self'",
            "font-src 'self' data:",
            "object-src 'none'",
            "base-uri 'self'",
            "form-action 'self'",
            "frame-ancestors 'none'");

    static final String PERMISSIONS_POLICY = String.join(", ",
            "camera=()",
            "microphone=()",
            "geolocation=()",
            "payment=()",
            "usb=()");

    private final boolean hstsEnabled;

    public SecurityHeadersFilter(
            @Value("${bookstore.security.hsts-enabled:false}") boolean hstsEnabled) {
        this.hstsEnabled = hstsEnabled;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        response.setHeader("X-Content-Type-Options", "nosniff");
        response.setHeader("X-Frame-Options", "DENY");
        response.setHeader("Referrer-Policy", "strict-origin-when-cross-origin");
        response.setHeader("Permissions-Policy", PERMISSIONS_POLICY);
        response.setHeader("Content-Security-Policy", CONTENT_SECURITY_POLICY);
        if (hstsEnabled) {
            response.setHeader("Strict-Transport-Security",
                    "max-age=31536000; includeSubDomains");
        }
        filterChain.doFilter(request, response);
    }
}
