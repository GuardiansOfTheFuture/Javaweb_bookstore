package com.bookstore;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.bookstore.domain.NotificationType;
import com.bookstore.domain.UserNotificationEntity;
import com.bookstore.repository.AdminAuditLogRepository;
import com.bookstore.repository.AuthSessionRepository;
import com.bookstore.repository.BookRepository;
import com.bookstore.repository.CartItemRepository;
import com.bookstore.repository.OrderItemRepository;
import com.bookstore.repository.OrderRepository;
import com.bookstore.repository.UserNotificationRepository;
import com.bookstore.repository.UserRepository;
import com.bookstore.service.NotificationService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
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

/** 站内通知中心：真实 H2 + MockMvc 覆盖四类触发、幂等不重复发、已读/全读、越权 404、401、倒序分页与 unreadOnly。 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
class NotificationApiTest {
    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper mapper;
    @Autowired private Clock clock;
    @Autowired private UserNotificationRepository notificationRepository;
    @Autowired private BookRepository bookRepository;
    @Autowired private CartItemRepository cartItemRepository;
    @Autowired private OrderItemRepository orderItemRepository;
    @Autowired private OrderRepository orderRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private AuthSessionRepository sessionRepository;
    @Autowired private AdminAuditLogRepository auditRepository;

    private static final String BOOK1 = "demo-book-01";

    private final List<String> createdOrderIds = new ArrayList<>();
    private final List<String> cartTokens = new ArrayList<>();
    private final List<String> createdUserIds = new ArrayList<>();
    private final List<String> seededNotificationIds = new ArrayList<>();
    private Integer initialStockBook1;

    @BeforeEach
    void rememberStock() {
        initialStockBook1 = bookRepository.findById(BOOK1).map(b -> b.getStock()).orElse(null);
    }

    @AfterEach
    void tearDown() {
        notificationRepository.findAll().stream()
                .filter(n -> seededNotificationIds.contains(n.getId())
                        || (n.getUserId() != null && createdUserIds.contains(n.getUserId()))
                        || (n.getRelatedOrderId() != null && createdOrderIds.contains(n.getRelatedOrderId())))
                .forEach(notificationRepository::delete);
        seededNotificationIds.clear();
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
        bookRepository.findById(BOOK1).ifPresent(b -> {
            b.setStock(initialStockBook1);
            bookRepository.save(b);
        });
    }

    private record TestUser(String auth, String userId) {}

    private JsonNode data(MvcResult result) throws Exception {
        return mapper.readTree(result.getResponse().getContentAsString()).path("data");
    }

    private String messageOf(MvcResult result) throws Exception {
        return mapper.readTree(result.getResponse().getContentAsString()).path("message").asText();
    }

    private TestUser registerUser(String prefix) throws Exception {
        String username = prefix + "-" + UUID.randomUUID().toString().substring(0, 8);
        MvcResult res = mvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "username", username, "password", "secret123",
                                "phone", "010-22223333", "cellphone", "13900000088",
                                "email", "notify@example.com", "address", "通知测试地址 1 号"))))
                .andExpect(status().isOk()).andReturn();
        String userId = data(res).path("user").path("id").asText();
        createdUserIds.add(userId);
        return new TestUser("Bearer " + data(res).path("token").asText(), userId);
    }

    private String adminAuth() throws Exception {
        MvcResult res = mvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "username", "demo", "password", "demo123456"))))
                .andExpect(status().isOk()).andReturn();
        return "Bearer " + data(res).path("token").asText();
    }

    private String addToCart(String bookId, int qty) throws Exception {
        MvcResult res = mvc.perform(post("/api/cart/items")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("bookId", bookId, "quantity", qty))))
                .andExpect(status().isOk()).andReturn();
        String token = data(res).path("cartToken").asText();
        if (!cartTokens.contains(token)) cartTokens.add(token);
        return token;
    }

    private String placeOrder(String auth, int qty) throws Exception {
        String token = addToCart(BOOK1, qty);
        MvcResult res = mvc.perform(post("/api/orders")
                        .header("Authorization", auth)
                        .header("X-Cart-Token", token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PENDING"))
                .andReturn();
        String id = data(res).path("id").asText();
        createdOrderIds.add(id);
        return id;
    }

    private long unreadCount(String auth) throws Exception {
        MvcResult res = mvc.perform(get("/api/notifications/unread-count").header("Authorization", auth))
                .andExpect(status().isOk()).andReturn();
        return data(res).path("count").asLong();
    }

    private JsonNode pageOf(String auth, int page, int size, boolean unreadOnly) throws Exception {
        MvcResult res = mvc.perform(get("/api/notifications")
                        .header("Authorization", auth)
                        .param("page", String.valueOf(page))
                        .param("size", String.valueOf(size))
                        .param("unreadOnly", String.valueOf(unreadOnly)))
                .andExpect(status().isOk()).andReturn();
        return data(res);
    }

    private long countByOrderAndType(String orderId, NotificationType type) {
        return notificationRepository.findAll().stream()
                .filter(n -> orderId.equals(n.getRelatedOrderId()) && type.name().equals(n.getType()))
                .count();
    }

    private List<UserNotificationEntity> rowsForOrder(String orderId) {
        return notificationRepository.findAll().stream()
                .filter(n -> orderId.equals(n.getRelatedOrderId()))
                .toList();
    }

    private String findNotificationId(String auth, String orderId, String type) throws Exception {
        JsonNode data = pageOf(auth, 1, 50, false);
        for (JsonNode item : data.path("items")) {
            if (type.equals(item.path("type").asText())
                    && orderId.equals(item.path("relatedOrderId").asText())) {
                return item.path("id").asText();
            }
        }
        throw new AssertionError("列表中找不到通知：" + type + " / " + orderId);
    }

    private static void assertNoBusinessTermsUpheldOutOfScope(String text) {
        for (String word : List.of("退款", "到账", "运费", "退换")) {
            assertFalse(text.contains(word), "通知文案不得编造退款/到账/运费/退换规则：" + word);
        }
    }

    @Test
    void placeOrderCreatesExactlyOneOrderCreatedForOrderOwnerAndFreshUserHasRealEmptyState() throws Exception {
        TestUser a = registerUser("ntf-a");
        TestUser b = registerUser("ntf-b");

        // 演示/新用户初始无假通知：真实空列表 + 未读 0
        JsonNode empty = pageOf(a.auth(), 1, 10, false);
        assertEquals(0, empty.path("totalElements").asLong());
        assertEquals(0, empty.path("items").size());
        assertEquals(0, unreadCount(a.auth()));

        String orderId = placeOrder(a.auth(), 1);
        assertEquals(1, unreadCount(a.auth()));
        assertEquals(0, unreadCount(b.auth()), "通知只发给下单本人，不发给其他用户");

        JsonNode page = pageOf(a.auth(), 1, 10, false);
        assertEquals(1, page.path("totalElements").asLong());
        assertEquals(1, page.path("page").asInt());
        assertEquals(10, page.path("size").asInt());
        assertEquals(1, page.path("totalPages").asInt());
        JsonNode item = page.path("items").get(0);
        assertEquals("ORDER_CREATED", item.path("type").asText());
        assertEquals("订单已提交，待发货", item.path("title").asText());
        assertEquals(orderId, item.path("relatedOrderId").asText());
        assertFalse(item.path("isRead").asBoolean());
        assertTrue(item.path("readAt").isNull());
        assertNotNull(item.get("createdAt"));
        assertTrue(item.path("userId").isMissingNode(), "响应 DTO 不下传 userId");
        String content = item.path("content").asText();
        assertTrue(content.contains(NotificationService.shortCode(orderId)), "正文含订单号短码");
        assertTrue(content.contains("待发货"), "正文含状态说明");
        assertNoBusinessTermsUpheldOutOfScope(item.path("title").asText() + content);
    }

    @Test
    void h2DemoFullFlowPlaceUnreadShipReadJumpConfirmReceiptCompleteAndReadAll() throws Exception {
        String demo = adminAuth(); // demo / demo123456 登录，H2 profile 下兼具买家与后台管理员权限

        // 预清理 demo 在其他测试里可能残留的未读，确保本次动线从 0 未读开始
        mvc.perform(post("/api/notifications/read-all").header("Authorization", demo))
                .andExpect(status().isOk());
        assertEquals(0, unreadCount(demo));

        // 1. 登录 demo 下单 → 未读 +1
        String orderId = placeOrder(demo, 2);
        assertEquals(1, unreadCount(demo));
        assertEquals(1, countByOrderAndType(orderId, NotificationType.ORDER_CREATED));

        // 2. 后台发货 → 出现已发货通知，未读再 +1
        mvc.perform(post("/api/admin/orders/" + orderId + "/confirm").header("Authorization", demo))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("SHIPPED"));
        assertEquals(2, unreadCount(demo));
        String shippedNotifId = findNotificationId(demo, orderId, "ORDER_SHIPPED");

        // 3. 点通知 → 标记已读 → 跳转对应订单详情（GET /api/orders/{id}）且已变已读
        MvcResult readRes = mvc.perform(post("/api/notifications/" + shippedNotifId + "/read")
                        .header("Authorization", demo))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.isRead").value(true))
                .andExpect(jsonPath("$.data.readAt").isNotEmpty())
                .andReturn();
        assertEquals(shippedNotifId, data(readRes).path("id").asText());
        assertEquals(1, unreadCount(demo));
        mvc.perform(get("/api/orders/" + orderId).header("Authorization", demo))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(orderId))
                .andExpect(jsonPath("$.data.status").value("SHIPPED"));

        // 4. 确认收货 → 出现已完成通知
        mvc.perform(post("/api/orders/" + orderId + "/confirm-receipt").header("Authorization", demo))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("COMPLETED"));
        assertEquals(2, unreadCount(demo));
        assertEquals(1, countByOrderAndType(orderId, NotificationType.ORDER_COMPLETED));

        // 5. 全部已读 → 本次标记 2 条（已读的已发货通知不重复计数），未读为 0
        mvc.perform(post("/api/notifications/read-all").header("Authorization", demo))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.marked").value(2));
        assertEquals(0, unreadCount(demo));
        assertEquals(0, pageOf(demo, 1, 10, true).path("totalElements").asLong());
        mvc.perform(post("/api/notifications/read-all").header("Authorization", demo))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.marked").value(0));

        // 6. demo 下单后重复取消：只产生 1 条取消通知（其余各状态通知数也不因重复操作增加）
        String cancelOrderId = placeOrder(demo, 1);
        mvc.perform(post("/api/orders/" + cancelOrderId + "/cancel").header("Authorization", demo))
                .andExpect(status().isOk());
        mvc.perform(post("/api/orders/" + cancelOrderId + "/cancel").header("Authorization", demo))
                .andExpect(status().isOk());
        assertEquals(1, countByOrderAndType(cancelOrderId, NotificationType.ORDER_CANCELLED));
        assertEquals(1, countByOrderAndType(cancelOrderId, NotificationType.ORDER_CREATED));
    }

    @Test
    void idempotentRepeatShipCancelAndConfirmReceiptNeverDuplicateNotifications() throws Exception {
        TestUser user = registerUser("ntf-idem");
        String admin = adminAuth();

        // 完整生命周期 + 每一步重复调用
        String orderId = placeOrder(user.auth(), 2);
        MvcResult ship1 = mvc.perform(post("/api/admin/orders/" + orderId + "/confirm").header("Authorization", admin))
                .andExpect(status().isOk()).andReturn();
        String shippedAt = data(ship1).path("shippedAt").asText();
        mvc.perform(post("/api/admin/orders/" + orderId + "/confirm").header("Authorization", admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.shippedAt").value(shippedAt));

        MvcResult rc1 = mvc.perform(post("/api/orders/" + orderId + "/confirm-receipt").header("Authorization", user.auth()))
                .andExpect(status().isOk()).andReturn();
        String completedAt = data(rc1).path("completedAt").asText();
        mvc.perform(post("/api/orders/" + orderId + "/confirm-receipt").header("Authorization", user.auth()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.completedAt").value(completedAt));

        assertEquals(1, countByOrderAndType(orderId, NotificationType.ORDER_CREATED));
        assertEquals(1, countByOrderAndType(orderId, NotificationType.ORDER_SHIPPED), "重复发货不重复发通知");
        assertEquals(1, countByOrderAndType(orderId, NotificationType.ORDER_COMPLETED), "重复确认收货不重复发通知");
        assertEquals(0, countByOrderAndType(orderId, NotificationType.ORDER_CANCELLED));
        assertEquals(3, rowsForOrder(orderId).size());
        for (UserNotificationEntity row : rowsForOrder(orderId)) {
            assertEquals(user.userId(), row.getUserId(), "接收人必须是订单所属用户");
        }

        // 取消 + 重复取消（连调 3 次）
        String cancelOrderId = placeOrder(user.auth(), 1);
        MvcResult c1 = mvc.perform(post("/api/orders/" + cancelOrderId + "/cancel").header("Authorization", user.auth()))
                .andExpect(status().isOk()).andReturn();
        String cancelledAt = data(c1).path("cancelledAt").asText();
        for (int i = 0; i < 2; i++) {
            mvc.perform(post("/api/orders/" + cancelOrderId + "/cancel").header("Authorization", user.auth()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.cancelledAt").value(cancelledAt));
        }
        assertEquals(1, countByOrderAndType(cancelOrderId, NotificationType.ORDER_CREATED));
        assertEquals(1, countByOrderAndType(cancelOrderId, NotificationType.ORDER_CANCELLED), "重复取消绝不重复发取消通知");
        assertEquals(2, rowsForOrder(cancelOrderId).size());
        UserNotificationEntity cancelRow = notificationRepository.findAll().stream()
                .filter(n -> cancelOrderId.equals(n.getRelatedOrderId())
                        && NotificationType.ORDER_CANCELLED.name().equals(n.getType()))
                .findFirst().orElseThrow();
        assertEquals("订单已取消，库存已回补", cancelRow.getTitle());
        assertTrue(cancelRow.getContent().contains("订单已取消，库存已回补"));
        assertNoBusinessTermsUpheldOutOfScope(cancelRow.getTitle() + cancelRow.getContent());

        // 已发货后尝试取消返回 409，不产生取消通知
        String shippedOnly = placeOrder(user.auth(), 1);
        mvc.perform(post("/api/admin/orders/" + shippedOnly + "/confirm").header("Authorization", admin))
                .andExpect(status().isOk());
        mvc.perform(post("/api/orders/" + shippedOnly + "/cancel").header("Authorization", user.auth()))
                .andExpect(status().isConflict());
        assertEquals(0, countByOrderAndType(shippedOnly, NotificationType.ORDER_CANCELLED));
    }

    @Test
    void markReadIsIdempotentKeepsFirstReadAtAndOtherUser404LeavesNotificationUnchanged() throws Exception {
        TestUser a = registerUser("ntf-own-a");
        TestUser b = registerUser("ntf-own-b");
        String orderId = placeOrder(a.auth(), 1);
        String notifId = findNotificationId(a.auth(), orderId, "ORDER_CREATED");

        MvcResult otherRes = mvc.perform(post("/api/notifications/" + notifId + "/read").header("Authorization", b.auth()))
                .andExpect(status().isNotFound()).andReturn();
        MvcResult missingRes = mvc.perform(post("/api/notifications/not-exist-id/read").header("Authorization", a.auth()))
                .andExpect(status().isNotFound()).andReturn();
        assertEquals(messageOf(otherRes), messageOf(missingRes), "他人与不存在通知的 404 文案一致，不泄露存在性");

        UserNotificationEntity untouched = notificationRepository.findById(notifId).orElseThrow();
        assertFalse(Boolean.TRUE.equals(untouched.getIsRead()), "越权尝试后原通知仍未读");
        assertNull(untouched.getReadAt(), "越权尝试后原通知 read_at 不变");
        assertEquals(1, unreadCount(a.auth()));
        assertEquals(0, unreadCount(b.auth()));

        MvcResult firstRead = mvc.perform(post("/api/notifications/" + notifId + "/read").header("Authorization", a.auth()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.isRead").value(true))
                .andReturn();
        String firstReadAt = data(firstRead).path("readAt").asText();
        assertEquals(0, unreadCount(a.auth()));

        mvc.perform(post("/api/notifications/" + notifId + "/read").header("Authorization", a.auth()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.isRead").value(true))
                .andExpect(jsonPath("$.data.readAt").value(firstReadAt));

        // B 调全部已读不影响 A 的通知
        String anotherOrder = placeOrder(a.auth(), 1);
        assertEquals(1, unreadCount(a.auth()));
        mvc.perform(post("/api/notifications/read-all").header("Authorization", b.auth()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.marked").value(0));
        assertEquals(1, unreadCount(a.auth()), "他人全部已读不影响本人未读");
        assertNotNull(anotherOrder);
    }

    @Test
    void anonymousCallsToAllFourEndpointsReturn401() throws Exception {
        mvc.perform(get("/api/notifications")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/notifications/unread-count")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/notifications/some-id/read")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/notifications/read-all")).andExpect(status().isUnauthorized());
    }

    @Test
    void pagingIsCreatedAtDescAndUnreadOnlyFiltersCorrectly() throws Exception {
        TestUser user = registerUser("ntf-page");
        LocalDateTime base = LocalDateTime.now(clock).minusMinutes(10);
        List<String> expectedDescIds = new ArrayList<>();
        // 依次创建 n0..n4，时间递增；预期倒序为 n4, n3, n2, n1, n0
        List<String> ids = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            UserNotificationEntity e = new UserNotificationEntity();
            e.setId(UUID.randomUUID().toString());
            e.setUserId(user.userId());
            e.setType("ORDER_CREATED");
            e.setTitle("分页测试通知 " + i);
            e.setContent("分页测试内容 " + i);
            e.setRelatedOrderId("rel-order-" + i);
            boolean read = (i == 0 || i == 2);
            e.setIsRead(read);
            if (read) e.setReadAt(base.plusMinutes(i));
            e.setCreatedAt(base.plusMinutes(i));
            notificationRepository.save(e);
            ids.add(e.getId());
            seededNotificationIds.add(e.getId());
        }
        for (int i = 4; i >= 0; i--) expectedDescIds.add(ids.get(i));

        MvcResult p1 = mvc.perform(get("/api/notifications").header("Authorization", user.auth())
                        .param("page", "1").param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(5))
                .andExpect(jsonPath("$.data.totalPages").value(3))
                .andReturn();
        assertEquals(expectedDescIds.get(0), data(p1).path("items").get(0).path("id").asText());
        assertEquals(expectedDescIds.get(1), data(p1).path("items").get(1).path("id").asText());

        MvcResult p2 = mvc.perform(get("/api/notifications").header("Authorization", user.auth())
                        .param("page", "2").param("size", "2"))
                .andExpect(status().isOk()).andReturn();
        assertEquals(expectedDescIds.get(2), data(p2).path("items").get(0).path("id").asText());
        assertEquals(expectedDescIds.get(3), data(p2).path("items").get(1).path("id").asText());

        MvcResult p3 = mvc.perform(get("/api/notifications").header("Authorization", user.auth())
                        .param("page", "3").param("size", "2"))
                .andExpect(status().isOk()).andReturn();
        assertEquals(1, data(p3).path("items").size());
        assertEquals(expectedDescIds.get(4), data(p3).path("items").get(0).path("id").asText());

        // unreadOnly=true：n4(未读), n3(未读), n2(已读排除), n1(未读), n0(已读排除) → n4, n3, n1
        MvcResult u1 = mvc.perform(get("/api/notifications").header("Authorization", user.auth())
                        .param("unreadOnly", "true").param("page", "1").param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(3))
                .andExpect(jsonPath("$.data.totalPages").value(2))
                .andReturn();
        assertEquals(ids.get(4), data(u1).path("items").get(0).path("id").asText());
        assertEquals(ids.get(3), data(u1).path("items").get(1).path("id").asText());
        assertTrue(data(u1).path("items").get(0).path("isRead").isBoolean());
        assertFalse(data(u1).path("items").get(0).path("isRead").asBoolean());

        MvcResult u2 = mvc.perform(get("/api/notifications").header("Authorization", user.auth())
                        .param("unreadOnly", "true").param("page", "2").param("size", "2"))
                .andExpect(status().isOk()).andReturn();
        assertEquals(1, data(u2).path("items").size());
        assertEquals(ids.get(1), data(u2).path("items").get(0).path("id").asText());

        for (String bad : List.of("0", "-1", "abc")) {
            mvc.perform(get("/api/notifications").header("Authorization", user.auth()).param("page", bad))
                    .andExpect(status().isBadRequest());
        }
        for (String bad : List.of("0", "-1", "101", "abc")) {
            mvc.perform(get("/api/notifications").header("Authorization", user.auth()).param("size", bad))
                    .andExpect(status().isBadRequest());
        }
    }
}
