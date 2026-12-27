package com.bookstore;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

import com.bookstore.dto.AiRequests.ChatResponse;
import com.bookstore.dto.KbSearchResponse;
import com.bookstore.dto.KbSearchResponse.BookHit;
import com.bookstore.service.AiChatService;
import com.bookstore.service.KnowledgeSearchService;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class AiChatServiceTest {
    @Mock private KnowledgeSearchService searchService;
    private AiChatService service;

    @BeforeEach
    void setUp() {
        service = new AiChatService(searchService, new ObjectMapper(), "",
                "https://example.invalid", "gpt-4o-mini", 1);
    }

    private void stubHits(BookHit... hits) {
        when(searchService.search(anyString(), anyInt())).thenReturn(
                new KbSearchResponse("库存", "找到 " + hits.length + " 本相关图书、0 条常见问题。",
                        List.of(hits), List.of()));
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
        assertTrue(response.answer().contains("库存未知"), "null reports unknown");
        assertFalse(response.answer().contains("当前数据库没有库存列"));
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

    private void assertEqualsFallback(ChatResponse response) {
        assertEquals("retrieval-fallback", response.mode());
        assertFalse(response.books().isEmpty());
    }
}
