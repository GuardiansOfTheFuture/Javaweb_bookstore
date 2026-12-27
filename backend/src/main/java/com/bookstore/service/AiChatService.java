package com.bookstore.service;

import com.bookstore.dto.AiRequests.ChatResponse;
import com.bookstore.dto.KbSearchResponse;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * Step-2 AI chat: retrieval-augmented generation with an honest no-key fallback.
 * The API key is read ONLY from BOOKSTORE_AI_API_KEY (via application.yml);
 * when absent or when the model fails, answers are assembled strictly from
 * knowledge-base retrieval results (live book rows + enabled faq rows).
 * No book/price/stock/shipping fact is invented.
 */
@Service
public class AiChatService {
    private static final Logger log = LoggerFactory.getLogger(AiChatService.class);
    private static final String SYSTEM_PROMPT = """
            你是「Javaweb_bookstore 网上书店」的客服荐书助手。
            只能依据用户提供的【知识库检索结果】回答，使用简洁友好的中文。
            严格禁止：编造书名、作者、价格、库存、运费、发货时效或退换货期限。
            库存来自 book.stock 字段且允许为 NULL：stock > 0 报实际数字「库存 N」，
            stock = 0 报「缺货」，stock = null 才报「库存未知，请联系店主确认」。
            必须逐本严格按检索结果中的 stock 字段作答，绝不推断或编造库存。
            如果检索结果为空，明确说没有找到，并建议换个书名、作者或关键词，不要臆测。
            """;

    private final KnowledgeSearchService searchService;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;
    private final String apiKey;
    private final String baseUrl;
    private final String model;
    private final Duration timeout;

    public AiChatService(
            KnowledgeSearchService searchService,
            ObjectMapper objectMapper,
            @Value("${bookstore.ai.api-key:}") String apiKey,
            @Value("${bookstore.ai.base-url:https://api.openai.com/v1}") String baseUrl,
            @Value("${bookstore.ai.model:gpt-4o-mini}") String model,
            @Value("${bookstore.ai.timeout-seconds:10}") long timeoutSeconds) {
        this.searchService = searchService;
        this.objectMapper = objectMapper;
        this.apiKey = apiKey == null ? "" : apiKey.trim();
        this.baseUrl = baseUrl == null ? "" : baseUrl.replaceAll("/+$", "");
        this.model = model;
        this.timeout = Duration.ofSeconds(Math.max(1, timeoutSeconds));
        this.httpClient = HttpClient.newBuilder().connectTimeout(timeout).build();
    }

    public ChatResponse chat(String message) {
        KbSearchResponse hits = searchService.search(message, 5);
        String fallback = buildFallback(hits);
        if (apiKey.isEmpty()) {
            return new ChatResponse(fallback, "retrieval-fallback",
                    hits.query(), hits.books(), hits.faqs());
        }
        try {
            String answer = callModel(hits);
            if (answer != null && !answer.isBlank()) {
                return new ChatResponse(answer.trim(), "rag",
                        hits.query(), hits.books(), hits.faqs());
            }
        } catch (Exception e) {
            log.warn("AI model call failed, falling back to knowledge-base results: {}", e.getMessage());
        }
        return new ChatResponse(fallback, "retrieval-fallback",
                hits.query(), hits.books(), hits.faqs());
    }

    private String callModel(KbSearchResponse hits) throws Exception {
        String grounding = objectMapper.writeValueAsString(
                Map.of("books", hits.books(), "faqs", hits.faqs(), "summary", hits.message()));
        String body = objectMapper.writeValueAsString(Map.of(
                "model", model,
                "temperature", 0.2,
                "messages", List.of(
                        Map.of("role", "system", "content", SYSTEM_PROMPT),
                        Map.of("role", "user", "content",
                                "用户问题：" + hits.query() + "\n\n【知识库检索结果】\n" + grounding))));

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(baseUrl + "/chat/completions"))
                .timeout(timeout)
                .header("Authorization", "Bearer " + apiKey)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();
        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            return null;
        }
        JsonNode root = objectMapper.readTree(response.body());
        return root.path("choices").path(0).path("message").path("content").asText(null);
    }

    /** Human-readable answer built exclusively from retrieval hits. */
    private String buildFallback(KbSearchResponse hits) {
        if (hits.books().isEmpty() && hits.faqs().isEmpty()) {
            return "我没有在书店知识库里找到和「" + hits.query() + "」相关的内容，"
                    + "不会凭空编造书名、价格或库存。可以换个书名、作者或关键词再试试。";
        }
        List<String> lines = new ArrayList<>();
        lines.add("根据书店知识库检索结果：");
        if (!hits.books().isEmpty()) {
            lines.add("相关图书：");
            for (KbSearchResponse.BookHit b : hits.books()) {
                lines.add("- 《" + b.name() + "》" + b.author() + " · ¥" + b.price()
                        + " · " + stockText(b.stock())
                        + (b.description() == null || b.description().isBlank()
                                ? "" : " · " + b.description()));
            }
        }
        if (!hits.faqs().isEmpty()) {
            lines.add("常见问题：");
            for (KbSearchResponse.FaqHit f : hits.faqs()) {
                lines.add("Q：" + f.question() + "\nA：" + f.answer());
            }
        }
        lines.add("（当前为知识库检索兜底回答，未调用大模型；库存未维护（null）时恒为未知，不编造。）");
        return String.join("\n", lines);
    }

    /** 有库存报实际数字，0 报缺货，只有 null 才报未知。 */
    private String stockText(Integer stock) {
        if (stock == null) {
            return "库存未知";
        }
        return stock == 0 ? "缺货" : "库存 " + stock;
    }
}
