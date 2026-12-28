package com.bookstore.controller;

import com.bookstore.common.ApiResponse;
import com.bookstore.common.PageResponse;
import com.bookstore.dto.BookDto;
import com.bookstore.dto.BookQuery;
import com.bookstore.dto.CategoryDto;
import com.bookstore.dto.BookSuggestDto;
import com.bookstore.dto.RelatedBookDto;
import com.bookstore.service.CatalogService;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class CatalogController {
    private final CatalogService catalogService;

    public CatalogController(CatalogService catalogService) {
        this.catalogService = catalogService;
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
        return ApiResponse.ok(catalogService.listBooks(page, size,
                BookQuery.of(categoryId, q, sort, inStockOnly, minPrice, maxPrice)));
    }

    /** 公开搜索联想：固定路径 /books/suggest 由 Spring MVC 精确匹配优先于 /books/{id}。 */
    @GetMapping("/books/suggest")
    public ApiResponse<List<BookSuggestDto>> suggestBooks(
            @RequestParam(required = false) String q,
            @RequestParam(required = false) String limit) {
        return ApiResponse.ok(catalogService.suggestBooks(q, limit));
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
