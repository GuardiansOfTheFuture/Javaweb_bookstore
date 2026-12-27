package com.bookstore;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import com.bookstore.domain.BookEntity;
import com.bookstore.dto.KbSearchResponse;
import com.bookstore.repository.BookRepository;
import com.bookstore.service.KnowledgeBase;
import com.bookstore.service.KnowledgeSearchService;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;

@ExtendWith(MockitoExtension.class)
class KnowledgeSearchServiceTest {
    @Mock private BookRepository bookRepository;
    private KnowledgeSearchService service;

    private static BookEntity book(String id, String name, String author, double price, String desc) {
        BookEntity b = new BookEntity();
        b.setId(id);
        b.setName(name);
        b.setAuthor(author);
        b.setPrice(price);
        b.setDescription(desc);
        return b;
    }

    @BeforeEach
    void setUp() {
        // Return the full candidate set for every term; KnowledgeSearchService.scoreBook
        // filters and ranks them, so this is a valid superset of the SQL LIKE result.
        when(bookRepository.findAll(any(Specification.class), any(Pageable.class))).thenAnswer(inv ->
                new PageImpl<>(List.of(
                        book("1", "Java 编程思想", "Bruce Eckel", 108.0, "经典 Java 入门读物"),
                        book("2", "深入理解计算机系统", "Randal Bryant", 139.0, "从程序员视角讲解计算机系统"),
                        book("3", "Java 核心技术", "Cay Horstmann", 119.0, "Java 语言与类库指南"),
                        book("4", "三体", "刘慈欣", 45.0, "地球文明与三体文明的相遇"))));
        service = new KnowledgeSearchService(bookRepository, new KnowledgeBase());
    }

    @Test
    void findsBooksByTitleAndAuthorWithNullStock() {
        KbSearchResponse r = service.search("Java", 5);
        assertEquals(2, r.books().size());
        assertNotNull(r.books().get(0).name());
        assertEquals(108.0, r.books().get(0).price(), 0.001);
        assertNull(r.books().get(0).stock(), "no stock column: never invent stock");
        assertTrue(r.message().contains("2"));

        r = service.search("刘慈欣", 5);
        assertEquals(1, r.books().size());
        assertEquals("三体", r.books().get(0).name());
    }

    @Test
    void findsFaqButNeverFabricatesShippingFee() {
        KbSearchResponse r = service.search("运费", 5);
        assertFalse(r.faqs().isEmpty());
        assertTrue(r.faqs().get(0).answer().contains("运费"));
        assertFalse(r.faqs().get(0).answer().matches(".*包邮.*|.*\\d+元.*"));
        assertEquals(7, new KnowledgeBase().size());
    }

    @Test
    void missReturnsEmptyListsAndHumanFallback() {
        KbSearchResponse r = service.search("不存在的书xyz", 5);
        assertTrue(r.books().isEmpty());
        assertTrue(r.faqs().isEmpty());
        assertTrue(r.message().contains("没有找到"));
    }

    @Test
    void validatesQueryAndClampsLimit() {
        assertThrows(IllegalArgumentException.class, () -> service.search(null, 5));
        assertThrows(IllegalArgumentException.class, () -> service.search("   ", 5));
        assertThrows(IllegalArgumentException.class,
                () -> service.search("书".repeat(KnowledgeSearchService.MAX_QUERY_LENGTH + 1), 5));
        assertEquals(1, service.search("Java", 1).books().size());
        assertEquals(2, service.search("Java", 0).books().size());
        assertEquals(2, service.search("Java", 9999).books().size());
        assertEquals(3, service.search("Java 刘慈欣", 5).books().size());
    }
}
