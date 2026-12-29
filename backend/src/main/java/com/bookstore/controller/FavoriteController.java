package com.bookstore.controller;

import com.bookstore.common.ApiResponse;
import com.bookstore.common.PageResponse;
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
import org.springframework.web.bind.annotation.RequestParam;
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

    /**
     * 我的收藏：服务端分页（page 默认 1、size 默认 12，钳制与订单一致）+ 可选 q 关键词
     * （书名/作者子串）。只查本人收藏，userId 只取登录态、不接受前端传 userId；
     * 未登录由类级 @RequireAuth 拦截 401，非数字 page/size 返回人话 400。
     */
    @GetMapping
    public ApiResponse<PageResponse<FavoriteDto>> list(
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "12") int size,
            @RequestParam(required = false) String q) {
        AuthSession session = AuthContext.require();
        return ApiResponse.ok(favoriteService.listPage(session.userId(), page, size, q));
    }

    /**
     * 本人全部已收藏 bookId 数组（轻量接口，供前端判断收藏按钮状态）；
     * 与 POST/DELETE /{bookId} 方法不同不冲突。未登录 401，失效行不返回。
     */
    @GetMapping("/ids")
    public ApiResponse<List<String>> ids() {
        AuthSession session = AuthContext.require();
        return ApiResponse.ok(favoriteService.ids(session.userId()));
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
