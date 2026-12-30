package com.bookstore.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.bookstore.domain.BookEntity;
import com.bookstore.dto.AiRequests.ChatResponse;
import com.bookstore.dto.KbSearchResponse;
import com.bookstore.dto.KbSearchResponse.BookHit;
import com.bookstore.repository.BookRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Flow;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;

/**
 * 阿里云百炼 DeepSeek 接入 mock 联调（注入假 HttpClient，不打真实服务、不走网络）：
 * 主模型 deepseek-v4.1-flash 失败自动降级 deepseek-v4.1-flash-1214；
 * 对话请求必须带最低思考档位 reasoning_effort=minimal；
 * Embedding qwen3.7-text-embedding-flash 语义召回补充；无 Key 不发请求。
 * 真实接口已验证连通，本测试固定请求契约，不证明线上持续可用。
 */
class AliyunDeepSeekMockTest {
    private static final String BASE = "https://ws-02w9ry89tsm6g0t7.cn-beijing.maas.aliyuncs.com/compatible-mode/v1";
    private static final String PRIMARY_MODEL = "deepseek-v4.1-flash";
    private static final String FALLBACK_MODEL = "deepseek-v4.1-flash-1214";
    private static final String EMBEDDING_MODEL = "qwen3.7-text-embedding-flash";
    private final ObjectMapper mapper = new ObjectMapper();
    private final List<JsonNode> chatRequests = new CopyOnWriteArrayList<>();
    private final List<String> authHeaders = new CopyOnWriteArrayList<>();
    private volatile boolean primaryFails;

    @SuppressWarnings("unchecked")
    private HttpClient mockHttp() throws Exception {
        HttpClient http = mock(HttpClient.class);
        when(http.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenAnswer(invocation -> {
            HttpRequest request = invocation.getArgument(0);
            authHeaders.add(request.headers().firstValue("Authorization").orElse(""));
            JsonNode body = mapper.readTree(readBody(request));
            HttpResponse<String> response = mock(HttpResponse.class);
            if (request.uri().getPath().endsWith("/chat/completions")) {
                chatRequests.add(body);
                if (primaryFails && body.path("model").asText().equals(PRIMARY_MODEL)) {
                    when(response.statusCode()).thenReturn(500);
                    when(response.body()).thenReturn("{\"error\":\"mock primary down\"}");
                } else {
                    when(response.statusCode()).thenReturn(200);
                    when(response.body()).thenReturn(
                            "{\"choices\":[{\"message\":{\"content\":\"《三体》价格 ¥68.00，缺货。\"}}]}");
                }
            } else if (request.uri().getPath().endsWith("/embeddings")) {
                assertEquals(EMBEDDING_MODEL, body.path("model").asText());
                StringBuilder data = new StringBuilder();
                int i = 0;
                for (JsonNode input : body.path("input")) {
                    String text = input.asText();
                    boolean aligned = text.contains("宇宙") || text.contains("星际");
                    if (i > 0) data.append(',');
                    data.append("{\"index\":").append(i).append(",\"embedding\":")
                            .append(aligned ? "[1.0,0.0]" : "[0.0,1.0]").append('}');
                    i++;
                }
                when(response.statusCode()).thenReturn(200);
                when(response.body()).thenReturn("{\"data\":[" + data + "]}");
            } else {
                when(response.statusCode()).thenReturn(404);
                when(response.body()).thenReturn("{}");
            }
            return response;
        });
        return http;
    }

    private String readBody(HttpRequest request) throws Exception {
        StringBuilder sb = new StringBuilder();
        request.bodyPublisher().orElseThrow().subscribe(new Flow.Subscriber<>() {
            @Override public void onSubscribe(Flow.Subscription subscription) { subscription.request(Long.MAX_VALUE); }
            @Override public void onNext(ByteBuffer item) { sb.append(StandardCharsets.UTF_8.decode(item)); }
            @Override public void onError(Throwable throwable) { }
            @Override public void onComplete() { }
        });
        return sb.toString();
    }

    private AiChatService chatService(String token) throws Exception {
        KnowledgeSearchService search = mock(KnowledgeSearchService.class);
        when(search.search(any(), anyInt())).thenReturn(new KbSearchResponse(
                "三体多少钱", "找到 1 本相关图书、0 条常见问题。",
                List.of(new BookHit("b2", "三体", "刘慈欣", 68.0, 0, "科幻小说", 3)), List.of()));
        return new AiChatService(search, mock(BookRepository.class), mapper, token, BASE,
                PRIMARY_MODEL, FALLBACK_MODEL, "minimal", 5, mockHttp());
    }

    @Test
    void primaryDeepSeekFlashAnswersWithGroundingBearerTokenAndLowestEffort() throws Exception {
        ChatResponse response = chatService("mock-token").chat("三体多少钱");
        assertEquals("rag", response.mode());
        assertTrue(response.answer().contains("68.00"));
        assertEquals(1, chatRequests.size());
        assertEquals(PRIMARY_MODEL, chatRequests.get(0).path("model").asText());
        assertEquals("minimal", chatRequests.get(0).path("reasoning_effort").asText());
        assertEquals("Bearer mock-token", authHeaders.get(0));
        String userContent = chatRequests.get(0).path("messages").get(1).path("content").asText();
        assertTrue(userContent.contains("三体") && userContent.contains("68"), "grounding 带真实书目价格");
    }

    @Test
    void primaryFailureDegradesToSnapshotModel() throws Exception {
        primaryFails = true;
        ChatResponse response = chatService("mock-token").chat("三体多少钱");
        assertEquals("rag", response.mode());
        assertEquals(2, chatRequests.size());
        assertEquals(PRIMARY_MODEL, chatRequests.get(0).path("model").asText());
        assertEquals(FALLBACK_MODEL, chatRequests.get(1).path("model").asText());
        assertEquals("minimal", chatRequests.get(0).path("reasoning_effort").asText());
        assertEquals("minimal", chatRequests.get(1).path("reasoning_effort").asText());
    }

    @Test
    void noTokenNeverCallsExternalAndFallsBackToKnowledgeBase() throws Exception {
        ChatResponse response = chatService("").chat("三体多少钱");
        assertEquals("retrieval-fallback", response.mode());
        assertTrue(response.answer().contains("三体") && response.answer().contains("缺货"));
        assertTrue(chatRequests.isEmpty(), "无 Key 绝不发外部请求");
        EmbeddingClient embedding = new EmbeddingClient(mapper, "", BASE,
                EMBEDDING_MODEL, true, 5, mockHttp());
        assertFalse(embedding.enabled());
        assertTrue(embedding.embed(List.of("宇宙")).isEmpty());
        assertTrue(authHeaders.isEmpty(), "无 Key 时 Embedding 也不发请求");
    }

    @Test
    void embeddingSemanticRecallSupplementsKeywordSearch() throws Exception {
        BookEntity aligned = book("b1", "星际远航", "作者甲", 50.0, 5, "飞向深空");
        BookEntity orthogonal = book("b2", "家常菜谱", "作者乙", 30.0, 9, "厨房日常");
        BookRepository books = mock(BookRepository.class);
        when(books.findAll(any(Specification.class), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of()));
        when(books.findAll(any(Pageable.class))).thenReturn(new PageImpl<>(List.of(aligned, orthogonal)));
        KnowledgeBase kb = mock(KnowledgeBase.class);
        when(kb.searchFaqs(anyList(), anyInt())).thenReturn(List.of());
        when(kb.allFaqs()).thenReturn(List.of());
        EmbeddingClient embedding = new EmbeddingClient(mapper, "mock-token", BASE,
                EMBEDDING_MODEL, true, 5, mockHttp());
        KnowledgeSearchService search = new KnowledgeSearchService(books, kb, null, embedding);

        KbSearchResponse result = search.search("想看宇宙题材", 5);
        assertEquals(1, result.books().size(), "只有语义同向的书被召回，正交书不混入");
        assertEquals("星际远航", result.books().get(0).name());
        assertEquals(50.0, result.books().get(0).price());
        assertEquals(5, result.books().get(0).stock());
    }

    private BookEntity book(String id, String name, String author, double price, Integer stock, String desc) {
        BookEntity b = new BookEntity();
        b.setId(id);
        b.setName(name);
        b.setAuthor(author);
        b.setPrice(price);
        b.setStock(stock);
        b.setDescription(desc);
        return b;
    }
}
