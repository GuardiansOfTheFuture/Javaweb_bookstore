package com.bookstore;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.bookstore.domain.BookEntity;
import com.bookstore.repository.AdminAuditLogRepository;
import com.bookstore.repository.AuthSessionRepository;
import com.bookstore.repository.BookRepository;
import com.bookstore.repository.UserRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/**
 * 后台低库存预警 + 一键补货：真实 H2 + MockMvc 覆盖预警口径、阈值覆盖与非法值 400、
 * 原子补货与审计、库存未知 409 拒绝补货、不存在 404 / 非法数量 400、鉴权（401/403）与数据隔离清理。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
class LowStockAlertApiTest {
    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper mapper;
    @Autowired private BookRepository bookRepository;
    @Autowired private AdminAuditLogRepository auditRepository;
    @Autowired private AuthSessionRepository sessionRepository;
    @Autowired private UserRepository userRepository;

    private static final String CATEGORY = "demo-cat-tech";
    private static final String UNKNOWN_BOOK = "demo-book-10"; // stock = null（库存未知）

    private final List<String> createdBookIds = new ArrayList<>();
    private final List<String> createdUserIds = new ArrayList<>();
    private final Map<String, Integer> initialStocks = new HashMap<>();

    @BeforeEach
    void snapshotStocks() {
        for (BookEntity book : bookRepository.findAll()) {
            initialStocks.put(book.getId(), book.getStock());
        }
    }

    @AfterEach
    void tearDown() {
        List<String> targets = new ArrayList<>(createdBookIds);
        targets.add(UNKNOWN_BOOK);
        auditRepository.findAll().stream()
                .filter(row -> row.getTargetId() != null && targets.contains(row.getTargetId()))
                .forEach(auditRepository::delete);
        createdBookIds.forEach(id -> bookRepository.findById(id).ifPresent(bookRepository::delete));
        createdBookIds.clear();
        // 还原被测试改过的图书库存（演示书与其它测试类共享 H2 上下文）
        for (Map.Entry<String, Integer> entry : initialStocks.entrySet()) {
            bookRepository.findById(entry.getKey()).ifPresent(book -> {
                if (!Objects.equals(book.getStock(), entry.getValue())) {
                    book.setStock(entry.getValue());
                    bookRepository.save(book);
                }
            });
        }
        initialStocks.clear();
        sessionRepository.findAll().stream()
                .filter(s -> createdUserIds.contains(s.getUserId()))
                .forEach(sessionRepository::delete);
        createdUserIds.forEach(id -> userRepository.findById(id).ifPresent(userRepository::delete));
        createdUserIds.clear();
    }

    private JsonNode data(MvcResult result) throws Exception {
        return mapper.readTree(result.getResponse().getContentAsString()).path("data");
    }

    private String messageOf(MvcResult result) throws Exception {
        return mapper.readTree(result.getResponse().getContentAsString()).path("message").asText();
    }

    private String demoAuth() throws Exception {
        MvcResult res = mvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "username", "demo", "password", "demo123456"))))
                .andExpect(status().isOk()).andReturn();
        return "Bearer " + data(res).path("token").asText();
    }

    private String registerNonAdmin() throws Exception {
        String username = "stock-user-" + UUID.randomUUID().toString().substring(0, 8);
        MvcResult res = mvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "username", username, "password", "secret123",
                                "phone", "010-55555555", "cellphone", "13900000009",
                                "email", "stock-user@example.com", "address", "演示地址 9 号"))))
                .andExpect(status().isOk()).andReturn();
        createdUserIds.add(data(res).path("user").path("id").asText());
        return "Bearer " + data(res).path("token").asText();
    }

    private String createBook(String adminAuth, String label, Integer stock) throws Exception {
        Map<String, Object> payload = new HashMap<>();
        payload.put("name", "库存测试-" + label + "-" + UUID.randomUUID().toString().substring(0, 8));
        payload.put("author", "预警测试作者");
        payload.put("price", 12.5);
        payload.put("categoryId", CATEGORY);
        payload.put("stock", stock);
        MvcResult res = mvc.perform(post("/api/admin/books")
                        .header("Authorization", adminAuth)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(payload)))
                .andExpect(status().isOk()).andReturn();
        String id = data(res).path("id").asText();
        createdBookIds.add(id);
        return id;
    }

    private List<String> idsOf(JsonNode alertData) {
        List<String> ids = new ArrayList<>();
        alertData.path("items").forEach(item -> ids.add(item.path("id").asText()));
        return ids;
    }

    private MvcResult restock(String auth, String bookId, Object quantity) throws Exception {
        Map<String, Object> payload = new HashMap<>();
        if (quantity != null) payload.put("quantity", quantity);
        return mvc.perform(post("/api/admin/books/{id}/restock", bookId)
                        .header("Authorization", auth)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(payload)))
                .andReturn();
    }

    @Test
    void lowStockAlertListsOnlyKnownAtOrBelowThresholdAndExcludesUnknown() throws Exception {
        String admin = demoAuth();
        String low = createBook(admin, "low2", 2);
        String zero = createBook(admin, "zero", 0);
        String high = createBook(admin, "high9", 9);

        MvcResult res = mvc.perform(get("/api/admin/books/low-stock")
                        .header("Authorization", admin))
                .andExpect(status().isOk()).andReturn();
        JsonNode d = data(res);
        assertEquals(5, d.path("threshold").asInt());
        int total = d.path("total").asInt();
        int out = d.path("outOfStockCount").asInt();
        int lowCount = d.path("lowStockCount").asInt();
        assertEquals(d.path("items").size(), total);
        assertEquals(total, out + lowCount);
        assertTrue(out >= 1);
        assertTrue(lowCount >= 1);
        assertTrue(d.path("unknownCount").asInt() >= 1); // demo-book-10 库存未知

        List<String> ids = idsOf(d);
        assertTrue(ids.contains(low));
        assertTrue(ids.contains(zero));
        assertFalse(ids.contains(high));
        assertFalse(ids.contains(UNKNOWN_BOOK));

        int previous = -1;
        for (JsonNode item : d.path("items")) {
            assertFalse(item.path("stock").isNull());
            int stock = item.path("stock").asInt();
            assertTrue(stock >= 0 && stock <= 5);
            assertTrue(stock >= previous, "预警明细应按库存升序");
            previous = stock;
            assertTrue(item.has("reviewCount"));
        }
    }

    @Test
    void thresholdOverrideAndIllegalThresholdReturns400() throws Exception {
        String admin = demoAuth();
        String low = createBook(admin, "th2", 2);
        String mid = createBook(admin, "th4", 4);
        String high = createBook(admin, "th9", 9);

        MvcResult res3 = mvc.perform(get("/api/admin/books/low-stock?threshold=3")
                        .header("Authorization", admin))
                .andExpect(status().isOk()).andReturn();
        JsonNode d3 = data(res3);
        assertEquals(3, d3.path("threshold").asInt());
        List<String> ids3 = idsOf(d3);
        assertTrue(ids3.contains(low));
        assertFalse(ids3.contains(mid));
        assertFalse(ids3.contains(high));
        for (JsonNode item : d3.path("items")) {
            assertTrue(item.path("stock").asInt() <= 3);
        }

        MvcResult res0 = mvc.perform(get("/api/admin/books/low-stock?threshold=0")
                        .header("Authorization", admin))
                .andExpect(status().isOk()).andReturn();
        JsonNode d0 = data(res0);
        assertEquals(0, d0.path("threshold").asInt());
        assertEquals(0, d0.path("lowStockCount").asInt());
        assertEquals(d0.path("total").asInt(), d0.path("outOfStockCount").asInt());
        List<String> ids0 = idsOf(d0);
        assertFalse(ids0.contains(low));
        assertFalse(ids0.contains(mid));
        for (JsonNode item : d0.path("items")) {
            assertEquals(0, item.path("stock").asInt());
        }

        for (String bad : List.of("abc", "-1", "101", "1.5")) {
            MvcResult badRes = mvc.perform(get("/api/admin/books/low-stock?threshold=" + bad)
                            .header("Authorization", admin))
                    .andExpect(status().isBadRequest()).andReturn();
            assertTrue(messageOf(badRes).contains("阈值"), "非法阈值应给人话提示，实际：" + messageOf(badRes));
        }
    }

    @Test
    void restockIncreasesStockAtomicallyAndWritesAudit() throws Exception {
        String admin = demoAuth();
        String id = createBook(admin, "restock", 2);

        MvcResult first = restock(admin, id, 5);
        assertEquals(200, first.getResponse().getStatus());
        JsonNode firstData = data(first);
        assertEquals(id, firstData.path("id").asText());
        assertEquals(7, firstData.path("stock").asInt());
        assertEquals(7, bookRepository.findById(id).orElseThrow().getStock());

        MvcResult second = restock(admin, id, 3);
        assertEquals(200, second.getResponse().getStatus());
        assertEquals(10, data(second).path("stock").asInt());
        assertEquals(10, bookRepository.findById(id).orElseThrow().getStock());

        // 已高于默认阈值 5，不再出现在预警列表
        MvcResult alerts = mvc.perform(get("/api/admin/books/low-stock")
                        .header("Authorization", admin))
                .andExpect(status().isOk()).andReturn();
        assertFalse(idsOf(data(alerts)).contains(id));

        // 审计动作 BOOK_RESTOCK 留痕：操作者取登录会话 demo，摘要含补货数量与当前库存
        MvcResult auditRes = mvc.perform(get("/api/admin/audit-logs?action=BOOK_RESTOCK&page=1&size=100")
                        .header("Authorization", admin))
                .andExpect(status().isOk()).andReturn();
        long rows = 0;
        boolean sawPlus5 = false;
        boolean sawPlus3 = false;
        for (JsonNode row : data(auditRes).path("items")) {
            if (!id.equals(row.path("targetId").asText())) continue;
            rows++;
            assertEquals("demo", row.path("adminUsername").asText());
            assertEquals("BOOK", row.path("targetType").asText());
            assertEquals("BOOK_RESTOCK", row.path("action").asText());
            String summary = row.path("summary").asText();
            if (summary.contains("+5") && summary.contains("当前库存 7")) sawPlus5 = true;
            if (summary.contains("+3") && summary.contains("当前库存 10")) sawPlus3 = true;
        }
        assertEquals(2, rows);
        assertTrue(sawPlus5);
        assertTrue(sawPlus3);
    }

    @Test
    void restockUnknownStockRejectedWithoutFabricating() throws Exception {
        String admin = demoAuth();
        MvcResult res = restock(admin, UNKNOWN_BOOK, 5);
        assertEquals(409, res.getResponse().getStatus());
        assertTrue(messageOf(res).contains("库存未知"));
        assertNull(bookRepository.findById(UNKNOWN_BOOK).orElseThrow().getStock());

        boolean hasAudit = auditRepository.findAll().stream()
                .anyMatch(row -> "BOOK_RESTOCK".equals(row.getAction())
                        && UNKNOWN_BOOK.equals(row.getTargetId()));
        assertFalse(hasAudit, "库存未知被拒绝时不应写补货审计");
    }

    @Test
    void restockMissingBook404AndIllegalQuantity400() throws Exception {
        String admin = demoAuth();
        MvcResult missing = restock(admin, "missing-book-xyz", 5);
        assertEquals(404, missing.getResponse().getStatus());
        assertEquals("图书不存在", messageOf(missing));

        String id = createBook(admin, "qty", 2);
        for (Object badQty : new Object[] { 0, -1, 10000 }) {
            MvcResult bad = restock(admin, id, badQty);
            assertEquals(400, bad.getResponse().getStatus(), "非法数量应 400：" + badQty);
            assertFalse(messageOf(bad).isBlank());
        }
        MvcResult missingQty = restock(admin, id, null);
        assertEquals(400, missingQty.getResponse().getStatus());
        assertTrue(messageOf(missingQty).contains("补货数量"));
        assertEquals(2, bookRepository.findById(id).orElseThrow().getStock());
    }

    @Test
    void lowStockAndRestockRequireAdmin() throws Exception {
        String admin = demoAuth();
        String id = createBook(admin, "auth", 2);

        mvc.perform(get("/api/admin/books/low-stock")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/admin/books/{id}/restock", id)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("quantity", 5))))
                .andExpect(status().isUnauthorized());

        String user = registerNonAdmin();
        mvc.perform(get("/api/admin/books/low-stock").header("Authorization", user))
                .andExpect(status().isForbidden());
        MvcResult forbidden = restock(user, id, 5);
        assertEquals(403, forbidden.getResponse().getStatus());
        assertEquals(2, bookRepository.findById(id).orElseThrow().getStock());
    }
}
