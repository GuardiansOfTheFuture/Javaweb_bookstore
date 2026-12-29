package com.bookstore;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.bookstore.domain.AdminAuditLogEntity;
import com.bookstore.repository.AdminAuditLogRepository;
import com.bookstore.repository.AuthSessionRepository;
import com.bookstore.repository.BookRepository;
import com.bookstore.repository.BookPreviewChapterRepository;
import com.bookstore.repository.UserRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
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

/** Real H2 + MockMvc checks for public 10% preview and admin preview CRUD / audit / auth. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
class BookPreviewApiTest {
    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper mapper;
    @Autowired private AdminAuditLogRepository auditRepository;
    @Autowired private BookRepository bookRepository;
    @Autowired private BookPreviewChapterRepository previewRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private AuthSessionRepository sessionRepository;

    private final List<String> createdBookIds = new ArrayList<>();
    private final List<String> createdUserIds = new ArrayList<>();
    private final Set<String> auditTargetIds = new HashSet<>();

    @AfterEach
    void tearDown() {
        auditRepository.findAll().stream()
                .filter(row -> row.getTargetId() != null && auditTargetIds.contains(row.getTargetId()))
                .forEach(auditRepository::delete);
        auditTargetIds.clear();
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
        String username = "pv-user-" + UUID.randomUUID().toString().substring(0, 8);
        MvcResult res = mvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "username", username, "password", "secret123",
                                "phone", "010-44444444", "cellphone", "13900000004",
                                "email", "pv-user@example.com", "address", "演示地址 6 号"))))
                .andExpect(status().isOk())
                .andReturn();
        createdUserIds.add(data(res).path("user").path("id").asText());
        return "Bearer " + data(res).path("token").asText();
    }

    private String createBook(String admin, String tag) throws Exception {
        Map<String, Object> payload = new HashMap<>();
        payload.put("name", "试读测试书" + tag + "-" + UUID.randomUUID().toString().substring(0, 8));
        payload.put("author", "试读测试作者");
        payload.put("price", 56.5);
        payload.put("categoryId", "demo-cat-tech");
        payload.put("stock", 7);
        MvcResult res = mvc.perform(post("/api/admin/books")
                        .header("Authorization", admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(payload)))
                .andExpect(status().isOk())
                .andReturn();
        String id = data(res).path("id").asText();
        createdBookIds.add(id);
        auditTargetIds.add(id);
        return id;
    }

    private String chapterBody(int chapterNo, String title, String content) throws Exception {
        return mapper.writeValueAsString(Map.of(
                "chapterNo", chapterNo, "title", title, "content", content));
    }

    private String createChapter(String admin, String bookId, int chapterNo, String title, String content)
            throws Exception {
        MvcResult res = mvc.perform(post("/api/admin/books/" + bookId + "/preview-chapters")
                        .header("Authorization", admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(chapterBody(chapterNo, title, content)))
                .andExpect(status().isOk())
                .andReturn();
        String id = data(res).path("id").asText();
        auditTargetIds.add(id);
        return id;
    }

    @Test
    void publicPreviewTruncatesStrictlyAtTenPercentWithoutLeakingLockedText() throws Exception {
        String admin = login("demo", "demo123456");
        String bookId = createBook(admin, "公开截断");

        // 40 + 300 + 304 = 644 字 -> 上限 floor(64.4)=64 字：第 1 章 40 字全读，第 2 章截断 24 字，第 3 章锁定 content=""。
        String c1 = "甲".repeat(40);
        String c2 = "乙".repeat(300);
        String secretTail = "丙".repeat(290) + "仅限购买者可见的秘密尾段标记";
        String c3 = secretTail;

        createChapter(admin, bookId, 3, "第三章 购买后解锁", c3);
        createChapter(admin, bookId, 1, "第一章 可读开头", c1);
        createChapter(admin, bookId, 2, "第二章 跨界截断", c2);

        String rawBody = mvc.perform(get("/api/books/" + bookId + "/preview"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.bookId").value(bookId))
                .andExpect(jsonPath("$.data.totalChapters").value(3))
                .andExpect(jsonPath("$.data.totalChars").value(644))
                .andExpect(jsonPath("$.data.previewLimitChars").value(64))
                .andExpect(jsonPath("$.data.previewPercent").value(10))
                .andExpect(jsonPath("$.data.hasPreview").value(true))
                .andExpect(jsonPath("$.data.chapters.length()").value(3))
                .andExpect(jsonPath("$.data.chapters[0].chapterNo").value(1))
                .andExpect(jsonPath("$.data.chapters[0].readable").value(true))
                .andExpect(jsonPath("$.data.chapters[0].truncated").value(false))
                .andExpect(jsonPath("$.data.chapters[1].chapterNo").value(2))
                .andExpect(jsonPath("$.data.chapters[1].readable").value(true))
                .andExpect(jsonPath("$.data.chapters[1].truncated").value(true))
                .andExpect(jsonPath("$.data.chapters[2].readable").value(false))
                .andExpect(jsonPath("$.data.chapters[2].content").value(""))
                .andReturn().getResponse().getContentAsString();

        JsonNode chapters = mapper.readTree(rawBody).path("data").path("chapters");
        assertEquals(c1, chapters.get(0).path("content").asText());
        assertEquals(c2.substring(0, 24), chapters.get(1).path("content").asText());
        long sum = 0L;
        for (JsonNode ch : chapters) {
            sum += ch.path("content").asText().length();
            assertFalse(ch.path("content").asText().contains("秘密尾段标记"), "响应 JSON 绝不包含上限外正文片段");
        }
        assertEquals(64L, sum);
        assertFalse(rawBody.contains("秘密尾段标记"), "响应体里找不到任何上限外独有文本");
        assertFalse(rawBody.contains("乙".repeat(25)), "第 2 章只返回前 24 个字");

        // previewable-ids 应包含已有试读的书
        mvc.perform(get("/api/books/previewable-ids"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", org.hamcrest.Matchers.hasItem(bookId)));
    }

    @Test
    void missingBookReturns404AndEmptyPreviewIsHonest() throws Exception {
        mvc.perform(get("/api/books/book-does-not-exist-999/preview"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.not(org.hamcrest.Matchers.emptyOrNullString())));

        String admin = login("demo", "demo123456");
        String bookId = createBook(admin, "空试读");
        mvc.perform(get("/api/books/" + bookId + "/preview"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.hasPreview").value(false))
                .andExpect(jsonPath("$.data.previewLimitChars").value(0))
                .andExpect(jsonPath("$.data.chapters").isEmpty());
    }

    @Test
    void adminCrudRequiresAdminValidatesAndWritesAudit() throws Exception {
        String url = "/api/admin/books/demo-book-01/preview-chapters";
        // 未登录 401、普通用户 403
        mvc.perform(get(url)).andExpect(status().isUnauthorized());
        mvc.perform(post(url).contentType(MediaType.APPLICATION_JSON)
                .content(chapterBody(99, "越权章节", "越权正文内容"))).andExpect(status().isUnauthorized());
        String userToken = registerNonAdmin();
        mvc.perform(get(url).header("Authorization", userToken)).andExpect(status().isForbidden());
        mvc.perform(post(url).header("Authorization", userToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(chapterBody(99, "越权章节", "越权正文内容"))).andExpect(status().isForbidden());

        String admin = login("demo", "demo123456");
        String bookId = createBook(admin, "后台CRUD");
        String bookUrl = "/api/admin/books/" + bookId + "/preview-chapters";

        // 图书不存在 404
        mvc.perform(post("/api/admin/books/no-such-book-id/preview-chapters")
                        .header("Authorization", admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(chapterBody(1, "标题", "正文")))
                .andExpect(status().isNotFound());

        // 参数校验：chapterNo < 1、空白标题、空白正文均 400
        mvc.perform(post(bookUrl).header("Authorization", admin)
                        .contentType(MediaType.APPLICATION_JSON).content(chapterBody(0, "第0章", "正文")))
                .andExpect(status().isBadRequest());
        mvc.perform(post(bookUrl).header("Authorization", admin)
                        .contentType(MediaType.APPLICATION_JSON).content(chapterBody(1, "   ", "正文")))
                .andExpect(status().isBadRequest());
        mvc.perform(post(bookUrl).header("Authorization", admin)
                        .contentType(MediaType.APPLICATION_JSON).content(chapterBody(1, "第1章", "   ")))
                .andExpect(status().isBadRequest());

        // 正常新增两章（故意乱序创建，列表按章序升序返回）
        String c2Id = createChapter(admin, bookId, 2, "第2章 进阶", "第二章完整导读正文。");
        String c1Id = createChapter(admin, bookId, 1, "第1章 入门", "第一章完整导读正文。");

        // 同书章序冲突 409 人话；冲突失败不写新增审计
        mvc.perform(post(bookUrl).header("Authorization", admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(chapterBody(2, "重复第2章", "重复内容")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message", org.hamcrest.Matchers.containsString("第 2 章")))
                .andExpect(jsonPath("$.message", org.hamcrest.Matchers.containsString("已存在")));
        long c2AuditCreates = auditRepository.findAll().stream()
                .filter(r -> "PREVIEW_CREATE".equals(r.getAction()) && c2Id.equals(r.getTargetId())).count();
        assertEquals(1L, c2AuditCreates);

        // 列表与管理端完整正文可见
        mvc.perform(get(bookUrl).header("Authorization", admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[0].id").value(c1Id))
                .andExpect(jsonPath("$.data[0].charCount").value("第一章完整导读正文。".length()));

        // PUT 更新成功 + 改章序撞上已有章序 409
        mvc.perform(put(bookUrl + "/" + c2Id).header("Authorization", admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(chapterBody(1, "撞章序", "修改后的正文")))
                .andExpect(status().isConflict());
        String updatedContent = "更新后的第二章正文，包含更多看点导读。";
        mvc.perform(put(bookUrl + "/" + c2Id).header("Authorization", admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(chapterBody(3, "第3章 修改后", updatedContent)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.chapterNo").value(3))
                .andExpect(jsonPath("$.data.charCount").value(updatedContent.length()));

        // 不属于该书的 chapterId 返回 404
        mvc.perform(put("/api/admin/books/demo-book-02/preview-chapters/" + c2Id)
                        .header("Authorization", admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(chapterBody(3, "第3章", updatedContent)))
                .andExpect(status().isNotFound());

        // DELETE 删除 + 审计三类齐全
        mvc.perform(delete(bookUrl + "/" + c2Id).header("Authorization", admin))
                .andExpect(status().isOk());
        mvc.perform(get(bookUrl).header("Authorization", admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1));

        List<AdminAuditLogEntity> audits = auditRepository.findAll();
        for (String action : List.of("PREVIEW_CREATE", "PREVIEW_UPDATE", "PREVIEW_DELETE")) {
            List<AdminAuditLogEntity> rows = audits.stream()
                    .filter(r -> action.equals(r.getAction()) && c2Id.equals(r.getTargetId())).toList();
            assertEquals(1, rows.size(), "应恰有 1 条审计：" + action);
            assertEquals("BOOK_PREVIEW", rows.get(0).getTargetType());
        }
    }

    @Test
    void demoSeedProvidesFourLabeledChaptersPerDemoBook() throws Exception {
        long covered = 0;
        for (int i = 1; i <= 12; i++) {
            String bookId = String.format("demo-book-%02d", i);
            MvcResult res = mvc.perform(get("/api/books/" + bookId + "/preview"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.hasPreview").value(true))
                    .andExpect(jsonPath("$.data.previewPercent").value(10))
                    .andExpect(jsonPath("$.data.chapters.length()").value(4))
                    .andReturn();
            JsonNode root = data(res);
            assertEquals(4, root.path("totalChapters").asInt());
            for (JsonNode ch : root.path("chapters")) {
                assertTrue(ch.path("title").asText().contains("演示试读"));
            }
            assertTrue(root.path("chapters").get(0).path("readable").asBoolean(), "第 1 章导读完整可读");
            assertFalse(root.path("chapters").get(3).path("readable").asBoolean(), "末章在购买后解锁");
            assertEquals("", root.path("chapters").get(3).path("content").asText());
            covered++;
        }
        assertEquals(12, covered);
        // 缺货演示书 demo-book-06 试读照常可读（购买按钮是否禁用由前端按真实 stock=0 判断）
        mvc.perform(get("/api/books/demo-book-06/preview"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.hasPreview").value(true));
    }
}
