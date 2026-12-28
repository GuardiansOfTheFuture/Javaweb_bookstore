package com.bookstore.controller;

import com.bookstore.common.ApiResponse;
import com.bookstore.config.AuthContext;
import com.bookstore.config.RequireAuth;
import com.bookstore.dto.BookReviewDto;
import com.bookstore.dto.BookReviewSummaryDto;
import com.bookstore.dto.ReviewRequests.ReviewRequest;
import com.bookstore.security.AuthSession;
import com.bookstore.service.BookReviewService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 图书评价接口：GET 公开，POST / DELETE /mine 方法级 @RequireAuth（类上不能加，否则 GET 也要登录）。
 * 目标用户只从登录会话 AuthContext 取 userId 与 username 快照；请求体只收 rating / content，
 * 伪造 userId / username 一律被忽略（@JsonIgnoreProperties(ignoreUnknown = true)）。
 */
@RestController
@RequestMapping("/api/books/{bookId}/reviews")
public class BookReviewController {
    private final BookReviewService reviewService;

    public BookReviewController(BookReviewService reviewService) {
        this.reviewService = reviewService;
    }

    /** 公开：真实平均分 / 条数 / 按 updated_at 倒序的评价列表。 */
    @GetMapping
    public ApiResponse<BookReviewSummaryDto> list(@PathVariable String bookId) {
        return ApiResponse.ok(reviewService.list(bookId));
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
}
