package com.bookstore.controller;

import com.bookstore.common.ApiResponse;
import com.bookstore.config.AuthContext;
import com.bookstore.config.RequireAuth;
import com.bookstore.dto.StockAlertStatusDto;
import com.bookstore.dto.StockAlertSubscriptionDto;
import com.bookstore.security.AuthService;
import com.bookstore.security.AuthSession;
import com.bookstore.service.StockAlertSubscriptionService;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 缺货到货提醒接口：
 * - POST /api/books/{id}/stock-alert、DELETE 同路径、GET /api/profile/stock-alerts 均为方法级
 *   @RequireAuth（未登录 401「请先登录后再操作」），目标 userId 只从 AuthContext 登录会话取，
 *   控制器不接收请求体 userId（即使请求带伪造 userId 字段也完全不读取）。
 * - GET /api/books/{id}/stock-alert 公开（类上不加 @RequireAuth）：匿名访问返回 200 subscribed=false；
 *   带有效 Bearer token 时手动经 AuthService 解析会话返回本人真实订阅状态，无效/过期 token 视同匿名不报错。
 *   书不存在仍按 404 处理。
 */
@RestController
public class StockAlertController {
    private final StockAlertSubscriptionService stockAlertService;
    private final AuthService authService;

    public StockAlertController(StockAlertSubscriptionService stockAlertService, AuthService authService) {
        this.stockAlertService = stockAlertService;
        this.authService = authService;
    }

    @GetMapping("/api/books/{id}/stock-alert")
    public ApiResponse<StockAlertStatusDto> status(@PathVariable String id, HttpServletRequest request) {
        AuthSession session = authService.authenticate(bearerToken(request));
        String userId = session != null ? session.userId() : null;
        return ApiResponse.ok(stockAlertService.status(userId, id));
    }

    @PostMapping("/api/books/{id}/stock-alert")
    @RequireAuth
    public ApiResponse<StockAlertSubscriptionDto> subscribe(@PathVariable String id) {
        String userId = AuthContext.require().userId();
        return ApiResponse.ok("已订阅到货提醒", stockAlertService.subscribe(userId, id));
    }

    @DeleteMapping("/api/books/{id}/stock-alert")
    @RequireAuth
    public ApiResponse<StockAlertStatusDto> unsubscribe(@PathVariable String id) {
        String userId = AuthContext.require().userId();
        stockAlertService.unsubscribe(userId, id);
        return ApiResponse.ok("已取消到货提醒", StockAlertStatusDto.unsubscribed(id));
    }

    @GetMapping("/api/profile/stock-alerts")
    @RequireAuth
    public ApiResponse<List<StockAlertSubscriptionDto>> listMine() {
        String userId = AuthContext.require().userId();
        return ApiResponse.ok(stockAlertService.listMine(userId));
    }

    private String bearerToken(HttpServletRequest request) {
        String header = request.getHeader("Authorization");
        if (header != null && header.startsWith("Bearer ")) {
            return header.substring(7).trim();
        }
        return null;
    }
}
