package com.bookstore;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.bookstore.domain.AdminAuditLogEntity;
import com.bookstore.repository.AdminAuditLogRepository;
import com.bookstore.repository.AuthSessionRepository;
import com.bookstore.repository.BookRepository;
import com.bookstore.repository.FaqRepository;
import com.bookstore.repository.OrderRepository;
import com.bookstore.repository.UserRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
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

/** Real H2 + MockMvc checks for the append-only admin audit log. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
class AdminAuditLogTest {
    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper mapper;
    @Autowired private AdminAuditLogRepository auditRepository;
    @Autowired private BookRepository bookRepository;
    @Autowired private FaqRepository faqRepository;
    @Autowired private OrderRepository orderRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private AuthSessionRepository sessionRepository;

    private final List<String> createdBookIds = new ArrayList<>();
    private final List<String> createdFaqIds = new ArrayList<>();
    private final List<String> createdUserIds = new ArrayList<>();
    /** 本测试类产生的审计行按 target_id 清理，避免污染共享 H2 上下文中的其他测试。 */
    private final Set<String> auditTargetIds = new HashSet<>();

    @AfterEach
    void tearDown() {
        auditRepository.findAll().stream()
                .filter(row -> row.getTargetId() != null && auditTargetIds.contains(row.getTargetId()))
                .forEach(auditRepository::delete);
        auditTargetIds.clear();
        createdFaqIds.forEach(id -> faqRepository.findById(id).ifPresent(faqRepository::delete));
        createdFaqIds.clear();
        createdBookIds.forEach(id -> bookRepository.findById(id).ifPresent(bookRepository::delete));
        createdBookIds.clear();
        // demo-order-02 原本是待发货（PENDING / state=FALSE），确认发货的测试后连同 status/shippedAt 一并恢复。
        orderRepository.findById("demo-order-02").ifPresent(order -> {
            order.applyStatus(com.bookstore.domain.OrderStatus.PENDING);
            order.setShippedAt(null);
            orderRepository.save(order);
        });
        sessionRepository.findAll().stream()
                .filter(s -> createdUserIds.contains(s.getUserId()))
                .forEach(sessionRepository::delete);
        createdUserIds.forEach(id -> userRepository.findById(id).ifPresent(userRepository::delete));
        createdUserIds.clear();
    }

    private JsonNode data(MvcResult result) throws Exception {
        return mapper.readTree(result.getResponse().getContentAsString()).path("data");
    }

    private List<JsonNode> items(MvcResult result) throws Exception {
        List<JsonNode> rows = new ArrayList<>();
        data(result).path("items").forEach(rows::add);
        return rows;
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
        String username = "audit-user-" + UUID.randomUUID().toString().substring(0, 8);
        MvcResult res = mvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "username", username, "password", "secret123",
                                "phone", "010-44444444", "cellphone", "13900000003",
                                "email", "audit-user@example.com", "address", "演示地址 5 号"))))
                .andExpect(status().isOk())
                .andReturn();
        createdUserIds.add(data(res).path("user").path("id").asText());
        return "Bearer " + data(res).path("token").asText();
    }

    private Map<String, Object> bookPayload(String name) {
        Map<String, Object> payload = new HashMap<>();
        payload.put("name", name);
        payload.put("author", "审计测试作者");
        payload.put("price", 42.0);
        payload.put("categoryId", "demo-cat-tech");
        payload.put("stock", 3);
        return payload;
    }

    private String createBook(String admin, String name) throws Exception {
        return createBook(admin, bookPayload(name));
    }

    private String createBook(String admin, Map<String, Object> payload) throws Exception {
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

    private String createFaq(String admin, String question) throws Exception {
        MvcResult res = mvc.perform(post("/api/admin/faqs")
                        .header("Authorization", admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "question", question, "answer", "请联系店主确认，暂未维护固定流程。",
                                "keywords", "审计,发票", "sortOrder", 10, "enabled", true))))
                .andExpect(status().isOk())
                .andReturn();
        String id = data(res).path("id").asText();
        createdFaqIds.add(id);
        auditTargetIds.add(id);
        return id;
    }

    private void confirmDemoOrder(String admin) throws Exception {
        mvc.perform(post("/api/admin/orders/demo-order-02/confirm")
                        .header("Authorization", admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.state").value(true));
        auditTargetIds.add("demo-order-02");
    }

    private AdminAuditLogEntity auditRow(String action, String targetId) {
        return auditRepository.findAll().stream()
                .filter(row -> action.equals(row.getAction()) && targetId.equals(row.getTargetId()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("缺少审计行：" + action + " / " + targetId));
    }

    @Test
    void adminWritesProduceAuditRowsWithCorrectOperatorActionAndTarget() throws Exception {
        String admin = login("demo", "demo123456");
        String unique = "审计演示书" + UUID.randomUUID().toString().substring(0, 6);
        String bookId = createBook(admin, unique);
        String faqId = createFaq(admin, unique + "怎么开具发票？");
        confirmDemoOrder(admin);
        mvc.perform(patch("/api/admin/faqs/" + faqId + "/enabled")
                        .header("Authorization", admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"enabled\":false}"))
                .andExpect(status().isOk());

        AdminAuditLogEntity bookRow = auditRow("BOOK_CREATE", bookId);
        assertEquals("demo", bookRow.getAdminUsername());
        assertEquals("BOOK", bookRow.getTargetType());
        assertTrue(bookRow.getSummary().contains(unique));
        assertNotNull(bookRow.getCreatedAt());

        AdminAuditLogEntity orderRow = auditRow("ORDER_CONFIRM", "demo-order-02");
        assertEquals("demo", orderRow.getAdminUsername());
        assertEquals("ORDER", orderRow.getTargetType());
        assertTrue(orderRow.getSummary().contains("demo-order-02"));

        AdminAuditLogEntity toggleRow = auditRow("FAQ_TOGGLE", faqId);
        assertEquals("demo", toggleRow.getAdminUsername());
        assertEquals("FAQ", toggleRow.getTargetType());
        assertTrue(toggleRow.getSummary().contains(unique + "怎么开具发票？"));

        // 只读接口按 action 过滤：只返回该动作的行，且结构与 PageResponse 一致。
        MvcResult filtered = mvc.perform(get("/api/admin/audit-logs")
                        .header("Authorization", admin).param("action", "BOOK_CREATE"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.page").value(1))
                .andExpect(jsonPath("$.data.size").value(20))
                .andReturn();
        List<JsonNode> rows = items(filtered);
        assertFalse(rows.isEmpty());
        assertTrue(rows.stream().allMatch(r -> "BOOK_CREATE".equals(r.path("action").asText())));
        assertTrue(rows.stream().anyMatch(r -> bookId.equals(r.path("targetId").asText())
                && "demo".equals(r.path("adminUsername").asText())));
    }

    @Test
    void demoFlowShowsTwoAuditRowsWithCorrectOperatorAndNonAdminIsRejected() throws Exception {
        // H2 演示动线：管理员登录 → 新增一本演示书 → 确认一笔订单 → 查审计接口看到对应两行。
        String admin = login("demo", "demo123456");
        String bookId = createBook(admin, "演示动线书" + UUID.randomUUID().toString().substring(0, 6));
        confirmDemoOrder(admin);

        MvcResult res = mvc.perform(get("/api/admin/audit-logs")
                        .header("Authorization", admin).param("size", "100"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.size").value(100))
                .andReturn();
        List<JsonNode> rows = items(res);
        JsonNode bookLog = rows.stream()
                .filter(r -> bookId.equals(r.path("targetId").asText())
                        && "BOOK_CREATE".equals(r.path("action").asText()))
                .findFirst().orElseThrow();
        JsonNode orderLog = rows.stream()
                .filter(r -> "demo-order-02".equals(r.path("targetId").asText())
                        && "ORDER_CONFIRM".equals(r.path("action").asText()))
                .findFirst().orElseThrow();
        assertEquals("demo", bookLog.path("adminUsername").asText());
        assertEquals("demo", orderLog.path("adminUsername").asText());
        assertTrue(bookLog.path("summary").asText().contains("新增图书"));
        assertTrue(orderLog.path("summary").asText().contains("确认发货"));
        if (rows.size() > 1) {
            assertTrue(rows.get(0).path("createdAt").asText()
                            .compareTo(rows.get(rows.size() - 1).path("createdAt").asText()) >= 0,
                    "审计按 created_at 倒序返回");
        }

        // 非管理员查审计被拒（与现有后台鉴权口径一致）。
        String user = registerNonAdmin();
        mvc.perform(get("/api/admin/audit-logs").header("Authorization", user))
                .andExpect(status().isForbidden());
    }

    @Test
    void anonymousAndNonAdminCannotQueryAudit() throws Exception {
        String user = registerNonAdmin();
        mvc.perform(get("/api/admin/audit-logs"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("请先登录管理员账号"));
        mvc.perform(get("/api/admin/audit-logs").header("Authorization", user))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("没有后台管理权限"));
        mvc.perform(get("/api/admin/audit-logs").param("action", "BOOK_CREATE"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void invalidPagingIsRejectedWithHumanMessages() throws Exception {
        String admin = login("demo", "demo123456");
        // 非数字仍 400 人话；数值越界与收藏/评价分页同口径钳制（page≥1、size 1~100），不再报错。
        for (String bad : List.of("abc", "1.5")) {
            mvc.perform(get("/api/admin/audit-logs").header("Authorization", admin).param("page", bad))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.message").value("页码必须是大于等于 1 的整数，请检查后重试"));
        }
        mvc.perform(get("/api/admin/audit-logs").header("Authorization", admin).param("size", "abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("每页条数必须是 1 到 100 之间的整数，请检查后重试"));
        mvc.perform(get("/api/admin/audit-logs").header("Authorization", admin)
                        .param("page", "0").param("size", "101"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.page").value(1))
                .andExpect(jsonPath("$.data.size").value(100));
        mvc.perform(get("/api/admin/audit-logs").header("Authorization", admin)
                        .param("page", "-1").param("size", "0"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.page").value(1))
                .andExpect(jsonPath("$.data.size").value(1));
        mvc.perform(get("/api/admin/audit-logs").header("Authorization", admin)
                        .param("size", "100").param("page", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.size").value(100));
        // 未知动作过滤返回空页而不是报错/白屏。
        mvc.perform(get("/api/admin/audit-logs").header("Authorization", admin)
                        .param("action", "SOME_FUTURE_ACTION"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items.length()").value(0));
        mvc.perform(get("/api/admin/audit-logs").header("Authorization", admin)
                        .param("action", "X".repeat(41)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("动作过滤值过长，请检查后重试"));
    }

    @Test
    void operatorComesFromSessionAndSummaryNeverContainsSecrets() throws Exception {
        String admin = login("demo", "demo123456");
        // 请求体伪造操作者字段：Jackson 忽略未知字段，审计操作者仍只能来自登录会话。
        Map<String, Object> payload = bookPayload("伪造操作者书" + UUID.randomUUID().toString().substring(0, 6));
        payload.put("adminUsername", "hacker");
        payload.put("username", "hacker");
        payload.put("admin", true);
        String bookId = createBook(admin, payload);
        confirmDemoOrder(admin);
        String faqId = createFaq(admin, "审计摘要检查" + UUID.randomUUID().toString().substring(0, 6));
        mvc.perform(patch("/api/admin/faqs/" + faqId + "/enabled")
                        .header("Authorization", admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"enabled\":false}"))
                .andExpect(status().isOk());

        List<AdminAuditLogEntity> ours = auditRepository.findAll().stream()
                .filter(row -> row.getTargetId() != null && auditTargetIds.contains(row.getTargetId()))
                .toList();
        assertTrue(ours.size() >= 4, "创建图书/确认发货/FAQ 新增与启停均留下审计行");
        for (AdminAuditLogEntity row : ours) {
            assertEquals("demo", row.getAdminUsername());
            assertNotNull(row.getSummary());
            assertFalse(row.getSummary().isBlank());
            String summary = row.getSummary().toLowerCase(Locale.ROOT);
            for (String forbidden : List.of("password", "口令", "token", "令牌", "密钥",
                    "demo123456", "bearer", "pbkdf2", "secret123")) {
                assertFalse(summary.contains(forbidden),
                        "审计摘要不得含口令/令牌/密钥字样：" + forbidden);
            }
        }
        assertEquals("demo", auditRow("BOOK_CREATE", bookId).getAdminUsername());
        assertEquals("demo", auditRow("FAQ_TOGGLE", faqId).getAdminUsername());
    }
}
