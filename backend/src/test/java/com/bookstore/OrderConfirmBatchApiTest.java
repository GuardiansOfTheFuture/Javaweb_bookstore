package com.bookstore;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.bookstore.domain.OrderEntity;
import com.bookstore.domain.OrderStatus;
import com.bookstore.domain.UserEntity;
import com.bookstore.domain.UserNotificationEntity;
import com.bookstore.repository.AdminAuditLogRepository;
import com.bookstore.repository.AuthSessionRepository;
import com.bookstore.repository.OrderRepository;
import com.bookstore.repository.UserNotificationRepository;
import com.bookstore.repository.UserRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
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
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/** 后台订单批量确认发货：真实 H2 + MockMvc 验证部分成功独立事务、幂等区分、通知口径、去重、400/401/403 与整批审计。 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
class OrderConfirmBatchApiTest {
    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper mapper;
    @Autowired private OrderRepository orderRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private UserNotificationRepository notificationRepository;
    @Autowired private AdminAuditLogRepository auditRepository;
    @Autowired private AuthSessionRepository sessionRepository;

    private static final String URL = "/api/admin/orders/confirm-batch";

    private final List<String> createdOrderIds = new ArrayList<>();
    private final List<String> createdUserIds = new ArrayList<>();
    private final Set<String> existingAuditIds = new HashSet<>();

    @BeforeEach
    void snapshotAudits() {
        existingAuditIds.clear();
        auditRepository.findAll().forEach(row -> existingAuditIds.add(row.getId()));
    }

    @AfterEach
    void tearDown() {
        // 只清理本类订单与用户关联的通知；ORDER_CONFIRM_BATCH 审计 targetId 为 null，按 action + 新建 id 清理
        notificationRepository.findAll().stream()
                .filter(n -> (n.getRelatedOrderId() != null && createdOrderIds.contains(n.getRelatedOrderId()))
                        || (n.getUserId() != null && createdUserIds.contains(n.getUserId())))
                .forEach(notificationRepository::delete);
        for (String orderId : createdOrderIds) {
            orderRepository.findById(orderId).ifPresent(orderRepository::delete);
        }
        createdOrderIds.clear();
        auditRepository.findAll().stream()
                .filter(row -> "ORDER_CONFIRM_BATCH".equals(row.getAction()) && !existingAuditIds.contains(row.getId()))
                .forEach(auditRepository::delete);
        sessionRepository.findAll().stream()
                .filter(s -> createdUserIds.contains(s.getUserId()))
                .forEach(sessionRepository::delete);
        createdUserIds.forEach(id -> userRepository.findById(id).ifPresent(userRepository::delete));
        createdUserIds.clear();
    }

    private JsonNode data(MvcResult result) throws Exception {
        return mapper.readTree(result.getResponse().getContentAsString()).path("data");
    }

    private String adminAuth() throws Exception {
        MvcResult res = mvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "username", "demo", "password", "demo123456"))))
                .andExpect(status().isOk()).andReturn();
        return "Bearer " + data(res).path("token").asText();
    }

    private String registerNonAdmin() throws Exception {
        String username = "batch-user-" + UUID.randomUUID().toString().substring(0, 8);
        MvcResult res = mvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "username", username, "password", "secret123",
                                "phone", "010-55556666", "cellphone", "13900000055",
                                "email", "batch-user@example.com", "address", "批量发货测试地址 1 号"))))
                .andExpect(status().isOk()).andReturn();
        createdUserIds.add(data(res).path("user").path("id").asText());
        return "Bearer " + data(res).path("token").asText();
    }

    private UserEntity createOwner() {
        UserEntity u = new UserEntity();
        u.setId("batch-u-" + UUID.randomUUID().toString().substring(0, 16));
        u.setUsername("batch-owner-" + UUID.randomUUID().toString().substring(0, 6));
        u.setPassword("test-only-hash-placeholder");
        u.setPhone("010-12345678");
        u.setCellphone("13800000000");
        u.setEmail("batch-owner@example.com");
        u.setAddress("测试收货地址");
        userRepository.save(u);
        createdUserIds.add(u.getId());
        return u;
    }

    private OrderEntity createOrder(UserEntity owner, OrderStatus status) {
        OrderEntity o = new OrderEntity();
        o.setId("batch-order-" + UUID.randomUUID().toString().substring(0, 12));
        o.setOrdertime(LocalDateTime.of(2026, 12, 28, 10, 30, 0));
        o.setPrice(66.0);
        o.applyStatus(status);
        if (status == OrderStatus.SHIPPED) {
            o.setShippedAt(LocalDateTime.of(2026, 12, 28, 11, 0, 0));
        } else if (status == OrderStatus.CANCELLED) {
            o.setCancelledAt(LocalDateTime.of(2026, 12, 28, 10, 45, 0));
        }
        o.setUser(owner);
        orderRepository.save(o);
        createdOrderIds.add(o.getId());
        return o;
    }

    private long countOrderShippedNotifications(String orderId) {
        return notificationRepository.findAll().stream()
                .filter(n -> orderId.equals(n.getRelatedOrderId())
                        && "ORDER_SHIPPED".equals(n.getType()))
                .count();
    }

    @Test
    void mixedBatchShipsOnlyPendingAndCommitsIndependentlyWithOneAuditAndTargetedNotifications() throws Exception {
        String admin = adminAuth();
        UserEntity owner = createOwner();
        OrderEntity pending = createOrder(owner, OrderStatus.PENDING);
        OrderEntity already = createOrder(owner, OrderStatus.SHIPPED);
        OrderEntity cancelled = createOrder(owner, OrderStatus.CANCELLED);
        String missingId = "no-such-batch-order-001";

        MvcResult res = mvc.perform(post(URL)
                        .header("Authorization", admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "orderIds", List.of(pending.getId(), already.getId(), cancelled.getId(), missingId)))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(4))
                .andExpect(jsonPath("$.data.shippedCount").value(1))
                .andExpect(jsonPath("$.data.alreadyShippedCount").value(1))
                .andExpect(jsonPath("$.data.failedCount").value(2))
                .andExpect(jsonPath("$.data.results.length()").value(4))
                .andReturn();

        Map<String, JsonNode> byId = new java.util.HashMap<>();
        for (JsonNode item : data(res).path("results")) {
            byId.put(item.path("orderId").asText(), item);
        }
        assertEquals("SHIPPED", byId.get(pending.getId()).path("outcome").asText());
        assertEquals("已确认发货", byId.get(pending.getId()).path("message").asText());
        assertEquals("ALREADY_SHIPPED", byId.get(already.getId()).path("outcome").asText());
        assertEquals("FAILED", byId.get(cancelled.getId()).path("outcome").asText());
        assertTrue(byId.get(cancelled.getId()).path("message").asText().contains("已取消"));
        assertEquals("FAILED", byId.get(missingId).path("outcome").asText());
        assertTrue(byId.get(missingId).path("message").asText().contains("订单不存在"));

        OrderEntity afterPending = orderRepository.findById(pending.getId()).orElseThrow();
        assertEquals(OrderStatus.SHIPPED, afterPending.resolvedStatus());
        assertTrue(Boolean.TRUE.equals(afterPending.getState()));
        assertNotNull(afterPending.getShippedAt(), "本次真正发货的订单 shipped_at 非空");
        OrderEntity afterCancelled = orderRepository.findById(cancelled.getId()).orElseThrow();
        assertEquals(OrderStatus.CANCELLED, afterCancelled.resolvedStatus());
        OrderEntity afterAlready = orderRepository.findById(already.getId()).orElseThrow();
        assertEquals(LocalDateTime.of(2026, 12, 28, 11, 0, 0), afterAlready.getShippedAt(),
                "幂等单不修改原 shipped_at");

        // 通知只发给本次真正流转的订单（预置 SHIPPED/CANCELLED 由 repository 直接造数，本身 0 条通知）
        assertEquals(1L, countOrderShippedNotifications(pending.getId()));
        assertEquals(0L, countOrderShippedNotifications(already.getId()));
        assertEquals(0L, countOrderShippedNotifications(cancelled.getId()));
        for (UserNotificationEntity n : notificationRepository.findAll()) {
            if (pending.getId().equals(n.getRelatedOrderId()) && "ORDER_SHIPPED".equals(n.getType())) {
                assertEquals(owner.getId(), n.getUserId());
            }
        }

        // 审计：整批只新增 1 条 ORDER_CONFIRM_BATCH，绝不逐单新增 ORDER_CONFIRM
        List<com.bookstore.domain.AdminAuditLogEntity> newAudits = auditRepository.findAll().stream()
                .filter(row -> !existingAuditIds.contains(row.getId()))
                .toList();
        assertEquals(1L, newAudits.stream().filter(r -> "ORDER_CONFIRM_BATCH".equals(r.getAction())).count());
        assertEquals(0L, newAudits.stream().filter(r -> "ORDER_CONFIRM".equals(r.getAction())).count());
        String summary = newAudits.stream()
                .filter(r -> "ORDER_CONFIRM_BATCH".equals(r.getAction()))
                .findFirst().orElseThrow().getSummary();
        assertTrue(summary.contains("请求 4 笔") && summary.contains("成功发货 1")
                && summary.contains("已发货跳过 1") && summary.contains("失败 2"), summary);
    }

    @Test
    void emptyOrNullOrderIdsReturn400WithHumanMessage() throws Exception {
        String admin = adminAuth();
        for (String body : List.of("{\"orderIds\":[]}", "{\"orderIds\":null}", "{}")) {
            mvc.perform(post(URL).header("Authorization", admin)
                            .contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.message").value("请至少选择一笔订单"));
        }
    }

    @Test
    void over100OrdersReturns400AndShipsNothing() throws Exception {
        String admin = adminAuth();
        UserEntity owner = createOwner();
        OrderEntity pending = createOrder(owner, OrderStatus.PENDING);
        List<String> ids = new ArrayList<>();
        for (int i = 0; i < 101; i++) ids.add(pending.getId());

        mvc.perform(post(URL).header("Authorization", admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("orderIds", ids))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("一次最多批量发货 100 笔"));

        OrderEntity unchanged = orderRepository.findById(pending.getId()).orElseThrow();
        assertEquals(OrderStatus.PENDING, unchanged.resolvedStatus());
        assertNull(unchanged.getShippedAt());
        assertEquals(0L, countOrderShippedNotifications(pending.getId()));
    }

    @Test
    void duplicateIdsProcessedOnceAndBlankElementsGoToFailureReportInsteadOf400() throws Exception {
        String admin = adminAuth();
        UserEntity owner = createOwner();
        OrderEntity pending = createOrder(owner, OrderStatus.PENDING);
        // Arrays.asList 允许 null 元素（List.of 不允许）
        List<String> rawIds = Arrays.asList(pending.getId(), pending.getId(), "   ", null);

        MvcResult res = mvc.perform(post(URL).header("Authorization", admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("orderIds", rawIds))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(3))
                .andExpect(jsonPath("$.data.shippedCount").value(1))
                .andExpect(jsonPath("$.data.failedCount").value(2))
                .andExpect(jsonPath("$.data.results.length()").value(3))
                .andReturn();

        int occurrences = 0;
        int blankFailures = 0;
        for (JsonNode item : data(res).path("results")) {
            if (pending.getId().equals(item.path("orderId").asText())) occurrences++;
            if (item.path("outcome").asText().equals("FAILED") && item.path("message").asText().contains("订单号")) {
                blankFailures++;
            }
        }
        assertEquals(1, occurrences, "重复订单 id 在报告中只出现一次");
        assertEquals(2, blankFailures, "空白与 null 元素各计入一条失败报告");
        assertEquals(OrderStatus.SHIPPED, orderRepository.findById(pending.getId()).orElseThrow().resolvedStatus());
        assertEquals(1L, countOrderShippedNotifications(pending.getId()));
    }

    @Test
    void allFailedBatchStillReturns200WithPerItemReasons() throws Exception {
        String admin = adminAuth();
        UserEntity owner = createOwner();
        OrderEntity cancelled = createOrder(owner, OrderStatus.CANCELLED);
        String missingId = "missing-batch-order-xyz";

        MvcResult res = mvc.perform(post(URL).header("Authorization", admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("orderIds", List.of(cancelled.getId(), missingId)))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(2))
                .andExpect(jsonPath("$.data.shippedCount").value(0))
                .andExpect(jsonPath("$.data.alreadyShippedCount").value(0))
                .andExpect(jsonPath("$.data.failedCount").value(2))
                .andExpect(jsonPath("$.data.results[0].outcome").value("FAILED"))
                .andExpect(jsonPath("$.data.results[1].outcome").value("FAILED"))
                .andReturn();
        assertFalse(data(res).path("results").path(0).path("message").asText().isBlank());
        assertEquals(OrderStatus.CANCELLED, orderRepository.findById(cancelled.getId()).orElseThrow().resolvedStatus());
    }

    @Test
    void anonymousGets401AndNonAdminGets403() throws Exception {
        Map<String, Object> body = Map.of("orderIds", List.of("some-order-id"));
        mvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(body)))
                .andExpect(status().isUnauthorized());

        String userAuth = registerNonAdmin();
        mvc.perform(post(URL).header("Authorization", userAuth)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(body)))
                .andExpect(status().isForbidden());
    }
}
