package com.bookstore.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.UUID;
import java.util.regex.Pattern;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * 请求追踪标识：每个请求分配一个 requestId，用户报障时报这个值即可在
 * 服务端日志里定位同一请求（日志 pattern 带 %X{requestId}，见
 * application.yml）。响应头 X-Request-Id 与响应体 ApiResponse.requestId
 * 同值，静态资源与 API 都带，便于排查任何一类请求。
 *
 * 入站 X-Request-Id 只在合法时沿用（方便调用方/反向代理串联链路）：
 * 长度 1–64 且字符集限 [A-Za-z0-9._-]。不合法（超长、含空格/换行等
 * 特殊字符）一律重新生成 UUID——入站头是外部输入，未经校验直接写进
 * 日志会被用来做日志注入（伪造日志行）或刷超长内容污染日志。
 *
 * 本过滤器排在最前（SecurityHeadersFilter 顺延 +5、StaticCacheHeadersFilter
 * +10），保证后续过滤器与业务日志都带 requestId。只设头与 MDC，不拦截、
 * 不改响应体；finally 清理 MDC，防止线程池复用线程时把上个请求的
 * requestId 串到下个请求。
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RequestIdFilter extends OncePerRequestFilter {

    public static final String HEADER = "X-Request-Id";
    public static final String MDC_KEY = "requestId";
    public static final String ATTRIBUTE = "requestId";

    private static final Pattern VALID = Pattern.compile("[A-Za-z0-9._-]{1,64}");

    /** 入站头是否可沿用：非空、≤64、仅 [A-Za-z0-9._-]。抽静态方法便于单测。 */
    static boolean isValid(String incoming) {
        return incoming != null && VALID.matcher(incoming).matches();
    }

    /** 合法入站头沿用，否则生成 UUID。抽静态方法便于单测。 */
    static String resolve(String incoming) {
        return isValid(incoming) ? incoming : UUID.randomUUID().toString();
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String requestId = resolve(request.getHeader(HEADER));
        String previous = MDC.get(MDC_KEY);
        MDC.put(MDC_KEY, requestId);
        request.setAttribute(ATTRIBUTE, requestId);
        response.setHeader(HEADER, requestId);
        try {
            filterChain.doFilter(request, response);
        } finally {
            if (previous == null) {
                MDC.remove(MDC_KEY);
            } else {
                MDC.put(MDC_KEY, previous);
            }
        }
    }
}
