package com.bookstore.service;

import com.bookstore.domain.BookEntity;
import com.bookstore.dto.AiRequests.ChatResponse;
import com.bookstore.dto.KbSearchResponse;
import com.bookstore.repository.BookRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

/**
 * AI chat grounded strictly in this bookstore's own knowledge base
 * (live book rows + enabled faq rows). Default provider is Aliyun MaaS
 * (OpenAI-compatible): primary model deepseek-v4.1-flash, fallback
 * deepseek-v4.1-flash-1214 when the primary errors or returns blank. Requests
 * carry a configurable reasoning_effort (default "minimal", the lowest thinking
 * level). The key is read ONLY from ALI-KEY / ALI_KEY / BOOKSTORE_AI_API_KEY
 * (via application.yml) and defaults to empty:
 * with no key the service NEVER makes any external model request and answers
 * directly from knowledge-base retrieval results. On zero hits it says so
 * honestly and attaches up to 3 real in-store books as separate recommendations
 * (never mixed into books to impersonate hits). No price/stock/shipping fact is invented.
 */
@Service
public class AiChatService {
    private static final Logger log = LoggerFactory.getLogger(AiChatService.class);
    private static final int RECOMMENDATION_LIMIT = 3;
    private static final String CLOSING_LINE = "以上来自本店书目与常见问题，价格和库存以图书页面为准。";
    private static final String SYSTEM_PROMPT = """
            你是「Javaweb_bookstore 网上书店」的荐书助手，只依据本店知识库回答。
            只能依据用户提供的【知识库检索结果】（本店真实书目与常见问题）回答，使用简洁友好的中文。
            严格禁止：编造书名、作者、价格、库存、运费、发货时效或退换货期限；不要提及模型、Key 或技术实现。
            库存来自 book.stock 字段且允许为 NULL：stock > 0 报实际数字「库存 N」，
            stock = 0 报「缺货」，stock 为空才报「库存未知」。必须逐本严格按检索结果中的 stock 字段作答。
            常见问题答案请按原文意思如实说明，不要自行编造运费或退换期限。
            检索结果中的 previews 是本店公开试读章节命中（只含全书试读总字数前 10% 上限内的内容），
            有相关试读命中时可提示读者到该书详情页「可免费试读前10%」，不得编造或声称能预览上限外正文。
            如果检索结果为空，明确说没找到，并建议换个书名、作者或关键词，不要臆测。
            """;

    private final KnowledgeSearchService searchService;
    private final BookRepository bookRepository;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;
    private final String apiKey;
    private final String baseUrl;
    private final String model;
    private final String fallbackModel;
    private final String reasoningEffort;
    private final Duration timeout;

    @Autowired
    public AiChatService(
            KnowledgeSearchService searchService,
            BookRepository bookRepository,
            ObjectMapper objectMapper,
            @Value("${bookstore.ai.api-key:}") String apiKey,
            @Value("${bookstore.ai.base-url:https://ws-02w9ry89tsm6g0t7.cn-beijing.maas.aliyuncs.com/compatible-mode/v1}") String baseUrl,
            @Value("${bookstore.ai.model:deepseek-v4.1-flash}") String model,
            @Value("${bookstore.ai.fallback-model:deepseek-v4.1-flash-1214}") String fallbackModel,
            @Value("${bookstore.ai.reasoning-effort:minimal}") String reasoningEffort,
            @Value("${bookstore.ai.timeout-seconds:10}") long timeoutSeconds) {
        this(searchService, bookRepository, objectMapper, apiKey, baseUrl, model, fallbackModel,
                reasoningEffort, timeoutSeconds, null);
    }

    /** Test constructor with an injected (mock) HttpClient — no real network. */
    AiChatService(KnowledgeSearchService searchService, BookRepository bookRepository,
                  ObjectMapper objectMapper, String apiKey, String baseUrl, String model,
                  String fallbackModel, String reasoningEffort, long timeoutSeconds, HttpClient httpClient) {
        this.searchService = searchService;
        this.bookRepository = bookRepository;
        this.objectMapper = objectMapper;
        this.apiKey = apiKey == null ? "" : apiKey.trim();
        this.baseUrl = baseUrl == null ? "" : baseUrl.replaceAll("/+$", "");
        this.model = model;
        this.fallbackModel = fallbackModel == null ? "" : fallbackModel.trim();
        this.reasoningEffort = reasoningEffort == null || reasoningEffort.isBlank()
                ? "minimal" : reasoningEffort.trim();
        this.timeout = Duration.ofSeconds(Math.max(1, timeoutSeconds));
        this.httpClient = httpClient != null ? httpClient
                : HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).connectTimeout(this.timeout).build();
    }

    /** Compatibility test constructor using the default lowest reasoning effort. */
    AiChatService(KnowledgeSearchService searchService, BookRepository bookRepository,
                  ObjectMapper objectMapper, String apiKey, String baseUrl, String model,
                  String fallbackModel, long timeoutSeconds, HttpClient httpClient) {
        this(searchService, bookRepository, objectMapper, apiKey, baseUrl, model, fallbackModel,
                "minimal", timeoutSeconds, httpClient);
    }

    /** Compatibility constructor (no fallback model) for existing tests. */
    public AiChatService(KnowledgeSearchService searchService, BookRepository bookRepository,
                         ObjectMapper objectMapper, String apiKey, String baseUrl, String model,
                         long timeoutSeconds) {
        this(searchService, bookRepository, objectMapper, apiKey, baseUrl, model, "",
                "minimal", timeoutSeconds, null);
    }

    public ChatResponse chat(String message) {
        KbSearchResponse hits = searchService.search(message, 5);
        List<KbSearchResponse.PreviewHit> previews = hits.previews() == null ? List.of() : hits.previews();
        boolean zeroHit = hits.books().isEmpty() && hits.faqs().isEmpty() && previews.isEmpty();
        List<KbSearchResponse.BookHit> recommendations = zeroHit ? loadRecommendations() : List.of();
        String fallback = buildFallback(hits, recommendations);
        if (apiKey.isEmpty()) {
            // 无 Key（默认）：绝不发起任何外部模型请求，直接返回本店知识库检索结果。
            return new ChatResponse(fallback, "retrieval-fallback",
                    hits.query(), hits.books(), hits.faqs(), recommendations, previews);
        }
        for (String candidate : candidateModels()) {
            try {
                String answer = callModel(hits, candidate);
                if (answer != null && !answer.isBlank()) {
                    return new ChatResponse(answer.trim(), "rag",
                            hits.query(), hits.books(), hits.faqs(), recommendations, previews);
                }
                log.warn("AI model {} returned no answer, trying next", candidate);
            } catch (Exception e) {
                log.warn("AI model {} call failed, trying next: {}", candidate, e.getMessage());
            }
        }
        return new ChatResponse(fallback, "retrieval-fallback",
                hits.query(), hits.books(), hits.faqs(), recommendations, previews);
    }

    /** 从 book 表取真实行：有库存优先、按 id 升序取至多 3 本；查询异常时降级为空推荐而不拖垮对话。 */
    private List<KbSearchResponse.BookHit> loadRecommendations() {
        try {
            List<KbSearchResponse.BookHit> rows = new ArrayList<>();
            for (BookEntity book : bookRepository.findChatRecommendCandidates(PageRequest.of(0, RECOMMENDATION_LIMIT))) {
                rows.add(new KbSearchResponse.BookHit(
                        book.getId(), book.getName(), book.getAuthor(), book.getPrice(),
                        book.getStock(), snippet(book.getDescription()), 0));
            }
            return rows;
        } catch (Exception e) {
            log.warn("Failed to load chat recommendations: {}", e.getMessage());
            return List.of();
        }
    }

    private String snippet(String description) {
        if (description == null) return "";
        String trimmed = description.trim();
        return trimmed.length() <= 80 ? trimmed : trimmed.substring(0, 80) + "…";
    }

    private List<String> candidateModels() {
        List<String> models = new ArrayList<>();
        if (model != null && !model.isBlank()) models.add(model.trim());
        if (!fallbackModel.isBlank() && !models.contains(fallbackModel)) models.add(fallbackModel);
        return models;
    }

    private String callModel(KbSearchResponse hits, String modelName) throws Exception {
        List<KbSearchResponse.PreviewHit> previews = hits.previews() == null ? List.of() : hits.previews();
        String grounding = objectMapper.writeValueAsString(
                Map.of("books", hits.books(), "faqs", hits.faqs(),
                        "previews", previews, "summary", hits.message()));
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("model", modelName);
        payload.put("temperature", 0.2);
        payload.put("messages", List.of(
                Map.of("role", "system", "content", SYSTEM_PROMPT),
                Map.of("role", "user", "content",
                        "用户问题：" + hits.query() + "\n\n【知识库检索结果】\n" + grounding)));
        payload.put("reasoning_effort", reasoningEffort);
        String body = objectMapper.writeValueAsString(payload);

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

    /** 完全由本店检索结果组装的人话回答：逐本报真实书名/作者/价格/库存，FAQ 原样引用，不含技术词。 */
    private String buildFallback(KbSearchResponse hits, List<KbSearchResponse.BookHit> recommendations) {
        List<KbSearchResponse.PreviewHit> previews = hits.previews() == null ? List.of() : hits.previews();
        List<String> lines = new ArrayList<>();
        if (hits.books().isEmpty() && hits.faqs().isEmpty() && previews.isEmpty()) {
            lines.add("抱歉，这次在店里暂时没找到和「" + hits.query() + "」相关的书或常见问题，不能凭空编书名和价格。");
            if (!recommendations.isEmpty()) {
                lines.add("可以换个书名、作者或关键词再问我；也可以先看看下面几本店里正在卖的书：");
                appendBookLines(lines, recommendations);
            } else {
                lines.add("可以换个书名、作者或关键词再试试。");
            }
            lines.add(CLOSING_LINE);
            return String.join("\n", lines);
        }
        lines.add("在店里帮你查到这些相关内容：");
        if (!hits.books().isEmpty()) {
            lines.add("相关图书：");
            appendBookLines(lines, hits.books());
        }
        if (!hits.faqs().isEmpty()) {
            lines.add("常见问题：");
            for (KbSearchResponse.FaqHit f : hits.faqs()) {
                lines.add("Q：" + f.question() + "\nA：" + f.answer());
            }
        }
        if (!previews.isEmpty()) {
            lines.add("相关试读章节：");
            for (KbSearchResponse.PreviewHit p : previews) {
                String line = "- 《" + p.bookName() + "》第 " + p.chapterNo() + " 章「" + p.chapterTitle()
                        + "」可免费试读前10%，到该书详情页点击「试读」即可阅读。";
                lines.add(line);
            }
        }
        lines.add(CLOSING_LINE);
        return String.join("\n", lines);
    }

    private void appendBookLines(List<String> lines, List<KbSearchResponse.BookHit> books) {
        for (KbSearchResponse.BookHit b : books) {
            StringBuilder line = new StringBuilder("- 《").append(b.name()).append("》")
                    .append("作者：").append(b.author())
                    .append(" · 价格 ¥").append(String.format(Locale.ROOT, "%.2f", b.price()))
                    .append(" · ").append(stockText(b.stock()));
            if (b.description() != null && !b.description().isBlank()) {
                line.append(" · ").append(b.description());
            }
            lines.add(line.toString());
        }
    }

    /** 有库存报实际数字，0 报缺货，只有库存字段为空才报未知。 */
    private String stockText(Integer stock) {
        if (stock == null) {
            return "库存未知";
        }
        return stock == 0 ? "缺货" : "库存 " + stock;
    }
}
