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
import com.bookstore.repository.FaqRepository;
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
    @Mock private FaqRepository faqRepository;
    private KnowledgeBase knowledgeBase;
    private KnowledgeSearchService service;

    private static BookEntity book(String id, String name, String author, double price,
                                   String desc, Integer stock) {
        BookEntity b = new BookEntity();
        b.setId(id);
        b.setName(name);
        b.setAuthor(author);
        b.setPrice(price);
        b.setDescription(desc);
        b.setStock(stock);
        return b;
    }

    @BeforeEach
    void setUp() {
        // Return the full candidate set for every term; KnowledgeSearchService.scoreBook
        // filters and ranks them, so this is a valid superset of the SQL LIKE result.
        when(bookRepository.findAll(any(Specification.class), any(Pageable.class))).thenAnswer(inv ->
                new PageImpl<>(List.of(
                        book("1", "Java 编程思想", "Bruce Eckel", 108.0, "经典 Java 入门读物", 12),
                        book("2", "深入理解计算机系统", "Randal Bryant", 139.0, "从程序员视角讲解计算机系统", 0),
                        book("3", "Java 核心技术", "Cay Horstmann", 119.0, "Java 语言与类库指南", null),
                        book("4", "三体", "刘慈欣", 45.0, "地球文明与三体文明的相遇", 5))));
        when(faqRepository.findByEnabledTrueOrderBySortOrderAscCreatedAtAscIdAsc())
                .thenReturn(DemoFaqSeed.rows());
        knowledgeBase = new KnowledgeBase(faqRepository);
        service = new KnowledgeSearchService(bookRepository, knowledgeBase);
    }

    @Test
    void findsBooksByTitleAndAuthorWithRealStockIncludingUnknown() {
        KbSearchResponse r = service.search("Java", 5);
        assertEquals(2, r.books().size());
        assertNotNull(r.books().get(0).name());
        assertEquals(108.0, r.books().get(0).price(), 0.001);
        assertEquals(12, r.books().get(0).stock(), "real stock from book table");
        assertNull(r.books().get(1).stock(), "null stock stays unknown, never invented");
        assertTrue(r.message().contains("2"));

        r = service.search("计算机系统", 5);
        assertEquals(1, r.books().size());
        assertEquals(0, r.books().get(0).stock(), "0 means out of stock");

        r = service.search("刘慈欣", 5);
        assertEquals(1, r.books().size());
        assertEquals("三体", r.books().get(0).name());
        assertEquals(5, r.books().get(0).stock());
    }

    @Test
    void findsFaqButNeverFabricatesShippingFeeAndFaqMatchesStockReality() {
        KbSearchResponse r = service.search("运费", 5);
        assertFalse(r.faqs().isEmpty());
        assertTrue(r.faqs().get(0).answer().contains("运费"));
        assertFalse(r.faqs().get(0).answer().matches(".*包邮.*|.*\\d+元.*"));
        assertEquals(8, knowledgeBase.size());

        KbSearchResponse stockFaq = service.search("库存", 5);
        assertFalse(stockFaq.faqs().isEmpty());
        assertFalse(stockFaq.faqs().get(0).answer().contains("还没有维护库存"));
        assertTrue(stockFaq.faqs().get(0).answer().contains("库存未知"));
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

    @Test
    void naturalLanguageQuestionsRecallRealBooksAndFaqsWithoutFabricatingMisses() {
        KbSearchResponse previewAsk = service.search("三体可以试读吗", 5);
        assertTrue(previewAsk.books().stream().anyMatch(b -> b.name().contains("三体")));
        assertTrue(previewAsk.faqs().stream().anyMatch(f -> f.question().contains("试读")));

        KbSearchResponse hasBook = service.search("有没有三体", 5);
        assertEquals(1, hasBook.books().size());
        assertEquals("三体", hasBook.books().get(0).name());

        KbSearchResponse canPreview = service.search("可以试读吗", 5);
        assertFalse(canPreview.faqs().isEmpty());
        assertTrue(canPreview.faqs().stream().anyMatch(f -> f.question().equals("可以试读吗？怎么试读？")));

        KbSearchResponse refund = service.search("请问怎么退货", 5);
        assertTrue(refund.faqs().stream().anyMatch(f -> f.question().contains("退货")));

        KbSearchResponse miss = service.search("zzzz不存在的词qqqq", 5);
        assertTrue(miss.books().isEmpty() && miss.faqs().isEmpty() && miss.previews().isEmpty());
        assertEquals("没有找到和「zzzz不存在的词qqqq」相关的内容，可以换个书名、作者或关键词再试试。", miss.message());
    }
}
