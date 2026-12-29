package com.bookstore.controller;

import com.bookstore.common.ApiResponse;
import com.bookstore.common.BusinessException;
import com.bookstore.common.PageResponse;
import com.bookstore.config.RequireAdmin;
import com.bookstore.dto.AdminAuditLogDto;
import com.bookstore.dto.AdminOverviewDto;
import com.bookstore.dto.AdminRequests.BookImportRequest;
import com.bookstore.dto.AdminRequests.BookRequest;
import com.bookstore.dto.AdminRequests.CategoryRequest;
import com.bookstore.dto.AdminRequests.ConfirmBatchRequest;
import com.bookstore.dto.AdminRequests.FaqEnabledRequest;
import com.bookstore.dto.AdminRequests.FaqRequest;
import com.bookstore.dto.AdminRequests.MergeCategoryRequest;
import com.bookstore.dto.AdminRequests.MoveCategoryRequest;
import com.bookstore.dto.AdminRequests.RestockRequest;
import com.bookstore.dto.BookDto;
import com.bookstore.dto.BookImportDto;
import com.bookstore.dto.CategoryDto;
import com.bookstore.dto.CategoryMergeResultDto;
import com.bookstore.dto.CoverCheckDto;
import com.bookstore.dto.FaqDto;
import com.bookstore.dto.OrderConfirmBatchDto;
import com.bookstore.dto.OrderDto;
import com.bookstore.dto.StockAlertDto;
import com.bookstore.dto.ZeroResultKeywordDto;
import com.bookstore.service.AdminAuditService;
import com.bookstore.service.AdminOverviewService;
import com.bookstore.service.AdminService;
import com.bookstore.service.BookCsvExporter;
import com.bookstore.service.BookImportFileParser;
import com.bookstore.service.BookImportService;
import com.bookstore.service.CatalogService;
import com.bookstore.service.FaqService;
import com.bookstore.service.OrderCsvExporter;
import com.bookstore.service.OrderService;
import com.bookstore.service.SearchLogService;
import jakarta.validation.Valid;
import java.nio.charset.StandardCharsets;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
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
    private final FaqService faqService;
    private final AdminAuditService auditService;
    private final AdminOverviewService adminOverviewService;
    private final BookImportService bookImportService;
    private final SearchLogService searchLogService;

    /** 保留 7 参构造兼容既有直接 new 调用的单测；Spring 容器注入走下方 8 参 @Autowired 构造器。 */
    public AdminController(AdminService adminService, CatalogService catalogService,
                           OrderService orderService, FaqService faqService,
                           AdminAuditService auditService,
                           AdminOverviewService adminOverviewService,
                           BookImportService bookImportService) {
        this(adminService, catalogService, orderService, faqService, auditService,
                adminOverviewService, bookImportService, null);
    }

    @Autowired
    public AdminController(AdminService adminService, CatalogService catalogService,
                           OrderService orderService, FaqService faqService,
                           AdminAuditService auditService,
                           AdminOverviewService adminOverviewService,
                           BookImportService bookImportService,
                           SearchLogService searchLogService) {
        this.adminService = adminService;
        this.catalogService = catalogService;
        this.orderService = orderService;
        this.faqService = faqService;
        this.auditService = auditService;
        this.adminOverviewService = adminOverviewService;
        this.bookImportService = bookImportService;
        this.searchLogService = searchLogService;
    }

    /** 后台数据概览（只读真实聚合）：类级 @RequireAdmin 鉴权，未登录 401 / 非管理员 403 与其它 admin 接口一致。 */
    @GetMapping("/overview")
    public ApiResponse<AdminOverviewDto> overview() {
        return ApiResponse.ok(adminOverviewService.getOverview());
    }

    /**
     * 后台零结果搜索词报表（只读真实聚合）：只聚合 search_log 中 result_count=0 的行。
     * days 默认 30、数值越界钳制 1~90、非整数/空白回退 30；limit 默认 20、数值越界钳制 1~50、非整数/空白回退 20。
     * 返回 [{ keyword, count, lastSearchedAt }]，无数据返回空数组 []；未登录 401 / 非管理员 403 沿用类级 @RequireAdmin。
     */
    @GetMapping("/search-zero-results")
    public ApiResponse<List<ZeroResultKeywordDto>> searchZeroResults(
            @RequestParam(required = false) String days,
            @RequestParam(required = false) String limit) {
        return ApiResponse.ok(searchLogService.zeroResultKeywords(days, limit));
    }

    @GetMapping("/categories")
    public ApiResponse<List<CategoryDto>> listCategories() {
        return ApiResponse.ok(catalogService.listCategories());
    }

    @PostMapping("/categories")
    public ApiResponse<CategoryDto> createCategory(@Valid @RequestBody CategoryRequest request) {
        CategoryDto category = catalogService.createCategory(request.name(), request.description());
        auditService.record("CATEGORY_CREATE", "CATEGORY", category.id(),
                "新增分类「" + category.name() + "」");
        return ApiResponse.ok("分类已添加", category);
    }

    /**
     * 编辑分类（改名 + 改描述，类级 @RequireAdmin 覆盖）：复用 CategoryRequest 与 @Valid。
     * 404/409/400 校验失败均在返回前抛出、不写审计；成功后记 1 条 CATEGORY_UPDATE 审计：
     * 改名时摘要为 编辑分类「旧名」→「新名」，名称未变（仅改描述）时摘要注明仅修改描述。
     */
    @PutMapping("/categories/{id}")
    public ApiResponse<CategoryDto> updateCategory(@PathVariable String id,
                                                   @Valid @RequestBody CategoryRequest request) {
        String oldName = catalogService.categoryNameOrNull(id);
        CategoryDto category = catalogService.updateCategory(id, request.name(), request.description());
        String summary = oldName != null && !oldName.equals(category.name())
                ? "编辑分类「" + oldName + "」→「" + category.name() + "」"
                : "编辑分类「" + category.name() + "」（仅修改描述）";
        auditService.record("CATEGORY_UPDATE", "CATEGORY", category.id(), summary);
        return ApiResponse.ok("分类已更新", category);
    }

    /**
     * 安全删除空分类（类级 @RequireAdmin 覆盖）：有书分类 409、不存在/空白 id 404，失败均在 service 抛出、不写审计；
     * 成功返回被删分类信息（bookCount=0），并记一条 CATEGORY_DELETE 审计（摘要含分类名）。
     */
    @DeleteMapping("/categories/{id}")
    public ApiResponse<CategoryDto> deleteCategory(@PathVariable String id) {
        CategoryDto category = catalogService.deleteCategory(id);
        auditService.record("CATEGORY_DELETE", "CATEGORY", category.id(),
                "删除空分类「" + category.name() + "」");
        return ApiResponse.ok("空分类已删除", category);
    }

    /**
     * 合并分类（把源分类全部图书迁到目标分类并删除源分类，类级 @RequireAdmin 覆盖）：
     * 请求体 MergeCategoryRequest（targetCategoryId @NotBlank，@Valid 校验失败 400 不进 service）；
     * 合并到自身 400、源不存在/空白 404「分类不存在」、目标不存在/空白 404「目标分类不存在」，
     * 全部在返回前抛出且事务回滚，不写审计；成功记 1 条 CATEGORY_MERGE 审计（targetId=目标分类 id）。
     */
    @PostMapping("/categories/{id}/merge")
    public ApiResponse<CategoryMergeResultDto> mergeCategory(@PathVariable String id,
                                                             @Valid @RequestBody MergeCategoryRequest request) {
        CategoryMergeResultDto result = catalogService.mergeCategory(id, request.targetCategoryId());
        auditService.record("CATEGORY_MERGE", "CATEGORY", result.targetCategory().id(),
                "合并分类「" + result.sourceName() + "」→「" + result.targetCategory().name()
                        + "」，迁移 " + result.movedCount() + " 本书");
        return ApiResponse.ok("分类已合并", result);
    }

    /**
     * 调整分类展示顺序（与当前展示顺序的相邻分类交换 sort_order，类级 @RequireAdmin 覆盖）：
     * 请求体 MoveCategoryRequest（direction 非空白由 @Valid 拦截 400，非 up/down 由 service 抛 400）；
     * 分类不存在/空白 id → 404「分类不存在」；首位再上移 / 末位再下移 → 200 幂等成功返回当前分类信息、不写审计；
     * 真实交换成功记 1 条 CATEGORY_REORDER 审计（摘要含分类名、方向与被交换的相邻分类名），返回被移动分类最新 CategoryDto。
     */
    @PostMapping("/categories/{id}/move")
    public ApiResponse<CategoryDto> moveCategory(@PathVariable String id,
                                                 @Valid @RequestBody MoveCategoryRequest request) {
        CatalogService.CategoryMoveResult result = catalogService.moveCategory(id, request.direction());
        if (result.moved()) {
            auditService.record("CATEGORY_REORDER", "CATEGORY", result.category().id(),
                    "调整分类顺序：分类「" + result.category().name() + "」"
                            + (result.upward() ? "上移" : "下移") + "，与分类「" + result.neighborName() + "」交换顺序");
        }
        return ApiResponse.ok(result.message(), result.category());
    }

    /**
     * 后台图书真分页列表：page 默认 1（<1 钳到 1）、size 默认 20（沿用 listBooks 的 1~50 钳制）；
     * categoryId/q/lowStock 均可选，categoryId 不存在 404「分类不存在」，lowStock=true 只留 stock 非 null 且 ≤5。
     * 类级 @RequireAdmin 鉴权不变，只读查询不写审计。
     */
    @GetMapping("/books")
    public ApiResponse<PageResponse<BookDto>> listBooks(
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String categoryId,
            @RequestParam(required = false) String q,
            @RequestParam(required = false, defaultValue = "false") boolean lowStock) {
        return ApiResponse.ok(catalogService.listAdminBooks(page, size, categoryId, q, lowStock));
    }

    @PostMapping("/books")
    public ApiResponse<BookDto> createBook(@Valid @RequestBody BookRequest request) {
        BookDto book = adminService.createBook(request);
        auditService.record("BOOK_CREATE", "BOOK", book.id(), "新增图书《" + book.name() + "》");
        return ApiResponse.ok("图书已添加", book);
    }

    /**
     * 后台图书批量导入 CSV 模板下载：沿用类级 @RequireAdmin。
     * 纯静态内容（不查库、不编造分类名、不写审计），带 UTF-8 BOM 与 RFC 4180 双引号示例，示例明确标注非真实图书。
     */
    @GetMapping("/books/import-template")
    public ResponseEntity<byte[]> downloadBookImportTemplate() {
        String csv = String.join("\r\n",
                "name,author,price,categoryName,stock,description,image",
                "示例占位书名A（非真实图书）,示例作者A,39.90,请替换为现有分类名,,这是一行示例简介可留空,",
                "\"示例占位书名B（含,逗号）\",示例作者B,59.00,请替换为现有分类名,10,\"含英文逗号,的简介需用双引号包裹\",",
                "");
        byte[] content = csv.getBytes(StandardCharsets.UTF_8);
        byte[] bom = {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF};
        byte[] body = new byte[bom.length + content.length];
        System.arraycopy(bom, 0, body, 0, bom.length);
        System.arraycopy(content, 0, body, bom.length, content.length);

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(new MediaType("text", "csv", StandardCharsets.UTF_8));
        headers.set(HttpHeaders.CONTENT_DISPOSITION,
                "attachment; filename=\"book-import-template.csv\"");
        return new ResponseEntity<>(body, headers, HttpStatus.OK);
    }

    /**
     * 后台图书批量导入：沿用类级 @RequireAdmin 与 ApiResponse；不用 @Valid 一把梭，逐行校验、好行入库坏行跳过。
     * 仅 books 缺失 / 空数组 / 超 200 行属于请求级 400；非 dryRun 且 successCount>0 时按惯例记一条 BOOK_IMPORT 审计。
     */
    @PostMapping("/books/import")
    public ApiResponse<BookImportDto> importBooks(
            @RequestBody(required = false) BookImportRequest request) {
        BookImportDto result = bookImportService.importBooks(request);
        if (!result.dryRun() && result.successCount() > 0) {
            auditService.record("BOOK_IMPORT", "BOOK", null,
                    "批量导入图书：共 " + result.total() + " 行，成功 " + result.successCount()
                            + " 本，跳过 " + result.failureCount() + " 本");
        }
        return ApiResponse.ok(result.dryRun() ? "批量预检完成（未导入）" : "批量导入完成", result);
    }

    /**
     * 后台图书 Excel 导入模板下载：墨黑冷灰表头、必填星号、示例行、填写说明 sheet、
     * 分类下拉（现有分类名）+ 价格/库存数据校验、冻结首行。沿用类级 @RequireAdmin，不写审计。
     */
    @GetMapping("/books/import-template-excel")
    public ResponseEntity<byte[]> downloadBookImportTemplateExcel() {
        List<String> categoryNames = catalogService.listCategories().stream()
                .map(CategoryDto::name).toList();
        byte[] body = BookImportFileParser.buildTemplateXlsx(categoryNames);
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.parseMediaType(
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"));
        headers.set(HttpHeaders.CONTENT_DISPOSITION,
                "attachment; filename=\"book-import-template.xlsx\"");
        return new ResponseEntity<>(body, headers, HttpStatus.OK);
    }

    /**
     * 后台图书文件一键导入入库：multipart 上传 .xlsx / .csv，表头中英文映射，
     * 与 CSV 粘贴导入同口径（dryRun 预检、逐行校验、好行入库坏行跳过、报告行号为文件实际行号）。
     * .xls 老格式与坏文件 400 人话；非 dryRun 且有成功行记 BOOK_IMPORT 审计（摘要含格式与文件名）。
     */
    @PostMapping(value = "/books/import-file", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<BookImportDto> importBooksFile(
            @RequestParam("file") MultipartFile file,
            @RequestParam(required = false, defaultValue = "false") boolean dryRun) {
        if (file == null || file.isEmpty()) {
            throw BusinessException.badRequest("请选择要导入的 Excel（.xlsx）或 CSV 文件");
        }
        byte[] content;
        try {
            content = file.getBytes();
        } catch (java.io.IOException e) {
            throw BusinessException.badRequest("导入文件读取失败，请重新选择文件后再试");
        }
        BookImportFileParser.ParsedFile parsed =
                BookImportFileParser.parse(content, file.getOriginalFilename());
        BookImportDto result = bookImportService.importBooks(
                new BookImportRequest(dryRun, parsed.rows()), parsed.displayIndexes());
        if (!result.dryRun() && result.successCount() > 0) {
            String fileName = file.getOriginalFilename() == null ? "未命名文件" : file.getOriginalFilename();
            auditService.record("BOOK_IMPORT", "BOOK", null,
                    "批量导入图书（" + parsed.format() + " 文件 " + fileName + "）：共 " + result.total()
                            + " 行，成功 " + result.successCount() + " 本，跳过 " + result.failureCount() + " 本");
        }
        return ApiResponse.ok(result.dryRun() ? "文件预检完成（未导入）" : "文件导入完成", result);
    }

    /**
     * 后台图书 CSV 导出：固定路径 /books/export 由 Spring MVC 精确匹配优先于路径变量（沿用 import-template 先例）。
     * 复用类级 @RequireAdmin 与 CatalogService.listBooksForExport（BookQuery/BookSearchCustomImpl 同一筛选口径）；
     * categoryId 传了但分类不存在时 404「分类不存在」，在写响应与审计之前抛出，不导出也不记审计。
     * 一次最多取 5001 本判断是否截断，最多导出 5000 本，X-Export-Truncated 始终返回 true/false。
     */
    @GetMapping("/books/export")
    public ResponseEntity<byte[]> exportBooks(
            @RequestParam(required = false) String categoryId,
            @RequestParam(required = false) String q) {
        CatalogService.BookExportResult result = catalogService.listBooksForExport(
                categoryId, q, BookCsvExporter.EXPORT_MAX_ROWS + 1);
        boolean truncated = result.books().size() > BookCsvExporter.EXPORT_MAX_ROWS;
        List<BookDto> limited = truncated
                ? result.books().stream().limit(BookCsvExporter.EXPORT_MAX_ROWS).toList()
                : result.books();
        byte[] body = BookCsvExporter.toCsvBytes(limited);

        String timestamp = ZonedDateTime.now(ZoneId.of("Asia/Shanghai"))
                .format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"));
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(new MediaType("text", "csv", StandardCharsets.UTF_8));
        headers.set(HttpHeaders.CONTENT_DISPOSITION,
                "attachment; filename=\"books-" + timestamp + ".csv\"");
        headers.set("X-Export-Truncated", String.valueOf(truncated));

        String categoryDesc = result.categoryName() != null ? result.categoryName() : "全部分类";
        String keywordDesc = q == null || q.isBlank() ? "未指定" : q.trim();
        auditService.record("BOOK_EXPORT", "BOOK", null,
                "导出图书 CSV " + limited.size() + " 本（分类：" + categoryDesc + "，关键词：" + keywordDesc + "）"
                        + (truncated ? "，超过 5000 已截断" : ""));
        return new ResponseEntity<>(body, headers, HttpStatus.OK);
    }

    @PutMapping("/books/{id}")
    public ApiResponse<BookDto> updateBook(@PathVariable String id,
                                           @Valid @RequestBody BookRequest request) {
        BookDto book = adminService.updateBook(id, request);
        auditService.record("BOOK_UPDATE", "BOOK", id, "修改图书《" + book.name() + "》");
        return ApiResponse.ok("图书已更新", book);
    }

    @DeleteMapping("/books/{id}")
    public ApiResponse<Void> deleteBook(@PathVariable String id) {
        String bookName = bookNameOrNull(id);
        adminService.deleteBook(id);
        auditService.record("BOOK_DELETE", "BOOK", id,
                bookName == null ? "删除图书 " + id : "删除图书《" + bookName + "》");
        return ApiResponse.ok("图书已删除", null);
    }

    /**
     * 低库存预警分页列表：stock 非 null 且 <= threshold（默认取 BOOKSTORE_LOW_STOCK_THRESHOLD，默认 5）；
     * stock = null 库存未知只统计数量、不计入预警。非法 threshold 400 人话（口径不变）；
     * page/size/q 分页搜索口径见 AdminService.lowStockAlerts，统计卡全量、filteredTotal 为命中数。
     */
    @GetMapping("/books/low-stock")
    public ApiResponse<StockAlertDto> lowStockAlerts(
            @RequestParam(required = false) String threshold,
            @RequestParam(defaultValue = "1") String page,
            @RequestParam(defaultValue = "10") String size,
            @RequestParam(required = false) String q) {
        return ApiResponse.ok(adminService.lowStockAlerts(threshold, page, size, q));
    }

    /**
     * 后台图书封面健康检查（只读）：类级 @RequireAdmin 覆盖（未登录 401 / 非管理员 403）。
     * 与 low-stock 口径一致不写审计，绝不修改 book.image 或封面文件，只转发 AdminService 的检查报告。
     */
    @GetMapping("/books/cover-check")
    public ApiResponse<CoverCheckDto> coverCheck() {
        return ApiResponse.ok(adminService.coverCheck());
    }

    /** 一键补货：条件 UPDATE 原子累加库存；库存未知（null）400 拒绝，图书不存在 404。 */
    @PostMapping("/books/{id}/restock")
    public ApiResponse<BookDto> restockBook(@PathVariable String id,
                                            @Valid @RequestBody RestockRequest request) {
        BookDto book = adminService.restockBook(id, request.quantity());
        auditService.record("BOOK_RESTOCK", "BOOK", id,
                "图书《" + book.name() + "》补货 +" + request.quantity() + "，当前库存 " + book.stock());
        return ApiResponse.ok("补货成功，当前库存 " + book.stock(), book);
    }

    @PostMapping("/books/covers")
    public ApiResponse<Map<String, String>> uploadCover(@RequestParam("file") MultipartFile file) {
        String filename = adminService.uploadCover(file);
        // 封面上传没有对象 id（target_id 留空），只记录文件名。
        auditService.record("COVER_UPLOAD", "COVER", null, "上传封面文件 " + filename);
        return ApiResponse.ok("封面已上传", Map.of("filename", filename));
    }

    /**
     * 运营台订单列表：服务端分页（page 默认 1、size 默认 10，钳制 page≥1、size 1~50，非数字 400 人话）
     * + status 四态筛选（优先，非法含小写 400）/ 旧 state 兼容（false 只 PENDING、true 为 SHIPPED+COMPLETED，
     * 历史 status=null 行按 state 推导归类）+ q 关键词（订单号/书名/用户名子串）。
     * 响应 PageResponse<OrderDto>（items/page/size/totalElements/totalPages）；类级 @RequireAdmin 鉴权不变
     * （未登录 401、非管理员 403）。数据概览统计走独立 /overview 全量聚合，不受本分页影响。
     */
    @GetMapping("/orders")
    public ApiResponse<PageResponse<OrderDto>> listOrders(
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "10") int size,
            @RequestParam(required = false) Boolean state,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String q) {
        return ApiResponse.ok(orderService.listAdminOrders(page, size, state, status, q));
    }

    /**
     * 后台订单 CSV 导出：与列表接口同一筛选口径（status 优先、state 兼容含历史推导、q 订单号/书名/用户名）
     * 与类级 @RequireAdmin 拦截，非法 status 同样 400 人话（统一由 GlobalExceptionHandler 输出 JSON 错误，
     * 不套成功信封）。不分页，最多导出前 5000 单，X-Export-Truncated 始终返回 true/false；
     * 成功后记 ORDER_EXPORT 审计（含 q）。
     */
    @GetMapping("/orders/export")
    public ResponseEntity<byte[]> exportOrders(
            @RequestParam(required = false) Boolean state,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String q) {
        List<OrderDto> orders = orderService.listAdminOrdersForExport(state, status, q);
        boolean truncated = orders.size() > OrderCsvExporter.EXPORT_MAX_ROWS;
        List<OrderDto> limited = truncated
                ? orders.stream().limit(OrderCsvExporter.EXPORT_MAX_ROWS).toList()
                : orders;
        byte[] body = OrderCsvExporter.toCsvBytes(limited);

        String timestamp = ZonedDateTime.now(ZoneId.of("Asia/Shanghai"))
                .format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"));
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(new MediaType("text", "csv", StandardCharsets.UTF_8));
        headers.set(HttpHeaders.CONTENT_DISPOSITION,
                "attachment; filename=\"orders-" + timestamp + ".csv\"");
        headers.set("X-Export-Truncated", String.valueOf(truncated));

        String statusDesc = status == null || status.isBlank() ? "未指定" : status.trim();
        String keywordDesc = q == null || q.isBlank() ? "未指定" : q.trim();
        auditService.record("ORDER_EXPORT", "ORDER", null,
                "导出订单 CSV " + limited.size() + " 单（state="
                        + (state == null ? "未指定" : state) + "，status=" + statusDesc
                        + "，关键词：" + keywordDesc + "）"
                        + (truncated ? "，超过 5000 上限已截断" : ""));
        return new ResponseEntity<>(body, headers, HttpStatus.OK);
    }

    @PostMapping("/orders/{id}/confirm")
    public ApiResponse<OrderDto> confirmOrder(@PathVariable String id) {
        OrderDto order = orderService.confirmOrder(id);
        auditService.record("ORDER_CONFIRM", "ORDER", id,
                "确认发货：订单 " + id + "（用户 " + order.username() + "）");
        return ApiResponse.ok("已确认发货", order);
    }

    /**
     * 后台订单批量确认发货：类级 @RequireAdmin 覆盖（未登录 401、非管理员 403）。
     * 请求 { orderIds: [...] }：空/null 或超 100 笔整批 400；逐单独立事务处理、部分失败不回滚其他单。
     * 审计只记一条 ORDER_CONFIRM_BATCH（targetId 留空），不逐单刷 ORDER_CONFIRM。
     */
    @PostMapping("/orders/confirm-batch")
    public ApiResponse<OrderConfirmBatchDto> confirmOrdersBatch(
            @Valid @RequestBody ConfirmBatchRequest request) {
        OrderConfirmBatchDto result = orderService.confirmOrdersBatch(request);
        int requestCount = request.orderIds() == null ? 0 : request.orderIds().size();
        auditService.record("ORDER_CONFIRM_BATCH", "ORDER", null,
                "批量确认发货：请求 " + requestCount + " 笔，成功发货 " + result.shippedCount()
                        + " 笔，已发货跳过 " + result.alreadyShippedCount()
                        + " 笔，失败 " + result.failedCount() + " 笔（报告项 " + result.total() + " 个）");
        return ApiResponse.ok("批量确认发货处理完成", result);
    }

    /** 后台 FAQ 分页列表：类级 @RequireAdmin 已覆盖鉴权；分页/关键词/启停过滤由 FaqService 校验，只读不写审计。 */
    @GetMapping("/faqs")
    public ApiResponse<PageResponse<FaqDto>> listFaqs(
            @RequestParam(defaultValue = "1") String page,
            @RequestParam(defaultValue = "10") String size,
            @RequestParam(required = false) String q,
            @RequestParam(required = false) String enabled) {
        return ApiResponse.ok(faqService.list(page, size, q, enabled));
    }

    @PostMapping("/faqs")
    public ApiResponse<FaqDto> createFaq(@Valid @RequestBody FaqRequest request) {
        FaqDto faq = faqService.create(request);
        auditService.record("FAQ_CREATE", "FAQ", faq.id(), "新增常见问题「" + faq.question() + "」");
        return ApiResponse.ok("常见问题已添加", faq);
    }

    @PutMapping("/faqs/{id}")
    public ApiResponse<FaqDto> updateFaq(@PathVariable String id,
                                         @Valid @RequestBody FaqRequest request) {
        FaqDto faq = faqService.update(id, request);
        auditService.record("FAQ_UPDATE", "FAQ", id, "修改常见问题「" + faq.question() + "」");
        return ApiResponse.ok("常见问题已更新", faq);
    }

    @DeleteMapping("/faqs/{id}")
    public ApiResponse<Void> deleteFaq(@PathVariable String id) {
        String question = faqService.questionOf(id);
        faqService.delete(id);
        auditService.record("FAQ_DELETE", "FAQ", id,
                question == null ? "删除常见问题 " + id : "删除常见问题「" + question + "」");
        return ApiResponse.ok("常见问题已删除", null);
    }

    @PatchMapping("/faqs/{id}/enabled")
    public ApiResponse<FaqDto> setFaqEnabled(@PathVariable String id,
                                             @Valid @RequestBody FaqEnabledRequest request) {
        FaqDto faq = faqService.setEnabled(id, request.enabled());
        auditService.record("FAQ_TOGGLE", "FAQ", id,
                (faq.enabled() ? "启用" : "停用") + "常见问题「" + faq.question() + "」");
        return ApiResponse.ok(request.enabled() ? "常见问题已启用" : "常见问题已停用", faq);
    }

    /** 审计只读查询：类级 @RequireAdmin 已覆盖鉴权；分页/动作/关键词过滤由 AdminAuditService 校验。 */
    @GetMapping("/audit-logs")
    public ApiResponse<PageResponse<AdminAuditLogDto>> listAuditLogs(
            @RequestParam(defaultValue = "1") String page,
            @RequestParam(defaultValue = "20") String size,
            @RequestParam(required = false) String action,
            @RequestParam(required = false) String q) {
        return ApiResponse.ok(auditService.query(page, size, action, q));
    }

    /** 读取书名仅供审计摘要；不存在时返回 null，业务错误仍由 deleteBook 抛出，保持原有报错口径。 */
    private String bookNameOrNull(String id) {
        try {
            return catalogService.getBook(id).name();
        } catch (BusinessException e) {
            return null;
        }
    }
}
