package com.bookstore.config;

import com.bookstore.common.ApiResponse;
import com.bookstore.security.AuthService;
import com.bookstore.security.AuthSession;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.nio.charset.StandardCharsets;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

@Component
public class AuthInterceptor implements HandlerInterceptor {
    private final AuthService authService;
    private final ObjectMapper objectMapper;

    public AuthInterceptor(AuthService authService, ObjectMapper objectMapper) {
        this.authService = authService;
        this.objectMapper = objectMapper;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
            throws Exception {
        if (!(handler instanceof HandlerMethod hm)) {
            return true;
        }
        RequireAuth requireAuth = hm.getMethodAnnotation(RequireAuth.class);
        RequireAdmin requireAdmin = hm.getMethodAnnotation(RequireAdmin.class);
        if (requireAuth == null && requireAdmin == null) {
            requireAuth = hm.getBeanType().getAnnotation(RequireAuth.class);
            requireAdmin = hm.getBeanType().getAnnotation(RequireAdmin.class);
        }
        if (requireAuth == null && requireAdmin == null) {
            return true;
        }

        AuthSession session = authService.authenticate(bearerToken(request));
        AuthContext.set(session);

        if (requireAdmin != null) {
            if (session == null) {
                writeError(response, 401, "请先登录管理员账号");
                return false;
            }
            if (!session.admin()) {
                writeError(response, 403, "没有后台管理权限");
                return false;
            }
        } else if (session == null) {
            writeError(response, 401, "请先登录后再操作");
            return false;
        }
        return true;
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response,
                                Object handler, Exception ex) {
        AuthContext.clear();
    }

    private String bearerToken(HttpServletRequest request) {
        String header = request.getHeader("Authorization");
        if (header != null && header.startsWith("Bearer ")) {
            return header.substring(7).trim();
        }
        return null;
    }

    private void writeError(HttpServletResponse response, int status, String message) throws Exception {
        response.setStatus(status);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getWriter().write(objectMapper.writeValueAsString(ApiResponse.fail(status, message)));
    }
}
