package com.bookstore.service;

import com.bookstore.common.BusinessException;
import com.bookstore.domain.BookEntity;
import com.bookstore.domain.CategoryEntity;
import com.bookstore.dto.AdminRequests.BookImportRequest;
import com.bookstore.dto.AdminRequests.BookImportRow;
import com.bookstore.dto.BookImportDto;
import com.bookstore.repository.BookRepository;
import com.bookstore.repository.CategoryRepository;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 后台图书批量导入：service 层逐行手工校验（不用 @Valid 整包拦截），只报每行第一个错误。
 * 请求级错误（books 缺失 / 空数组 / 超 200 行）抛 BusinessException(400) 整批拒绝；
 * 行级错误只跳过该行并在 results 给出含行号的人话原因，绝不拖垮其它好行。
 */
@Service
public class BookImportService {
    public static final int MAX_BATCH_SIZE = 200;

    private final BookRepository bookRepository;
    private final CategoryRepository categoryRepository;
    /**
     * 每行独立 REQUIRES_NEW 事务并在其中 saveAndFlush：
     * 外层方法刻意不加 @Transactional，好行各自即时提交；某一行触发数据库唯一约束等冲突时，
     * 只回滚该行自己的事务并捕获 DataIntegrityViolationException，不会把共享事务标记 rollback-only 毒化整批。
     */
    private final TransactionTemplate rowTxTemplate;

    public BookImportService(BookRepository bookRepository, CategoryRepository categoryRepository,
                             PlatformTransactionManager transactionManager) {
        this.bookRepository = bookRepository;
        this.categoryRepository = categoryRepository;
        TransactionTemplate template = new TransactionTemplate(transactionManager);
        template.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.rowTxTemplate = template;
    }

    public BookImportDto importBooks(BookImportRequest request) {
        return importBooks(request, null);
    }

    /**
     * 文件导入入口：displayIndexes 为文件实际行号（含表头，如 Excel 第 4 行），
     * 报告 index 与文案行号与用户在 Excel 里看到的一致；为 null 时按数据行 1 起（CSV 粘贴口径）。
     */
    public BookImportDto importBooks(BookImportRequest request, List<Integer> displayIndexes) {
        if (request == null) {
            throw BusinessException.badRequest("请求体不能为空，请提交包含 books 数组的 JSON（1 到 200 行）");
        }
        List<BookImportRow> rows = request.books();
        if (rows == null) {
            throw BusinessException.badRequest("缺少 books 字段：请提供 books 数组（1 到 200 行）");
        }
        if (rows.isEmpty()) {
            throw BusinessException.badRequest("books 不能为空数组：请至少提供 1 行图书（单次最多 200 行）");
        }
        if (rows.size() > MAX_BATCH_SIZE) {
            throw BusinessException.badRequest("单次最多导入 " + MAX_BATCH_SIZE + " 行图书（当前 "
                    + rows.size() + " 行），请拆分成多批后重试");
        }

        boolean dryRun = Boolean.TRUE.equals(request.dryRun());

        // 分类表很小，一次加载：categoryId 优先；categoryName 精确匹配，找不到或重名多条均算行错误，绝不自动新建分类。
        List<CategoryEntity> allCategories = categoryRepository.findAll();
        Map<String, CategoryEntity> categoryById = new HashMap<>();
        Map<String, List<CategoryEntity>> categoriesByName = new HashMap<>();
        for (CategoryEntity c : allCategories) {
            categoryById.put(c.getId(), c);
            categoriesByName.computeIfAbsent(c.getName(), k -> new ArrayList<>()).add(c);
        }

        // 候选书名一次批量查库，避免逐行查询；批内重名由 firstLineByName 检查。
        Set<String> candidateNames = new HashSet<>();
        for (BookImportRow row : rows) {
            if (row != null && row.name() != null && !row.name().isBlank()) {
                candidateNames.add(row.name().trim());
            }
        }
        Set<String> existingNames = new HashSet<>();
        if (!candidateNames.isEmpty()) {
            for (BookEntity b : bookRepository.findByNameIn(candidateNames)) {
                existingNames.add(b.getName());
            }
        }

        List<BookImportDto.Item> results = new ArrayList<>(rows.size());
        Map<String, Integer> firstLineByName = new HashMap<>();
        int successCount = 0;
        int failureCount = 0;

        for (int i = 0; i < rows.size(); i++) {
            int index = displayIndexes != null && i < displayIndexes.size()
                    ? displayIndexes.get(i) : i + 1;
            BookImportRow row = rows.get(i);
            String rawName = row == null ? null : row.name();

            String fieldError = firstFieldError(row);
            if (fieldError != null) {
                failureCount++;
                results.add(new BookImportDto.Item(index, rawName, false, null, failMessage(index, fieldError)));
                continue;
            }

            CategoryResolution cat = resolveCategory(row, categoryById, categoriesByName);
            if (cat.error() != null) {
                failureCount++;
                results.add(new BookImportDto.Item(index, rawName, false, null, failMessage(index, cat.error())));
                continue;
            }

            String trimmedName = row.name().trim();
            Integer firstLine = firstLineByName.putIfAbsent(trimmedName, index);
            if (firstLine != null) {
                failureCount++;
                results.add(new BookImportDto.Item(index, rawName, false, null,
                        failMessage(index, "书名《" + trimmedName + "》与本批第 " + firstLine + " 行重复")));
                continue;
            }
            if (existingNames.contains(trimmedName)) {
                failureCount++;
                results.add(new BookImportDto.Item(index, rawName, false, null,
                        failMessage(index, "书名《" + trimmedName + "》已存在")));
                continue;
            }

            // 字段映射与 AdminService.createBook/apply 一致：UUID id、trim 名称与作者/简介/封面、stock 留空保持 null。
            ValidatedRow v = new ValidatedRow(
                    trimmedName,
                    row.author().trim(),
                    toPositiveDouble(row.price()),
                    row.image() == null ? null : row.image().trim(),
                    row.description() == null ? null : row.description().trim(),
                    cat.categoryId(),
                    toNonNegativeInt(row.stock())
            );

            if (dryRun) {
                successCount++;
                results.add(new BookImportDto.Item(index, rawName, true, null,
                        "第 " + index + " 行：《" + v.name() + "》校验通过（未导入）"));
                continue;
            }

            try {
                String bookId = rowTxTemplate.execute(status -> {
                    BookEntity book = new BookEntity();
                    book.setId(UUID.randomUUID().toString());
                    book.setName(v.name());
                    book.setAuthor(v.author());
                    book.setPrice(v.price());
                    book.setImage(v.image());
                    book.setDescription(v.description());
                    book.setStock(v.stock());
                    book.setCategory(categoryRepository.getReferenceById(v.categoryId()));
                    return bookRepository.saveAndFlush(book).getId();
                });
                successCount++;
                results.add(new BookImportDto.Item(index, rawName, true, bookId,
                        "第 " + index + " 行：已导入《" + v.name() + "》"));
            } catch (DataIntegrityViolationException e) {
                // 并发抢占同名或其它完整性冲突兜底：本行独立事务已回滚，其余好行不受影响。
                failureCount++;
                results.add(new BookImportDto.Item(index, rawName, false, null,
                        failMessage(index, "书名《" + v.name() + "》保存时发生数据冲突（可能已被同时添加）")));
            }
        }

        return new BookImportDto(dryRun, rows.size(), successCount, failureCount, results);
    }

    /** 校验口径与 AdminRequests.BookRequest 对齐；返回第一个错误的纯原因（不含行号），通过返回 null。 */
    private String firstFieldError(BookImportRow row) {
        if (row == null) {
            return "该行内容为空或不是有效的图书对象";
        }
        String name = row.name();
        if (name == null || name.isBlank()) {
            return "请输入书名（name 不能为空）";
        }
        if (name.length() > 100) {
            return "书名不能超过 100 字（当前 " + name.length() + " 字）";
        }
        String author = row.author();
        if (author == null || author.isBlank()) {
            return "请输入作者（author 不能为空）";
        }
        if (author.length() > 100) {
            return "作者名不能超过 100 字（当前 " + author.length() + " 字）";
        }
        if (!isPositiveFiniteNumber(row.price())) {
            return "价格必须大于 0 且为有效有限数字（当前 price 非法）";
        }
        if (row.description() != null && row.description().length() > 255) {
            return "简介不能超过 255 字（当前 " + row.description().length() + " 字）";
        }
        if (row.image() != null && row.image().length() > 100) {
            return "封面文件名不能超过 100 字（当前 " + row.image().length() + " 字）";
        }
        if (!isValidStock(row.stock())) {
            return "库存必须是非负整数（0 到 " + Integer.MAX_VALUE + "），留空表示库存未知";
        }
        return null;
    }

    private CategoryResolution resolveCategory(BookImportRow row,
                                               Map<String, CategoryEntity> categoryById,
                                               Map<String, List<CategoryEntity>> categoriesByName) {
        String categoryId = trimToNull(row.categoryId());
        if (categoryId != null) {
            CategoryEntity byId = categoryById.get(categoryId);
            if (byId == null) {
                return CategoryResolution.error("指定分类不存在（categoryId=" + categoryId + "）");
            }
            return CategoryResolution.ok(byId.getId());
        }
        String categoryName = trimToNull(row.categoryName());
        if (categoryName != null) {
            List<CategoryEntity> matches = categoriesByName.getOrDefault(categoryName, List.of());
            if (matches.isEmpty()) {
                return CategoryResolution.error("分类「" + categoryName + "」不存在（不会自动新建分类，请先在分类管理中创建）");
            }
            if (matches.size() > 1) {
                return CategoryResolution.error("分类「" + categoryName + "」有 " + matches.size()
                        + " 条同名分类无法唯一匹配，请改用 categoryId");
            }
            return CategoryResolution.ok(matches.get(0).getId());
        }
        return CategoryResolution.error("缺少分类：请填写 categoryId 或 categoryName 之一");
    }

    private static boolean isPositiveFiniteNumber(Object value) {
        if (!(value instanceof Number n)) {
            return false;
        }
        double d = n.doubleValue();
        return Double.isFinite(d) && d > 0;
    }

    private static boolean isValidStock(Object value) {
        if (value == null) {
            return true;
        }
        if (!(value instanceof Number n)) {
            return false;
        }
        double d = n.doubleValue();
        return Double.isFinite(d) && d >= 0 && d <= Integer.MAX_VALUE && d == Math.floor(d);
    }

    private static double toPositiveDouble(Object value) {
        return ((Number) value).doubleValue();
    }

    private static Integer toNonNegativeInt(Object value) {
        return value == null ? null : ((Number) value).intValue();
    }

    private static String trimToNull(String s) {
        if (s == null) {
            return null;
        }
        String t = s.trim();
        return t.isEmpty() ? null : t;
    }

    private static String failMessage(int index, String reason) {
        return "第 " + index + " 行：" + reason + "，已跳过";
    }

    private record CategoryResolution(String categoryId, String error) {
        static CategoryResolution ok(String categoryId) {
            return new CategoryResolution(categoryId, null);
        }

        static CategoryResolution error(String error) {
            return new CategoryResolution(null, error);
        }
    }

    private record ValidatedRow(String name, String author, double price, String image,
                                String description, String categoryId, Integer stock) {}
}
