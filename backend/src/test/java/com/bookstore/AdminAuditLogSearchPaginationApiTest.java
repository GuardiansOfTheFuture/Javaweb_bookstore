package com.bookstore;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.bookstore.domain.AdminAuditLogEntity;
import com.bookstore.repository.AdminAuditLogRepository;
import com.bookstore.repository.AuthSessionRepository;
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
 * 后台审计日志服务端分页 + 关键词/动作筛选：真实 H2 + MockMvc 端到端（与收藏/评价分页同一口径）。
 * 种子行带唯一 marker 隔离共享 H2；totalElements 为筛选后条数，DTO 不含口令/令牌等敏感字段。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
class AdminAuditLogSearchPaginationApiTest {
    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper mapper;
    @Autowired private AdminAuditLogRepository auditRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private AuthSessionRepository sessionRepository;

    private final List<String> createdAuditIds = new ArrayList<>();
    private final List<String> createdUserIds = new ArrayList<>();

    @AfterEach
    void tearDown() {
        createdAuditIds.forEach(id -> auditRepository.findById(id).ifPresent(auditRepository::delete));
        createdAuditIds.clear();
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
                .andExpect(status().isOk())
                .andReturn();
        return "Bearer " + data(res).path("token").asText();
    }

    private String registerNonAdmin() throws Exception {
        String username = "auditq-" + UUID.randomUUID().toString().substring(0, 8);
        MvcResult res = mvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "username", username, "password", "secret123",
                                "phone", "010-44444444", "cellphone", "13900000004",
                                "email", "auditq@example.com", "address", "演示地址 6 号"))))
                .andExpect(status().isOk())
                .andReturn();
        createdUserIds.add(data(res).path("user").path("id").asText());
        return "Bearer " + data(res).path("token").asText();
    }

    private String marker() {
        return "mk" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
    }

    /** 直接落一行审计，createdAt 由调用方控制排序。 */
    private void insert(String admin, String action, String targetType, String targetId,
                        String summary, LocalDateTime createdAt) {
        AdminAuditLogEntity row = new AdminAuditLogEntity();
        row.setId(UUID.randomUUID().toString());
        row.setAdminUsername(admin);
        row.setAction(action);
        row.setTargetType(targetType);
        row.setTargetId(targetId);
        row.setSummary(summary);
        row.setCreatedAt(createdAt);
        auditRepository.save(row);
        createdAuditIds.add(row.getId());
    }

    private JsonNode query(String admin, String queryString) throws Exception {
        return data(mvc.perform(get("/api/admin/audit-logs" + queryString)
                        .header("Authorization", admin))
                .andExpect(status().isOk()).andReturn());
    }

    private JsonNode queryParams(String admin, Map<String, String> params) throws Exception {
        var request = get("/api/admin/audit-logs").header("Authorization", admin);
        params.forEach(request::param);
        return data(mvc.perform(request).andExpect(status().isOk()).andReturn());
    }

    private List<String> summaries(JsonNode page) {
        List<String> out = new ArrayList<>();
        page.path("items").forEach(item -> out.add(item.path("summary").asText()));
        return out;
    }

    @Test
    void paginationIsDescendingWithFilteredTotal() throws Exception {
        String admin = loginAdmin();
        String mk = marker();
        LocalDateTime base = LocalDateTime.of(2026, 12, 1, 10, 0);
        for (int i = 0; i < 15; i++) {
            insert("demo", "BOOK_CREATE", "BOOK", mk + "-" + i,
                    mk + " 审计行 " + i, base.plusMinutes(i));
        }
        JsonNode first = query(admin, "?q=" + mk + "&page=1&size=10");
        assertEquals(15, first.path("totalElements").asLong());
        assertEquals(2, first.path("totalPages").asInt());
        assertEquals(10, first.path("items").size());
        assertTrue(summaries(first).get(0).endsWith("审计行 14"), "倒序首条是最新一行");
        JsonNode second = query(admin, "?q=" + mk + "&page=2&size=10");
        assertEquals(5, second.path("items").size());
        assertTrue(summaries(second).get(4).endsWith("审计行 0"));
    }

    @Test
    void pageAndSizeAreClamped() throws Exception {
        String admin = loginAdmin();
        JsonNode clamped = query(admin, "?page=0&size=999");
        assertEquals(1, clamped.path("page").asInt());
        assertEquals(100, clamped.path("size").asInt());
        JsonNode low = query(admin, "?page=-5&size=0");
        assertEquals(1, low.path("page").asInt());
        assertEquals(1, low.path("size").asInt());
    }

    @Test
    void pageBeyondRangeReturnsEmptyWithTotal() throws Exception {
        String admin = loginAdmin();
        String mk = marker();
        insert("demo", "BOOK_CREATE", "BOOK", mk, mk + " 唯一行", LocalDateTime.of(2026, 12, 2, 10, 0));
        JsonNode page = query(admin, "?q=" + mk + "&page=99&size=10");
        assertEquals(1, page.path("totalElements").asLong());
        assertEquals(0, page.path("items").size());
        assertEquals(99, page.path("page").asInt());
    }

    @Test
    void nonNumericPagingAndOverlongKeywordAre400() throws Exception {
        String admin = loginAdmin();
        mvc.perform(get("/api/admin/audit-logs").header("Authorization", admin).param("page", "abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("页码必须是大于等于 1 的整数，请检查后重试"));
        mvc.perform(get("/api/admin/audit-logs").header("Authorization", admin).param("size", "1.5"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("每页条数必须是 1 到 100 之间的整数，请检查后重试"));
        mvc.perform(get("/api/admin/audit-logs").header("Authorization", admin).param("q", "x".repeat(101)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("搜索关键词过长，请缩短后重试"));
    }

    @Test
    void keywordMatchesSummaryOperatorActionAndTargetCaseInsensitively() throws Exception {
        String admin = loginAdmin();
        String mk = marker();
        LocalDateTime at = LocalDateTime.of(2026, 12, 3, 10, 0);
        insert("Operator" + mk, "BOOK_CREATE", "BOOK", "t1", "普通摘要一", at);
        insert("demo", "BOOK_UPDATE", "BOOK", "t2", "摘要含 " + mk.toUpperCase() + " 大写", at.plusMinutes(1));
        insert("demo", "ZZQ_" + mk.toUpperCase(), "FAQ", mk + "-target", "普通摘要三", at.plusMinutes(2));
        // 操作者 / 摘要（大小写不敏感）/ 对象 id 三个字段都能命中 marker。
        JsonNode byMarker = query(admin, "?q=" + mk + "&size=50");
        assertEquals(3, byMarker.path("totalElements").asLong());
        // 动作字段命中：唯一动作值小写查询只命中第三行（摘要/操作者均不含该串）。
        JsonNode byActionText = queryParams(admin, Map.of("q", "zzq_" + mk, "size", "50"));
        assertEquals(1, byActionText.path("totalElements").asLong());
        assertTrue(summaries(byActionText).get(0).contains("普通摘要三"));
        // 空 q / 纯空白 = 不筛选（与不带 q 同 total 口径，至少不报错且有数据）。
        JsonNode blank = queryParams(admin, Map.of("q", "  ", "size", "1"));
        assertTrue(blank.path("totalElements").asLong() >= 3);
    }

    @Test
    void keywordEscapesLikeWildcards() throws Exception {
        String admin = loginAdmin();
        String mk = marker();
        LocalDateTime at = LocalDateTime.of(2026, 12, 4, 10, 0);
        insert("demo", "BOOK_CREATE", "BOOK", "e1", mk + " 含百分号 100% 完成", at);
        insert("demo", "BOOK_CREATE", "BOOK", "e2", mk + " 普通行无符号", at.plusMinutes(1));
        insert("demo", "BOOK_CREATE", "BOOK", "e3", mk + " 下划线 a_b 行", at.plusMinutes(2));
        // q=% 只按字面命中含 % 的一行，不当通配符扫全表。
        JsonNode percent = queryParams(admin, Map.of("q", mk + " 含百分号 100%", "size", "50"));
        assertEquals(1, percent.path("totalElements").asLong());
        // q=a_b 只按字面命中下划线行（若未转义，_ 会匹配任意字符扩大命中）。
        JsonNode underscore = queryParams(admin, Map.of("q", "a_b", "size", "100"));
        assertTrue(summaries(underscore).stream().allMatch(s -> s.contains("a_b")));
        assertTrue(summaries(underscore).stream().anyMatch(s -> s.contains(mk)));
    }

    @Test
    void actionAndKeywordCombineForFilteredTotal() throws Exception {
        String admin = loginAdmin();
        String mk = marker();
        LocalDateTime at = LocalDateTime.of(2026, 12, 5, 10, 0);
        insert("demo", "BOOK_CREATE", "BOOK", "c1", mk + " 新增一", at);
        insert("demo", "BOOK_CREATE", "BOOK", "c2", mk + " 新增二", at.plusMinutes(1));
        insert("demo", "BOOK_DELETE", "BOOK", "c3", mk + " 删除一", at.plusMinutes(2));
        JsonNode combined = query(admin, "?q=" + mk + "&action=BOOK_CREATE&size=50");
        assertEquals(2, combined.path("totalElements").asLong());
        assertTrue(combined.path("items").findValuesAsText("action").stream()
                .allMatch("BOOK_CREATE"::equals));
        JsonNode noMatch = query(admin, "?q=" + mk + "&action=FAQ_CREATE&size=50");
        assertEquals(0, noMatch.path("totalElements").asLong());
        assertEquals(0, noMatch.path("items").size());
    }

    @Test
    void anonymousAndNonAdminCannotSearchAudit() throws Exception {
        mvc.perform(get("/api/admin/audit-logs").param("q", "demo"))
                .andExpect(status().isUnauthorized());
        String user = registerNonAdmin();
        mvc.perform(get("/api/admin/audit-logs").header("Authorization", user).param("q", "demo"))
                .andExpect(status().isForbidden());
    }

    @Test
    void dtoExposesOnlyAuditFieldsWithoutSecrets() throws Exception {
        String admin = loginAdmin();
        String mk = marker();
        insert("demo", "BOOK_CREATE", "BOOK", mk, mk + " 字段检查", LocalDateTime.of(2026, 12, 6, 10, 0));
        JsonNode page = query(admin, "?q=" + mk);
        JsonNode row = page.path("items").get(0);
        Set<String> keys = new HashSet<>();
        row.fieldNames().forEachRemaining(keys::add);
        assertEquals(Set.of("id", "adminUsername", "action", "targetType", "targetId", "summary", "createdAt"), keys);
        String raw = row.toString().toLowerCase();
        assertFalse(raw.contains("password"));
        assertFalse(raw.contains("token"));
        assertFalse(raw.contains("secret"));
    }
}
