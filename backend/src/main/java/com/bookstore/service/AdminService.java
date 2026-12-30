package com.bookstore.service;

import com.bookstore.common.BusinessException;
import com.bookstore.common.Money;
import com.bookstore.domain.BookEntity;
import com.bookstore.domain.CategoryEntity;
import com.bookstore.dto.AdminRequests.BookRequest;
import com.bookstore.dto.BookDto;
import com.bookstore.dto.CoverCheckDto;
import com.bookstore.dto.StockAlertDto;
import com.bookstore.repository.BookRepository;
import com.bookstore.repository.BookReviewRepository;
import com.bookstore.repository.CartItemRepository;
import com.bookstore.repository.CategoryRepository;
import com.bookstore.repository.OrderItemRepository;
import com.bookstore.repository.StockAlertSubscriptionRepository;
import com.bookstore.repository.UserFavoriteRepository;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

@Service
public class AdminService {
    private static final Logger log = LoggerFactory.getLogger(AdminService.class);
    private static final Set<String> ALLOWED_UPLOAD_EXT =
            Set.of("png", "jpg", "jpeg", "webp", "gif");
    /** 封面检查允许的扩展名：在 uploadCover 基础上多 svg（与 ImageController 支持范围一致）。 */
    private static final Set<String> ALLOWED_COVER_CHECK_EXT =
            Set.of("png", "jpg", "jpeg", "webp", "gif", "svg");
    /** 与 resolveImage 完全一致的白名单正则。 */
    private static final String IMAGE_FILENAME_PATTERN = "[A-Za-z0-9][A-Za-z0-9._-]{0,120}";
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
    /** 到货提醒触发器（可选：旧 5 参构造传 null 时静默跳过，兼容纯 Mockito 直接 new 的旧单测）。 */
    private final StockAlertSubscriptionService stockAlertSubscriptionService;
    /**
     * 删书依赖清理用的四个软引用仓库 + 订单明细检查仓库（可选注入：旧构造传 null 时
     * 跳过清理/前置检查、退回旧行为，兼容纯 Mockito 直接 new 的旧单测；Spring 容器
     * 走 @Autowired 主构造器真注入）。
     */
    private final CartItemRepository cartItemRepository;
    private final UserFavoriteRepository favoriteRepository;
    private final BookReviewRepository reviewRepository;
    private final StockAlertSubscriptionRepository stockAlertSubscriptionRepository;
    private final OrderItemRepository orderItemRepository;
    /** 收藏降价通知发送器（可选：旧构造传 null 时静默跳过，兼容纯 Mockito 直接 new 的旧单测）。 */
    private final NotificationService notificationService;

    /** 保留 5 参构造兼容既有直接 new 的单元测试；Spring 容器走下方 @Autowired 主构造器。 */
    public AdminService(BookRepository bookRepository, CategoryRepository categoryRepository,
                        CatalogService catalogService,
                        String imagesDir, int lowStockThreshold) {
        this(bookRepository, categoryRepository, catalogService, imagesDir, lowStockThreshold,
                null, null, null, null, null, null, null);
    }

    /** 保留 6 参构造兼容既有直接 new 的单元测试；Spring 容器走下方 @Autowired 主构造器。 */
    public AdminService(BookRepository bookRepository, CategoryRepository categoryRepository,
                        CatalogService catalogService,
                        String imagesDir, int lowStockThreshold,
                        StockAlertSubscriptionService stockAlertSubscriptionService) {
        this(bookRepository, categoryRepository, catalogService, imagesDir, lowStockThreshold,
                stockAlertSubscriptionService, null, null, null, null, null, null);
    }

    @Autowired
    public AdminService(BookRepository bookRepository, CategoryRepository categoryRepository,
                        CatalogService catalogService,
                        @Value("${bookstore.images-dir:../BookStore/WebRoot/images}") String imagesDir,
                        @Value("${bookstore.low-stock-threshold:5}") int lowStockThreshold,
                        StockAlertSubscriptionService stockAlertSubscriptionService,
                        CartItemRepository cartItemRepository,
                        UserFavoriteRepository favoriteRepository,
                        BookReviewRepository reviewRepository,
                        StockAlertSubscriptionRepository stockAlertSubscriptionRepository,
                        OrderItemRepository orderItemRepository,
                        NotificationService notificationService) {
        this.bookRepository = bookRepository;
        this.categoryRepository = categoryRepository;
        this.catalogService = catalogService;
        this.imagesDir = Paths.get(imagesDir).toAbsolutePath().normalize();
        this.defaultLowStockThreshold = Math.max(0, lowStockThreshold);
        this.stockAlertSubscriptionService = stockAlertSubscriptionService;
        this.cartItemRepository = cartItemRepository;
        this.favoriteRepository = favoriteRepository;
        this.reviewRepository = reviewRepository;
        this.stockAlertSubscriptionRepository = stockAlertSubscriptionRepository;
        this.orderItemRepository = orderItemRepository;
        this.notificationService = notificationService;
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
        Integer oldStock = book.getStock();
        double oldPrice = book.getPrice();
        CategoryEntity category = requireCategory(request.categoryId());
        ensureUniqueName(request.name().trim(), id);
        apply(book, request, category);
        BookEntity saved = bookRepository.save(book);
        // 库存 0（<=0/未知）→ >0 到货触发：放在本事务所有图书字段写入之后、最终 DTO 组装之前，
        // 通知写入用 REQUIRES_NEW 独立事务隔离且失败只 warn，绝不回滚本次库存更新。
        notifyStockArrived(saved, oldStock);
        // 价格调低 → 给收藏者发降价通知（同为独立事务隔离、失败只 warn 不回滚改价）。
        // 只在后台单本编辑触发；批量导入改价不触发，防一次导入给大量收藏者轰炸通知。
        notifyPriceDrop(saved, oldPrice);
        // 与书目列表/详情共用同一汇总口径（真实评价汇总，不编造）。
        return catalogService.toDto(saved);
    }

    /**
     * 后台删书（同事务，要么全清要么回滚）：
     * - 图书不存在 → 404「图书不存在」（口径不变）；
     * - 已有订单明细 → 409 人话拒绝：orderitem.book_id 是真实外键（无级联），订单历史
     *   必须保留，有订单的书本来就删不掉，提前说清原因，不等 FK 违规抛通用冲突文案；
     *   检查与删除之间并发下单的极小窗口仍由 FK 兜底（409 通用文案），不会删出脏数据；
     * - 无订单 → 先清四张软引用表的依赖行（购物车 cart_item / 收藏 user_favorite /
     *   评价 book_review / 到货提醒 stock_alert_subscription，均为软引用无外键，不清
     *   会留孤儿行靠各列表 not-exists 过滤），再删图书行；试读章节 book_preview_chapter
     *   有真实外键 ON DELETE CASCADE 自动清理，不在此重复处理。
     * 旧构造（依赖仓库为 null）退回只删图书行的旧行为，仅兼容直接 new 的旧单测。
     */
    @Transactional
    public void deleteBook(String id) {
        if (!bookRepository.existsById(id)) {
            throw BusinessException.notFound("图书不存在");
        }
        if (orderItemRepository != null && orderItemRepository.existsByBook_Id(id)) {
            throw BusinessException.conflict("这本书已有订单记录，不能删除");
        }
        if (cartItemRepository != null) {
            cartItemRepository.deleteByBookId(id);
        }
        if (favoriteRepository != null) {
            favoriteRepository.deleteByBookId(id);
        }
        if (reviewRepository != null) {
            reviewRepository.deleteByBookId(id);
        }
        if (stockAlertSubscriptionRepository != null) {
            stockAlertSubscriptionRepository.deleteByBookId(id);
        }
        bookRepository.deleteById(id);
    }

    /**
     * 低库存预警分页列表：只返回 stock 非 null 且 <= threshold 的图书当前页（0 为缺货单独计数），
     * stock = null（库存未知）单列数量、绝不混入预警列表也不编造成 0。
     * threshold 为空用默认阈值；非法（非整数 / < 0 / > 100）400 人话提示（口径不变）。
     * page 默认 1、size 默认 10（1~100），越界/非数字 400 人话（与 FAQ 分页同口径，不钳制）；
     * q 对书名/作者/分类名不区分大小写模糊（trim+小写+escapeLike，空=不筛选，>100 字 400）；
     * 筛选/分页全在数据库层，排序 stock/name/id 升序。统计卡 total/outOfStockCount/
     * lowStockCount/unknownCount 为全量口径不受 q/分页影响，filteredTotal 为 q 命中数。只读，不写审计。
     */
    @Transactional(readOnly = true)
    public StockAlertDto lowStockAlerts(String thresholdRaw, String pageRaw, String sizeRaw, String q) {
        int threshold = parseThreshold(thresholdRaw);
        int page = parsePage(pageRaw);
        int size = parseSize(sizeRaw);
        String keyword = q == null ? "" : q.trim();
        if (keyword.length() > 100) {
            throw BusinessException.badRequest("搜索关键词过长，请缩短后重试");
        }
        String pattern = keyword.isEmpty() ? null
                : "%" + escapeLike(keyword.toLowerCase(Locale.ROOT)) + "%";
        Page<BookEntity> result = bookRepository.findLowStockPage(
                threshold, pattern != null, pattern, PageRequest.of(page - 1, size));
        List<BookDto> items = catalogService.toDtos(result.getContent());
        // 统计卡全量口径：不受 q 与分页影响（filteredTotal 才是 q 命中数，供分页条）。
        int total = (int) Math.min(Integer.MAX_VALUE,
                bookRepository.countByStockIsNotNullAndStockLessThanEqual(threshold));
        int outOfStock = (int) Math.min(Integer.MAX_VALUE, bookRepository.countByStock(0));
        long unknown = bookRepository.countByStockIsNull();
        long filteredTotal = result.getTotalElements();
        int totalPages = (int) Math.ceil((double) filteredTotal / size);
        return new StockAlertDto(threshold, total, outOfStock, total - outOfStock,
                (int) Math.min(Integer.MAX_VALUE, unknown),
                filteredTotal, page, size, totalPages, items);
    }

    /** LIKE 通配符字面转义（转义符 '!'），与 FAQ/地址簿 escapeLike 同一口径。 */
    private static String escapeLike(String value) {
        return value.replace("!", "!!").replace("%", "!%").replace("_", "!_");
    }

    private static int parsePage(String raw) {
        try {
            int value = Integer.parseInt(raw == null ? "" : raw.trim());
            if (value < 1) {
                throw new NumberFormatException();
            }
            return value;
        } catch (NumberFormatException e) {
            throw BusinessException.badRequest("页码必须是大于等于 1 的整数，请检查后重试");
        }
    }

    private static int parseSize(String raw) {
        try {
            int value = Integer.parseInt(raw == null ? "" : raw.trim());
            if (value < 1 || value > 100) {
                throw new NumberFormatException();
            }
            return value;
        } catch (NumberFormatException e) {
            throw BusinessException.badRequest("每页条数必须是 1 到 100 之间的整数，请检查后重试");
        }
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
        Integer oldStock = bookRepository.findById(id).map(BookEntity::getStock).orElse(null);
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
        notifyStockArrived(book, oldStock);
        return catalogService.toDto(book);
    }

    /** 到货提醒触发兜底：任何意外异常只打 warn，绝不把后台库存编辑/补货事务标成回滚。 */
    private void notifyStockArrived(BookEntity book, Integer oldStock) {
        if (stockAlertSubscriptionService == null) return;
        try {
            stockAlertSubscriptionService.notifyStockArrivedOnRestock(book, oldStock);
        } catch (Exception e) {
            log.warn("到货提醒触发异常（不影响库存更新）：bookId={}, error={}",
                    book != null ? book.getId() : null, e.toString());
        }
    }

    /**
     * 收藏降价提醒触发：新价按 Money.round2 两位小数口径严格低于旧价才发（防浮点尾差误报），
     * 涨价/同价不发；收藏者 distinct 去重逐个发送，任一异常只打 warn，
     * 绝不把后台改价事务标成回滚。旧构造 favoriteRepository/notificationService 为 null 时跳过。
     */
    private void notifyPriceDrop(BookEntity book, double oldPrice) {
        if (favoriteRepository == null || notificationService == null || book == null) return;
        try {
            if (Money.round2(book.getPrice())
                    >= Money.round2(oldPrice)) return;
            for (String userId : favoriteRepository.findDistinctUserIdsByBookId(book.getId())) {
                notificationService.sendPriceDropNotification(
                        userId, book.getName(), oldPrice, book.getPrice());
            }
        } catch (Exception e) {
            log.warn("降价提醒触发异常（不影响改价）：bookId={}, error={}",
                    book.getId(), e.toString());
        }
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
        // 文件头校验：扩展名可改名伪造，必须核对真实魔数与扩展名一致才落盘，
        // 否则 HTML/脚本改名 .jpg 也能进 imagesDir 对外提供。字节只读一次，
        // 校验与落盘共用同一份（已有 5MB 上限，一次读入内存可接受）。
        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (IOException e) {
            throw BusinessException.badRequest("封面上传失败，请稍后重试");
        }
        if (!matchesMagicBytes(ext, bytes)) {
            throw BusinessException.badRequest(
                    "封面文件内容与扩展名不符，请上传真实的 png/jpg/jpeg/webp/gif 图片");
        }
        String filename = UUID.randomUUID() + "." + ext;
        try {
            Files.createDirectories(imagesDir);
            Files.write(imagesDir.resolve(filename), bytes);
        } catch (IOException e) {
            throw BusinessException.badRequest("封面上传失败，请稍后重试");
        }
        return filename;
    }

    /** 按扩展名核对文件头魔数；文件过短不足以判定同样按不符处理。 */
    private static boolean matchesMagicBytes(String ext, byte[] bytes) {
        return switch (ext) {
            case "png" -> startsWith(bytes,
                    new byte[] {(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A});
            case "jpg", "jpeg" -> startsWith(bytes, new byte[] {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF});
            case "gif" -> startsWithAscii(bytes, "GIF87a") || startsWithAscii(bytes, "GIF89a");
            // WebP 是 RIFF 容器：前 4 字节 RIFF、第 8-11 字节 WEBP（RIFF 也可能是 WAV 等）
            case "webp" -> bytes.length >= 12 && startsWithAscii(bytes, "RIFF")
                    && bytes[8] == 'W' && bytes[9] == 'E' && bytes[10] == 'B' && bytes[11] == 'P';
            default -> false;
        };
    }

    private static boolean startsWith(byte[] bytes, byte[] prefix) {
        if (bytes.length < prefix.length) return false;
        for (int i = 0; i < prefix.length; i++) {
            if (bytes[i] != prefix[i]) return false;
        }
        return true;
    }

    private static boolean startsWithAscii(byte[] bytes, String prefix) {
        if (bytes.length < prefix.length()) return false;
        for (int i = 0; i < prefix.length(); i++) {
            if (bytes[i] != (byte) prefix.charAt(i)) return false;
        }
        return true;
    }

    /**
     * 后台封面健康检查（只读）：逐本按固定顺序判定——先空（MISSING_IMAGE）→ 再文件名白名单与扩展名
     * （INVALID_FILENAME）→ 再查 imagesDir 下普通文件与防穿越（FILE_NOT_FOUND）→ 其余正常。
     * 不写审计、不修改任何 book.image 或封面文件；message 只含业务文件名，绝不拼接 imagesDir 绝对路径。
     */
    @Transactional(readOnly = true)
    public CoverCheckDto coverCheck() {
        List<BookEntity> books = new ArrayList<>(bookRepository.findAll());
        books.sort(Comparator.comparing(BookEntity::getName,
                        Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(BookEntity::getId, Comparator.nullsLast(Comparator.naturalOrder())));

        int okCount = 0;
        int missingCount = 0;
        int fileMissingCount = 0;
        int invalidCount = 0;
        List<CoverCheckDto.CoverIssue> issues = new ArrayList<>();

        for (BookEntity book : books) {
            String image = book.getImage();
            if (image == null || image.isBlank()) {
                missingCount++;
                issues.add(new CoverCheckDto.CoverIssue(book.getId(), book.getName(), image,
                        "MISSING_IMAGE", "未设置封面"));
                continue;
            }
            if (!image.matches(IMAGE_FILENAME_PATTERN)) {
                invalidCount++;
                issues.add(new CoverCheckDto.CoverIssue(book.getId(), book.getName(), image,
                        "INVALID_FILENAME",
                        "封面文件名不合法：须以字母或数字开头，仅含字母、数字、点、下划线、连字符（最长 121 字符）"));
                continue;
            }
            int dot = image.lastIndexOf('.');
            String ext = dot < 0 ? "" : image.substring(dot + 1).toLowerCase(Locale.ROOT);
            if (!ALLOWED_COVER_CHECK_EXT.contains(ext)) {
                invalidCount++;
                issues.add(new CoverCheckDto.CoverIssue(book.getId(), book.getName(), image,
                        "INVALID_FILENAME",
                        "封面格式不支持：请使用 png/jpg/jpeg/webp/gif/svg 扩展名（无扩展名不支持）"));
                continue;
            }
            // 与 resolveImage 相同的 normalize + startsWith + isRegularFile 防穿越判断，但不调用其抛 404 分支、不暴露路径。
            // imagesDir 依赖启动目录（相对路径），演示封面同时打包在 classpath:/covers/ 兜底，两处任一存在即正常。
            Path target = imagesDir.resolve(image).normalize();
            boolean onDisk = target.startsWith(imagesDir) && Files.isRegularFile(target);
            if (!onDisk && !hasBundledCover(image)) {
                fileMissingCount++;
                issues.add(new CoverCheckDto.CoverIssue(book.getId(), book.getName(), image,
                        "FILE_NOT_FOUND", "封面文件不存在：" + image));
                continue;
            }
            okCount++;
        }

        int totalBooks = books.size();
        return new CoverCheckDto(totalBooks, okCount, missingCount, fileMissingCount, invalidCount, issues);
    }

    /** Strict allow-list prevents path traversal when serving /api/images/{filename}. */
    public Path resolveImage(String filename) {
        if (filename == null || !filename.matches(IMAGE_FILENAME_PATTERN)) {
            throw BusinessException.notFound("图片不存在");
        }
        Path target = imagesDir.resolve(filename).normalize();
        if (!target.startsWith(imagesDir) || !Files.isRegularFile(target)) {
            throw BusinessException.notFound("图片不存在");
        }
        return target;
    }

    /** 演示封面打包在 classpath:/covers/，不依赖启动目录与 imagesDir 相对路径。 */
    public boolean hasBundledCover(String filename) {
        if (filename == null || !filename.matches(IMAGE_FILENAME_PATTERN)) return false;
        try (InputStream in = getClass().getResourceAsStream("/covers/" + filename)) {
            return in != null;
        } catch (IOException e) {
            return false;
        }
    }

    /**
     * 读取封面字节：先 imagesDir（后台上传优先），缺失时回退 classpath:/covers/ 打包演示封面。
     * 此前 imagesDir 为相对路径 ../BookStore/WebRoot/images，启动目录不同就整站封面 404 变占位卡。
     */
    public byte[] readImage(String filename) throws IOException {
        if (filename == null || !filename.matches(IMAGE_FILENAME_PATTERN)) {
            throw BusinessException.notFound("图片不存在");
        }
        Path target = imagesDir.resolve(filename).normalize();
        if (target.startsWith(imagesDir) && Files.isRegularFile(target)) {
            return Files.readAllBytes(target);
        }
        try (InputStream in = getClass().getResourceAsStream("/covers/" + filename)) {
            if (in != null) return in.readAllBytes();
        }
        throw BusinessException.notFound("图片不存在");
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
