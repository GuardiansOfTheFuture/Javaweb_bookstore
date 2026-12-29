package com.bookstore;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.bookstore.domain.BookEntity;
import com.bookstore.repository.AdminAuditLogRepository;
import com.bookstore.repository.BookRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * 运营台订单服务端分页 + 状态筛选 + 关键词搜索（GET /api/admin/orders 新契约）与导出 q：真实 H2 + MockMvc。
 * 管理员看全部订单，故每例自建带唯一 token 用户名的用户，用 q=token（用户名匹配）隔离本例数据，
 * 自建用户/图书/订单在 @AfterEach 清理，不污染演示种子、不依赖其它测试执行顺序。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
class AdminOrderListPagingApiTest {
    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper mapper;
    @Autowired private JdbcTemplate jdbcTemplate;
    @Autowired private BookRepository bookRepository;
    @Autowired private AdminAuditLogRepository auditRepository;

    private final List<String> createdOrderIds = new ArrayList<>();
    private final List<String> createdBookIds = new ArrayList<>();
    private final List<String> createdUserIds = new ArrayList<>();
    private final Set<String> existingAuditIds = new HashSet<>();

    @BeforeEach
    void snapshotAudit() {
        existingAuditIds.clear();
        auditRepository.findAll().forEach(row -> existingAuditIds.add(row.getId()));
    }

    @AfterEach
    void tearDown() {
        for (String orderId : createdOrderIds) {
            jdbcTemplate.update("delete from orderitem where order_id = ?", orderId);
        }
        for (String orderId : createdOrderIds) {
            jdbcTemplate.update("delete from orders where id = ?", orderId);
        }
        createdOrderIds.clear();
        for (String bookId : createdBookIds) {
            jdbcTemplate.update("delete from cart_item where book_id = ?", bookId);
            jdbcTemplate.update("delete from book where id = ?", bookId);
        }
        createdBookIds.clear();
        for (String userId : createdUserIds) {
            jdbcTemplate.update("delete from auth_session where user_id = ?", userId);
            jdbcTemplate.update("delete from \"user\" where id = ?", userId);
        }
        createdUserIds.clear();
        auditRepository.findAll().stream()
                .filter(row -> !existingAuditIds.contains(row.getId()))
                .forEach(auditRepository::delete);
    }

    // ---------------- 辅助方法 ----------------

    private JsonNode data(MvcResult result) throws Exception {
        return mapper.readTree(result.getResponse().getContentAsString()).path("data");
    }

    private String messageOf(MvcResult result) throws Exception {
        return mapper.readTree(result.getResponse().getContentAsString()).path("message").asText();
    }

    private String adminAuth() throws Exception {
        MvcResult res = mvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "username", "demo", "password", "demo123456"))))
                .andExpect(status().isOk()).andReturn();
        return "Bearer " + data(res).path("token").asText();
    }

    private String uniqueToken() {
        return UUID.randomUUID().toString().substring(0, 8);
    }

    /** 注册全新非管理员用户，用户名含唯一 token；返回 [userId, Authorization 头, username, token]。 */
    private String[] registerUser() throws Exception {
        String tok = uniqueToken();
        String username = "aol-" + tok;
        MvcResult res = mvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "username", username, "password", "secret123",
                                "phone", "010-33334444", "cellphone", "13922223333",
                                "email", username + "@example.com", "address", "运营台分页测试地址 1 号"))))
                .andExpect(status().isOk()).andReturn();
        String userId = data(res).path("user").path("id").asText();
        createdUserIds.add(userId);
        return new String[]{userId, "Bearer " + data(res).path("token").asText(), username, tok};
    }

    private String createBook(String exactName) {
        BookEntity b = new BookEntity();
        String id = "aol-b-" + UUID.randomUUID().toString().substring(0, 12);
        b.setId(id);
        b.setName(exactName);
        b.setAuthor("运营台分页测试作者");
        b.setPrice(10.0);
        b.setStock(5);
        bookRepository.save(b);
        createdBookIds.add(id);
        return id;
    }

    /** 直接落库订单与订单行（可指定 id/时间/status/state，含 status=null 历史行）。 */
    private String insertOrder(String userId, String orderId, LocalDateTime ordertime,
                               String status, Boolean state, List<String> bookIds) {
        jdbcTemplate.update("insert into orders (id, ordertime, price, state, status, user_id) values (?, ?, ?, ?, ?, ?)",
                orderId, Timestamp.valueOf(ordertime), 10.0 * Math.max(1, bookIds.size()), state, status, userId);
        for (String bookId : bookIds) {
            jdbcTemplate.update("insert into orderitem (id, quantity, price, order_id, book_id) values (?, ?, ?, ?, ?)",
                    UUID.randomUUID().toString(), 1, 10.0, orderId, bookId);
        }
        createdOrderIds.add(orderId);
        return orderId;
    }

    private String insertOrder(String userId, LocalDateTime ordertime, String status, Boolean state,
                               List<String> bookIds) {
        return insertOrder(userId, "aol-o-" + UUID.randomUUID().toString().substring(0, 16),
                ordertime, status, state, bookIds);
    }

    private MvcResult getAdminOrders(String auth, Map<String, String> params) throws Exception {
        MockHttpServletRequestBuilder builder = get("/api/admin/orders");
        if (auth != null) builder.header("Authorization", auth);
        params.forEach(builder::param);
        return mvc.perform(builder).andReturn();
    }

    private JsonNode okPage(String admin, Map<String, String> params) throws Exception {
        MvcResult res = getAdminOrders(admin, params);
        assertEquals(200, res.getResponse().getStatus(), "应 200，实际消息：" + messageOf(res));
        return data(res);
    }

    private List<String> idsOf(JsonNode page) {
        List<String> ids = new ArrayList<>();
        page.path("items").forEach(item -> ids.add(item.path("id").asText()));
        return ids;
    }

    // ---------------- 分页 ----------------

    @Test
    void paginationSplitsNewestFirstWithoutOverlapOrGap() throws Exception {
        String admin = adminAuth();
        String[] user = registerUser();
        String book = createBook("运营分页书-" + uniqueToken());
        List<String> created = new ArrayList<>();
        LocalDateTime base = LocalDateTime.of(2026, 12, 1, 10, 0);
        for (int i = 0; i < 12; i++) {
            created.add(insertOrder(user[0], base.plusMinutes(i), "PENDING", false, List.of(book)));
        }
        JsonNode page1 = okPage(admin, Map.of("q", user[3], "page", "1", "size", "10"));
        assertEquals(12, page1.path("totalElements").asLong());
        assertEquals(2, page1.path("totalPages").asInt());
        assertEquals(1, page1.path("page").asInt());
        assertEquals(10, page1.path("size").asInt());
        assertEquals(10, page1.path("items").size());
        assertEquals(created.get(11), page1.path("items").get(0).path("id").asText(), "倒序：最新一笔在最前");
        assertEquals(created.get(2), page1.path("items").get(9).path("id").asText());

        JsonNode page2 = okPage(admin, Map.of("q", user[3], "page", "2", "size", "10"));
        assertEquals(2, page2.path("items").size());
        assertEquals(created.get(1), page2.path("items").get(0).path("id").asText());
        assertEquals(created.get(0), page2.path("items").get(1).path("id").asText());

        Set<String> union = new HashSet<>(idsOf(page1));
        union.addAll(idsOf(page2));
        assertEquals(new HashSet<>(created), union, "两页合起来应无重复无遗漏");
    }

    @Test
    void sameOrdertimeFallsBackToIdDescStableOrder() throws Exception {
        String admin = adminAuth();
        String[] user = registerUser();
        String book = createBook("运营同刻书-" + uniqueToken());
        LocalDateTime same = LocalDateTime.of(2026, 12, 2, 10, 0);
        String tok = uniqueToken();
        insertOrder(user[0], "aol-same-a-" + tok, same, "PENDING", false, List.of(book));
        insertOrder(user[0], "aol-same-c-" + tok, same, "PENDING", false, List.of(book));
        insertOrder(user[0], "aol-same-b-" + tok, same, "PENDING", false, List.of(book));
        JsonNode page = okPage(admin, Map.of("q", user[3], "size", "10"));
        assertEquals(List.of("aol-same-c-" + tok, "aol-same-b-" + tok, "aol-same-a-" + tok), idsOf(page));
    }

    @Test
    void defaultsAndClampingAndPageBeyondTotal() throws Exception {
        String admin = adminAuth();
        String[] user = registerUser();
        String book = createBook("运营钳制书-" + uniqueToken());
        LocalDateTime base = LocalDateTime.of(2026, 12, 3, 10, 0);
        for (int i = 0; i < 3; i++) {
            insertOrder(user[0], base.plusMinutes(i), "PENDING", false, List.of(book));
        }
        // 无参数默认 page=1、size=10（全量口径只断言结构，不断言总数，共享库总数不固定）
        JsonNode defaults = okPage(admin, Map.of());
        assertEquals(1, defaults.path("page").asInt());
        assertEquals(10, defaults.path("size").asInt());
        assertTrue(defaults.path("items").size() <= 10);
        assertTrue(defaults.path("totalElements").asLong() >= defaults.path("items").size());

        JsonNode isolated = okPage(admin, Map.of("q", user[3]));
        assertEquals(1, isolated.path("page").asInt());
        assertEquals(10, isolated.path("size").asInt());
        assertEquals(3, isolated.path("items").size());

        JsonNode bigSize = okPage(admin, Map.of("q", user[3], "size", "999"));
        assertEquals(50, bigSize.path("size").asInt(), "size 超上限钳到 50");
        assertEquals(3, bigSize.path("items").size());
        JsonNode zeroSize = okPage(admin, Map.of("q", user[3], "size", "0"));
        assertEquals(1, zeroSize.path("size").asInt(), "size<1 钳到 1");
        assertEquals(1, zeroSize.path("items").size());
        assertEquals(3, zeroSize.path("totalPages").asInt());
        JsonNode zeroPage = okPage(admin, Map.of("q", user[3], "page", "0"));
        assertEquals(1, zeroPage.path("page").asInt(), "page<1 钳到 1");
        assertEquals(3, zeroPage.path("items").size());

        JsonNode beyond = okPage(admin, Map.of("q", user[3], "page", "99", "size", "10"));
        assertEquals(0, beyond.path("items").size(), "超页空 items");
        assertEquals(3, beyond.path("totalElements").asLong(), "超页 total 仍真实");
        assertEquals(1, beyond.path("totalPages").asInt());
        assertEquals(99, beyond.path("page").asInt());
    }

    @Test
    void nonNumericPageOrSizeReturns400() throws Exception {
        String admin = adminAuth();
        MvcResult badPage = getAdminOrders(admin, Map.of("page", "abc"));
        assertEquals(400, badPage.getResponse().getStatus());
        assertTrue(messageOf(badPage).contains("参数"), "应为人话 400：" + messageOf(badPage));
        MvcResult badSize = getAdminOrders(admin, Map.of("size", "1.5"));
        assertEquals(400, badSize.getResponse().getStatus());
    }

    // ---------------- 状态筛选 / state 兼容 / 历史推导 ----------------

    @Test
    void statusFilterReturnsEachStateOnly() throws Exception {
        String admin = adminAuth();
        String[] user = registerUser();
        String book = createBook("运营四态书-" + uniqueToken());
        LocalDateTime base = LocalDateTime.of(2026, 12, 4, 10, 0);
        String pending = insertOrder(user[0], base, "PENDING", false, List.of(book));
        String shipped = insertOrder(user[0], base.plusMinutes(1), "SHIPPED", true, List.of(book));
        String completed = insertOrder(user[0], base.plusMinutes(2), "COMPLETED", true, List.of(book));
        String cancelled = insertOrder(user[0], base.plusMinutes(3), "CANCELLED", false, List.of(book));

        assertEquals(List.of(pending), idsOf(okPage(admin, Map.of("q", user[3], "status", "PENDING"))));
        assertEquals(List.of(shipped), idsOf(okPage(admin, Map.of("q", user[3], "status", "SHIPPED"))));
        assertEquals(List.of(completed), idsOf(okPage(admin, Map.of("q", user[3], "status", "COMPLETED"))));
        JsonNode cancelledPage = okPage(admin, Map.of("q", user[3], "status", "CANCELLED"));
        assertEquals(List.of(cancelled), idsOf(cancelledPage));
        assertEquals("已取消", cancelledPage.path("items").get(0).path("statusLabel").asText());
        assertEquals(4, okPage(admin, Map.of("q", user[3])).path("totalElements").asLong());
    }

    @Test
    void legacyNullStatusClassifiedByStateDerivation() throws Exception {
        String admin = adminAuth();
        String[] user = registerUser();
        String book = createBook("运营历史书-" + uniqueToken());
        LocalDateTime base = LocalDateTime.of(2026, 12, 5, 10, 0);
        String nullFalse = insertOrder(user[0], base, null, false, List.of(book));
        String nullTrue = insertOrder(user[0], base.plusMinutes(1), null, true, List.of(book));
        String nullNull = insertOrder(user[0], base.plusMinutes(2), null, null, List.of(book));

        JsonNode pendingPage = okPage(admin, Map.of("q", user[3], "status", "PENDING"));
        assertEquals(Set.of(nullFalse, nullNull), new HashSet<>(idsOf(pendingPage)),
                "status=null 且 state=false/null 应归入 PENDING");
        pendingPage.path("items").forEach(item ->
                assertEquals("PENDING", item.path("status").asText(), "DTO status 应与筛选推导一致"));

        JsonNode shippedPage = okPage(admin, Map.of("q", user[3], "status", "SHIPPED"));
        assertEquals(List.of(nullTrue), idsOf(shippedPage), "status=null 且 state=true 应归入 SHIPPED");
        assertEquals("SHIPPED", shippedPage.path("items").get(0).path("status").asText());

        assertEquals(0, okPage(admin, Map.of("q", user[3], "status", "COMPLETED")).path("totalElements").asLong());
        assertEquals(0, okPage(admin, Map.of("q", user[3], "status", "CANCELLED")).path("totalElements").asLong());
    }

    @Test
    void legacyStateSemanticsIncludeDerivedAndStatusWinsOverState() throws Exception {
        String admin = adminAuth();
        String[] user = registerUser();
        String book = createBook("运营兼容书-" + uniqueToken());
        LocalDateTime base = LocalDateTime.of(2026, 12, 6, 10, 0);
        String pending = insertOrder(user[0], base, "PENDING", false, List.of(book));
        String shipped = insertOrder(user[0], base.plusMinutes(1), "SHIPPED", true, List.of(book));
        String completed = insertOrder(user[0], base.plusMinutes(2), "COMPLETED", true, List.of(book));
        String cancelled = insertOrder(user[0], base.plusMinutes(3), "CANCELLED", false, List.of(book));
        String nullFalse = insertOrder(user[0], base.plusMinutes(4), null, false, List.of(book));
        String nullTrue = insertOrder(user[0], base.plusMinutes(5), null, true, List.of(book));
        String nullNull = insertOrder(user[0], base.plusMinutes(6), null, null, List.of(book));

        // state=false 只含 PENDING（含推导），绝不混入已取消
        JsonNode falsePage = okPage(admin, Map.of("q", user[3], "state", "false"));
        assertEquals(Set.of(pending, nullFalse, nullNull), new HashSet<>(idsOf(falsePage)));
        falsePage.path("items").forEach(item -> assertEquals("PENDING", item.path("status").asText()));

        // state=true 含 SHIPPED+COMPLETED（含推导的 SHIPPED）
        JsonNode truePage = okPage(admin, Map.of("q", user[3], "state", "true"));
        assertEquals(Set.of(shipped, completed, nullTrue), new HashSet<>(idsOf(truePage)));

        // status 与 state 同给时 status 优先
        assertEquals(List.of(cancelled),
                idsOf(okPage(admin, Map.of("q", user[3], "status", "CANCELLED", "state", "true"))));
        assertEquals(Set.of(pending, nullFalse, nullNull),
                new HashSet<>(idsOf(okPage(admin,
                        Map.of("q", user[3], "status", "PENDING", "state", "true")))));
    }

    @Test
    void invalidStatusReturns400NotAllOrders() throws Exception {
        String admin = adminAuth();
        MvcResult lower = getAdminOrders(admin, Map.of("status", "pending"));
        assertEquals(400, lower.getResponse().getStatus(), "小写 status 应 400");
        assertTrue(messageOf(lower).contains("订单状态"), messageOf(lower));
        MvcResult unknown = getAdminOrders(admin, Map.of("status", "BAD"));
        assertEquals(400, unknown.getResponse().getStatus());
        assertTrue(messageOf(unknown).contains("订单状态"), messageOf(unknown));
    }

    // ---------------- 关键词搜索 ----------------

    @Test
    void searchByOrderIdSubstringCaseInsensitive() throws Exception {
        String admin = adminAuth();
        String[] user = registerUser();
        String book = createBook("运营单号书-" + uniqueToken());
        String tok = uniqueToken().toUpperCase();
        String target = insertOrder(user[0], "AOLQ-" + tok + "-001",
                LocalDateTime.of(2026, 12, 7, 10, 0), "PENDING", false, List.of(book));
        insertOrder(user[0], LocalDateTime.of(2026, 12, 7, 11, 0), "PENDING", false, List.of(book));
        JsonNode page = okPage(admin, Map.of("q", tok.toLowerCase()));
        assertEquals(List.of(target), idsOf(page));
        assertEquals(1, page.path("totalElements").asLong());
    }

    @Test
    void searchByBookNameSubstringCaseInsensitive() throws Exception {
        String admin = adminAuth();
        String[] user = registerUser();
        String tok = uniqueToken();
        String alphaBook = createBook("GammaDelta 运营算法-" + tok);
        String otherBook = createBook("运营无关书-" + uniqueToken());
        String target = insertOrder(user[0], LocalDateTime.of(2026, 12, 8, 10, 0),
                "PENDING", false, List.of(alphaBook));
        insertOrder(user[0], LocalDateTime.of(2026, 12, 8, 11, 0), "PENDING", false, List.of(otherBook));
        assertEquals(List.of(target), idsOf(okPage(admin, Map.of("q", "gammadelta"))));
        assertEquals(List.of(target), idsOf(okPage(admin, Map.of("q", "运营算法"))));
        assertEquals(List.of(target), idsOf(okPage(admin, Map.of("q", "  GammaDelta  "))), "首尾空白 trim 后仍生效");
    }

    @Test
    void searchByUsernameSubstringCaseInsensitive() throws Exception {
        String admin = adminAuth();
        String[] user = registerUser();
        String[] other = registerUser();
        String book = createBook("运营用户名书-" + uniqueToken());
        String mine = insertOrder(user[0], LocalDateTime.of(2026, 12, 9, 10, 0),
                "PENDING", false, List.of(book));
        insertOrder(other[0], LocalDateTime.of(2026, 12, 9, 11, 0), "PENDING", false, List.of(book));
        // 用户名子串（大写查询）只命中该用户订单
        JsonNode page = okPage(admin, Map.of("q", user[3].toUpperCase()));
        assertEquals(List.of(mine), idsOf(page));
        assertEquals(user[2], page.path("items").get(0).path("username").asText());
    }

    @Test
    void multiLineOrderMatchingSameKeywordAppearsOnceWithCorrectTotal() throws Exception {
        String admin = adminAuth();
        String[] user = registerUser();
        String tok = uniqueToken();
        String bookA = createBook("运营同词甲-" + tok);
        String bookB = createBook("运营同词乙-" + tok);
        String multi = insertOrder(user[0], LocalDateTime.of(2026, 12, 10, 10, 0),
                "PENDING", false, List.of(bookA, bookB));
        String single = insertOrder(user[0], LocalDateTime.of(2026, 12, 10, 11, 0),
                "PENDING", false, List.of(bookA));
        JsonNode page = okPage(admin, Map.of("q", tok));
        assertEquals(2, page.path("totalElements").asLong(), "一单多行同词只算一单");
        assertEquals(List.of(single, multi), idsOf(page));
        assertEquals(2, page.path("items").get(1).path("items").size(), "多行单明细仍完整组装");
        JsonNode p1 = okPage(admin, Map.of("q", tok, "size", "1", "page", "1"));
        JsonNode p2 = okPage(admin, Map.of("q", tok, "size", "1", "page", "2"));
        assertEquals(2, p1.path("totalPages").asInt());
        assertEquals(List.of(single), idsOf(p1));
        assertEquals(List.of(multi), idsOf(p2));
    }

    @Test
    void likeWildcardsMatchedLiterally() throws Exception {
        String admin = adminAuth();
        String[] user = registerUser();
        String tok = uniqueToken();
        String percentBook = createBook("200%运营好书-" + tok);
        String thousandBook = createBook("2000运营好书-" + tok);
        String underscoreBook = createBook("c_d运营手册-" + tok);
        String cxdBook = createBook("cxd运营手册-" + tok);
        String bangBook = createBook("hey!运营指南-" + tok);
        String heyxBook = createBook("heyx运营指南-" + tok);
        LocalDateTime base = LocalDateTime.of(2026, 12, 11, 10, 0);
        String percentOrder = insertOrder(user[0], base, "PENDING", false, List.of(percentBook));
        insertOrder(user[0], base.plusMinutes(1), "PENDING", false, List.of(thousandBook));
        String underscoreOrder = insertOrder(user[0], base.plusMinutes(2), "PENDING", false, List.of(underscoreBook));
        insertOrder(user[0], base.plusMinutes(3), "PENDING", false, List.of(cxdBook));
        String bangOrder = insertOrder(user[0], base.plusMinutes(4), "PENDING", false, List.of(bangBook));
        insertOrder(user[0], base.plusMinutes(5), "PENDING", false, List.of(heyxBook));

        assertEquals(List.of(percentOrder), idsOf(okPage(admin, Map.of("q", "200%"))),
                "% 应按字面匹配，不误伤 2000");
        assertEquals(List.of(underscoreOrder), idsOf(okPage(admin, Map.of("q", "c_d"))),
                "_ 应按字面匹配，不误伤 cxd");
        assertEquals(List.of(bangOrder), idsOf(okPage(admin, Map.of("q", "hey!"))),
                "! 应按字面匹配，不误伤 heyx");
    }

    @Test
    void noMatchReturnsEmptyPageAndBlankQueryIgnored() throws Exception {
        String admin = adminAuth();
        String[] user = registerUser();
        String book = createBook("运营无匹配书-" + uniqueToken());
        insertOrder(user[0], LocalDateTime.of(2026, 12, 12, 10, 0), "PENDING", false, List.of(book));
        JsonNode page = okPage(admin, Map.of("q", "不存在的运营关键词xyz" + uniqueToken()));
        assertEquals(0, page.path("totalElements").asLong());
        assertEquals(0, page.path("totalPages").asInt());
        assertEquals(0, page.path("items").size());
        // 纯空白 q 视为不搜索（全量第一页结构正常）
        JsonNode blank = okPage(admin, Map.of("q", "   "));
        assertTrue(blank.path("totalElements").asLong() > 0);
        assertTrue(blank.path("items").size() > 0);
    }

    @Test
    void deletedBookLineDoesNotMatchByNameButOrderStillSearchableByIdAndUsername() throws Exception {
        String admin = adminAuth();
        String[] user = registerUser();
        String tok = uniqueToken();
        String book = createBook("AdminDeletedBook-" + tok);
        String orderId = insertOrder(user[0], LocalDateTime.of(2026, 12, 13, 10, 0),
                "PENDING", false, List.of(book));
        // 模拟图书被删：同一连接内临时关闭 H2 引用完整性后删书，留下悬空 book_id 引用
        // （不依赖外键约束名，共享测试库中约束名可能与生成名不一致）
        jdbcTemplate.execute((java.sql.Connection con) -> {
            try (java.sql.Statement st = con.createStatement()) {
                st.execute("SET REFERENTIAL_INTEGRITY FALSE");
                try (java.sql.PreparedStatement ps = con.prepareStatement("delete from book where id = ?")) {
                    ps.setString(1, book);
                    ps.executeUpdate();
                } finally {
                    st.execute("SET REFERENTIAL_INTEGRITY TRUE");
                }
            }
            return null;
        });
        createdBookIds.remove(book);

        assertEquals(0, okPage(admin, Map.of("q", "AdminDeletedBook-" + tok)).path("totalElements").asLong(),
                "已删书不参与书名匹配");
        JsonNode byId = okPage(admin, Map.of("q", orderId.substring(0, 12)));
        assertEquals(List.of(orderId), idsOf(byId), "订单号仍可搜到且不报错");
        assertEquals("（图书已删除）",
                byId.path("items").get(0).path("items").get(0).path("bookName").asText());
        assertEquals(List.of(orderId), idsOf(okPage(admin, Map.of("q", user[3]))),
                "用户名仍可搜到已删书订单");
    }

    // ---------------- 鉴权 / 组合 / 字段 / 导出 ----------------

    @Test
    void unauthenticated401AndNonAdmin403() throws Exception {
        MvcResult unauth = getAdminOrders(null, Map.of());
        assertEquals(401, unauth.getResponse().getStatus());
        String[] user = registerUser();
        MvcResult forbidden = getAdminOrders(user[1], Map.of());
        assertEquals(403, forbidden.getResponse().getStatus(), "非管理员应 403");
        MvcResult unauthExport = mvc.perform(get("/api/admin/orders/export").param("q", "x")).andReturn();
        assertEquals(401, unauthExport.getResponse().getStatus());
        MvcResult forbiddenExport = mvc.perform(get("/api/admin/orders/export")
                .header("Authorization", user[1]).param("q", "x")).andReturn();
        assertEquals(403, forbiddenExport.getResponse().getStatus());
    }

    @Test
    void statusKeywordAndPaginationCombine() throws Exception {
        String admin = adminAuth();
        String[] user = registerUser();
        String tok = uniqueToken();
        String tokenBook = createBook("运营组合书-" + tok);
        String otherBook = createBook("运营组合外书-" + uniqueToken());
        LocalDateTime base = LocalDateTime.of(2026, 12, 14, 10, 0);
        List<String> shippedToken = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            shippedToken.add(insertOrder(user[0], base.plusMinutes(i), "SHIPPED", true, List.of(tokenBook)));
        }
        insertOrder(user[0], base.plusMinutes(10), "PENDING", false, List.of(tokenBook));
        insertOrder(user[0], base.plusMinutes(11), "PENDING", false, List.of(tokenBook));
        insertOrder(user[0], base.plusMinutes(12), "SHIPPED", true, List.of(otherBook));

        JsonNode p1 = okPage(admin, Map.of("status", "SHIPPED", "q", tok, "size", "2", "page", "1"));
        assertEquals(3, p1.path("totalElements").asLong());
        assertEquals(2, p1.path("totalPages").asInt());
        assertEquals(List.of(shippedToken.get(2), shippedToken.get(1)), idsOf(p1));
        JsonNode p2 = okPage(admin, Map.of("status", "SHIPPED", "q", tok, "size", "2", "page", "2"));
        assertEquals(List.of(shippedToken.get(0)), idsOf(p2));
    }

    @Test
    void listItemsKeepFullOrderFields() throws Exception {
        String admin = adminAuth();
        String[] user = registerUser();
        String book = createBook("运营快照书-" + uniqueToken());
        String orderId = "aol-snap-" + uniqueToken();
        jdbcTemplate.update("insert into orders (id, ordertime, price, state, status, user_id, "
                        + "receiver_name, receiver_phone, shipping_address) values (?, ?, ?, ?, ?, ?, ?, ?, ?)",
                orderId, Timestamp.valueOf(LocalDateTime.of(2026, 12, 15, 10, 0)), 20.0, false, "PENDING",
                user[0], "李四", "13900002222", "运营路 9 号");
        createdOrderIds.add(orderId);
        jdbcTemplate.update("insert into orderitem (id, quantity, price, order_id, book_id) values (?, ?, ?, ?, ?)",
                UUID.randomUUID().toString(), 2, 20.0, orderId, book);

        JsonNode item = okPage(admin, Map.of("q", orderId)).path("items").get(0);
        assertEquals(orderId, item.path("id").asText());
        assertEquals("PENDING", item.path("status").asText());
        assertEquals("待发货", item.path("statusLabel").asText());
        assertEquals("待发货", item.path("stateLabel").asText());
        assertFalse(item.path("state").asBoolean());
        assertEquals(user[0], item.path("userId").asText());
        assertEquals(user[2], item.path("username").asText());
        assertEquals("李四", item.path("receiverName").asText());
        assertEquals("13900002222", item.path("receiverPhone").asText());
        assertEquals("运营路 9 号", item.path("shippingAddress").asText());
        assertEquals(20.0, item.path("price").asDouble());
        assertTrue(item.path("ordertime").asText().startsWith("2026-12-15"));
        assertTrue(item.path("shippedAt").isNull());
        assertTrue(item.path("completedAt").isNull());
        assertTrue(item.path("cancelledAt").isNull());
        assertEquals(1, item.path("items").size());
        assertEquals(2, item.path("items").get(0).path("quantity").asInt());
        assertTrue(item.path("items").get(0).path("bookName").asText().startsWith("运营快照书-"));
    }

    @Test
    void exportWithKeywordOnlyHitsAndNotPaginated() throws Exception {
        String admin = adminAuth();
        String[] user = registerUser();
        String[] other = registerUser();
        String book = createBook("运营导出书-" + uniqueToken());
        LocalDateTime base = LocalDateTime.of(2026, 12, 16, 10, 0);
        List<String> mine = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            mine.add(insertOrder(user[0], base.plusMinutes(i), "PENDING", false, List.of(book)));
        }
        String otherOrder = insertOrder(other[0], base.plusMinutes(30), "PENDING", false, List.of(book));

        MvcResult res = mvc.perform(get("/api/admin/orders/export")
                        .header("Authorization", admin).param("q", user[3]))
                .andExpect(status().isOk()).andReturn();
        assertEquals("false", res.getResponse().getHeader("X-Export-Truncated"));
        byte[] bytes = res.getResponse().getContentAsByteArray();
        String csv = new String(bytes, 3, bytes.length - 3, StandardCharsets.UTF_8);
        String[] lines = csv.split("\r\n");
        assertEquals(13, lines.length, "导出不分页：表头 + 12 单（超过列表默认每页 10）");
        for (String id : mine) {
            assertTrue(csv.contains(id), "导出应含命中订单 " + id);
        }
        assertFalse(csv.contains(otherOrder), "导出只含 q 命中行");

        // status + q 组合导出：无该状态命中时只有表头
        MvcResult combo = mvc.perform(get("/api/admin/orders/export")
                        .header("Authorization", admin).param("q", user[3]).param("status", "CANCELLED"))
                .andExpect(status().isOk()).andReturn();
        byte[] comboBytes = combo.getResponse().getContentAsByteArray();
        String comboCsv = new String(comboBytes, 3, comboBytes.length - 3, StandardCharsets.UTF_8);
        assertEquals(1, comboCsv.split("\r\n").length, "status+q 无命中时只有表头");

        // 非法 status 导出与列表同为 400 人话
        MvcResult bad = mvc.perform(get("/api/admin/orders/export")
                        .header("Authorization", admin).param("status", "pending").param("q", user[3]))
                .andReturn();
        assertEquals(400, bad.getResponse().getStatus());
        assertTrue(messageOf(bad).contains("订单状态"), messageOf(bad));
    }
}
