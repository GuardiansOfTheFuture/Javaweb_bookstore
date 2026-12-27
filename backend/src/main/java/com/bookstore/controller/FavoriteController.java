package com.bookstore.controller;

import com.bookstore.common.ApiResponse;
import com.bookstore.config.AuthContext;
import com.bookstore.config.RequireAuth;
import com.bookstore.dto.FavoriteDto;
import com.bookstore.security.AuthSession;
import com.bookstore.service.FavoriteService;
import java.util.List;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 收藏/心愿单接口：类级 @RequireAuth 覆盖全部 handler，目标用户只从登录会话 AuthContext 取，
 * 没有任何路径参数、查询参数或请求体可以选择/伪造 userId（本控制器也不接收请求体）。
 */
@RestController
@RequestMapping("/api/favorites")
@RequireAuth
public class FavoriteController {
    private final FavoriteService favoriteService;

    public FavoriteController(FavoriteService favoriteService) {
        this.favoriteService = favoriteService;
    }

    @GetMapping
    public ApiResponse<List<FavoriteDto>> list() {
        AuthSession session = AuthContext.require();
        return ApiResponse.ok(favoriteService.list(session.userId()));
    }

    @PostMapping("/{bookId}")
    public ApiResponse<FavoriteDto> add(@PathVariable String bookId) {
        AuthSession session = AuthContext.require();
        return ApiResponse.ok("已收藏", favoriteService.add(session.userId(), bookId));
    }

    @DeleteMapping("/{bookId}")
    public ApiResponse<Void> remove(@PathVariable String bookId) {
        AuthSession session = AuthContext.require();
        favoriteService.remove(session.userId(), bookId);
        return ApiResponse.ok("已取消收藏", null);
    }
}
