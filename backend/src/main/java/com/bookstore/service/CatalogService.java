package com.bookstore.service;

import com.bookstore.common.BookRatings;
import com.bookstore.common.BusinessException;
import com.bookstore.common.PageResponse;
import com.bookstore.domain.BookEntity;
import com.bookstore.dto.BookDto;
import com.bookstore.dto.CategoryDto;
import com.bookstore.repository.BookRepository;
import com.bookstore.repository.BookReviewRepository;
import com.bookstore.repository.CategoryRepository;
import jakarta.persistence.criteria.Predicate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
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

    public PageResponse<BookDto> listBooks(int page, int size, String categoryId, String keyword) {
        int safePage = Math.max(1, page);
        int safeSize = Math.min(50, Math.max(1, size));
        Specification<BookEntity> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (hasText(categoryId)) {
                predicates.add(cb.equal(root.get("category").get("id"), categoryId.trim()));
            }
            if (hasText(keyword)) {
                String pattern = "%" + escapeLike(keyword.trim().toLowerCase()) + "%";
                predicates.add(cb.or(
                        cb.like(cb.lower(root.get("name")), pattern, '!'),
                        cb.like(cb.lower(root.get("author")), pattern, '!'),
                        cb.like(cb.lower(root.get("description")), pattern, '!')));
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        };
        Page<BookEntity> result = bookRepository.findAll(spec,
                PageRequest.of(safePage - 1, safeSize, Sort.by("name")));
        // 一整页只补一次批量汇总（1 条 GROUP BY 查询），卡片不再逐本查评价。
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

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    /** Escape LIKE wildcards so user input is matched literally. */
    private String escapeLike(String value) {
        return value.replace("!", "!!").replace("%", "!%").replace("_", "!_");
    }
}
