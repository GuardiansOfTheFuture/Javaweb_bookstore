package com.bookstore;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.bookstore.common.PageResponse;
import com.bookstore.domain.BookEntity;
import com.bookstore.domain.CategoryEntity;
import com.bookstore.dto.BookDto;
import com.bookstore.dto.CategoryDto;
import com.bookstore.dto.BookQuery;
import com.bookstore.repository.BookRepository;
import com.bookstore.repository.BookReviewRepository;
import com.bookstore.repository.CategoryRepository;
import com.bookstore.service.CatalogService;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

/** 单元级证明：一页图书只发 1 条批量 GROUP BY 聚合，绝不逐本查评价（无 N+1）。 */
@ExtendWith(MockitoExtension.class)
class CatalogServiceRatingTest {
    @Mock private BookRepository bookRepository;
    @Mock private CategoryRepository categoryRepository;
    @Mock private BookReviewRepository reviewRepository;

    private CatalogService service;

    @BeforeEach
    void setUp() {
        service = new CatalogService(bookRepository, categoryRepository, reviewRepository);
    }

    private BookEntity book(String id, String name) {
        BookEntity b = new BookEntity();
        b.setId(id);
        b.setName(name);
        b.setAuthor("演示作者");
        b.setPrice(50.0);
        b.setStock(3);
        return b;
    }

    private BookDto dto(String id) {
        return BookDto.from(book(id, "书" + id));
    }

    @Test
    void onePageIsFilledByExactlyOneBatchAggregateQuery() {
        List<BookEntity> books = List.of(book("b1", "书一"), book("b2", "书二"), book("b3", "书三"));
        when(bookRepository.search(any(BookQuery.class), any(Pageable.class)))
                .thenReturn(new PageImpl<>(books, PageRequest.of(0, 3, Sort.by("name")), 3));
        // 只有 b1 / b3 有评价；b2 不在聚合结果里 = 真实空状态。
        when(reviewRepository.aggregateByBookIds(anyCollection())).thenReturn(List.<Object[]>of(
                new Object[]{"b1", 4.5d, 2L},
                new Object[]{"b3", 3.3333333333333335d, 3L}));

        PageResponse<BookDto> page = service.listBooks(1, 3, null, null);
        assertEquals(3, page.items().size());
        assertEquals(4.5, page.items().get(0).averageRating(), 0.0001);
        assertEquals(2, page.items().get(0).reviewCount());
        assertTrue(page.items().get(1).averageRating() == null, "无评价不编造 0 分");
        assertEquals(0, page.items().get(1).reviewCount());
        assertEquals(3.3, page.items().get(2).averageRating(), 0.0001);
        assertEquals(3, page.items().get(2).reviewCount());

        // 一次调用、参数包含整页 3 个 id；评价仓库没有任何其它查询（无 N+1）。
        verify(reviewRepository, times(1)).aggregateByBookIds(argThat(ids ->
                ids != null && ids.size() == 3 && ids.containsAll(List.of("b1", "b2", "b3"))));
        verifyNoMoreInteractions(reviewRepository);
    }

    @Test
    void detailFavoriteAndAdminPathsShareTheSameBatchHelper() {
        when(reviewRepository.aggregateByBookIds(anyCollection()))
                .thenReturn(List.<Object[]>of(new Object[]{"b1", 5.0d, 1L}));

        BookDto detail = service.toDto(book("b1", "书一"));
        assertEquals(5.0, detail.averageRating(), 0.0001);
        assertEquals(1, detail.reviewCount());
        verify(reviewRepository, times(1)).aggregateByBookIds(anyCollection());

        List<BookDto> favorites = service.withRatingSummaries(List.of(dto("b1"), dto("b2")));
        assertEquals(5.0, favorites.get(0).averageRating(), 0.0001);
        assertEquals(1, favorites.get(0).reviewCount());
        assertTrue(favorites.get(1).averageRating() == null);
        assertEquals(0, favorites.get(1).reviewCount());
        // 两份列表共 2 次聚合调用（每批 1 次），仍然不是逐本查询。
        verify(reviewRepository, times(2)).aggregateByBookIds(anyCollection());
        verifyNoMoreInteractions(reviewRepository);
    }

    @Test
    void emptyPageDoesNotQueryReviewsAtAll() {
        when(bookRepository.search(any(BookQuery.class), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(), PageRequest.of(0, 9), 0));
        PageResponse<BookDto> page = service.listBooks(1, 9, null, null);
        assertTrue(page.items().isEmpty());
        verifyNoMoreInteractions(reviewRepository);
    }

    @Test
    void categoryListUsesOneGroupByAggregateWithoutPerCategoryCountQueries() {
        CategoryEntity c1 = category("c1", "分类一");
        CategoryEntity c2 = category("c2", "分类二（空）");
        CategoryEntity c3 = category("c3", "分类三");
        when(categoryRepository.findAllByOrderBySortOrderAscNameAsc()).thenReturn(List.of(c1, c2, c3));
        when(bookRepository.countGroupByCategory()).thenReturn(List.<Object[]>of(
                new Object[]{"c1", 3L}, new Object[]{"c3", 2L}));

        List<CategoryDto> list = service.listCategories();
        assertEquals(3, list.size());
        assertEquals(3L, list.get(0).bookCount());
        assertEquals(0L, list.get(1).bookCount(), "聚合结果无行的分类补真实 0");
        assertEquals(2L, list.get(2).bookCount());

        verify(bookRepository, times(1)).countGroupByCategory();
        verify(bookRepository, never()).countByCategory_Id(org.mockito.ArgumentMatchers.anyString());
        verify(categoryRepository, times(1)).findAllByOrderBySortOrderAscNameAsc();
        verifyNoMoreInteractions(categoryRepository, bookRepository, reviewRepository);
    }

    private CategoryEntity category(String id, String name) {
        CategoryEntity c = new CategoryEntity();
        c.setId(id);
        c.setName(name);
        return c;
    }
}
