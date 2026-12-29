package com.bookstore.controller;

import com.bookstore.common.ApiResponse;
import com.bookstore.config.RequireAdmin;
import com.bookstore.dto.AdminPreviewChapterDto;
import com.bookstore.dto.PreviewChapterRequest;
import com.bookstore.service.AdminAuditService;
import com.bookstore.service.BookPreviewService;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 后台试读章节 CRUD：类级与方法级 @RequireAdmin 双标注，未登录 401、非管理员 403。 */
@RestController
@RequestMapping("/api/admin")
@RequireAdmin
public class AdminPreviewController {
    private final BookPreviewService previewService;
    private final AdminAuditService auditService;

    public AdminPreviewController(BookPreviewService previewService, AdminAuditService auditService) {
        this.previewService = previewService;
        this.auditService = auditService;
    }

    @GetMapping("/books/{id}/preview-chapters")
    @RequireAdmin
    public ApiResponse<List<AdminPreviewChapterDto>> list(@PathVariable String id) {
        return ApiResponse.ok(previewService.listAdminChapters(id));
    }

    @PostMapping("/books/{id}/preview-chapters")
    @RequireAdmin
    public ApiResponse<AdminPreviewChapterDto> create(@PathVariable String id,
                                                      @Valid @RequestBody PreviewChapterRequest request) {
        BookPreviewService.AdminWriteResult result = previewService.createChapter(id, request);
        AdminPreviewChapterDto ch = result.chapter();
        auditService.record("PREVIEW_CREATE", "BOOK_PREVIEW", ch.id(),
                "新增试读章节：《" + result.bookName() + "》第 " + ch.chapterNo() + " 章「" + ch.title()
                        + "」（" + ch.charCount() + " 字）");
        return ApiResponse.ok("试读章节已添加", ch);
    }

    @PutMapping("/books/{id}/preview-chapters/{chapterId}")
    @RequireAdmin
    public ApiResponse<AdminPreviewChapterDto> update(@PathVariable String id,
                                                      @PathVariable String chapterId,
                                                      @Valid @RequestBody PreviewChapterRequest request) {
        BookPreviewService.AdminWriteResult result = previewService.updateChapter(id, chapterId, request);
        AdminPreviewChapterDto ch = result.chapter();
        auditService.record("PREVIEW_UPDATE", "BOOK_PREVIEW", ch.id(),
                "修改试读章节：《" + result.bookName() + "》第 " + ch.chapterNo() + " 章「" + ch.title() + "」");
        return ApiResponse.ok("试读章节已更新", ch);
    }

    @DeleteMapping("/books/{id}/preview-chapters/{chapterId}")
    @RequireAdmin
    public ApiResponse<Void> delete(@PathVariable String id, @PathVariable String chapterId) {
        BookPreviewService.AdminWriteResult result = previewService.deleteChapter(id, chapterId);
        AdminPreviewChapterDto ch = result.chapter();
        auditService.record("PREVIEW_DELETE", "BOOK_PREVIEW", ch.id(),
                "删除试读章节：《" + result.bookName() + "》第 " + ch.chapterNo() + " 章「" + ch.title() + "」");
        return ApiResponse.ok("试读章节已删除", null);
    }
}
