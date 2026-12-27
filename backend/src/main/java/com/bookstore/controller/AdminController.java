package com.bookstore.controller;

import com.bookstore.common.ApiResponse;
import com.bookstore.common.PageResponse;
import com.bookstore.config.RequireAdmin;
import com.bookstore.dto.AdminRequests.BookRequest;
import com.bookstore.dto.AdminRequests.CategoryRequest;
import com.bookstore.dto.BookDto;
import com.bookstore.dto.CategoryDto;
import com.bookstore.dto.OrderDto;
import com.bookstore.service.AdminService;
import com.bookstore.service.CatalogService;
import com.bookstore.service.OrderService;
import jakarta.validation.Valid;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/admin")
@RequireAdmin
public class AdminController {
    private final AdminService adminService;
    private final CatalogService catalogService;
    private final OrderService orderService;

    public AdminController(AdminService adminService, CatalogService catalogService,
                           OrderService orderService) {
        this.adminService = adminService;
        this.catalogService = catalogService;
        this.orderService = orderService;
    }

    @GetMapping("/categories")
    public ApiResponse<List<CategoryDto>> listCategories() {
        return ApiResponse.ok(catalogService.listCategories());
    }

    @PostMapping("/categories")
    public ApiResponse<CategoryDto> createCategory(@Valid @RequestBody CategoryRequest request) {
        return ApiResponse.ok("分类已添加",
                catalogService.createCategory(request.name(), request.description()));
    }

    @GetMapping("/books")
    public ApiResponse<PageResponse<BookDto>> listBooks(
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.ok(catalogService.listBooks(page, size, null, null));
    }

    @PostMapping("/books")
    public ApiResponse<BookDto> createBook(@Valid @RequestBody BookRequest request) {
        return ApiResponse.ok("图书已添加", adminService.createBook(request));
    }

    @PutMapping("/books/{id}")
    public ApiResponse<BookDto> updateBook(@PathVariable String id,
                                           @Valid @RequestBody BookRequest request) {
        return ApiResponse.ok("图书已更新", adminService.updateBook(id, request));
    }

    @DeleteMapping("/books/{id}")
    public ApiResponse<Void> deleteBook(@PathVariable String id) {
        adminService.deleteBook(id);
        return ApiResponse.ok("图书已删除", null);
    }

    @PostMapping("/books/covers")
    public ApiResponse<Map<String, String>> uploadCover(@RequestParam("file") MultipartFile file) {
        return ApiResponse.ok("封面已上传", Map.of("filename", adminService.uploadCover(file)));
    }

    @GetMapping("/orders")
    public ApiResponse<List<OrderDto>> listOrders(
            @RequestParam(required = false) Boolean state) {
        return ApiResponse.ok(orderService.listAdminOrders(state));
    }

    @PostMapping("/orders/{id}/confirm")
    public ApiResponse<OrderDto> confirmOrder(@PathVariable String id) {
        return ApiResponse.ok("已确认发货", orderService.confirmOrder(id));
    }
}
