package com.bookstore;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.bookstore.domain.BookEntity;
import com.bookstore.repository.BookRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.Timestamp;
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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * 「我的订单」服务端分页 + 状态筛选 + 关键词搜索（GET /api/orders 新契约）：真实 H2 + MockMvc 集成测试。
 * 自建用户/图书/订单用 UUID 隔离并在 @AfterEach 清理，不污染演示种子、不依赖其它测试执行顺序。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
class OrderListPagingApiTest {
    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper mapper;
    @Autowired private JdbcTemplate jdbcTemplate;
    @Autowired private BookRepository bookRepository;

    private final List<String> createdOrderIds = new ArrayList<>();
    private final List<String> createdBookIds = new ArrayList<>();
    private final List<String> createdUserIds = new ArrayList<>();
    private String droppedOrderItemBookFkName = null;

    @AfterEach
    void tearDown() {
        for (String orderId : createdOrderIds) {
            jdbcTemplate.update("delete from orderitem where order_id = ?", orderId);
        }
        if (droppedOrderItemBookFkName != null) {
            jdbcTemplate.execute("alter table orderitem add constraint \""
                    + droppedOrderItemBookFkName + "\" foreign key (book_id) references book(id)");
            droppedOrderItemBookFkName = null;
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
    }

    // ---------------- 辅助方法 ----------------

    private JsonNode data(MvcResult result) throws Exception {
        return mapper.readTree(result.getResponse().getContentAsString()).path("data");
    }

    private String messageOf(MvcResult result) throws Exception {
        return mapper.readTree(result.getResponse().getContentAsString()).path("message").asText();
    }

    /** 注册全新用户并返回 [userId, Authorization 头]，保证订单列表只含本测试自建数据。 */
    private String[] registerUser() throws Exception {
        String username = "olp-" + UUID.randomUUID().toString().substring(0, 8);
        MvcResult res = mvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "username", username, "password", "secret123",
                                "phone", "010-33334444", "cellphone", "13922223333",
                                "email", username + "@example.com", "address", "分页测试地址 1 号"))))
                .andExpect(status().isOk()).andReturn();
        String userId = data(res).path("user").path("id").asText();
        createdUserIds.add(userId);
        return new String[]{userId, "Bearer " + data(res).path("token").asText()};
    }

    private String createBook(String exactName) {
        BookEntity b = new BookEntity();
        String id = "olp-b-" + UUID.randomUUID().toString().substring(0, 12);
        b.setId(id);
        b.setName(exactName);
        b.setAuthor("分页测试作者");
        b.setPrice(10.0);
        b.setStock(5);
        bookRepository.save(b);
        createdBookIds.add(id);
        return id;
    }

    private String uniqueToken() {
        return UUID.randomUUID().toString().substring(0, 8);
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
        return insertOrder(userId, "olp-o-" + UUID.randomUUID().toString().substring(0, 16),
                ordertime, status, state, bookIds);
    }

    private MvcResult getOrders(String auth, Map<String, String> params) throws Exception {
        MockHttpServletRequestBuilder builder = get("/api/orders");
        if (auth != null) builder.header("Authorization", auth);
        params.forEach(builder::param);
        return mvc.perform(builder).andReturn();
    }

    private JsonNode okPage(String auth, Map<String, String> params) throws Exception {
        MvcResult res = getOrders(auth, params);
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
        String[] user = registerUser();
        String book = createBook("分页书-" + uniqueToken());
        List<String> created = new ArrayList<>();
        LocalDateTime base = LocalDateTime.of(2026, 12, 1, 10, 0);
        for (int i = 0; i < 12; i++) {
            created.add(insertOrder(user[0], base.plusMinutes(i), "PENDING", false, List.of(book)));
        }
        JsonNode page1 = okPage(user[1], Map.of("page", "1", "size", "10"));
        assertEquals(12, page1.path("totalElements").asLong());
        assertEquals(2, page1.path("totalPages").asInt());
        assertEquals(1, page1.path("page").asInt());
        assertEquals(10, page1.path("size").asInt());
        assertEquals(10, page1.path("items").size());
        // 倒序：最新一笔在最前
        assertEquals(created.get(11), page1.path("items").get(0).path("id").asText());
        assertEquals(created.get(2), page1.path("items").get(9).path("id").asText());

        JsonNode page2 = okPage(user[1], Map.of("page", "2", "size", "10"));
        assertEquals(2, page2.path("items").size());
        assertEquals(created.get(1), page2.path("items").get(0).path("id").asText());
        assertEquals(created.get(0), page2.path("items").get(1).path("id").asText());

        Set<String> union = new HashSet<>(idsOf(page1));
        union.addAll(idsOf(page2));
        assertEquals(12, union.size(), "两页合起来应无重复无遗漏");
        assertEquals(new HashSet<>(created), union);
    }

    @Test
    void sameOrdertimeFallsBackToIdDescStableOrder() throws Exception {
        String[] user = registerUser();
        String book = createBook("同刻书-" + uniqueToken());
        LocalDateTime same = LocalDateTime.of(2026, 12, 2, 10, 0);
        String tok = uniqueToken();
        insertOrder(user[0], "olp-same-a-" + tok, same, "PENDING", false, List.of(book));
        insertOrder(user[0], "olp-same-c-" + tok, same, "PENDING", false, List.of(book));
        insertOrder(user[0], "olp-same-b-" + tok, same, "PENDING", false, List.of(book));
        JsonNode page = okPage(user[1], Map.of("size", "10"));
        assertEquals(List.of("olp-same-c-" + tok, "olp-same-b-" + tok, "olp-same-a-" + tok), idsOf(page));
    }

    @Test
    void defaultsAndClampingAndPageBeyondTotal() throws Exception {
        String[] user = registerUser();
        String book = createBook("钳制书-" + uniqueToken());
        LocalDateTime base = LocalDateTime.of(2026, 12, 3, 10, 0);
        for (int i = 0; i < 3; i++) {
            insertOrder(user[0], base.plusMinutes(i), "PENDING", false, List.of(book));
        }
        JsonNode defaults = okPage(user[1], Map.of());
        assertEquals(1, defaults.path("page").asInt());
        assertEquals(10, defaults.path("size").asInt());
        assertEquals(3, defaults.path("items").size());

        // size 超上限钳到 50、size<1 钳到 1、page<1 钳到 1（与图书列表同一口径）
        JsonNode bigSize = okPage(user[1], Map.of("size", "999"));
        assertEquals(50, bigSize.path("size").asInt());
        assertEquals(3, bigSize.path("items").size());
        JsonNode zeroSize = okPage(user[1], Map.of("size", "0"));
        assertEquals(1, zeroSize.path("size").asInt());
        assertEquals(1, zeroSize.path("items").size());
        assertEquals(3, zeroSize.path("totalPages").asInt());
        JsonNode zeroPage = okPage(user[1], Map.of("page", "0"));
        assertEquals(1, zeroPage.path("page").asInt());
        assertEquals(3, zeroPage.path("items").size());

        // page 超出总页数：空 items 但 total 真实
        JsonNode beyond = okPage(user[1], Map.of("page", "99", "size", "10"));
        assertEquals(0, beyond.path("items").size());
        assertEquals(3, beyond.path("totalElements").asLong());
        assertEquals(1, beyond.path("totalPages").asInt());
        assertEquals(99, beyond.path("page").asInt());
    }

    @Test
    void nonNumericPageOrSizeReturns400() throws Exception {
        String[] user = registerUser();
        MvcResult badPage = getOrders(user[1], Map.of("page", "abc"));
        assertEquals(400, badPage.getResponse().getStatus());
        assertTrue(messageOf(badPage).contains("参数"), "应为人话 400：" + messageOf(badPage));
        MvcResult badSize = getOrders(user[1], Map.of("size", "1.5"));
        assertEquals(400, badSize.getResponse().getStatus());
    }

    // ---------------- 状态筛选 ----------------

    @Test
    void statusFilterReturnsEachStateOnly() throws Exception {
        String[] user = registerUser();
        String book = createBook("四态书-" + uniqueToken());
        LocalDateTime base = LocalDateTime.of(2026, 12, 4, 10, 0);
        String pending = insertOrder(user[0], base, "PENDING", false, List.of(book));
        String shipped = insertOrder(user[0], base.plusMinutes(1), "SHIPPED", true, List.of(book));
        String completed = insertOrder(user[0], base.plusMinutes(2), "COMPLETED", true, List.of(book));
        String cancelled = insertOrder(user[0], base.plusMinutes(3), "CANCELLED", false, List.of(book));

        assertEquals(List.of(pending), idsOf(okPage(user[1], Map.of("status", "PENDING"))));
        assertEquals(List.of(shipped), idsOf(okPage(user[1], Map.of("status", "SHIPPED"))));
        assertEquals(List.of(completed), idsOf(okPage(user[1], Map.of("status", "COMPLETED"))));
        JsonNode cancelledPage = okPage(user[1], Map.of("status", "CANCELLED"));
        assertEquals(List.of(cancelled), idsOf(cancelledPage));
        assertEquals("已取消", cancelledPage.path("items").get(0).path("statusLabel").asText());
        assertEquals(4, okPage(user[1], Map.of()).path("totalElements").asLong());
    }

    @Test
    void legacyNullStatusClassifiedByStateDerivation() throws Exception {
        String[] user = registerUser();
        String book = createBook("历史书-" + uniqueToken());
        LocalDateTime base = LocalDateTime.of(2026, 12, 5, 10, 0);
        String nullFalse = insertOrder(user[0], base, null, false, List.of(book));
        String nullTrue = insertOrder(user[0], base.plusMinutes(1), null, true, List.of(book));
        String nullNull = insertOrder(user[0], base.plusMinutes(2), null, null, List.of(book));

        JsonNode pendingPage = okPage(user[1], Map.of("status", "PENDING"));
        assertEquals(Set.of(nullFalse, nullNull), new HashSet<>(idsOf(pendingPage)));
        pendingPage.path("items").forEach(item ->
                assertEquals("PENDING", item.path("status").asText(), "DTO status 应与筛选推导一致"));

        JsonNode shippedPage = okPage(user[1], Map.of("status", "SHIPPED"));
        assertEquals(List.of(nullTrue), idsOf(shippedPage));
        assertEquals("SHIPPED", shippedPage.path("items").get(0).path("status").asText());

        assertEquals(0, okPage(user[1], Map.of("status", "COMPLETED")).path("totalElements").asLong());
        assertEquals(0, okPage(user[1], Map.of("status", "CANCELLED")).path("totalElements").asLong());
    }

    @Test
    void invalidStatusReturns400NotAllOrders() throws Exception {
        String[] user = registerUser();
        String book = createBook("非法状态书-" + uniqueToken());
        insertOrder(user[0], LocalDateTime.of(2026, 12, 6, 10, 0), "PENDING", false, List.of(book));
        MvcResult lower = getOrders(user[1], Map.of("status", "pending"));
        assertEquals(400, lower.getResponse().getStatus(), "小写 status 与管理员筛选同口径应 400");
        assertTrue(messageOf(lower).contains("订单状态"), messageOf(lower));
        MvcResult unknown = getOrders(user[1], Map.of("status", "FOO"));
        assertEquals(400, unknown.getResponse().getStatus());
        assertTrue(messageOf(unknown).contains("订单状态"), messageOf(unknown));
    }

    // ---------------- 关键词搜索 ----------------

    @Test
    void searchByOrderIdSubstringCaseInsensitive() throws Exception {
        String[] user = registerUser();
        String book = createBook("单号书-" + uniqueToken());
        String tok = uniqueToken().toUpperCase();
        String target = insertOrder(user[0], "OMQ-" + tok + "-001",
                LocalDateTime.of(2026, 12, 7, 10, 0), "PENDING", false, List.of(book));
        insertOrder(user[0], LocalDateTime.of(2026, 12, 7, 11, 0), "PENDING", false, List.of(book));
        JsonNode page = okPage(user[1], Map.of("q", tok.toLowerCase()));
        assertEquals(List.of(target), idsOf(page));
        assertEquals(1, page.path("totalElements").asLong());
    }

    @Test
    void searchByBookNameSubstringCaseInsensitive() throws Exception {
        String[] user = registerUser();
        String tok = uniqueToken();
        String alphaBook = createBook("AlphaBeta 算法导论-" + tok);
        String otherBook = createBook("完全无关的书-" + tok);
        String target = insertOrder(user[0], LocalDateTime.of(2026, 12, 8, 10, 0),
                "PENDING", false, List.of(alphaBook));
        insertOrder(user[0], LocalDateTime.of(2026, 12, 8, 11, 0), "PENDING", false, List.of(otherBook));
        assertEquals(List.of(target), idsOf(okPage(user[1], Map.of("q", "alphabeta"))));
        assertEquals(List.of(target), idsOf(okPage(user[1], Map.of("q", "算法"))));
        // 首尾空白 trim 后仍生效
        assertEquals(List.of(target), idsOf(okPage(user[1], Map.of("q", "  AlphaBeta  "))));
    }

    @Test
    void multiLineOrderMatchingSameKeywordAppearsOnceWithCorrectTotal() throws Exception {
        String[] user = registerUser();
        String tok = uniqueToken();
        String bookA = createBook("同词甲-" + tok);
        String bookB = createBook("同词乙-" + tok);
        String multi = insertOrder(user[0], LocalDateTime.of(2026, 12, 9, 10, 0),
                "PENDING", false, List.of(bookA, bookB));
        String single = insertOrder(user[0], LocalDateTime.of(2026, 12, 9, 11, 0),
                "PENDING", false, List.of(bookA));
        JsonNode page = okPage(user[1], Map.of("q", tok));
        assertEquals(2, page.path("totalElements").asLong(), "一单多行同词只算一单");
        assertEquals(List.of(single, multi), idsOf(page));
        // 明细仍完整组装（多行单两条明细都在）
        assertEquals(2, page.path("items").get(1).path("items").size());
        // 分页口径一致：size=1 两页各一单、不重复
        JsonNode p1 = okPage(user[1], Map.of("q", tok, "size", "1", "page", "1"));
        JsonNode p2 = okPage(user[1], Map.of("q", tok, "size", "1", "page", "2"));
        assertEquals(2, p1.path("totalPages").asInt());
        assertEquals(List.of(single), idsOf(p1));
        assertEquals(List.of(multi), idsOf(p2));
    }

    @Test
    void likeWildcardsMatchedLiterally() throws Exception {
        String[] user = registerUser();
        String tok = uniqueToken();
        String percentBook = createBook("100%好书-" + tok);
        String thousandBook = createBook("1000好书-" + tok);
        String underscoreBook = createBook("a_b手册-" + tok);
        String axbBook = createBook("axb手册-" + tok);
        String bangBook = createBook("wow!指南-" + tok);
        String wowxBook = createBook("wowx指南-" + tok);
        LocalDateTime base = LocalDateTime.of(2026, 12, 10, 10, 0);
        String percentOrder = insertOrder(user[0], base, "PENDING", false, List.of(percentBook));
        insertOrder(user[0], base.plusMinutes(1), "PENDING", false, List.of(thousandBook));
        String underscoreOrder = insertOrder(user[0], base.plusMinutes(2), "PENDING", false, List.of(underscoreBook));
        insertOrder(user[0], base.plusMinutes(3), "PENDING", false, List.of(axbBook));
        String bangOrder = insertOrder(user[0], base.plusMinutes(4), "PENDING", false, List.of(bangBook));
        insertOrder(user[0], base.plusMinutes(5), "PENDING", false, List.of(wowxBook));

        assertEquals(List.of(percentOrder), idsOf(okPage(user[1], Map.of("q", "100%"))),
                "% 应按字面匹配，不误伤 1000");
        assertEquals(List.of(underscoreOrder), idsOf(okPage(user[1], Map.of("q", "a_b"))),
                "_ 应按字面匹配，不误伤 axb");
        assertEquals(List.of(bangOrder), idsOf(okPage(user[1], Map.of("q", "wow!"))),
                "! 应按字面匹配，不误伤 wowx");
    }

    @Test
    void noMatchReturnsEmptyPage() throws Exception {
        String[] user = registerUser();
        String book = createBook("无匹配书-" + uniqueToken());
        insertOrder(user[0], LocalDateTime.of(2026, 12, 11, 10, 0), "PENDING", false, List.of(book));
        JsonNode page = okPage(user[1], Map.of("q", "不存在的关键词xyz" + uniqueToken()));
        assertEquals(0, page.path("totalElements").asLong());
        assertEquals(0, page.path("totalPages").asInt());
        assertEquals(0, page.path("items").size());
        // 纯空白 q 视为不搜索
        assertEquals(1, okPage(user[1], Map.of("q", "   ")).path("totalElements").asLong());
    }

    @Test
    void deletedBookLineDoesNotMatchByNameButOrderStillSearchableById() throws Exception {
        String[] user = registerUser();
        String tok = uniqueToken();
        String book = createBook("DeletedBook-" + tok);
        String orderId = insertOrder(user[0], LocalDateTime.of(2026, 12, 12, 10, 0),
                "PENDING", false, List.of(book));
        // 模拟图书被删：摘掉 orderitem.book_id 外键后删书，留下悬空引用（与复购测试同法，清理时恢复）。
        // 外键名由 Hibernate 生成、全新库里不是固定名，必须动态查，不能硬编码（否则依赖其它测试先跑并改名恢复，CI 顺序不同就红）。
        String fkName = jdbcTemplate.queryForObject(
                "select constraint_name from information_schema.key_column_usage "
                        + "where table_name = 'orderitem' and column_name = 'book_id'", String.class);
        assertTrue(fkName != null && !fkName.isBlank(), "orderitem.book_id 外键应存在");
        jdbcTemplate.execute("alter table orderitem drop constraint \"" + fkName + "\"");
        droppedOrderItemBookFkName = fkName;
        jdbcTemplate.update("delete from book where id = ?", book);
        createdBookIds.remove(book);

        assertEquals(0, okPage(user[1], Map.of("q", "DeletedBook-" + tok)).path("totalElements").asLong(),
                "已删书不参与书名匹配");
        JsonNode byId = okPage(user[1], Map.of("q", orderId.substring(0, 12)));
        assertEquals(List.of(orderId), idsOf(byId), "订单号仍可搜到且不报错");
        assertEquals("（图书已删除）",
                byId.path("items").get(0).path("items").get(0).path("bookName").asText());
    }

    // ---------------- 隔离 / 鉴权 / 组合 ----------------

    @Test
    void onlyOwnOrdersVisibleAndUserIdParamIgnoredAndUnauthenticated401() throws Exception {
        String[] mine = registerUser();
        String[] other = registerUser();
        String tok = uniqueToken();
        String book = createBook("隔离书-" + tok);
        String myOrder = insertOrder(mine[0], LocalDateTime.of(2026, 12, 13, 10, 0),
                "PENDING", false, List.of(book));
        insertOrder(other[0], LocalDateTime.of(2026, 12, 13, 11, 0), "PENDING", false, List.of(book));

        // 关键词命中他人订单也不出现
        assertEquals(List.of(myOrder), idsOf(okPage(mine[1], Map.of("q", tok))));
        assertEquals(1, okPage(mine[1], Map.of()).path("totalElements").asLong());
        // 前端传 userId 无效，仍只看本人
        assertEquals(List.of(myOrder), idsOf(okPage(mine[1], Map.of("userId", other[0]))));

        MvcResult unauth = getOrders(null, Map.of());
        assertEquals(401, unauth.getResponse().getStatus());
        assertTrue(messageOf(unauth).contains("登录"), messageOf(unauth));
    }

    @Test
    void statusKeywordAndPaginationCombine() throws Exception {
        String[] user = registerUser();
        String tok = uniqueToken();
        String tokenBook = createBook("组合书-" + tok);
        String otherBook = createBook("组合外书-" + uniqueToken());
        LocalDateTime base = LocalDateTime.of(2026, 12, 14, 10, 0);
        List<String> shippedToken = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            shippedToken.add(insertOrder(user[0], base.plusMinutes(i), "SHIPPED", true, List.of(tokenBook)));
        }
        insertOrder(user[0], base.plusMinutes(10), "PENDING", false, List.of(tokenBook));
        insertOrder(user[0], base.plusMinutes(11), "PENDING", false, List.of(tokenBook));
        insertOrder(user[0], base.plusMinutes(12), "SHIPPED", true, List.of(otherBook));

        JsonNode p1 = okPage(user[1], Map.of("status", "SHIPPED", "q", tok, "size", "2", "page", "1"));
        assertEquals(3, p1.path("totalElements").asLong());
        assertEquals(2, p1.path("totalPages").asInt());
        assertEquals(List.of(shippedToken.get(2), shippedToken.get(1)), idsOf(p1));
        JsonNode p2 = okPage(user[1], Map.of("status", "SHIPPED", "q", tok, "size", "2", "page", "2"));
        assertEquals(List.of(shippedToken.get(0)), idsOf(p2));
    }

    @Test
    void listItemsKeepDetailAndShippingSnapshotFields() throws Exception {
        String[] user = registerUser();
        String book = createBook("快照书-" + uniqueToken());
        String orderId = "olp-snap-" + uniqueToken();
        jdbcTemplate.update("insert into orders (id, ordertime, price, state, status, user_id, "
                        + "receiver_name, receiver_phone, shipping_address) values (?, ?, ?, ?, ?, ?, ?, ?, ?)",
                orderId, Timestamp.valueOf(LocalDateTime.of(2026, 12, 15, 10, 0)), 10.0, false, "PENDING",
                user[0], "张三", "13900001111", "测试路 9 号");
        createdOrderIds.add(orderId);
        jdbcTemplate.update("insert into orderitem (id, quantity, price, order_id, book_id) values (?, ?, ?, ?, ?)",
                UUID.randomUUID().toString(), 2, 20.0, orderId, book);

        JsonNode item = okPage(user[1], Map.of()).path("items").get(0);
        assertEquals(orderId, item.path("id").asText());
        assertEquals("PENDING", item.path("status").asText());
        assertEquals("待发货", item.path("statusLabel").asText());
        assertEquals("张三", item.path("receiverName").asText());
        assertEquals("测试路 9 号", item.path("shippingAddress").asText());
        assertEquals(1, item.path("items").size());
        assertEquals(2, item.path("items").get(0).path("quantity").asInt());
        assertTrue(item.path("items").get(0).path("bookName").asText().startsWith("快照书-"));
    }
}
