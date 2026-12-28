package com.bookstore.service;

import com.bookstore.common.BookRatings;
import com.bookstore.common.BusinessException;
import com.bookstore.common.PageResponse;
import com.bookstore.domain.BookEntity;
import com.bookstore.dto.BookDto;
import com.bookstore.dto.BookQuery;
import com.bookstore.dto.CategoryDto;
import com.bookstore.dto.BookSuggestDto;
import com.bookstore.dto.RelatedBookDto;
import com.bookstore.repository.BookRepository;
import com.bookstore.repository.BookReviewRepository;
import com.bookstore.repository.CategoryRepository;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Locale;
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

    public List<CategoryDto> listCategories() {
        return categoryRepository.findAllByOrderByNameAsc().stream()
                .map(CategoryDto::from).toList();
    }

    @Transactional
    public CategoryDto createCategory(String name, String description) {
        String trimmed = name.trim();
        if (categoryRepository.findByName(trimmed).isPresent()) {
            throw BusinessException.conflict("该分类已存在");
        }
        com.bookstore.domain.CategoryEntity entity = new com.bookstore.domain.CategoryEntity();
        entity.setId(UUID.randomUUID().toString());
        entity.setName(trimmed);
        entity.setDescription(description == null ? "" : description.trim());
        return CategoryDto.from(categoryRepository.save(entity));
    }

}
