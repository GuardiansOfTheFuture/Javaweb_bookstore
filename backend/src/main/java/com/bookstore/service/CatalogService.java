package com.bookstore.service;

import com.bookstore.common.BusinessException;
import com.bookstore.common.PageResponse;
import com.bookstore.domain.BookEntity;
import com.bookstore.dto.BookDto;
import com.bookstore.dto.CategoryDto;
import com.bookstore.repository.BookRepository;
import com.bookstore.repository.CategoryRepository;
import jakarta.persistence.criteria.Predicate;
import java.util.ArrayList;
import java.util.List;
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

    public CatalogService(BookRepository bookRepository, CategoryRepository categoryRepository) {
        this.bookRepository = bookRepository;
        this.categoryRepository = categoryRepository;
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
        return PageResponse.of(result.getContent().stream().map(BookDto::from).toList(),
                safePage, safeSize, result.getTotalElements());
    }

    public BookDto getBook(String id) {
        return BookDto.from(requireBook(id));
    }

    public BookEntity requireBook(String id) {
        return bookRepository.findById(id)
                .orElseThrow(() -> BusinessException.notFound("这本书不存在或已下架"));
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
