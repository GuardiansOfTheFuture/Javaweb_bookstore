package com.bookstore.controller;

import com.bookstore.common.ApiResponse;
import com.bookstore.dto.BookPreviewDto;
import com.bookstore.service.BookPreviewService;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 公开试读接口：不挂 @RequireAuth / @RequireAdmin，未登录读者也能试读前 10%。 */
@RestController
@RequestMapping("/api")
public class BookPreviewController {
    private final BookPreviewService previewService;

    public BookPreviewController(BookPreviewService previewService) {
        this.previewService = previewService;
    }

    /** 免费试读前 10%：只返回上限内正文，跨界截断标 truncated，未解锁章 content="" 且 readable=false。 */
    @GetMapping("/books/{id}/preview")
    public ApiResponse<BookPreviewDto> preview(@PathVariable String id) {
        return ApiResponse.ok(previewService.getPublicPreview(id));
    }

    /** 固定路径优先于 /books/{id}：返回有可读试读的图书 id 集合，供书卡一次批量判断「可试读」标签（无 N+1）。 */
    @GetMapping("/books/previewable-ids")
    public ApiResponse<List<String>> previewableBookIds() {
        return ApiResponse.ok(previewService.listPreviewableBookIds());
    }
}
