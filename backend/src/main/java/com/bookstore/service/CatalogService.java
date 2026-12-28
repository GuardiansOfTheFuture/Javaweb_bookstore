package com.bookstore.service;

import com.bookstore.common.BookRatings;
import com.bookstore.common.BusinessException;
import com.bookstore.common.PageResponse;
import com.bookstore.domain.BookEntity;
import com.bookstore.dto.BookDto;
import com.bookstore.dto.BookQuery;
import com.bookstore.dto.CategoryDto;
import com.bookstore.repository.BookRepository;
import com.bookstore.repository.BookReviewRepository;
import com.bookstore.repository.CategoryRepository;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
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
