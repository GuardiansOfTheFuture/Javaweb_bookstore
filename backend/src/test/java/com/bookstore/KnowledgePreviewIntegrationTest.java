package com.bookstore;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.bookstore.repository.AuthSessionRepository;
import com.bookstore.repository.BookPreviewChapterRepository;
import com.bookstore.repository.BookRepository;
import com.bookstore.repository.UserRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/** 知识库纳入试读后的端到端验证：命中标题/上限内正文、不外泄上限外词、AI 提示试读、概览真实聚合与鉴权。 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
class KnowledgePreviewIntegrationTest {
    private static final String LOCKED_SECRET = "星轨密钥九十九号";
    private static final String SAFE_KEYWORD = "齿轮钟摆导读";

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper mapper;
    @Autowired private BookRepository bookRepository;
    @Autowired private BookPreviewChapterRepository previewRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private AuthSessionRepository sessionRepository;

    private final List<String> createdBookIds = new ArrayList<>();
    private final List<String> createdUserIds = new ArrayList<>();

    @AfterEach
    void tearDown() {
        createdBookIds.forEach(id -> previewRepository.findByBook_IdOrderByChapterNoAscIdAsc(id)
                .forEach(previewRepository::delete));
        createdBookIds.forEach(id -> bookRepository.findById(id).ifPresent(bookRepository::delete));
        createdBookIds.clear();
        sessionRepository.findAll().stream()
                .filter(s -> createdUserIds.contains(s.getUserId()))
                .forEach(sessionRepository::delete);
        createdUserIds.forEach(id -> userRepository.findById(id).ifPresent(userRepository::delete));
        createdUserIds.clear();
    }

    private JsonNode data(MvcResult result) throws Exception {
        return mapper.readTree(result.getResponse().getContentAsString()).path("data");
    }

    private String login(String username, String password) throws Exception {
        MvcResult res = mvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "username", username, "password", password))))
                .andExpect(status().isOk())
                .andReturn();
        return "Bearer " + data(res).path("token").asText();
    }

    private String registerNonAdmin() throws Exception {
        String username = "kb-user-" + UUID.randomUUID().toString().substring(0, 8);
        MvcResult res = mvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "username", username, "password", "secret123",
                                "phone", "010-44444444", "cellphone", "13900000005",
                                "email", "kb-user@example.com", "address", "演示地址 7 号"))))
                .andExpect(status().isOk())
                .andReturn();
        createdUserIds.add(data(res).path("user").path("id").asText());
        return "Bearer " + data(res).path("token").asText();
    }

    private String seedBookWithLeakyTrap() throws Exception {
        String admin = login("demo", "demo123456");
        Map<String, Object> payload = new HashMap<>();
        payload.put("name", "试读检索验证书" + UUID.randomUUID().toString().substring(0, 8));
        payload.put("author", "试读检索作者");
        payload.put("price", 39.9);
        payload.put("categoryId", "demo-cat-lit");
        payload.put("stock", 4);
        String bookId = data(mvc.perform(post("/api/admin/books")
                        .header("Authorization", admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(payload)))
                .andExpect(status().isOk()).andReturn()).path("id").asText();
        createdBookIds.add(bookId);

        // ch1 短且含 SAFE_KEYWORD（完整落入 10% 上限内可读）；ch2 跨界截断，LOCKED_SECRET 深藏于其后半锁定区。
        String ch1 = "【演示试读】" + SAFE_KEYWORD + "：本章导读帮助读者了解全书主线与阅读顺序。";
        String ch2 = "第2章安全开头导读，".repeat(30) + LOCKED_SECRET + "只在购买后正文出现的暗号。";
        String ch3 = "第3章独立标题口令青铜罗盘导读。" + "藏".repeat(200);

        for (int i = 1; i <= 3; i++) {
            Map<String, Object> body = new HashMap<>();
            body.put("chapterNo", i);
            body.put("title", i == 3 ? "第3章 青铜罗盘导读" : "第" + i + "章 导读试读");
            body.put("content", i == 1 ? ch1 : (i == 2 ? ch2 : ch3));
            mvc.perform(post("/api/admin/books/" + bookId + "/preview-chapters")
                            .header("Authorization", admin)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(mapper.writeValueAsString(body)))
                    .andExpect(status().isOk());
        }
        return bookId;
    }

    @Test
    void kbSearchMatchesPreviewTitleAndSafeContentButNeverLeaksLockedContent() throws Exception {
        String bookId = seedBookWithLeakyTrap();

        // 先确认公开试读接口里确实没有泄露暗号（测试前置自检）
        String previewRaw = mvc.perform(get("/api/books/" + bookId + "/preview"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertFalse(previewRaw.contains(LOCKED_SECRET), "前置确认暗号确实位于 10% 上限之外");

        // 1) 上限内正文关键词命中试读：source="preview"，带书名、章名与 previewPercent=10
        MvcResult safeRes = mvc.perform(get("/api/kb/search").param("q", SAFE_KEYWORD).param("limit", "10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.previews").isArray())
                .andExpect(jsonPath("$.data.previews[0].source").value("preview"))
                .andExpect(jsonPath("$.data.previews[0].previewPercent").value(10))
                .andReturn();
        JsonNode previews = data(safeRes).path("previews");
        assertTrue(previews.size() > 0);
        boolean foundOurBook = false;
        for (JsonNode p : previews) {
            assertEquals("preview", p.path("source").asText());
            assertFalse(p.path("snippet").asText().contains(LOCKED_SECRET));
            if (p.path("bookId").asText().equals(bookId)) {
                foundOurBook = true;
                assertTrue(p.path("bookName").asText().contains("试读检索验证书"));
                assertTrue(p.path("snippet").asText().contains(SAFE_KEYWORD));
            }
        }
        assertTrue(foundOurBook, "上限内正文关键词应命中对应图书的试读章节");
        assertTrue(data(safeRes).path("message").asText().contains("可免费试读前10%"));

        // 2) 只出现在上限外锁定正文里的暗号：候选预筛虽圈出该书，但打分与摘要只看截断后正文，绝不命中也不泄露
        String secretRaw = mvc.perform(get("/api/kb/search").param("q", LOCKED_SECRET))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        // 注：data.query 与零结果 message 会回显用户输入的检索词本身（正常搜索词回显，非正文泄露）；
        // 这里校验 books/faqs/previews 三类命中载荷中绝不包含上限外暗号。
        JsonNode secretData = mapper.readTree(secretRaw).path("data");
        assertFalse(secretData.path("previews").toString().contains(LOCKED_SECRET), "previews 载荷绝不包含上限外暗号");
        assertFalse(secretData.path("books").toString().contains(LOCKED_SECRET), "books 载荷绝不包含上限外暗号");
        assertFalse(secretData.path("faqs").toString().contains(LOCKED_SECRET), "faqs 载荷绝不包含上限外暗号");
        assertEquals(0, secretData.path("previews").size());
        assertEquals(0, secretData.path("books").size());
        assertEquals(0, secretData.path("faqs").size());

        // 3) 锁定章的目录标题可命中，但 snippet 必须为空串（不拿锁定章首字冒充试读）
        MvcResult titleRes = mvc.perform(get("/api/kb/search").param("q", "青铜罗盘"))
                .andExpect(status().isOk())
                .andReturn();
        boolean foundLockedTitleHit = false;
        for (JsonNode p : data(titleRes).path("previews")) {
            if (p.path("bookId").asText().equals(bookId)) {
                foundLockedTitleHit = true;
                assertTrue(p.path("chapterTitle").asText().contains("青铜罗盘"));
                assertEquals("", p.path("snippet").asText(), "锁定章仅标题命中时 snippet 必须为空，不外泄正文");
            }
        }
        assertTrue(foundLockedTitleHit, "公开目录标题应可命中试读");

        // 4) AI 默认无 Key 知识库模式：提示「可免费试读前10%」，previews 字段结构化返回
        MvcResult aiRes = mvc.perform(post("/api/ai/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("message", SAFE_KEYWORD))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.previews").isArray())
                .andReturn();
        JsonNode ai = data(aiRes);
        assertTrue(ai.path("previews").size() > 0);
        assertTrue(ai.path("answer").asText().contains("可免费试读前10%"));
        assertEquals("retrieval-fallback", ai.path("mode").asText());
        assertTrue(ai.path("recommendations").isEmpty(), "有试读命中时不当作零命中塞推荐");

        // 零结果查询不会因为试读误报成非零
        mvc.perform(post("/api/ai/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("message", "完全不存在的主题词zz987"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.previews").isEmpty());
    }

    @Test
    void knowledgeOverviewRequiresAdminAndAggregatesRealCounts() throws Exception {
        mvc.perform(get("/api/admin/knowledge/overview")).andExpect(status().isUnauthorized());
        String userToken = registerNonAdmin();
        mvc.perform(get("/api/admin/knowledge/overview").header("Authorization", userToken))
                .andExpect(status().isForbidden());

        String admin = login("demo", "demo123456");
        long beforeChapters = previewRepository.count();
        long beforeCovered = previewRepository.countDistinctBookIds();
        String beforeBookId = seedBookWithLeakyTrap();
        assertEquals(beforeChapters + 3, previewRepository.count());
        assertEquals(beforeCovered + 1, previewRepository.countDistinctBookIds());

        MvcResult res = mvc.perform(get("/api/admin/knowledge/overview")
                        .header("Authorization", admin))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode data = data(res);
        assertEquals(bookRepository.count(), data.path("bookCount").asLong());
        assertEquals(previewRepository.count(), data.path("previewChapterCount").asLong());
        assertEquals(previewRepository.countDistinctBookIds(), data.path("previewCoveredBookCount").asLong());
        assertTrue(data.path("categoryCount").asLong() >= 4);
        assertTrue(data.path("faqCount").asLong() >= 8);
        assertTrue(data.path("previewChapterCount").asLong() >= 48 + 3);
        assertTrue(data.path("previewCoveredBookCount").asLong() >= 13);
        assertEquals(30, data.path("zeroResultWindowDays").asInt());
        assertTrue(data.path("zeroResultKeywordCount").asLong() >= 0);
        assertTrue(data.path("zeroResultKeywords").isArray());
        assertTrue(beforeBookId.length() > 0);
    }

    @Test
    void naturalLanguagePreviewAndRefundQueriesHitKbAndAiWithoutLeaking() throws Exception {
        String leakyBookId = seedBookWithLeakyTrap();

        // 1) 「三体可以试读吗」同时命中书目含三体、previews 非空、faqs 含试读 FAQ。
        MvcResult sanTiRes = mvc.perform(get("/api/kb/search")
                        .param("q", "三体可以试读吗").param("limit", "5"))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode sanTi = data(sanTiRes);
        boolean hasSanTiBook = false;
        for (JsonNode b : sanTi.path("books")) {
            if (b.path("name").asText().contains("三体")) hasSanTiBook = true;
        }
        assertTrue(hasSanTiBook, "应命中《三体》书目：" + sanTi.path("books"));
        assertTrue(sanTi.path("previews").size() > 0, "previews 应非空");
        assertTrue(sanTi.path("previews").get(0).path("bookName").asText().contains("三体"),
                "试读首条应是指定书《三体》，不被通用意图词刷屏：" + sanTi.path("previews"));
        for (JsonNode p : sanTi.path("previews")) {
            assertTrue(p.path("bookName").asText().contains("三体"),
                    "已有专有词命中时不应混入仅靠意图词召回的无关书试读：" + p);
        }
        assertTrue(hasPreviewFaq(sanTi.path("faqs")), "faqs 应含试读 FAQ");
        assertFalse(sanTiRes.getResponse().getContentAsString().contains(LOCKED_SECRET));

        // 2) 「可以试读吗」命中试读 FAQ 且不是零结果提示。
        JsonNode canPreview = data(mvc.perform(get("/api/kb/search").param("q", "可以试读吗"))
                .andExpect(status().isOk()).andReturn());
        assertTrue(hasPreviewFaq(canPreview.path("faqs")));
        assertFalse(canPreview.path("message").asText().contains("没有找到"));

        // 3) AI 无 Key 模式：「三体能试看吗」给出真实书目与试读引导（可免费试读前10%），不泄露锁定暗号。
        MvcResult aiRes = mvc.perform(post("/api/ai/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("message", "三体能试看吗"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.mode").value("retrieval-fallback"))
                .andReturn();
        JsonNode ai = data(aiRes);
        assertTrue(ai.path("answer").asText().contains("《三体》"));
        assertTrue(ai.path("answer").asText().contains("缺货"), "三体真实库存为 0，应如实报缺货");
        assertTrue(ai.path("answer").asText().contains("可免费试读前10%")
                && ai.path("answer").asText().contains("试读"), "回答应含试读引导：" + ai.path("answer"));
        assertTrue(ai.path("previews").size() > 0);
        assertFalse(aiRes.getResponse().getContentAsString().contains(LOCKED_SECRET));

        // 4) 「请问怎么退货」命中既有退换 FAQ，不编造固定退换期限。
        JsonNode refund = data(mvc.perform(get("/api/kb/search").param("q", "请问怎么退货"))
                .andExpect(status().isOk()).andReturn());
        boolean foundReturnFaq = false;
        for (JsonNode f : refund.path("faqs")) {
            if (f.path("question").asText().contains("退货")
                    && f.path("answer").asText().contains("暂未在知识库里维护固定的退换期限")) {
                foundReturnFaq = true;
            }
        }
        assertTrue(foundReturnFaq, "请问怎么退货应命中退换 FAQ");

        // 5) 无意义查询仍零结果，人话提示逐字不变。
        JsonNode nonsense = data(mvc.perform(get("/api/kb/search").param("q", "zzzz不存在的词qqqq"))
                .andExpect(status().isOk()).andReturn());
        assertEquals(0, nonsense.path("books").size());
        assertEquals(0, nonsense.path("faqs").size());
        assertEquals(0, nonsense.path("previews").size());
        assertEquals("没有找到和「zzzz不存在的词qqqq」相关的内容，可以换个书名、作者或关键词再试试。",
                nonsense.path("message").asText());

        // 6) 「试读」意图查询的 snippet 只来自上限内正文/公开标题：青铜罗盘锁定章标题命中时 snippet 仍为空。
        JsonNode intentPreviews = data(mvc.perform(get("/api/kb/search")
                        .param("q", "青铜罗盘可以试看吗").param("limit", "20"))
                .andExpect(status().isOk()).andReturn()).path("previews");
        assertTrue(intentPreviews.size() > 0);
        boolean foundLockedTitle = false;
        for (JsonNode p : intentPreviews) {
            assertFalse(p.path("snippet").asText().contains(LOCKED_SECRET), "试读意图查询不得泄露上限外正文");
            if (p.path("bookId").asText().equals(leakyBookId)
                    && p.path("chapterTitle").asText().contains("青铜罗盘")) {
                foundLockedTitle = true;
                assertEquals("", p.path("snippet").asText());
            }
        }
        assertTrue(foundLockedTitle, "应命中自建书的锁定章公开目录标题");
    }

    private boolean hasPreviewFaq(JsonNode faqs) {
        for (JsonNode f : faqs) {
            if ("可以试读吗？怎么试读？".equals(f.path("question").asText())) {
                return true;
            }
        }
        return false;
    }
}
