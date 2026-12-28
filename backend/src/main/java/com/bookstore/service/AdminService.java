package com.bookstore.service;

import com.bookstore.common.BusinessException;
import com.bookstore.domain.BookEntity;
import com.bookstore.domain.CategoryEntity;
import com.bookstore.dto.AdminRequests.BookRequest;
import com.bookstore.dto.BookDto;
import com.bookstore.dto.StockAlertDto;
import com.bookstore.repository.BookRepository;
import com.bookstore.repository.CategoryRepository;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

@Service
public class AdminService {
    private static final Set<String> ALLOWED_UPLOAD_EXT =
            Set.of("png", "jpg", "jpeg", "webp", "gif");
    private static final long MAX_COVER_BYTES = 5L * 1024 * 1024;
    /** 低库存预警阈值上限：超过视为非法参数，400 人话提示。 */
    private static final int MAX_LOW_STOCK_THRESHOLD = 100;
    /** 单次补货数量上限，避免一次误操作把库存加到不合理的量级。 */
    private static final int MAX_RESTOCK_QUANTITY = 9999;

    private final BookRepository bookRepository;
    private final CategoryRepository categoryRepository;
    private final CatalogService catalogService;
    private final Path imagesDir;
    /** 默认低库存预警阈值（bookstore.low-stock-threshold，默认 5），可由查询参数临时覆盖。 */
    private final int defaultLowStockThreshold;

    public AdminService(BookRepository bookRepository, CategoryRepository categoryRepository,
                        CatalogService catalogService,
                        @Value("${bookstore.images-dir:../BookStore/WebRoot/images}") String imagesDir,
                        @Value("${bookstore.low-stock-threshold:5}") int lowStockThreshold) {
        this.bookRepository = bookRepository;
        this.categoryRepository = categoryRepository;
        this.catalogService = catalogService;
        this.imagesDir = Paths.get(imagesDir).toAbsolutePath().normalize();
        this.defaultLowStockThreshold = Math.max(0, lowStockThreshold);
    }

    @Transactional
    public BookDto createBook(BookRequest request) {
        CategoryEntity category = requireCategory(request.categoryId());
        ensureUniqueName(request.name().trim(), null);
        BookEntity book = new BookEntity();
        book.setId(UUID.randomUUID().toString());
        apply(book, request, category);
        // 与书目列表/详情共用同一汇总口径（真实评价汇总，不编造）。
        return catalogService.toDto(bookRepository.save(book));
    }

    @Transactional
    public BookDto updateBook(String id, BookRequest request) {
        BookEntity book = bookRepository.findById(id)
                .orElseThrow(() -> BusinessException.notFound("图书不存在"));
        CategoryEntity category = requireCategory(request.categoryId());
        ensureUniqueName(request.name().trim(), id);
        apply(book, request, category);
        // 与书目列表/详情共用同一汇总口径（真实评价汇总，不编造）。
        return catalogService.toDto(bookRepository.save(book));
    }

    @Transactional
    public void deleteBook(String id) {
        if (!bookRepository.existsById(id)) {
            throw BusinessException.notFound("图书不存在");
        }
        bookRepository.deleteById(id);
    }

    /**
     * 低库存预警：只返回 stock 非 null 且 <= threshold 的图书（0 为缺货单独计数），
     * stock = null（库存未知）单列数量、绝不混入预警列表也不编造成 0。
     * threshold 为空用默认阈值；非法（非整数 / < 0 / > 100）400 人话提示。
     */
    @Transactional(readOnly = true)
    public StockAlertDto lowStockAlerts(String thresholdRaw) {
        int threshold = parseThreshold(thresholdRaw);
        List<BookDto> items = catalogService.toDtos(bookRepository
                .findByStockIsNotNullAndStockLessThanEqualOrderByStockAscNameAscIdAsc(threshold));
        int outOfStock = 0;
        for (BookDto item : items) {
            if (item.stock() != null && item.stock() == 0) outOfStock++;
        }
        long unknown = bookRepository.countByStockIsNull();
        return new StockAlertDto(threshold, items.size(), outOfStock,
                items.size() - outOfStock, (int) Math.min(Integer.MAX_VALUE, unknown), items);
    }

    /**
     * 后台一键补货：条件 UPDATE 原子累加（stock 非 null 才累加），不先读后写、并发不丢更新。
     * 图书不存在 404；库存未知（null）409 人话拒绝（绝不把未知编造成 0 再加）；数量非法 400。
     */
    @Transactional
    public BookDto restockBook(String id, Integer quantity) {
        if (quantity == null || quantity < 1 || quantity > MAX_RESTOCK_QUANTITY) {
            throw BusinessException.badRequest("补货数量必须是 1 到 9999 之间的整数，请重新输入");
        }
        int updated = bookRepository.increaseStockIfKnown(id, quantity);
        if (updated == 0) {
            BookEntity existing = bookRepository.findById(id).orElse(null);
            if (existing == null) {
                throw BusinessException.notFound("图书不存在");
            }
            throw BusinessException.conflict("《" + existing.getName()
                    + "》库存未知（未维护），请先在编辑图书中填写库存后再补货");
        }
        BookEntity book = bookRepository.findById(id)
                .orElseThrow(() -> BusinessException.notFound("图书不存在"));
        return catalogService.toDto(book);
    }

    private int parseThreshold(String raw) {
        if (raw == null || raw.isBlank()) {
            return defaultLowStockThreshold;
        }
        try {
            int value = Integer.parseInt(raw.trim());
            if (value < 0 || value > MAX_LOW_STOCK_THRESHOLD) {
                throw new NumberFormatException();
            }
            return value;
        } catch (NumberFormatException e) {
            throw BusinessException.badRequest("库存预警阈值必须是 0 到 " + MAX_LOW_STOCK_THRESHOLD
                    + " 之间的整数，请重新输入");
        }
    }

    public String uploadCover(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw BusinessException.badRequest("请选择要上传的封面图片");
        }
        if (file.getSize() > MAX_COVER_BYTES) {
            throw BusinessException.badRequest("封面图片不能超过 5MB");
        }
        String original = file.getOriginalFilename() == null ? "" : file.getOriginalFilename();
        int dot = original.lastIndexOf('.');
        String ext = dot < 0 ? "" : original.substring(dot + 1).toLowerCase(Locale.ROOT);
        if (!ALLOWED_UPLOAD_EXT.contains(ext)) {
            throw BusinessException.badRequest("仅支持 png/jpg/jpeg/webp/gif 格式的封面图片");
        }
        String filename = UUID.randomUUID() + "." + ext;
        try {
            Files.createDirectories(imagesDir);
            Files.copy(file.getInputStream(), imagesDir.resolve(filename),
                    StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            throw BusinessException.badRequest("封面上传失败，请稍后重试");
        }
        return filename;
    }

    /** Strict allow-list prevents path traversal when serving /api/images/{filename}. */
    public Path resolveImage(String filename) {
        if (filename == null || !filename.matches("[A-Za-z0-9][A-Za-z0-9._-]{0,120}")) {
            throw BusinessException.notFound("图片不存在");
        }
        Path target = imagesDir.resolve(filename).normalize();
        if (!target.startsWith(imagesDir) || !Files.isRegularFile(target)) {
            throw BusinessException.notFound("图片不存在");
        }
        return target;
    }

    private void apply(BookEntity book, BookRequest request, CategoryEntity category) {
        book.setName(request.name().trim());
        book.setAuthor(request.author().trim());
        book.setPrice(request.price());
        book.setImage(request.image() == null ? null : request.image().trim());
        book.setDescription(request.description() == null ? null : request.description().trim());
        Integer stock = request.stock();
        if (stock != null && stock < 0) {
            throw BusinessException.badRequest("库存不能为负数，留空表示库存未知");
        }
        book.setStock(stock);
        book.setCategory(category);
    }

    private CategoryEntity requireCategory(String id) {
        return categoryRepository.findById(id)
                .orElseThrow(() -> BusinessException.badRequest("所选分类不存在"));
    }

    private void ensureUniqueName(String name, String excludeId) {
        bookRepository.findByName(name).ifPresent(existing -> {
            if (!existing.getId().equals(excludeId)) {
                throw BusinessException.conflict("同名图书已存在");
            }
        });
    }
}
