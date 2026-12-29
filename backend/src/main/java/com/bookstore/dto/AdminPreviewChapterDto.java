package com.bookstore.dto;

import com.bookstore.domain.BookPreviewChapterEntity;
import java.time.LocalDateTime;

/** 后台试读章节管理 DTO：仅管理员接口返回完整正文供编辑，公开接口不使用本 DTO。 */
public record AdminPreviewChapterDto(
        String id,
        String bookId,
        int chapterNo,
        String title,
        String content,
        int charCount,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
) {
    public static AdminPreviewChapterDto from(BookPreviewChapterEntity e) {
        return new AdminPreviewChapterDto(e.getId(), e.getBookId(), e.getChapterNo(), e.getTitle(),
                e.getContent(), e.getCharCount(), e.getCreatedAt(), e.getUpdatedAt());
    }
}
