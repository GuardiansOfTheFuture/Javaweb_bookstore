package com.bookstore;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.bookstore.domain.BookEntity;
import com.bookstore.domain.CartItemEntity;
import com.bookstore.repository.AuthSessionRepository;
import com.bookstore.repository.BookRepository;
import com.bookstore.repository.CartItemRepository;
import com.bookstore.repository.UserNotificationRepository;
import com.bookstore.repository.UserRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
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
 * 订单一键复购（POST /api/orders/{id}/buy-again）：真实 H2 + MockMvc 集成测试。
 * 自建订单/商品用 UUID 隔离并在 @AfterEach 清理，不依赖其它测试执行顺序。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
class OrderBuyAgainApiTest {
    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper mapper;
    @Autowired private JdbcTemplate jdbcTemplate;
    @Autowired private BookRepository bookRepository;
    @Autowired private CartItemRepository cartItemRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private AuthSessionRepository sessionRepository;
    @Autowired private UserNotificationRepository notificationRepository;

    private static final String DEMO_USER_ID = "demo-user-01";
    private static final String SANGUO_STOCK_BOOK = "demo-book-01"; // 深入理解计算机系统，初始 stock=12
    private static final String AI_BOOK = "demo-book-02";            // 人工智能：一种现代方法，初始 stock=8
    private static final String OUT_OF_STOCK_BOOK = "demo-book-06";  // 三体，演示 stock=0

    private final List<String> createdOrderIds = new ArrayList<>();
    private final List<String> createdBookIds = new ArrayList<>();
    private final List<String> createdUserIds = new ArrayList<>();
    private final Set<String> cartTokens = new LinkedHashSet<>();
    private final Map<String, Integer> originalStocks = new HashMap<>();
    private final Map<String, Double> originalPrices = new HashMap<>();
    private String droppedOrderItemBookFkName = null;

    @BeforeEach
    void snapshotBooks() {
        bookRepository.findAll().forEach(b -> {
            originalStocks.put(b.getId(), b.getStock());
            originalPrices.put(b.getId(), b.getPrice());
        });
    }

    @AfterEach
    void tearDown() {
        // 先删本测试订单的 orderitem（含悬空 book_id 行），用原生 SQL 避开懒加载代理初始化
        for (String orderId : createdOrderIds) {
            jdbcTemplate.update("delete from orderitem where order_id = ?", orderId);
        }
        // 再恢复 orderitem.book_id 外键（此前已删完测试产生的悬空引用）
        if (droppedOrderItemBookFkName != null) {
            jdbcTemplate.execute("alter table orderitem add constraint \""
                    + droppedOrderItemBookFkName + "\" foreign key (book_id) references book(id)");
            droppedOrderItemBookFkName = null;
        }
        for (String orderId : createdOrderIds) {
            jdbcTemplate.update("delete from orders where id = ?", orderId);
        }
        createdOrderIds.clear();

        notificationRepository.findAll().stream()
                .filter(n -> (n.getRelatedOrderId() != null && knownCreatedOrderIds.contains(n.getRelatedOrderId()))
                        || (n.getUserId() != null && createdUserIds.contains(n.getUserId())))
                .forEach(notificationRepository::delete);

        for (String bookId : createdBookIds) {
            jdbcTemplate.update("delete from cart_item where book_id = ?", bookId);
            jdbcTemplate.update("delete from book where id = ?", bookId);
        }
        createdBookIds.clear();

        for (String token : cartTokens) {
            cartItemRepository.deleteByCartToken(token);
        }
        cartTokens.clear();

        sessionRepository.findAll().stream()
                .filter(s -> createdUserIds.contains(s.getUserId()))
                .forEach(sessionRepository::delete);
        for (String userId : createdUserIds) {
            jdbcTemplate.update("delete from \"user\" where id = ?", userId);
        }
        createdUserIds.clear();

        // 恢复演示/公共图书的库存与价格快照（自建书已删，只回写仍存在的原图书）
        for (BookEntity b : bookRepository.findAll()) {
            if (originalStocks.containsKey(b.getId())) {
                b.setStock(originalStocks.get(b.getId()));
                b.setPrice(originalPrices.get(b.getId()));
                bookRepository.save(b);
            }
        }
    }

    private final Set<String> knownCreatedOrderIds = new LinkedHashSet<>();

    // ---------------- 基础辅助方法 ----------------

    private JsonNode data(MvcResult result) throws Exception {
        return mapper.readTree(result.getResponse().getContentAsString()).path("data");
    }

    private String messageOf(MvcResult result) throws Exception {
        return mapper.readTree(result.getResponse().getContentAsString()).path("message").asText();
    }

    private String login(String username, String password) throws Exception {
        MvcResult res = mvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("username", username, "password", password))))
                .andExpect(status().isOk()).andReturn();
        return "Bearer " + data(res).path("token").asText();
    }

    private String demoAuth() throws Exception {
        return login("demo", "demo123456");
    }

    private String[] registerOther() throws Exception {
        String username = "ba-other-" + UUID.randomUUID().toString().substring(0, 8);
        MvcResult res = mvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "username", username, "password", "secret123",
                                "phone", "010-22223333", "cellphone", "13911112222",
                                "email", "ba-other@example.com", "address", "复购测试地址 8 号"))))
                .andExpect(status().isOk()).andReturn();
        String userId = data(res).path("user").path("id").asText();
        createdUserIds.add(userId);
        return new String[]{userId, "Bearer " + data(res).path("token").asText()};
    }

    private String createBook(String namePrefix, double price, Integer stock) {
        BookEntity b = new BookEntity();
        String id = "ba-b-" + UUID.randomUUID().toString().substring(0, 12);
        b.setId(id);
        b.setName(namePrefix + "-" + UUID.randomUUID().toString().substring(0, 6));
        b.setAuthor("复购测试作者");
        b.setPrice(price);
        b.setStock(stock);
        bookRepository.save(b);
        createdBookIds.add(id);
        return id;
    }

    private void setBookStock(String bookId, Integer stock) {
        BookEntity b = bookRepository.findById(bookId).orElseThrow();
        b.setStock(stock);
        bookRepository.save(b);
    }

    private void setBookPrice(String bookId, double price) {
        BookEntity b = bookRepository.findById(bookId).orElseThrow();
        b.setPrice(price);
        bookRepository.save(b);
    }

    private Integer stockOf(String bookId) {
        return bookRepository.findById(bookId).orElseThrow().getStock();
    }

    /** 直接落库订单与订单行（不经下单扣库存流程，便于构造缺货/多行同书/空订单/指定归属）。 */
    private String insertOrder(String userId, List<Map.Entry<String, Integer>> lines) {
        String orderId = UUID.randomUUID().toString();
        double total = 0.0;
        for (Map.Entry<String, Integer> line : lines) {
            double unit = bookRepository.findById(line.getKey()).map(BookEntity::getPrice).orElse(0.0);
            total += unit * line.getValue();
        }
        jdbcTemplate.update("insert into orders (id, ordertime, price, state, status, user_id) values (?, ?, ?, ?, ?, ?)",
                orderId, Timestamp.valueOf(LocalDateTime.now()), total, false, "PENDING", userId);
        for (Map.Entry<String, Integer> line : lines) {
            double unit = bookRepository.findById(line.getKey()).map(BookEntity::getPrice).orElse(0.0);
            jdbcTemplate.update("insert into orderitem (id, quantity, price, order_id, book_id) values (?, ?, ?, ?, ?)",
                    UUID.randomUUID().toString(), line.getValue(), unit * line.getValue(), orderId, line.getKey());
        }
        createdOrderIds.add(orderId);
        knownCreatedOrderIds.add(orderId);
        return orderId;
    }

    private Map.Entry<String, Integer> line(String bookId, int qty) {
        return Map.entry(bookId, qty);
    }

    private String addToCart(String cartToken, String bookId, int qty) throws Exception {
        MockHttpServletRequestBuilder builder = post("/api/cart/items")
                .contentType(MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsString(Map.of("bookId", bookId, "quantity", qty)));
        if (cartToken != null) builder.header("X-Cart-Token", cartToken);
        MvcResult res = mvc.perform(builder).andExpect(status().isOk()).andReturn();
        String token = data(res).path("cartToken").asText();
        cartTokens.add(token);
        return token;
    }

    private MvcResult buyAgain(String auth, String orderId, String cartToken) throws Exception {
        return buyAgainWithBody(auth, orderId, cartToken, null);
    }

    private MvcResult buyAgainWithBody(String auth, String orderId, String cartToken, String rawBody) throws Exception {
        MockHttpServletRequestBuilder builder = post("/api/orders/" + orderId + "/buy-again");
        if (auth != null) builder.header("Authorization", auth);
        if (cartToken != null) builder.header("X-Cart-Token", cartToken);
        if (rawBody != null) builder.contentType(MediaType.APPLICATION_JSON).content(rawBody);
        MvcResult res = mvc.perform(builder).andReturn();
        String token = data(res).path("cart").path("cartToken").asText();
        if (token != null && !token.isBlank() && !"null".equals(token)) {
            cartTokens.add(token);
        }
        return res;
    }

    private JsonNode getCart(String cartToken) throws Exception {
        MvcResult res = mvc.perform(get("/api/cart").header("X-Cart-Token", cartToken))
                .andExpect(status().isOk()).andReturn();
        return data(res);
    }

    private int cartQtyOf(JsonNode cart, String bookId) {
        for (JsonNode item : cart.path("items")) {
            if (bookId.equals(item.path("bookId").asText())) {
                return item.path("quantity").asInt();
            }
        }
        return 0;
    }

    private JsonNode findDetail(JsonNode arr, String bookId) {
        for (JsonNode node : arr) {
            if (bookId.equals(node.path("bookId").asText())) {
                return node;
            }
        }
        return null;
    }

    // ---------------- 测试用例 ----------------

    @Test
    void normalMergeUsesLivePricesAndReturnsNewCartTokenWhenHeaderOmitted() throws Exception {
        String demo = demoAuth();
        String b1 = createBook("复购书A", 50.0, 20);
        String b2 = createBook("复购书B", 30.0, 10);
        String orderId = insertOrder(DEMO_USER_ID, List.of(line(b1, 2), line(b2, 1)));

        // 下单后商家改价：复购与购物车必须按当前售价 66 计，绝不沿用历史价 50
        setBookPrice(b1, 66.0);

        MvcResult res = buyAgain(demo, orderId, null);
        // MockMvc 断言前先手动验 200
        assertEquals(200, res.getResponse().getStatus(), messageOf(res));
        JsonNode d = data(res);
        String token = d.path("cart").path("cartToken").asText();
        assertNotNull(token);
        assertFalse(token.isBlank());

        JsonNode cart = d.path("cart");
        assertEquals(2, cart.path("items").size());
        assertEquals(2, cartQtyOf(cart, b1));
        assertEquals(1, cartQtyOf(cart, b2));
        assertEquals(3, cart.path("totalQuantity").asInt());
        assertEquals(2 * 66.0 + 30.0, cart.path("totalPrice").asDouble(), 0.001);
        for (JsonNode item : cart.path("items")) {
            if (b1.equals(item.path("bookId").asText())) {
                assertEquals(66.0, item.path("unitPrice").asDouble(), 0.001);
                assertEquals(2 * 66.0, item.path("subtotal").asDouble(), 0.001);
            }
        }

        assertEquals(2, d.path("added").size());
        assertEquals(0, d.path("skipped").size());
        assertEquals(3, d.path("addedTotalQuantity").asInt());
        assertEquals(0, d.path("skippedCount").asInt());
        assertEquals(2, findDetail(d.path("added"), b1).path("requestedQuantity").asInt());
        assertEquals(2, findDetail(d.path("added"), b1).path("addedQuantity").asInt());
        assertEquals("已加入", findDetail(d.path("added"), b1).path("reason").asText());

        // 再查一次购物车接口核对确实已落库
        JsonNode fetched = getCart(token);
        assertEquals(3, fetched.path("totalQuantity").asInt());
        assertEquals(2 * 66.0 + 30.0, fetched.path("totalPrice").asDouble(), 0.001);
    }

    @Test
    void repeatedClicksAccumulateThenCapAtStockWithoutIdempotency() throws Exception {
        String demo = demoAuth();
        String b = createBook("复购累加书", 40.0, 6);
        String orderId = insertOrder(DEMO_USER_ID, List.of(line(b, 5)));

        // 第 1 次：空购物车加入 5 本
        MvcResult first = buyAgain(demo, orderId, null);
        assertEquals(200, first.getResponse().getStatus());
        JsonNode d1 = data(first);
        String token = d1.path("cart").path("cartToken").asText();
        assertEquals(5, cartQtyOf(d1.path("cart"), b));
        assertEquals(5, d1.path("addedTotalQuantity").asInt());
        assertEquals(0, d1.path("skippedCount").asInt());

        // 第 2 次：重复点击再累加，请求 5 本但只剩 1 本库存余量 → 部分封顶加入 1 本，总量封顶 6
        MvcResult second = buyAgain(demo, orderId, token);
        assertEquals(200, second.getResponse().getStatus());
        JsonNode d2 = data(second);
        assertEquals(6, cartQtyOf(d2.path("cart"), b));
        assertEquals(1, d2.path("addedTotalQuantity").asInt());
        assertEquals(1, d2.path("skippedCount").asInt(), "部分封顶计入未全量加入条数");
        JsonNode addedNode = findDetail(d2.path("added"), b);
        assertEquals(5, addedNode.path("requestedQuantity").asInt());
        assertEquals(1, addedNode.path("addedQuantity").asInt());
        assertTrue(addedNode.path("reason").asText().contains("库存只有 6 本")
                && addedNode.path("reason").asText().contains("加入 1 本"));

        // 第 3 次：购物车已达库存上限 → 实际加入 0，购物车数量不变，返回 200 并在 skipped 说明原因
        MvcResult third = buyAgain(demo, orderId, token);
        assertEquals(200, third.getResponse().getStatus());
        JsonNode d3 = data(third);
        assertEquals(6, cartQtyOf(d3.path("cart"), b));
        assertEquals(0, d3.path("added").size());
        assertEquals(1, d3.path("skipped").size());
        assertEquals(0, d3.path("addedTotalQuantity").asInt());
        assertEquals(1, d3.path("skippedCount").asInt());
        String reason = d3.path("skipped").get(0).path("reason").asText();
        assertTrue(reason.contains("库存只有 6 本") && reason.contains("已有 6 本") && reason.contains("未再加入"));
    }

    @Test
    void preExistingCartAccumulatesUpToStockNotOverwrite() throws Exception {
        String demo = demoAuth();
        String b = createBook("已有同书复购", 25.0, 6);
        // 同订单内两行同书先合并请求数量 2+3=5，再叠加到购物车已有 4 本上（与逐行累加结果等价，明细一书一条）
        String multiLineOrder = insertOrder(DEMO_USER_ID, List.of(line(b, 2), line(b, 3)));

        String token = addToCart(null, b, 4);
        MvcResult res = buyAgain(demo, multiLineOrder, token);
        assertEquals(200, res.getResponse().getStatus());
        JsonNode d = data(res);
        // 库存 6 - 已有 4 = 余 2，合并请求 5 → 实加 2，购物车从 4 变 6（累加非覆盖）
        assertEquals(6, cartQtyOf(d.path("cart"), b));
        assertEquals(1, d.path("added").size());
        assertEquals(b, d.path("added").get(0).path("bookId").asText());
        assertEquals(5, d.path("added").get(0).path("requestedQuantity").asInt());
        assertEquals(2, d.path("added").get(0).path("addedQuantity").asInt());
        assertTrue(d.path("added").get(0).path("reason").asText().contains("已按库存上限加入 2 本"));
        assertEquals(1, d.path("skippedCount").asInt());
    }

    @Test
    void outOfStockBookSkippedWhileOthersAdded() throws Exception {
        String demo = demoAuth();
        setBookStock(OUT_OF_STOCK_BOOK, 0);
        String okBook = createBook("缺货对照有货书", 45.0, 8);
        String orderId = insertOrder(DEMO_USER_ID, List.of(line(OUT_OF_STOCK_BOOK, 2), line(okBook, 3)));

        MvcResult res = buyAgain(demo, orderId, null);
        assertEquals(200, res.getResponse().getStatus());
        JsonNode d = data(res);
        assertEquals(1, d.path("cart").path("items").size());
        assertEquals(3, cartQtyOf(d.path("cart"), okBook));
        assertEquals(0, cartQtyOf(d.path("cart"), OUT_OF_STOCK_BOOK));
        assertEquals(3, d.path("addedTotalQuantity").asInt());
        assertEquals(1, d.path("skippedCount").asInt());
        assertEquals(1, d.path("skipped").size());
        JsonNode skipped = d.path("skipped").get(0);
        assertEquals(OUT_OF_STOCK_BOOK, skipped.path("bookId").asText());
        assertEquals("三体", skipped.path("bookName").asText());
        assertEquals(0, skipped.path("addedQuantity").asInt());
        assertTrue(skipped.path("reason").asText().contains("缺货"), reasonText(skipped));
        assertTrue(skipped.path("reason").asText().contains("三体"));
    }

    private String reasonText(JsonNode node) {
        return node.path("reason").asText();
    }

    @Test
    void deletedBookSkippedWhileOthersAdded() throws Exception {
        String demo = demoAuth();
        String delBook = createBook("复购待删书", 50.0, 5);
        String keepBook = createBook("复购保留书", 60.0, 5);
        String orderId = insertOrder(DEMO_USER_ID, List.of(line(delBook, 2), line(keepBook, 1)));

        // 先去掉 orderitem.book_id 外键再删除图书，保留订单行原 book_id（模拟图书已被删除但订单行仍在）
        String fkName = jdbcTemplate.queryForObject(
                "select constraint_name from information_schema.key_column_usage "
                        + "where table_name = 'orderitem' and column_name = 'book_id'", String.class);
        assertNotNull(fkName);
        jdbcTemplate.execute("alter table orderitem drop constraint \"" + fkName + "\"");
        droppedOrderItemBookFkName = fkName;
        jdbcTemplate.update("delete from book where id = ?", delBook);
        assertFalse(bookRepository.existsById(delBook));

        MvcResult res = buyAgain(demo, orderId, null);
        assertEquals(200, res.getResponse().getStatus(), messageOf(res));
        JsonNode d = data(res);
        assertEquals(1, d.path("cart").path("items").size());
        assertEquals(1, cartQtyOf(d.path("cart"), keepBook));
        assertEquals(1, d.path("added").size());
        assertEquals(1, d.path("skipped").size());
        assertEquals(1, d.path("skippedCount").asInt());
        assertEquals(1, d.path("addedTotalQuantity").asInt());
        JsonNode skipped = d.path("skipped").get(0);
        assertEquals(delBook, skipped.path("bookId").asText());
        assertEquals(2, skipped.path("requestedQuantity").asInt());
        assertEquals(0, skipped.path("addedQuantity").asInt());
        assertEquals("该图书", skipped.path("bookName").asText(), "无快照名且图书已删时回退「该图书」");
        assertTrue(skipped.path("reason").asText().contains("已下架或被删除")
                && skipped.path("reason").asText().contains("跳过"));
    }

    @Test
    void nullStockBookAddedWithoutStockCapButRespects99Limit() throws Exception {
        String demo = demoAuth();
        String bNull = createBook("库存未知复购书", 99.0, null);
        String orderId = insertOrder(DEMO_USER_ID, List.of(line(bNull, 10)));

        MvcResult res = buyAgain(demo, orderId, null);
        assertEquals(200, res.getResponse().getStatus());
        JsonNode d = data(res);
        assertEquals(10, cartQtyOf(d.path("cart"), bNull));
        assertEquals(10, d.path("addedTotalQuantity").asInt());
        assertEquals(0, d.path("skippedCount").asInt());
        assertTrue(d.path("cart").path("items").get(0).path("stock").isNull(), "库存未知原样返回 null，不编造成 0");
        assertNull(stockOf(bNull), "stock=null 复购不编造也不扣减库存");
        String token = d.path("cart").path("cartToken").asText();

        // 把购物车已有数量改为 96，再请求 10 本：受 99 上限封顶只加 3 本
        CartItemEntity row = cartItemRepository.findByCartTokenAndBookId(token, bNull).orElseThrow();
        row.setQuantity(96);
        cartItemRepository.save(row);
        MvcResult capped = buyAgain(demo, orderId, token);
        JsonNode dc = data(capped);
        assertEquals(99, cartQtyOf(dc.path("cart"), bNull));
        assertEquals(3, dc.path("addedTotalQuantity").asInt());
        assertEquals(1, dc.path("skippedCount").asInt());
        assertEquals(3, findDetail(dc.path("added"), bNull).path("addedQuantity").asInt());
        assertTrue(findDetail(dc.path("added"), bNull).path("reason").asText().contains("99"));

        // 购物车已满 99 再点：实际加入 0，数量不变，reason 注明 99 上限
        MvcResult full = buyAgain(demo, orderId, token);
        JsonNode df = data(full);
        assertEquals(99, cartQtyOf(df.path("cart"), bNull));
        assertEquals(0, df.path("addedTotalQuantity").asInt());
        assertEquals(1, df.path("skipped").size());
        assertTrue(df.path("skipped").get(0).path("reason").asText().contains("99"));
        assertEquals(1, df.path("skippedCount").asInt());
    }

    @Test
    void allSkippedReturns200WithUnchangedCartAndCarriesToken() throws Exception {
        String demo = demoAuth();
        setBookStock(OUT_OF_STOCK_BOOK, 0);
        String orderId = insertOrder(DEMO_USER_ID, List.of(line(OUT_OF_STOCK_BOOK, 1)));

        // 已有购物车 token：全部跳过时购物车原样不动
        String keepBookId = SANGUO_STOCK_BOOK;
        String token = addToCart(null, keepBookId, 1);
        MvcResult res = buyAgain(demo, orderId, token);
        assertEquals(200, res.getResponse().getStatus());
        JsonNode d = data(res);
        assertEquals(0, d.path("added").size());
        assertEquals(1, d.path("skipped").size());
        assertEquals(0, d.path("addedTotalQuantity").asInt());
        assertEquals(1, d.path("skippedCount").asInt());
        assertEquals(1, d.path("cart").path("items").size());
        assertEquals(1, cartQtyOf(d.path("cart"), keepBookId));
        assertEquals("没有可加入的商品",
                mapper.readTree(res.getResponse().getContentAsString()).path("message").asText());

        // 不带 X-Cart-Token：同样 200 返回全跳过明细，并在 cart.cartToken 带回新生成的 token
        MvcResult noTokenRes = buyAgain(demo, orderId, null);
        assertEquals(200, noTokenRes.getResponse().getStatus());
        JsonNode dn = data(noTokenRes);
        assertTrue(dn.path("cart").path("cartToken").asText().length() > 0);
        assertEquals(0, dn.path("cart").path("items").size());
        assertEquals(0, dn.path("added").size());
        assertEquals(1, dn.path("skipped").size());
    }

    @Test
    void otherUserRejected403AndAdminCannotBuyAgainOthersOrderEither() throws Exception {
        String demo = demoAuth();
        String[] other = registerOther();
        String otherUser = other[0];
        String otherAuth = other[1];
        String book = createBook("归属校验书", 70.0, 10);

        String demoOrderId = insertOrder(DEMO_USER_ID, List.of(line(book, 2)));
        String otherCartToken = addToCart(null, book, 1);

        // 普通他人复购 demo 订单 → 403（与 getOrderForUser 对非本人非管理员的 403 口径一致）
        MvcResult otherRes = buyAgain(otherAuth, demoOrderId, otherCartToken);
        assertEquals(403, otherRes.getResponse().getStatus());
        assertEquals(403, mapper.readTree(otherRes.getResponse().getContentAsString()).path("code").asInt());
        assertTrue(messageOf(otherRes).contains("只能复购自己的订单"));
        // 详情接口对普通他人同样是 403（对照口径一致）
        mvc.perform(get("/api/orders/" + demoOrderId).header("Authorization", otherAuth))
                .andExpect(status().isForbidden());

        // 他人购物车完全未变（原本只有 1 本自建书）
        JsonNode otherCart = getCart(otherCartToken);
        assertEquals(1, otherCart.path("items").size());
        assertEquals(1, cartQtyOf(otherCart, book));

        // demo 在 H2 profile 下是管理员：能看他人详情 200，但复购他人订单必须拒绝 403
        String otherOrderId = insertOrder(otherUser, List.of(line(book, 1)));
        mvc.perform(get("/api/orders/" + otherOrderId).header("Authorization", demo))
                .andExpect(status().isOk());
        String adminCartToken = addToCart(null, book, 2);
        MvcResult adminRes = buyAgain(demo, otherOrderId, adminCartToken);
        assertEquals(403, adminRes.getResponse().getStatus());
        assertTrue(messageOf(adminRes).contains("只能复购自己的订单"));
        assertEquals(2, cartQtyOf(getCart(adminCartToken), book), "管理员复购他人被拒后自己的购物车不变");

        // 不存在的订单 → 404（与 getOrderForUser 一致）
        MvcResult missing = buyAgain(demo, "no-such-order-" + UUID.randomUUID(), adminCartToken);
        assertEquals(404, missing.getResponse().getStatus());
        assertEquals("订单不存在", messageOf(missing));
        assertEquals(2, cartQtyOf(getCart(adminCartToken), book));
    }

    @Test
    void anonymousBuyAgainReturns401WithHumanMessage() throws Exception {
        String orderId = insertOrder(DEMO_USER_ID, List.of(line(SANGUO_STOCK_BOOK, 1)));
        String token = addToCart(null, SANGUO_STOCK_BOOK, 1);

        MvcResult res = buyAgain(null, orderId, token);
        assertEquals(401, res.getResponse().getStatus());
        assertEquals(401, mapper.readTree(res.getResponse().getContentAsString()).path("code").asInt());
        assertTrue(messageOf(res).contains("请先登录"));
        assertEquals(1, cartQtyOf(getCart(token), SANGUO_STOCK_BOOK));

        mvc.perform(post("/api/orders/" + orderId + "/buy-again"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("请先登录")));
    }

    @Test
    void emptyOrderAndMissingOrderReturnHumanErrorAndKeepCart() throws Exception {
        String demo = demoAuth();
        String emptyOrderId = insertOrder(DEMO_USER_ID, List.of());
        String token = addToCart(null, SANGUO_STOCK_BOOK, 2);

        MvcResult emptyRes = buyAgain(demo, emptyOrderId, token);
        assertEquals(400, emptyRes.getResponse().getStatus());
        assertEquals(400, mapper.readTree(emptyRes.getResponse().getContentAsString()).path("code").asInt());
        assertEquals("这笔订单没有可再次购买的商品", messageOf(emptyRes));
        assertEquals(2, cartQtyOf(getCart(token), SANGUO_STOCK_BOOK), "空订单报错不动购物车");

        MvcResult missingRes = buyAgain(demo, "missing-" + UUID.randomUUID(), token);
        assertEquals(404, missingRes.getResponse().getStatus());
        assertEquals("订单不存在", messageOf(missingRes));
        assertEquals(2, cartQtyOf(getCart(token), SANGUO_STOCK_BOOK));
    }

    @Test
    void forgedBodyCannotOverrideUserIdPriceOrQuantity() throws Exception {
        String demo = demoAuth();
        String b = createBook("防伪造价格书", 88.0, 10);
        String orderId = insertOrder(DEMO_USER_ID, List.of(line(b, 2)));
        String forged = "{\"userId\":\"other-user\",\"price\":0.01,\"quantity\":99,"
                + "\"cartToken\":\"forged-cart-token\",\"items\":[{\"bookId\":\"" + b + "\",\"quantity\":99,\"price\":0.01}]}";

        MvcResult res = buyAgainWithBody(demo, orderId, null, forged);
        assertEquals(200, res.getResponse().getStatus());
        JsonNode d = data(res);
        assertNotEquals("forged-cart-token", d.path("cart").path("cartToken").asText());
        assertEquals(1, d.path("cart").path("items").size());
        assertEquals(2, cartQtyOf(d.path("cart"), b));
        assertEquals(88.0, d.path("cart").path("items").get(0).path("unitPrice").asDouble(), 0.001);
        assertEquals(2 * 88.0, d.path("cart").path("totalPrice").asDouble(), 0.001);
        assertEquals(2, d.path("added").get(0).path("addedQuantity").asInt());
        assertEquals(2, d.path("added").get(0).path("requestedQuantity").asInt());
    }

    @Test
    void fullChainCheckoutThenBuyAgainAndVerifyCart() throws Exception {
        String demo = demoAuth();
        // 1. 加购物车 → 下单（真实扣库存并清购物车）
        String checkoutToken = addToCart(null, SANGUO_STOCK_BOOK, 2);
        addToCart(checkoutToken, AI_BOOK, 1);

        MvcResult orderRes = mvc.perform(post("/api/orders")
                        .header("Authorization", demo)
                        .header("X-Cart-Token", checkoutToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isOk()).andReturn();
        JsonNode order = data(orderRes);
        String orderId = order.path("id").asText();
        createdOrderIds.add(orderId);
        knownCreatedOrderIds.add(orderId);
        assertEquals(0, getCart(checkoutToken).path("totalQuantity").asInt(), "下单后购物车已清空");

        int stockAfterCheckout1 = stockOf(SANGUO_STOCK_BOOK);
        int stockAfterCheckout2 = stockOf(AI_BOOK);
        long orderCountBefore = orderRepositoryCount();

        // 2. 用原订单一键复购（复购只加购物车，不重新下单、不扣库存）
        MvcResult baRes = buyAgain(demo, orderId, checkoutToken);
        assertEquals(200, baRes.getResponse().getStatus());
        JsonNode d = data(baRes);
        JsonNode cart = d.path("cart");
        String returnedToken = cart.path("cartToken").asText();
        assertEquals(checkoutToken, returnedToken, "沿用原 X-Cart-Token 不更换");
        assertEquals(2, cart.path("items").size());
        assertEquals(2, cartQtyOf(cart, SANGUO_STOCK_BOOK));
        assertEquals(1, cartQtyOf(cart, AI_BOOK));
        double expectedTotal = 2 * bookRepository.findById(SANGUO_STOCK_BOOK).orElseThrow().getPrice()
                + bookRepository.findById(AI_BOOK).orElseThrow().getPrice();
        assertEquals(expectedTotal, cart.path("totalPrice").asDouble(), 0.001);
        assertEquals(3, d.path("addedTotalQuantity").asInt());
        assertEquals(0, d.path("skippedCount").asInt());

        // 3. 独立查购物车核对持久化数量与总价，库存与订单数均未被复购改动
        JsonNode persisted = getCart(returnedToken);
        assertEquals(3, persisted.path("totalQuantity").asInt());
        assertEquals(2, cartQtyOf(persisted, SANGUO_STOCK_BOOK));
        assertEquals(1, cartQtyOf(persisted, AI_BOOK));
        assertEquals(stockAfterCheckout1, (int) stockOf(SANGUO_STOCK_BOOK), "复购不扣库存");
        assertEquals(stockAfterCheckout2, (int) stockOf(AI_BOOK), "复购不扣库存");
        assertEquals(orderCountBefore, orderRepositoryCount(), "复购不新建订单");
    }

    private long orderRepositoryCount() {
        Integer count = jdbcTemplate.queryForObject("select count(*) from orders", Integer.class);
        return count == null ? 0L : count.longValue();
    }
}
