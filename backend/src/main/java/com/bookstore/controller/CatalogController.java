package com.bookstore.controller;

import com.bookstore.common.ApiResponse;
import com.bookstore.common.PageResponse;
import com.bookstore.dto.BookDto;
import com.bookstore.dto.BookQuery;
import com.bookstore.dto.CategoryDto;
import com.bookstore.dto.BookSuggestDto;
import com.bookstore.dto.HotKeywordDto;
import com.bookstore.dto.RelatedBookDto;
import com.bookstore.service.CatalogService;
import com.bookstore.service.SearchLogService;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class CatalogController {
    private static final Logger log = LoggerFactory.getLogger(CatalogController.class);

    private final CatalogService catalogService;
    private final SearchLogService searchLogService;

    public CatalogController(CatalogService catalogService, SearchLogService searchLogService) {
        this.catalogService = catalogService;
        this.searchLogService = searchLogService;
    }

    @GetMapping("/books")
    public ApiResponse<PageResponse<BookDto>> listBooks(
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "9") int size,
            @RequestParam(required = false) String categoryId,
            @RequestParam(required = false) String q,
            @RequestParam(required = false) String sort,
            @RequestParam(required = false, defaultValue = "false") boolean inStockOnly,
            @RequestParam(required = false) Double minPrice,
            @RequestParam(required = false) Double maxPrice) {
        PageResponse<BookDto> response = catalogService.listBooks(page, size,
                BookQuery.of(categoryId, q, sort, inStockOnly, minPrice, maxPrice));
        // 仅 page=1 且 q trim 后非空记一次（result_count 取本次真实总结果数 totalElements）；
        // 搜索查询与只读事务已结束后才写日志，try/catch + 服务内 REQUIRES_NEW 双保险隔离故障。
        if (page == 1 && q != null && !q.trim().isEmpty()) {
            try {
                searchLogService.recordSearch(q, response.totalElements());
            } catch (Exception e) {
                log.warn("搜索日志记录异常（不影响搜索结果返回）：{}", e.toString());
            }
        }
        return ApiResponse.ok(response);
    }

    /** 公开搜索联想：固定路径 /books/suggest 由 Spring MVC 精确匹配优先于 /books/{id}。 */
    @GetMapping("/books/suggest")
    public ApiResponse<List<BookSuggestDto>> suggestBooks(
            @RequestParam(required = false) String q,
            @RequestParam(required = false) String limit) {
        return ApiResponse.ok(catalogService.suggestBooks(q, limit));
    }

    /** 公开热门搜索：固定路径 /books/hot-keywords 精确匹配优先于 /books/{id}，不被当成图书 id。 */
    @GetMapping("/books/hot-keywords")
    public ApiResponse<List<HotKeywordDto>> hotKeywords(
            @RequestParam(required = false) String limit) {
        return ApiResponse.ok(searchLogService.hotKeywords(limit));
    }

    @GetMapping("/books/{id}")
    public ApiResponse<BookDto> getBook(@PathVariable String id) {
        return ApiResponse.ok(catalogService.getBook(id));
    }

    /** 公开相关推荐：limit 可选默认 6，合法 1~12 整数，非法由服务层抛 400 人话。 */
    @GetMapping("/books/{id}/related")
    public ApiResponse<List<RelatedBookDto>> listRelatedBooks(
            @PathVariable String id,
            @RequestParam(required = false) String limit) {
        return ApiResponse.ok(catalogService.listRelatedBooks(id, limit));
    }

    @GetMapping("/categories")
    public ApiResponse<List<CategoryDto>> listCategories() {
        return ApiResponse.ok(catalogService.listCategories());
    }
}
