package com.bookstore.controller;

import com.bookstore.common.ApiResponse;
import com.bookstore.config.AuthContext;
import com.bookstore.config.RequireAuth;
import com.bookstore.dto.BookReviewDto;
import com.bookstore.dto.BookReviewSummaryDto;
import com.bookstore.dto.ReviewRequests.ReviewRequest;
import com.bookstore.security.AuthService;
import com.bookstore.security.AuthSession;
import com.bookstore.service.BookReviewService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 图书评价接口：GET 公开，POST / DELETE /mine 方法级 @RequireAuth（类上不能加，否则 GET 也要登录）。
 * 目标用户只从登录会话取 userId 与 username 快照；请求体只收 rating / content，
 * 伪造 userId / username 一律被忽略（@JsonIgnoreProperties(ignoreUnknown = true)）。
 * 公开 GET 不经 AuthInterceptor 注入会话（无 @RequireAuth 时拦截器直接放行、不设 AuthContext），
 * 故与缺货提醒公开状态接口同一口径：手动经 AuthService 解析可选 Bearer，
 * 带有效 token 时 mine 返回本人评价，无/无效/过期 token 视同匿名（mine=null、不 401）。
 */
@RestController
@RequestMapping("/api/books/{bookId}/reviews")
public class BookReviewController {
    private final BookReviewService reviewService;
    private final AuthService authService;

    public BookReviewController(BookReviewService reviewService, AuthService authService) {
        this.reviewService = reviewService;
        this.authService = authService;
    }

    /**
     * 公开：全量真实汇总（averageRating / reviewCount / ratingDistribution 不受筛选分页影响）
     * + 当前页评价（updated_at 倒序）+ 可选 mine。
     * page 默认 1、size 默认 10（钳制 page≥1、size 1~50，非数字 400 人话）；
     * rating 可选 1~5 只看该星级，非法 400 人话；bookId 不存在 404。
     */
    @GetMapping
    public ApiResponse<BookReviewSummaryDto> list(
            @PathVariable String bookId,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "10") int size,
            @RequestParam(required = false) String rating,
            HttpServletRequest request) {
        AuthSession session = authService.authenticate(bearerToken(request));
        String userId = session != null ? session.userId() : null;
        return ApiResponse.ok(reviewService.list(bookId, userId, page, size, rating));
    }

    /** 发表或更新本人评价（一人一书一行），返回该评价。 */
    @PostMapping
    @RequireAuth
    public ApiResponse<BookReviewDto> save(@PathVariable String bookId,
                                           @Valid @RequestBody ReviewRequest request) {
        AuthSession session = AuthContext.require();
        return ApiResponse.ok("评价已保存",
                reviewService.upsert(session.userId(), session.username(), bookId, request));
    }

    /** 删除本人评价：幂等，绝不影响他人行。 */
    @DeleteMapping("/mine")
    @RequireAuth
    public ApiResponse<Void> deleteMine(@PathVariable String bookId) {
        AuthSession session = AuthContext.require();
        reviewService.deleteMine(session.userId(), bookId);
        return ApiResponse.ok("已删除我的评价", null);
    }

    private String bearerToken(HttpServletRequest request) {
        String header = request.getHeader("Authorization");
        if (header != null && header.startsWith("Bearer ")) {
            return header.substring(7).trim();
        }
        return null;
    }
}
