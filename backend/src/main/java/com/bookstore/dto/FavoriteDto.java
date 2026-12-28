package com.bookstore.dto;

import java.time.LocalDateTime;

/**
 * 收藏列表项与收藏成功响应：完整复用 BookDto（含真实 stock：null 未知 / 0 缺货 / >0 在售，
 * 以及真实 averageRating / reviewCount 汇总），另带收藏时间。
 * 不含 userId（目标用户只从登录会话取，不下发给前端）。
 */
public record FavoriteDto(BookDto book, LocalDateTime favoritedAt) {
}
