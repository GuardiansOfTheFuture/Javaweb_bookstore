package com.bookstore;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.bookstore.domain.FaqEntity;
import com.bookstore.repository.AdminAuditLogRepository;
import com.bookstore.repository.AuthSessionRepository;
import com.bookstore.repository.FaqRepository;
import com.bookstore.repository.UserRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDateTime;
import java.util.ArrayList;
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

/**
 * 后台 FAQ 关键词搜索 + 启停筛选 + 服务端分页：真实 H2 + MockMvc 覆盖排序分页/超页空页、
 * page/size 越界与非数字 400、q 三字段（问题/回答/关键词）不区分大小写命中与 %_! 字面转义、
 * q 过长与 enabled 非法值 400、enabled true/false 筛选、未登录 401/非管理员 403、
 * DTO 字段集与只读不写审计。用例以唯一标记词隔离种子行，不依赖演示 FAQ 条数。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
class AdminFaqSearchPaginationApiTest {
    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper mapper;
    @Autowired private FaqRepository faqRepository;
    @Autowired private AdminAuditLogRepository auditRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private AuthSessionRepository sessionRepository;

    private final List<String> seededIds = new ArrayList<>();
    private final List<String> createdUserIds = new ArrayList<>();

    @AfterEach
    void tearDown() {
        seededIds.forEach(id -> faqRepository.findById(id).ifPresent(faqRepository::delete));
        seededIds.clear();
        sessionRepository.findAll().stream()
                .filter(s -> createdUserIds.contains(s.getUserId()))
                .forEach(sessionRepository::delete);
        createdUserIds.forEach(id -> userRepository.findById(id).ifPresent(userRepository::delete));
        createdUserIds.clear();
    }

    private JsonNode data(MvcResult result) throws Exception {
        return mapper.readTree(result.getResponse().getContentAsString()).path("data");
    }

    private String loginAdmin() throws Exception {
        MvcResult res = mvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "username", "demo", "password", "demo123456"))))
                .andExpect(status().isOk()).andReturn();
        return "Bearer " + data(res).path("token").asText();
    }

    private String seed(String question, String answer, String keywords,
                        int sortOrder, boolean enabled, LocalDateTime createdAt) {
        FaqEntity e = new FaqEntity();
        e.setId(UUID.randomUUID().toString());
        e.setQuestion(question);
        e.setAnswer(answer);
        e.setKeywords(keywords);
        e.setSortOrder(sortOrder);
        e.setEnabled(enabled);
        e.setCreatedAt(createdAt);
        e.setUpdatedAt(createdAt);
        faqRepository.save(e);
        seededIds.add(e.getId());
        return e.getId();
    }

    private JsonNode listFaqs(String admin, String query) throws Exception {
        MvcResult res = mvc.perform(get("/api/admin/faqs" + query)
                        .header("Authorization", admin))
                .andExpect(status().isOk()).andReturn();
        return data(res);
    }

    private static List<String> ids(JsonNode page) {
        List<String> out = new ArrayList<>();
        page.path("items").forEach(item -> out.add(item.path("id").asText()));
        return out;
    }

    @Test
    void paginationKeepsSortOrderAndReportsFilteredTotal() throws Exception {
        String admin = loginAdmin();
        String marker = "分页标记" + UUID.randomUUID().toString().substring(0, 6);
        LocalDateTime base = LocalDateTime.of(2026, 12, 1, 10, 0);
        List<String> expected = new ArrayList<>();
        // 造 12 行：sortOrder 倒着入库，列表应按 sortOrder 升序（与旧全量一致）
        for (int i = 12; i >= 1; i--) {
            String id = seed(marker + "问题" + i, "回答" + i, "", 900 + i, true,
                    base.plusMinutes(i));
            expected.add(0, id);
        }
        JsonNode page1 = listFaqs(admin, "?q=" + marker + "&page=1&size=10");
        assertEquals(12, page1.path("totalElements").asLong());
        assertEquals(2, page1.path("totalPages").asInt());
        assertEquals(expected.subList(0, 10), ids(page1));
        JsonNode page2 = listFaqs(admin, "?q=" + marker + "&page=2&size=10");
        assertEquals(expected.subList(10, 12), ids(page2));
        assertEquals(2, page2.path("page").asInt());
    }

    @Test
    void pageBeyondRangeReturnsEmptyItemsWithRealTotal() throws Exception {
        String admin = loginAdmin();
        String marker = "超页标记" + UUID.randomUUID().toString().substring(0, 6);
        seed(marker + "唯一问题", "回答", "", 950, true, LocalDateTime.of(2026, 12, 1, 10, 0));
        JsonNode page = listFaqs(admin, "?q=" + marker + "&page=9&size=10");
        assertEquals(1, page.path("totalElements").asLong());
        assertEquals(0, page.path("items").size());
    }

    @Test
    void invalidPageAndSizeReturn400() throws Exception {
        String admin = loginAdmin();
        for (String query : List.of("?page=0", "?page=abc", "?size=0", "?size=101", "?size=1.5")) {
            mvc.perform(get("/api/admin/faqs" + query).header("Authorization", admin))
                    .andExpect(status().isBadRequest());
        }
    }

    @Test
    void keywordMatchesQuestionAnswerKeywordsCaseInsensitively() throws Exception {
        String admin = loginAdmin();
        String marker = "KwMark" + UUID.randomUUID().toString().substring(0, 6);
        LocalDateTime t = LocalDateTime.of(2026, 12, 1, 10, 0);
        String byQuestion = seed("问题含" + marker, "普通回答", "", 960, true, t);
        String byAnswer = seed("普通问题甲", "回答含" + marker.toLowerCase(), "", 961, true, t);
        String byKeywords = seed("普通问题乙", "普通回答", "词," + marker, 962, true, t);
        seed("无关问题", "无关回答", "无关", 963, true, t);
        JsonNode page = listFaqs(admin, "?q=" + marker.toUpperCase() + "&size=100");
        assertEquals(List.of(byQuestion, byAnswer, byKeywords), ids(page));
    }

    @Test
    void likeWildcardsAreMatchedLiterally() throws Exception {
        String admin = loginAdmin();
        String marker = "转义" + UUID.randomUUID().toString().substring(0, 6);
        LocalDateTime t = LocalDateTime.of(2026, 12, 1, 10, 0);
        String literal = seed(marker + "100%_!问题", "回答", "", 970, true, t);
        seed(marker + "1000X问题", "回答", "", 971, true, t);
        MvcResult res = mvc.perform(get("/api/admin/faqs")
                        .header("Authorization", admin)
                        .param("q", marker + "100%_!").param("size", "100"))
                .andExpect(status().isOk()).andReturn();
        assertEquals(List.of(literal), ids(data(res)));
        // 单独搜 % 不应命中全部（字面匹配）
        MvcResult percentRes = mvc.perform(get("/api/admin/faqs")
                        .header("Authorization", admin)
                        .param("q", "%").param("size", "100"))
                .andExpect(status().isOk()).andReturn();
        JsonNode percent = data(percentRes);
        assertTrue(ids(percent).contains(literal));
        assertTrue(percent.path("totalElements").asLong() < faqRepository.count());
    }

    @Test
    void tooLongKeywordAndInvalidEnabledReturn400() throws Exception {
        String admin = loginAdmin();
        mvc.perform(get("/api/admin/faqs?q=" + "长".repeat(101))
                        .header("Authorization", admin))
                .andExpect(status().isBadRequest());
        for (String bad : List.of("yes", "1", "abc")) {
            mvc.perform(get("/api/admin/faqs?enabled=" + bad)
                            .header("Authorization", admin))
                    .andExpect(status().isBadRequest());
        }
    }

    @Test
    void enabledFilterSeparatesEnabledAndDisabled() throws Exception {
        String admin = loginAdmin();
        String marker = "启停标记" + UUID.randomUUID().toString().substring(0, 6);
        LocalDateTime t = LocalDateTime.of(2026, 12, 1, 10, 0);
        String on = seed(marker + "启用", "回答", "", 980, true, t);
        String off = seed(marker + "停用", "回答", "", 981, false, t);
        assertEquals(List.of(on, off), ids(listFaqs(admin, "?q=" + marker + "&size=100")));
        assertEquals(List.of(on), ids(listFaqs(admin, "?q=" + marker + "&enabled=true")));
        assertEquals(List.of(off), ids(listFaqs(admin, "?q=" + marker + "&enabled=FALSE")));
    }

    @Test
    void anonymousGets401AndNonAdminGets403() throws Exception {
        mvc.perform(get("/api/admin/faqs")).andExpect(status().isUnauthorized());
        String username = "faq-page-user-" + UUID.randomUUID().toString().substring(0, 8);
        MvcResult res = mvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "username", username, "password", "secret123",
                                "phone", "010-33333333", "cellphone", "13900000003",
                                "email", "faq-page@example.com", "address", "演示地址 5 号"))))
                .andExpect(status().isOk()).andReturn();
        createdUserIds.add(data(res).path("user").path("id").asText());
        String user = "Bearer " + data(res).path("token").asText();
        mvc.perform(get("/api/admin/faqs").header("Authorization", user))
                .andExpect(status().isForbidden());
    }

    @Test
    void dtoFieldSetUnchangedAndListingWritesNoAudit() throws Exception {
        String admin = loginAdmin();
        String marker = "字段标记" + UUID.randomUUID().toString().substring(0, 6);
        seed(marker + "问题", "回答", "关键词", 990, true, LocalDateTime.of(2026, 12, 1, 10, 0));
        long auditBefore = auditRepository.count();
        JsonNode page = listFaqs(admin, "?q=" + marker);
        assertEquals(auditBefore, auditRepository.count(), "只读列表不写审计");
        Set<String> fields = new HashSet<>();
        page.path("items").get(0).fieldNames().forEachRemaining(fields::add);
        assertEquals(Set.of("id", "question", "answer", "keywords", "sortOrder",
                "enabled", "createdAt", "updatedAt"), fields);
    }
}
