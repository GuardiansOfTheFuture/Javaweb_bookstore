package com.bookstore.controller;

import com.bookstore.common.ApiResponse;
import com.bookstore.common.PageResponse;
import com.bookstore.config.AuthContext;
import com.bookstore.config.RequireAuth;
import com.bookstore.dto.NotificationDto;
import com.bookstore.service.NotificationService;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 站内通知接口：类级 @RequireAuth 覆盖全部 4 个 handler，未登录 401；
 * 接收人/操作人只从 AuthContext 登录会话取，绝不接收前端 userId。
 */
@RestController
@RequestMapping("/api/notifications")
@RequireAuth
public class NotificationController {
    private final NotificationService notificationService;

    public NotificationController(NotificationService notificationService) {
        this.notificationService = notificationService;
    }

    @GetMapping
    public ApiResponse<PageResponse<NotificationDto>> list(
            @RequestParam(defaultValue = "1") String page,
            @RequestParam(defaultValue = "10") String size,
            @RequestParam(defaultValue = "false") boolean unreadOnly,
            @RequestParam(required = false) String q) {
        String userId = AuthContext.require().userId();
        return ApiResponse.ok(notificationService.listMine(userId, page, size, unreadOnly, q));
    }

    @GetMapping("/unread-count")
    public ApiResponse<Map<String, Long>> unreadCount() {
        long count = notificationService.unreadCount(AuthContext.require().userId());
        return ApiResponse.ok(Map.of("count", count));
    }

    @PostMapping("/{id}/read")
    public ApiResponse<NotificationDto> markRead(@PathVariable String id) {
        NotificationDto dto = notificationService.markRead(AuthContext.require().userId(), id);
        return ApiResponse.ok("已标记为已读", dto);
    }

    @PostMapping("/read-all")
    public ApiResponse<Map<String, Long>> markAllRead() {
        long marked = notificationService.markAllRead(AuthContext.require().userId());
        return ApiResponse.ok("已全部标记为已读", Map.of("marked", marked));
    }
}
