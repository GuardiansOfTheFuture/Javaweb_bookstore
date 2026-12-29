package com.bookstore.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * 静态资源 HTTP 缓存分档：只设 Cache-Control、不拦截不改响应体，
 * 响应已带 Cache-Control 时不覆盖（下游 Controller 自行决定的优先）。
 *
 * 三档口径：
 * 1. /assets/** 长缓存 immutable——Vite 构建产物文件名带内容哈希，
 *    内容一变文件名必变，旧 URL 的内容永远不变，浏览器可放心存一年、
 *    连回源校验都省掉；这是 immutable 的前提，若将来构建去掉哈希
 *    必须同步改这里。
 * 2. index.html / SPA 前端路由 / theme-init.js / favicon.svg 等
 *    无哈希文件 no-cache——可以存但每次使用前须回源校验，部署新版
 *    后立刻生效，不会出现「发了新版用户还看旧页面」。
 * 3. /api/** 一律不设——接口各自决定缓存策略，尤其带鉴权的接口
 *    绝不能被加上 public 缓存（封面接口自带 max-age + ETag）。
 *
 * 非 GET/HEAD 不设（写请求不缓存）。安全响应头由
 * SecurityHeadersFilter 全站统一设置，本过滤器排在其后。
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class StaticCacheHeadersFilter extends OncePerRequestFilter {

    static final String ASSETS_CACHE_CONTROL = "public, max-age=31536000, immutable";
    static final String NO_CACHE = "no-cache";

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String cacheControl = cacheControlFor(request.getMethod(), pathOf(request));
        if (cacheControl != null && response.getHeader("Cache-Control") == null) {
            response.setHeader("Cache-Control", cacheControl);
        }
        filterChain.doFilter(request, response);
    }

    /** 返回该请求应设的 Cache-Control；null 表示不设。抽静态方法便于单测。 */
    static String cacheControlFor(String method, String path) {
        if (!"GET".equals(method) && !"HEAD".equals(method)) {
            return null;
        }
        if (path == null || path.equals("/api") || path.startsWith("/api/")) {
            return null;
        }
        if (path.startsWith("/assets/")) {
            return ASSETS_CACHE_CONTROL;
        }
        // 其余静态文件与 SPA 路由均无内容哈希：no-cache 保证部署即生效
        return NO_CACHE;
    }

    private static String pathOf(HttpServletRequest request) {
        String uri = request.getRequestURI();
        String contextPath = request.getContextPath();
        if (contextPath != null && !contextPath.isEmpty() && uri.startsWith(contextPath)) {
            return uri.substring(contextPath.length());
        }
        return uri;
    }
}
