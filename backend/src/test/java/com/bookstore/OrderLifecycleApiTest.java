package com.bookstore;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.bookstore.repository.AdminAuditLogRepository;
import com.bookstore.repository.AuthSessionRepository;
import com.bookstore.repository.BookRepository;
import com.bookstore.repository.CartItemRepository;
import com.bookstore.repository.OrderItemRepository;
import com.bookstore.repository.OrderRepository;
import com.bookstore.repository.UserRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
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

/** 订单生命周期状态机：真实 H2 + MockMvc 覆盖取消回补、幂等、条件流转、越权 404、筛选与 state 同步。 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
class OrderLifecycleApiTest {
    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper mapper;
    @Autowired private BookRepository bookRepository;
    @Autowired private CartItemRepository cartItemRepository;
    @Autowired private OrderItemRepository orderItemRepository;
    @Autowired private OrderRepository orderRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private AuthSessionRepository sessionRepository;
    @Autowired private AdminAuditLogRepository auditRepository;

    private static final String BOOK1 = "demo-book-01"; // 有库存书（初始 stock=12）
    private static final String BOOK_NULL = "demo-book-10"; // stock=null 库存未知书

    private final List<String> createdOrderIds = new ArrayList<>();
    private final List<String> cartTokens = new ArrayList<>();
    private final List<String> createdUserIds = new ArrayList<>();
    private final Map<String, Integer> initialStock = new HashMap<>();

    @BeforeEach
    void rememberStock() {
        initialStock.put(BOOK1, stockOf(BOOK1));
        initialStock.put(BOOK_NULL, stockOf(BOOK_NULL));
    }

    @AfterEach
    void tearDown() {
        for (String orderId : createdOrderIds) {
            orderItemRepository.deleteAll(orderItemRepository.findByOrderIdOrderById(orderId));
            orderRepository.findById(orderId).ifPresent(orderRepository::delete);
        }
        auditRepository.findAll().stream()
                .filter(row -> row.getTargetId() != null && createdOrderIds.contains(row.getTargetId()))
                .forEach(auditRepository::delete);
        createdOrderIds.clear();
        for (String token : cartTokens) cartItemRepository.deleteByCartToken(token);
        cartTokens.clear();
        sessionRepository.findAll().stream()
                .filter(s -> createdUserIds.contains(s.getUserId()))
                .forEach(sessionRepository::delete);
        createdUserIds.forEach(id -> userRepository.findById(id).ifPresent(userRepository::delete));
        createdUserIds.clear();
        restoreStock(BOOK1, initialStock.get(BOOK1));
        restoreStock(BOOK_NULL, initialStock.get(BOOK_NULL));
    }

    private void restoreStock(String bookId, Integer stock) {
        bookRepository.findById(bookId).ifPresent(b -> {
            b.setStock(stock);
            bookRepository.save(b);
        });
    }

    private JsonNode data(MvcResult result) throws Exception {
        return mapper.readTree(result.getResponse().getContentAsString()).path("data");
    }

    private String messageOf(MvcResult result) throws Exception {
        return mapper.readTree(result.getResponse().getContentAsString()).path("message").asText();
    }

    private String login(String username, String password) throws Exception {
        MvcResult res = mvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "username", username, "password", password))))
                .andExpect(status().isOk()).andReturn();
        return "Bearer " + data(res).path("token").asText();
    }

    private String demoAuth() throws Exception {
        return login("demo", "demo123456");
    }

    private String registerOther() throws Exception {
        String username = "lc-other-" + UUID.randomUUID().toString().substring(0, 8);
        MvcResult res = mvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "username", username, "password", "secret123",
                                "phone", "010-33333333", "cellphone", "13900000077",
                                "email", "lc-other@example.com", "address", "他处 9 号"))))
                .andExpect(status().isOk()).andReturn();
        createdUserIds.add(data(res).path("user").path("id").asText());
        return "Bearer " + data(res).path("token").asText();
    }

    private Integer stockOf(String bookId) {
        return bookRepository.findById(bookId).orElseThrow().getStock();
    }

    private int intStock(String bookId) {
        Integer s = stockOf(bookId);
        assertNotNull(s);
        return s;
    }

    private String addToCart(String cartToken, String bookId, int qty) throws Exception {
        var builder = post("/api/cart/items")
                .contentType(MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsString(Map.of("bookId", bookId, "quantity", qty)));
        if (cartToken != null) builder.header("X-Cart-Token", cartToken);
        MvcResult res = mvc.perform(builder).andExpect(status().isOk()).andReturn();
        String token = data(res).path("cartToken").asText();
        if (!cartTokens.contains(token)) cartTokens.add(token);
        return token;
    }

    private JsonNode placeOrder(String auth, String bookId, int qty) throws Exception {
        String token = addToCart(null, bookId, qty);
        return checkout(auth, token);
    }

    private JsonNode checkout(String auth, String cartToken) throws Exception {
        JsonNode order = data(mvc.perform(post("/api/orders")
                .header("Authorization", auth)
                .header("X-Cart-Token", cartToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PENDING"))
                .andExpect(jsonPath("$.data.statusLabel").value("待发货"))
                .andExpect(jsonPath("$.data.state").value(false))
                .andExpect(jsonPath("$.data.stateLabel").value("待发货"))
                .andReturn());
        createdOrderIds.add(order.path("id").asText());
        return order;
    }

    private JsonNode getDetail(String auth, String orderId) throws Exception {
        return data(mvc.perform(get("/api/orders/" + orderId).header("Authorization", auth))
                .andExpect(status().isOk()).andReturn());
    }

    private void shipOk(String admin, String orderId) throws Exception {
        mvc.perform(post("/api/admin/orders/" + orderId + "/confirm").header("Authorization", admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("SHIPPED"))
                .andExpect(jsonPath("$.data.statusLabel").value("已发货"))
                .andExpect(jsonPath("$.data.state").value(true))
                .andExpect(jsonPath("$.data.stateLabel").value("已发货"))
                .andExpect(jsonPath("$.data.shippedAt").isNotEmpty());
    }

    @Test
    void cancelPendingRestoresStockExactlyAndLeavesNullStockUntouched() throws Exception {
        String demo = demoAuth();
        restoreStock(BOOK_NULL, null);
        String cartToken = addToCart(null, BOOK1, 2);
        addToCart(cartToken, BOOK_NULL, 3);

        int preCheckout1 = intStock(BOOK1);
        JsonNode order = checkout(demo, cartToken);
        String orderId = order.path("id").asText();
        assertEquals(2, order.path("items").size());
        assertEquals(preCheckout1 - 2, intStock(BOOK1), "下单原子扣减不回退");
        assertNull(stockOf(BOOK_NULL), "未知库存下单不扣减");

        mvc.perform(post("/api/orders/" + orderId + "/cancel").header("Authorization", demo))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("CANCELLED"))
                .andExpect(jsonPath("$.data.statusLabel").value("已取消"))
                .andExpect(jsonPath("$.data.state").value(false))
                .andExpect(jsonPath("$.data.stateLabel").value("已取消"))
                .andExpect(jsonPath("$.data.cancelledAt").isNotEmpty());

        assertEquals(preCheckout1, intStock(BOOK1), "取消后库存精确回补");
        assertNull(stockOf(BOOK_NULL), "stock=null 回补时仍保持 null 不动");
        assertEquals("CANCELLED", orderRepository.findById(orderId).orElseThrow().getStatus());
        assertTrue(Boolean.FALSE.equals(orderRepository.findById(orderId).orElseThrow().getState()),
                "数据库旧 state 布尔列同步为 false");
    }

    @Test
    void repeatCancelIsIdempotentAndRestoresStockOnlyOnce() throws Exception {
        String demo = demoAuth();
        JsonNode order = placeOrder(demo, BOOK1, 3);
        String orderId = order.path("id").asText();
        int afterDeduct = intStock(BOOK1);

        MvcResult first = mvc.perform(post("/api/orders/" + orderId + "/cancel").header("Authorization", demo))
                .andExpect(status().isOk()).andReturn();
        String cancelledAt = data(first).path("cancelledAt").asText();
        assertEquals(afterDeduct + 3, intStock(BOOK1));

        mvc.perform(post("/api/orders/" + orderId + "/cancel").header("Authorization", demo))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("CANCELLED"))
                .andExpect(jsonPath("$.data.cancelledAt").value(cancelledAt));
        assertEquals(afterDeduct + 3, intStock(BOOK1), "重复取消绝不二次回补库存");
    }

    @Test
    void cancelShippedReturns409AndKeepsStockUnchanged() throws Exception {
        String demo = demoAuth();
        JsonNode order = placeOrder(demo, BOOK1, 2);
        String orderId = order.path("id").asText();
        int deductedStock = intStock(BOOK1);
        shipOk(demo, orderId);

        mvc.perform(post("/api/orders/" + orderId + "/cancel").header("Authorization", demo))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value(409))
                .andExpect(jsonPath("$.message").value(containsString("已发货")));
        assertEquals(deductedStock, intStock(BOOK1), "已发货取消被拒后库存不变");
        JsonNode after = getDetail(demo, orderId);
        assertEquals("SHIPPED", after.path("status").asText());
        assertTrue(after.path("cancelledAt").isNull());
    }

    @Test
    void confirmReceiptTransitionsShippedToCompletedAndIsIdempotent() throws Exception {
        String demo = demoAuth();
        JsonNode order = placeOrder(demo, BOOK1, 1);
        String orderId = order.path("id").asText();

        mvc.perform(post("/api/orders/" + orderId + "/confirm-receipt").header("Authorization", demo))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(containsString("还未发货")));

        shipOk(demo, orderId);
        MvcResult completed = mvc.perform(post("/api/orders/" + orderId + "/confirm-receipt")
                        .header("Authorization", demo))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("COMPLETED"))
                .andExpect(jsonPath("$.data.statusLabel").value("已完成"))
                .andExpect(jsonPath("$.data.state").value(true))
                .andExpect(jsonPath("$.data.stateLabel").value("已完成"))
                .andExpect(jsonPath("$.data.completedAt").isNotEmpty())
                .andReturn();
        String completedAt = data(completed).path("completedAt").asText();
        assertTrue(Boolean.TRUE.equals(orderRepository.findById(orderId).orElseThrow().getState()));

        mvc.perform(post("/api/orders/" + orderId + "/confirm-receipt").header("Authorization", demo))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("COMPLETED"))
                .andExpect(jsonPath("$.data.completedAt").value(completedAt));

        mvc.perform(post("/api/orders/" + orderId + "/cancel").header("Authorization", demo))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(containsString("已完成")));
    }

    @Test
    void adminShipCancelledReturns409AndRepeatShipIsIdempotent() throws Exception {
        String demo = demoAuth();
        int startStock = intStock(BOOK1);

        JsonNode cancelled = placeOrder(demo, BOOK1, 2);
        String cancelledId = cancelled.path("id").asText();
        mvc.perform(post("/api/orders/" + cancelledId + "/cancel").header("Authorization", demo))
                .andExpect(status().isOk());
        assertEquals(startStock, intStock(BOOK1));

        mvc.perform(post("/api/admin/orders/" + cancelledId + "/confirm").header("Authorization", demo))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(containsString("已取消")));
        JsonNode stillCancelled = getDetail(demo, cancelledId);
        assertEquals("CANCELLED", stillCancelled.path("status").asText());
        assertFalse(stillCancelled.path("state").asBoolean());
        assertEquals(startStock, intStock(BOOK1));

        JsonNode normal = placeOrder(demo, BOOK1, 1);
        String normalId = normal.path("id").asText();
        MvcResult shipped = mvc.perform(post("/api/admin/orders/" + normalId + "/confirm")
                        .header("Authorization", demo))
                .andExpect(status().isOk()).andReturn();
        String shippedAt = data(shipped).path("shippedAt").asText();
        mvc.perform(post("/api/admin/orders/" + normalId + "/confirm").header("Authorization", demo))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("SHIPPED"))
                .andExpect(jsonPath("$.data.shippedAt").value(shippedAt));
    }

    @Test
    void otherUserCancelOrConfirmReceiptReturns404WithoutTouchingOrder() throws Exception {
        String demo = demoAuth();
        String other = registerOther();
        JsonNode order = placeOrder(demo, BOOK1, 1);
        String orderId = order.path("id").asText();
        int deductedStock = intStock(BOOK1);

        MvcResult otherCancel = mvc.perform(post("/api/orders/" + orderId + "/cancel").header("Authorization", other))
                .andExpect(status().isNotFound()).andReturn();
        MvcResult missingCancel = mvc.perform(post("/api/orders/no-such-order-id/cancel").header("Authorization", other))
                .andExpect(status().isNotFound()).andReturn();
        assertEquals(messageOf(otherCancel), messageOf(missingCancel),
                "他人订单与不存在订单的 404 文案一致，不泄露存在性");

        mvc.perform(post("/api/orders/" + orderId + "/confirm-receipt").header("Authorization", other))
                .andExpect(status().isNotFound());
        assertEquals("PENDING", getDetail(demo, orderId).path("status").asText());
        assertEquals(deductedStock, intStock(BOOK1), "越权操作不影响库存");

        shipOk(demo, orderId); // demo 在 H2 profile 下具备管理员权限
        mvc.perform(post("/api/orders/" + orderId + "/confirm-receipt").header("Authorization", other))
                .andExpect(status().isNotFound());
        assertEquals("SHIPPED", getDetail(demo, orderId).path("status").asText());
        assertNull(orderRepository.findById(orderId).orElseThrow().getCancelledAt());
    }

    @Test
    void anonymousLifecycleCallsReturn401() throws Exception {
        mvc.perform(post("/api/orders/some-id/cancel")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/orders/some-id/confirm-receipt")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/admin/orders/some-id/confirm")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/admin/orders").param("status", "PENDING")).andExpect(status().isUnauthorized());
    }

    @Test
    void adminStatusFilterLegacyStateSemanticsAndInvalidStatus400() throws Exception {
        String demo = demoAuth();

        JsonNode pending = placeOrder(demo, BOOK1, 1);
        JsonNode shipped = placeOrder(demo, BOOK1, 1);
        JsonNode completed = placeOrder(demo, BOOK1, 1);
        JsonNode cancelled = placeOrder(demo, BOOK1, 1);

        String pendingId = pending.path("id").asText();
        String shippedId = shipped.path("id").asText();
        String completedId = completed.path("id").asText();
        String cancelledId = cancelled.path("id").asText();

        shipOk(demo, shippedId);
        shipOk(demo, completedId);
        mvc.perform(post("/api/orders/" + completedId + "/confirm-receipt").header("Authorization", demo))
                .andExpect(status().isOk());
        mvc.perform(post("/api/orders/" + cancelledId + "/cancel").header("Authorization", demo))
                .andExpect(status().isOk());

        for (String s : List.of("PENDING", "SHIPPED", "COMPLETED", "CANCELLED")) {
            String expectedIdForQuery = switch (s) {
                case "PENDING" -> pendingId;
                case "SHIPPED" -> shippedId;
                case "COMPLETED" -> completedId;
                default -> cancelledId;
            };
            // 分页契约下用 q=订单号 精确收窄，避免共享测试库中目标单被挤出第一页
            MvcResult res = mvc.perform(get("/api/admin/orders").header("Authorization", demo)
                            .param("status", s).param("q", expectedIdForQuery))
                    .andExpect(status().isOk()).andReturn();
            JsonNode rows = data(res).path("items");
            assertTrue(rows.size() >= 1, "每个状态筛选都至少含本测试造出的该状态订单");
            boolean found = false;
            String expectedId = switch (s) {
                case "PENDING" -> pendingId;
                case "SHIPPED" -> shippedId;
                case "COMPLETED" -> completedId;
                default -> cancelledId;
            };
            for (JsonNode row : rows) {
                assertEquals(s, row.path("status").asText());
                assertEquals(s.equals("SHIPPED") || s.equals("COMPLETED"), row.path("state").asBoolean());
                if (expectedId.equals(row.path("id").asText())) found = true;
            }
            assertTrue(found, "status=" + s + " 应包含本测试对应订单");
        }

        // state=false 只返回 PENDING，已取消绝不混入
        MvcResult falseRows = mvc.perform(get("/api/admin/orders").header("Authorization", demo)
                        .param("state", "false").param("size", "50")).andExpect(status().isOk()).andReturn();
        boolean sawCancelledInFalse = false;
        for (JsonNode row : data(falseRows).path("items")) {
            assertEquals("PENDING", row.path("status").asText());
            assertFalse(row.path("state").asBoolean());
            if (cancelledId.equals(row.path("id").asText())) sawCancelledInFalse = true;
        }
        assertFalse(sawCancelledInFalse, "state=false 不能混入已取消订单");
        MvcResult cancelledInFalse = mvc.perform(get("/api/admin/orders").header("Authorization", demo)
                        .param("state", "false").param("q", cancelledId))
                .andExpect(status().isOk()).andReturn();
        assertEquals(0, data(cancelledInFalse).path("totalElements").asLong(),
                "state=false + q=已取消单号 应查不到（已取消不混入待发货）");

        // state=true 返回 SHIPPED + COMPLETED
        MvcResult trueRows = mvc.perform(get("/api/admin/orders").header("Authorization", demo)
                        .param("state", "true").param("q", completedId)).andExpect(status().isOk()).andReturn();
        boolean sawCompleted = false;
        for (JsonNode row : data(trueRows).path("items")) {
            assertTrue(row.path("status").asText().equals("SHIPPED")
                    || row.path("status").asText().equals("COMPLETED"));
            assertTrue(row.path("state").asBoolean());
            if (completedId.equals(row.path("id").asText())) sawCompleted = true;
        }
        assertTrue(sawCompleted, "state=true 应包含已完成的 COMPLETED 订单");

        mvc.perform(get("/api/admin/orders").header("Authorization", demo).param("status", "BROKEN"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("PENDING")))
                .andExpect(jsonPath("$.message").value(containsString("CANCELLED")));
    }

    @Test
    void stateBooleanStaysSyncedAcrossAllFourStatusesInEntityAndDto() throws Exception {
        String demo = demoAuth();
        JsonNode p = placeOrder(demo, BOOK1, 1);
        JsonNode s = placeOrder(demo, BOOK1, 1);
        JsonNode c = placeOrder(demo, BOOK1, 1);
        JsonNode x = placeOrder(demo, BOOK1, 1);

        shipOk(demo, s.path("id").asText());
        shipOk(demo, c.path("id").asText());
        mvc.perform(post("/api/orders/" + c.path("id").asText() + "/confirm-receipt")
                .header("Authorization", demo)).andExpect(status().isOk());
        mvc.perform(post("/api/orders/" + x.path("id").asText() + "/cancel")
                .header("Authorization", demo)).andExpect(status().isOk());

        assertStatePair(demo, p.path("id").asText(), "PENDING", false, "待发货");
        assertStatePair(demo, s.path("id").asText(), "SHIPPED", true, "已发货");
        assertStatePair(demo, c.path("id").asText(), "COMPLETED", true, "已完成");
        assertStatePair(demo, x.path("id").asText(), "CANCELLED", false, "已取消");
    }

    private void assertStatePair(String auth, String id, String status, boolean legacyState, String label)
            throws Exception {
        JsonNode dto = getDetail(auth, id);
        assertEquals(status, dto.path("status").asText());
        assertEquals(label, dto.path("statusLabel").asText());
        assertEquals(legacyState, dto.path("state").asBoolean());
        assertEquals(label, dto.path("stateLabel").asText());
        var entity = orderRepository.findById(id).orElseThrow();
        assertEquals(status, entity.getStatus());
        assertEquals(legacyState, Boolean.TRUE.equals(entity.getState()));
    }
}
