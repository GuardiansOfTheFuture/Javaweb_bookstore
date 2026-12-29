package com.bookstore.service;

import com.bookstore.common.BookRatings;
import com.bookstore.common.BusinessException;
import com.bookstore.common.PageResponse;
import com.bookstore.domain.BookEntity;
import com.bookstore.domain.CategoryEntity;
import com.bookstore.dto.BookDto;
import com.bookstore.dto.BookQuery;
import com.bookstore.dto.CategoryDto;
import com.bookstore.dto.CategoryMergeResultDto;
import com.bookstore.dto.BookSuggestDto;
import com.bookstore.dto.RelatedBookDto;
import com.bookstore.repository.BookRepository;
import com.bookstore.repository.BookReviewRepository;
import com.bookstore.repository.CategoryRepository;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class CatalogService {
    private final BookRepository bookRepository;
    private final CategoryRepository categoryRepository;
    private final BookReviewRepository reviewRepository;

    public CatalogService(BookRepository bookRepository, CategoryRepository categoryRepository,
                          BookReviewRepository reviewRepository) {
        this.bookRepository = bookRepository;
        this.categoryRepository = categoryRepository;
        this.reviewRepository = reviewRepository;
    }

    /** 旧版四参数入口：不传任何新参数，行为与第 9 轮完全一致（书名升序）。 */
    public PageResponse<BookDto> listBooks(int page, int size, String categoryId, String keyword) {
        return listBooks(page, size, BookQuery.defaults(categoryId, keyword));
    }

    /**
     * 排序 / 筛选 / 分页由 BookSearchCustomImpl 在一条 SQL 内于数据库完成（先排序再分页），
     * 本页评分汇总仍由 toDtos 一次 GROUP BY 批量回填，卡片不逐本查评价（无 N+1）。
     */
    public PageResponse<BookDto> listBooks(int page, int size, BookQuery query) {
        int safePage = Math.max(1, page);
        int safeSize = Math.min(50, Math.max(1, size));
        Page<BookEntity> result = bookRepository.search(query, PageRequest.of(safePage - 1, safeSize));
        return PageResponse.of(toDtos(result.getContent()),
                safePage, safeSize, result.getTotalElements());
    }

    /**
     * 后台图书列表真分页 + 筛选：
     * 1) categoryId 非空白时先 trim 并查库校验，不存在抛 404「分类不存在」（与导出接口一致），空白/不传 = 全部；
     * 2) 复用 BookQuery.defaults + bookRepository.search（同一套 LIKE/转义/书名升序 SQL），
     *    lowStock=true 时追加 stock 非 null 且 <= LOW_STOCK_THRESHOLD 的数据库条件；
     * 3) 直接复用 listBooks(page, size, query) 的既有分页钳制（page≥1、size 1~50）与批量评分回填，不记审计。
     */
    public PageResponse<BookDto> listAdminBooks(int page, int size, String categoryId,
                                                String q, boolean lowStock) {
        String normalizedCategoryId = null;
        if (categoryId != null && !categoryId.isBlank()) {
            CategoryEntity category = categoryRepository.findById(categoryId.trim())
                    .orElseThrow(() -> BusinessException.notFound("分类不存在"));
            normalizedCategoryId = category.getId();
        }
        String keyword = q == null ? null : q.trim();
        BookQuery query = BookQuery.defaults(normalizedCategoryId, keyword).withLowStock(lowStock);
        return listBooks(page, size, query);
    }

    /** 后台图书导出结果：截断前的候选 DTO 列表（最多 maxRows 行）与已校验分类名（全部分类时为 null）。 */
    public record BookExportResult(List<BookDto> books, String categoryName) {}

    /**
     * 后台图书 CSV 导出专用只读查询（不受 listBooks 的 size≤50 分页钳制）：
     * 1) categoryId 非空白时先查库校验，分类不存在抛 404「分类不存在」，绝不静默导出空表；
     * 2) 复用 BookQuery.defaults + bookRepository.search（BookSearchCustomImpl 在数据库层做
     *    categoryId/q LIKE 过滤、书名/id 升序稳定排序与 LIMIT 限制），最多取 maxRows（调用方传上限+1）行；
     * 3) 复用 toDtos 一次 GROUP BY 批量回填真实 averageRating/reviewCount，无 N+1、不编造评分或库存。
     */
    public BookExportResult listBooksForExport(String categoryId, String q, int maxRows) {
        String normalizedCategoryId = null;
        String categoryName = null;
        if (categoryId != null && !categoryId.isBlank()) {
            CategoryEntity category = categoryRepository.findById(categoryId.trim())
                    .orElseThrow(() -> BusinessException.notFound("分类不存在"));
            normalizedCategoryId = category.getId();
            categoryName = category.getName();
        }
        String keyword = q == null ? null : q.trim();
        BookQuery query = BookQuery.defaults(normalizedCategoryId, keyword);
        int safeLimit = Math.max(1, maxRows);
        List<BookDto> books = toDtos(bookRepository.search(query, PageRequest.of(0, safeLimit)).getContent());
        return new BookExportResult(books, categoryName);
    }

    public BookDto getBook(String id) {
        return toDto(requireBook(id));
    }

    public BookEntity requireBook(String id) {
        return bookRepository.findById(id)
                .orElseThrow(() -> BusinessException.notFound("这本书不存在或已下架"));
    }

    private static final int RELATED_DEFAULT_LIMIT = 6;
    private static final int RELATED_MAX_LIMIT = 12;
    /** 每个候选来源在数据库层最多取 50 条；三个池合并去重后最多 150 个候选，绝不全表拉回。 */
    private static final int RELATED_POOL_SIZE = 50;

    /**
     * 相关推荐（公开）：
     * 1) 数据库层分别取同作者池、同分类池、按真实评分预排序的其他热门池（各 ≤50 条）；
     * 2) 合并去重（排除自身），复用 toDtos 一次 GROUP BY 批量回填真实评分，无 N+1；
     * 3) 同作者（SAME_AUTHOR）> 同分类（SAME_CATEGORY）> 补齐（POPULAR），组内按真实平均分降序
     *    （无评价 averageRating=null 排在有分之后）、评价数降序、书名/id 稳定排序，截断到 limit。
     */
    public List<RelatedBookDto> listRelatedBooks(String id, String limitParam) {
        int limit = parseRelatedLimit(limitParam);
        BookEntity book = requireBook(id);

        PageRequest poolPage = PageRequest.of(0, RELATED_POOL_SIZE);
        Map<String, BookEntity> pool = new LinkedHashMap<>();
        for (BookEntity candidate : bookRepository.findByAuthorAndIdNotOrderByNameAscIdAsc(
                book.getAuthor(), book.getId(), poolPage)) {
            pool.putIfAbsent(candidate.getId(), candidate);
        }
        if (book.getCategoryId() != null) {
            for (BookEntity candidate : bookRepository.findByCategory_IdAndIdNotOrderByNameAscIdAsc(
                    book.getCategoryId(), book.getId(), poolPage)) {
                pool.putIfAbsent(candidate.getId(), candidate);
            }
        }
        for (BookEntity candidate : bookRepository.findRelatedPopularPool(book.getId(), poolPage)) {
            pool.putIfAbsent(candidate.getId(), candidate);
        }
        pool.remove(book.getId());
        if (pool.isEmpty()) return List.of();

        List<RelatedBookDto> ranked = toDtos(new ArrayList<>(pool.values())).stream()
                .map(dto -> RelatedBookDto.of(dto, relatedReason(book, dto)))
                .sorted(Comparator
                        .comparingInt((RelatedBookDto r) -> relatedReasonRank(r.reason()))
                        .thenComparing(RelatedBookDto::averageRating,
                                Comparator.nullsLast(Comparator.<Double>reverseOrder()))
                        .thenComparing(Comparator.comparingLong(RelatedBookDto::reviewCount).reversed())
                        .thenComparing(RelatedBookDto::name,
                                Comparator.nullsLast(Comparator.<String>naturalOrder()))
                        .thenComparing(RelatedBookDto::id))
                .limit(limit)
                .toList();
        return ranked;
    }

    private int parseRelatedLimit(String limitParam) {
        if (limitParam == null) return RELATED_DEFAULT_LIMIT;
        String trimmed = limitParam.trim();
        if (!trimmed.matches("[0-9]+")) {
            throw invalidRelatedLimit();
        }
        try {
            int value = Integer.parseInt(trimmed);
            if (value < 1 || value > RELATED_MAX_LIMIT) throw invalidRelatedLimit();
            return value;
        } catch (NumberFormatException e) {
            throw invalidRelatedLimit();
        }
    }

    private BusinessException invalidRelatedLimit() {
        return BusinessException.badRequest("limit 必须是 1–12 之间的整数（不传默认 6），请检查后重试");
    }

    private static final int SUGGEST_DEFAULT_LIMIT = 8;
    private static final int SUGGEST_MAX_LIMIT = 10;
    private static final int SUGGEST_MAX_QUERY_LENGTH = 50;

    /**
     * 搜索联想（公开）：q 缺失或 trim 后为空直接返回空列表（不查库）；q 超 50 字返回 400 人话。
     * LIKE 模式统一转义 ! / % / _ 并配 escape '!'，用户输入不会变成通配符；\ 在 escape '!' 下按普通字符匹配。
     * 过滤、三档优先级排序与 limit 截断全部由数据库查询一次完成（PageRequest 上限 ≤10）。
     */
    public List<BookSuggestDto> suggestBooks(String q, String limitParam) {
        int limit = parseSuggestLimit(limitParam);
        String keyword = q == null ? "" : q.trim();
        if (keyword.isEmpty()) return List.of();
        if (keyword.length() > SUGGEST_MAX_QUERY_LENGTH) {
            throw BusinessException.badRequest("搜索关键词不能超过 50 个字符，请精简后再试");
        }

        String lowerKeyword = keyword.toLowerCase(Locale.ROOT);
        String escaped = escapeSuggestLike(lowerKeyword);
        List<BookEntity> matches = bookRepository.suggestByKeyword(
                "%" + escaped + "%", escaped + "%", PageRequest.of(0, limit));
        return matches.stream()
                .map(book -> BookSuggestDto.of(book,
                        isTitleMatch(book.getName(), lowerKeyword)
                                ? BookSuggestDto.TITLE : BookSuggestDto.AUTHOR))
                .toList();
    }

    private boolean isTitleMatch(String name, String lowerKeyword) {
        return name != null && name.toLowerCase(Locale.ROOT).contains(lowerKeyword);
    }

    private int parseSuggestLimit(String limitParam) {
        if (limitParam == null) return SUGGEST_DEFAULT_LIMIT;
        String trimmed = limitParam.trim();
        if (!trimmed.matches("[0-9]+")) throw invalidSuggestLimit();
        try {
            int value = Integer.parseInt(trimmed);
            if (value < 1 || value > SUGGEST_MAX_LIMIT) throw invalidSuggestLimit();
            return value;
        } catch (NumberFormatException e) {
            throw invalidSuggestLimit();
        }
    }

    private BusinessException invalidSuggestLimit() {
        return BusinessException.badRequest("limit 必须是 1–10 之间的整数（不传默认 8），请检查后重试");
    }

    /** 与列表检索一致的转义规则：! 是显式 ESCAPE 字符，先转义自身再转义 % 和 _。 */
    private String escapeSuggestLike(String value) {
        return value.replace("!", "!!").replace("%", "!%").replace("_", "!_");
    }

    private String relatedReason(BookEntity source, BookDto candidate) {
        if (source.getAuthor() != null && source.getAuthor().equals(candidate.author())) {
            return RelatedBookDto.SAME_AUTHOR;
        }
        if (source.getCategoryId() != null && source.getCategoryId().equals(candidate.categoryId())) {
            return RelatedBookDto.SAME_CATEGORY;
        }
        return RelatedBookDto.POPULAR;
    }

    private int relatedReasonRank(String reason) {
        return switch (reason) {
            case RelatedBookDto.SAME_AUTHOR -> 0;
            case RelatedBookDto.SAME_CATEGORY -> 1;
            default -> 2;
        };
    }

    /**
     * 把一批实体组装为 DTO：先收集本批全部 id，一次 GROUP BY 批量查完评分汇总，
     * 再在内存里回填，绝不逐本查库（无 N+1）。列表、后台书目列表、详情都走这里。
     */
    public List<BookDto> toDtos(List<BookEntity> books) {
        if (books.isEmpty()) return List.of();
        Map<String, Object[]> aggregates = ratingAggregates(books.stream().map(BookEntity::getId).toList());
        return books.stream()
                .map(book -> withSummary(BookDto.from(book), aggregates.get(book.getId())))
                .toList();
    }

    /** 详情接口单本：同样复用批量路径（批量大小为 1），口径与列表完全一致。 */
    public BookDto toDto(BookEntity book) {
        return toDtos(List.of(book)).get(0);
    }

    /** 已组装好的 DTO 列表（如收藏列表）批量补汇总，同样只发一条聚合查询。 */
    public List<BookDto> withRatingSummaries(List<BookDto> books) {
        if (books.isEmpty()) return books;
        Map<String, Object[]> aggregates = ratingAggregates(books.stream().map(BookDto::id).toList());
        return books.stream().map(dto -> withSummary(dto, aggregates.get(dto.id()))).toList();
    }

    private Map<String, Object[]> ratingAggregates(Collection<String> bookIds) {
        if (bookIds.isEmpty()) return Map.of();
        Map<String, Object[]> byBook = new HashMap<>();
        for (Object[] row : reviewRepository.aggregateByBookIds(bookIds)) {
            byBook.put((String) row[0], row);
        }
        return byBook;
    }

    /** row = [bookId, AVG(rating), COUNT(*)]；无结果行表示真实空状态。 */
    private BookDto withSummary(BookDto dto, Object[] row) {
        if (row == null) return dto.withRatingSummary(null, 0L);
        double average = ((Number) row[1]).doubleValue();
        long count = ((Number) row[2]).longValue();
        return dto.withRatingSummary(BookRatings.roundOneDecimal(average), count);
    }

    /** 分类列表：前台与后台共用，按 sort_order 升序、同值按名称升序稳定排序；bookCount 由一次 GROUP BY 聚合回填，无书分类补 0，无 N+1。 */
    public List<CategoryDto> listCategories() {
        List<CategoryEntity> categories = categoryRepository.findAllByOrderBySortOrderAscNameAsc();
        if (categories.isEmpty()) return List.of();
        Map<String, Long> counts = new HashMap<>();
        for (Object[] row : bookRepository.countGroupByCategory()) {
            if (row != null && row[0] != null && row[1] != null) {
                counts.put((String) row[0], ((Number) row[1]).longValue());
            }
        }
        return categories.stream()
                .map(category -> CategoryDto.from(category,
                        counts.getOrDefault(category.getId(), 0L)))
                .toList();
    }

    @Transactional
    public CategoryDto createCategory(String name, String description) {
        String trimmed = name.trim();
        if (categoryRepository.findByName(trimmed).isPresent()) {
            throw BusinessException.conflict("该分类已存在");
        }
        CategoryEntity entity = new CategoryEntity();
        entity.setId(UUID.randomUUID().toString());
        entity.setName(trimmed);
        entity.setDescription(description == null ? "" : description.trim());
        // 新建默认排末尾：sort_order = 当前 max+1；空表或最大值为负时从 1 起，若存量全为默认 0 则新值为 1（排在 0 之后）。
        // 并发创建不额外加锁，极端并发下可能算出同值，由列表查询的 name ASC 同值兜底保持确定顺序。
        List<CategoryEntity> existing = categoryRepository.findAll();
        int maxSortOrder = existing.stream().mapToInt(CategoryEntity::getSortOrder).max().orElse(0);
        entity.setSortOrder(Math.max(0, maxSortOrder) + 1);
        return CategoryDto.from(categoryRepository.save(entity), 0L);
    }

    /** 读取分类名供编辑审计摘要对比旧名→新名；id 空白或分类不存在时返回 null。 */
    @Transactional(readOnly = true)
    public String categoryNameOrNull(String id) {
        if (id == null || id.isBlank()) return null;
        return categoryRepository.findById(id.trim()).map(CategoryEntity::getName).orElse(null);
    }

    /**
     * 编辑分类（改名 + 改描述）：
     * 1) id 空白或分类不存在 → 404「分类不存在」；
     * 2) 新名 trim 后与其他分类重名 → 409「该分类已存在」，与自身同名不算冲突（只改描述可保存）；
     * 3) name/description trim 规则与 createCategory 一致（description null → ""），只改这两列，
     *    不改分类 id、不动图书 category 关联；bookCount 取 countByCategory_Id 真实本数（与 GROUP BY 聚合同口径）。
     */
    @Transactional
    public CategoryDto updateCategory(String id, String name, String description) {
        if (id == null || id.isBlank()) {
            throw BusinessException.notFound("分类不存在");
        }
        CategoryEntity category = categoryRepository.findById(id.trim())
                .orElseThrow(() -> BusinessException.notFound("分类不存在"));
        if (name == null || name.isBlank()) {
            throw BusinessException.badRequest("请输入分类名称");
        }
        String trimmedName = name.trim();
        boolean nameTakenByOther = categoryRepository.findByName(trimmedName)
                .filter(other -> !other.getId().equals(category.getId()))
                .isPresent();
        if (nameTakenByOther) {
            throw BusinessException.conflict("该分类已存在");
        }
        category.setName(trimmedName);
        category.setDescription(description == null ? "" : description.trim());
        long bookCount = bookRepository.countByCategory_Id(category.getId());
        return CategoryDto.from(categoryRepository.save(category), bookCount);
    }

    /**
     * 安全删除空分类（同事务复查 + 父行写锁防查删竞态）：
     * 1) id 空白或分类不存在统一 404「分类不存在」；
     * 2) 先对分类行加 PESSIMISTIC_WRITE 锁，再在同一事务内用 countByCategory_Id 复查真实本数
     *    （口径同聚合的 category_id = 分类 id，NULL 分类图书不计入）；InnoDB 下并发插入引用本分类的图书
     *    需取父行共享外键锁，会等本事务提交后才放行（届时分类已删则被外键拒绝），杜绝复查后并发塞书；
     * 3) 有书（本数 &gt; 0）抛 409 人话并回滚/结束事务，绝不删除分类、不级联、不把图书 category 置空；
     * 4) 确认为空才 delete 分类本身，由 JPA 按 FK 保护删除，审计由 Controller 在成功返回后记录。
     */
    @Transactional
    public CategoryDto deleteCategory(String id) {
        if (id == null || id.isBlank()) {
            throw BusinessException.notFound("分类不存在");
        }
        String categoryId = id.trim();
        CategoryEntity category = categoryRepository.findByIdForUpdate(categoryId)
                .orElseThrow(() -> BusinessException.notFound("分类不存在"));
        long bookCount = bookRepository.countByCategory_Id(categoryId);
        if (bookCount > 0) {
            throw BusinessException.conflict("分类「" + category.getName() + "」下还有 "
                    + bookCount + " 本书，请先移走图书或修改图书分类后再删除");
        }
        CategoryDto deleted = CategoryDto.from(category, 0L);
        categoryRepository.delete(category);
        return deleted;
    }

    /**
     * 合并分类：把源分类全部图书批量迁到目标分类（category 改为目标，绝不置空、绝不删书），再删除源分类。
     * 1) 源 id 空白或不存在 → 404「分类不存在」；目标 id 空白或不存在 → 404「目标分类不存在」；
     *    源与目标是同一分类 → 400「不能合并到自身，请选择其他目标分类」，不做任何改动；
     * 2) 并发与防死锁：对源、目标两行分类按分类 id 字典序加 PESSIMISTIC_WRITE 锁（复用 findByIdForUpdate），
     *    避免 A→B 与 B→A 并发互合并死锁；父行排他锁同时阻塞其它事务向源分类插入引用它的图书
     *    （外键检查需父行共享锁），从而封住「批量迁移完成后、源分类删除前被并发塞入源分类图书」的窗口。
     *    源分类为空时迁移图书数为 0（movedCount=0），等价于删除空源分类，同样允许；
     * 3) 批量迁移用单条 JPQL UPDATE（见 BookRepository.moveBooksToCategory），flushAutomatically 先刷未提交变更、
     *    clearAutomatically 清一级缓存避免旧实体脏引用，返回值即数据库真实迁移行数；
     *    随后 deleteById 重新读托管态源分类并删除，再 categoryRepository.flush() 把 DELETE 立即发到数据库：
     *    若极端情况下仍有 FK 引用残留，会在此处（Controller 返回与写审计之前）抛错并触发事务整体回滚，
     *    源分类与图书全部恢复原样，同时 GlobalExceptionHandler 对 DataIntegrityViolationException 给 409 人话而非 500。
     * 4) 目标分类 bookCount 在 DELETE flush 后用 countByCategory_Id 重新统计真实本数；
     *    审计由 Controller 在本方法成功返回后统一记录，任何失败分支均在返回前抛异常、不写审计。
     */
    @Transactional
    public CategoryMergeResultDto mergeCategory(String sourceId, String targetId) {
        if (sourceId == null || sourceId.isBlank()) {
            throw BusinessException.notFound("分类不存在");
        }
        if (targetId == null || targetId.isBlank()) {
            throw BusinessException.notFound("目标分类不存在");
        }
        String srcId = sourceId.trim();
        String tgtId = targetId.trim();

        CategoryEntity source;
        CategoryEntity target;
        if (srcId.equals(tgtId)) {
            source = categoryRepository.findByIdForUpdate(srcId)
                    .orElseThrow(() -> BusinessException.notFound("分类不存在"));
            throw BusinessException.badRequest("不能合并到自身，请选择其他目标分类");
        } else if (srcId.compareTo(tgtId) < 0) {
            Optional<CategoryEntity> first = categoryRepository.findByIdForUpdate(srcId);
            Optional<CategoryEntity> second = categoryRepository.findByIdForUpdate(tgtId);
            source = first.orElseThrow(() -> BusinessException.notFound("分类不存在"));
            target = second.orElseThrow(() -> BusinessException.notFound("目标分类不存在"));
        } else {
            Optional<CategoryEntity> first = categoryRepository.findByIdForUpdate(tgtId);
            Optional<CategoryEntity> second = categoryRepository.findByIdForUpdate(srcId);
            source = second.orElseThrow(() -> BusinessException.notFound("分类不存在"));
            target = first.orElseThrow(() -> BusinessException.notFound("目标分类不存在"));
        }

        String sourceName = source.getName();
        String targetCategoryId = target.getId();
        int movedCount = bookRepository.moveBooksToCategory(srcId, target);
        categoryRepository.deleteById(srcId);
        categoryRepository.flush();

        long targetBookCount = bookRepository.countByCategory_Id(targetCategoryId);
        CategoryEntity freshTarget = categoryRepository.findById(targetCategoryId)
                .orElseThrow(() -> BusinessException.notFound("目标分类不存在"));
        CategoryDto targetDto = CategoryDto.from(freshTarget, targetBookCount);
        return new CategoryMergeResultDto(sourceName, targetDto, movedCount);
    }

    /**
     * 分类移动结果（供 Controller 决定审计与返回文案）：
     * moved=true 表示已发生真实交换（写 CATEGORY_REORDER 审计）；moved=false 表示首尾幂等无变更（不写审计）。
     */
    public record CategoryMoveResult(CategoryDto category, boolean upward, boolean moved,
                                     String neighborName, String message) {}

    /**
     * 调整分类展示顺序（上移/下移与相邻项交换 sort_order）：
     * 1) direction 非 up/down（trim 后）→ 400 人话；id 空白或不存在 → 404「分类不存在」（与现有分类接口口径一致）；
     * 2) 按当前展示顺序（sort_order ASC, name ASC）找相邻项：首位再上移/末位再下移直接返回当前分类信息（200 幂等成功，moved=false，不写审计）；
     * 3) 同值兜底规范化：若当前存在重复 sort_order（典型如迁移后历史数据全 0），仅交换相邻两行同值会无效，
     *    故先按当前展示顺序把全部 sort_order 规范化为 1..n（同一事务内），再交换目标行与相邻行的 sort_order；
     *    若全部 sort_order 本就互不相同，直接交换两行 sort_order 即可，不动其它行；
     * 4) 交换后新相邻位置紧挨原相邻项，展示顺序必然改变；审计由 Controller 在成功返回后统一记录。
     */
    @Transactional
    public CategoryMoveResult moveCategory(String id, String direction) {
        String dir = direction == null ? "" : direction.trim();
        if (!"up".equals(dir) && !"down".equals(dir)) {
            throw BusinessException.badRequest("移动方向只能是 up（上移）或 down（下移）");
        }
        boolean upward = "up".equals(dir);
        if (id == null || id.isBlank()) {
            throw BusinessException.notFound("分类不存在");
        }
        String categoryId = id.trim();
        List<CategoryEntity> all = new ArrayList<>(categoryRepository.findAllByOrderBySortOrderAscNameAsc());
        int index = -1;
        for (int i = 0; i < all.size(); i++) {
            if (all.get(i).getId().equals(categoryId)) {
                index = i;
                break;
            }
        }
        if (index < 0) {
            throw BusinessException.notFound("分类不存在");
        }

        CategoryEntity current = all.get(index);
        int neighborIndex = upward ? index - 1 : index + 1;
        if (neighborIndex < 0 || neighborIndex >= all.size()) {
            long bookCount = bookRepository.countByCategory_Id(categoryId);
            String message = upward ? "已在首位，无需上移" : "已在末位，无需下移";
            return new CategoryMoveResult(CategoryDto.from(current, bookCount), upward, false, null, message);
        }

        Set<Integer> distinctOrders = new HashSet<>();
        boolean allUnique = true;
        for (CategoryEntity c : all) {
            if (!distinctOrders.add(c.getSortOrder())) {
                allUnique = false;
                break;
            }
        }
        if (!allUnique) {
            for (int i = 0; i < all.size(); i++) {
                all.get(i).setSortOrder(i + 1);
            }
        }
        CategoryEntity neighbor = all.get(neighborIndex);
        String neighborName = neighbor.getName();
        int currentOrder = current.getSortOrder();
        current.setSortOrder(neighbor.getSortOrder());
        neighbor.setSortOrder(currentOrder);
        categoryRepository.saveAll(all);
        categoryRepository.flush();

        long bookCount = bookRepository.countByCategory_Id(categoryId);
        return new CategoryMoveResult(CategoryDto.from(current, bookCount), upward, true, neighborName,
                upward ? "分类已上移" : "分类已下移");
    }

}
