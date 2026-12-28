package com.bookstore;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.bookstore.domain.BookEntity;
import com.bookstore.dto.AiRequests.ChatResponse;
import com.bookstore.dto.KbSearchResponse;
import com.bookstore.dto.KbSearchResponse.BookHit;
import com.bookstore.dto.KbSearchResponse.FaqHit;
import com.bookstore.repository.BookRepository;
import com.bookstore.service.AiChatService;
import com.bookstore.service.KnowledgeSearchService;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Pageable;

@ExtendWith(MockitoExtension.class)
class AiChatServiceTest {
    private static final String CLOSING = "以上来自本店书目与常见问题，价格和库存以图书页面为准。";
    private static final List<String> TECH_WORDS = List.of(
            "未调用大模型", "大模型", "兜底", "retrieval-fallback", "null", "API", "Key", "RAG", "rag");

    @Mock private KnowledgeSearchService searchService;
    @Mock private BookRepository bookRepository;
    private AiChatService service;

    @BeforeEach
    void setUp() {
        service = new AiChatService(searchService, bookRepository, new ObjectMapper(), "",
                "https://example.invalid", "gpt-4o-mini", 1);
    }

    private void stubHits(BookHit... hits) {
        when(searchService.search(anyString(), anyInt())).thenReturn(
                new KbSearchResponse("库存", "找到 " + hits.length + " 本相关图书、0 条常见问题。",
                        List.of(hits), List.of()));
    }

    private BookEntity bookRow(String id, String name, String author, double price, Integer stock) {
        BookEntity b = new BookEntity();
        b.setId(id);
        b.setName(name);
        b.setAuthor(author);
        b.setPrice(price);
        b.setStock(stock);
        b.setDescription(name + " 简介");
        return b;
    }

    private void assertNoTechWords(String answer) {
        for (String word : TECH_WORDS) {
            assertFalse(answer.contains(word), "回答不应包含技术词：" + word + " -> " + answer);
        }
    }

    @Test
    void fallbackReportsRealStockOutOfStockAndUnknownWithoutFabrication() {
        stubHits(
                new BookHit("b1", "算法导论", "Cormen", 58.0, 12, "算法教材", 3),
                new BookHit("b2", "三体", "刘慈欣", 68.0, 0, "科幻小说", 3),
                new BookHit("b3", "穷查理宝典", "Munger", 88.0, null, "投资智慧", 3));

        ChatResponse response = service.chat("库存");
        assertEqualsFallback(response);
        assertTrue(response.answer().contains("库存 12"), "reports real stock number");
        assertTrue(response.answer().contains("缺货"), "0 reports out of stock");
        assertTrue(response.answer().contains("库存未知"), "null stock reports unknown");
        assertTrue(response.answer().contains("算法导论") && response.answer().contains("Cormen"));
        assertTrue(response.answer().contains("58.00"), "reports real price");
        assertFalse(response.answer().contains("当前数据库没有库存列"));
        assertTrue(response.recommendations().isEmpty(), "有命中时不附推荐冒充");
        verify(bookRepository, never()).findChatRecommendCandidates(any(Pageable.class));
    }

    @Test
    void fallbackForOutOfStockOnlySaysOutOfStock() {
        stubHits(new BookHit("b2", "三体", "刘慈欣", 68.0, 0, "", 3));
        ChatResponse response = service.chat("三体");
        assertEqualsFallback(response);
        assertTrue(response.answer().contains("缺货"));
        assertFalse(response.answer().contains("库存未知"));
    }

    @Test
    void fallbackForNullStockOnlySaysUnknown() {
        stubHits(new BookHit("b3", "穷查理宝典", "Munger", 88.0, null, "", 3));
        ChatResponse response = service.chat("穷查理宝典");
        assertEqualsFallback(response);
        assertTrue(response.answer().contains("库存未知"));
        assertFalse(response.answer().contains("缺货"));
    }

    @Test
    void fallbackAnswerIsFriendlyWithoutTechWordsAndQuotesFaqVerbatim() {
        when(searchService.search(anyString(), anyInt())).thenReturn(new KbSearchResponse(
                "运费", "找到 0 本相关图书、1 条常见问题。", List.of(),
                List.of(new FaqHit("运费怎么算？", "本店暂未维护固定运费标准，下单前可联系店主确认。", 3))));
        ChatResponse faqOnly = service.chat("运费");
        assertEquals("retrieval-fallback", faqOnly.mode());
        assertNoTechWords(faqOnly.answer());
        assertTrue(faqOnly.answer().contains("A：本店暂未维护固定运费标准，下单前可联系店主确认。"),
                "FAQ 答案原样引用不改写");
        assertTrue(faqOnly.answer().trim().endsWith(CLOSING));

        stubHits(new BookHit("b1", "算法导论", "Cormen", 58.0, 12, "算法教材", 3));
        ChatResponse bookHit = service.chat("算法导论");
        assertNoTechWords(bookHit.answer());
        assertTrue(bookHit.answer().trim().endsWith(CLOSING));
    }

    @Test
    void zeroHitReturnsRealRecommendationsSeparatelyWithoutMixingIntoBooks() {
        when(searchService.search(anyString(), anyInt())).thenReturn(
                new KbSearchResponse("不存在的书xyz", "没有找到", List.of(), List.of()));
        when(bookRepository.findChatRecommendCandidates(any(Pageable.class))).thenReturn(List.of(
                bookRow("b-1", "活着", "余华", 35.5, 20),
                bookRow("b-2", "三体", "刘慈欣", 68.0, 0),
                bookRow("b-3", "穷查理宝典", "Munger", 88.0, null)));

        ChatResponse response = service.chat("不存在的书xyz");
        assertEquals("retrieval-fallback", response.mode());
        assertTrue(response.books().isEmpty(), "零命中时 books 必须为空，不混入推荐冒充命中");
        assertTrue(response.faqs().isEmpty());
        assertEquals(3, response.recommendations().size());
        assertEquals("活着", response.recommendations().get(0).name());
        assertEquals(35.5, response.recommendations().get(0).price());
        assertEquals(20, response.recommendations().get(0).stock().intValue());
        assertEquals(0, response.recommendations().get(1).stock().intValue());
        assertNull(response.recommendations().get(2).stock());

        assertTrue(response.answer().contains("没找到"));
        assertTrue(response.answer().contains("活着") && response.answer().contains("余华"));
        assertTrue(response.answer().contains("库存 20") && response.answer().contains("缺货")
                && response.answer().contains("库存未知"));
        assertNoTechWords(response.answer());
        assertTrue(response.answer().trim().endsWith(CLOSING));

        ArgumentCaptor<Pageable> pageableCaptor = ArgumentCaptor.forClass(Pageable.class);
        verify(bookRepository).findChatRecommendCandidates(pageableCaptor.capture());
        assertEquals(3, pageableCaptor.getValue().getPageSize(), "数据库层只取至多 3 本");
    }

    @Test
    void zeroHitWithEmptyBookTableReturnsEmptyRecommendationsAndHonestAnswer() {
        when(searchService.search(anyString(), anyInt())).thenReturn(
                new KbSearchResponse("不存在的书xyz", "没有找到", List.of(), List.of()));
        when(bookRepository.findChatRecommendCandidates(any(Pageable.class))).thenReturn(List.of());

        ChatResponse response = service.chat("不存在的书xyz");
        assertEquals("retrieval-fallback", response.mode());
        assertTrue(response.books().isEmpty() && response.recommendations().isEmpty());
        assertTrue(response.answer().contains("没找到"));
        assertNoTechWords(response.answer());
    }

    private void assertEqualsFallback(ChatResponse response) {
        assertEquals("retrieval-fallback", response.mode());
        assertFalse(response.books().isEmpty());
        assertNoTechWords(response.answer());
    }
}
