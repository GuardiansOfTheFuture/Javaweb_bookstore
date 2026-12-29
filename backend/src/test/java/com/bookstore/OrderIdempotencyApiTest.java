package com.bookstore;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.bookstore.domain.BookEntity;
import com.bookstore.domain.OrderEntity;
import com.bookstore.domain.OrderStatus;
import com.bookstore.domain.UserEntity;
import com.bookstore.repository.AuthSessionRepository;
import com.bookstore.repository.BookRepository;
import com.bookstore.repository.CartItemRepository;
import com.bookstore.repository.OrderItemRepository;
import com.bookstore.repository.OrderRepository;
import com.bookstore.repository.UserAddressRepository;
import com.bookstore.repository.UserNotificationRepository;
import com.bookstore.repository.UserRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.time.LocalDateTime;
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
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** 下单幂等键：真实 H2 + MockMvc 覆盖同键重放、同键异体 409、按用户隔离、失败不占键、无键兼容、非法键 400 与 DB 唯一约束。 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
class OrderIdempotencyApiTest {
    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper mapper;
    @Autowired private Clock clock;
    @Autowired private BookRepository bookRepository;
    @Autowired private CartItemRepository cartItemRepository;
    @Autowired private OrderItemRepository orderItemRepository;
    @Autowired private OrderRepository orderRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private UserAddressRepository userAddressRepository;
    @Autowired private UserNotificationRepository notificationRepository;
    @Autowired private AuthSessionRepository sessionRepository;

    private static final String BOOK1 = "demo-book-01";
    private static final String BOOK2 = "demo-book-02";

    private final List<String> createdOrderIds = new ArrayList<>();
    private final List<String> createdUserIds = new ArrayList<>();
    private final List<String> cartTokens = new ArrayList<>();
    private final Map<String, Integer> originalStocks = new HashMap<>();

    @BeforeEach
    void snapshotStocks() {
        bookRepository.findAll().forEach(b -> originalStocks.put(b.getId(), b.getStock()));
    }

    @AfterEach
    void tearDown() {
        notificationRepository.findAll().stream()
                .filter(n -> (n.getRelatedOrderId() != null && createdOrderIds.contains(n.getRelatedOrderId()))
                        || (n.getUserId() != null && createdUserIds.contains(n.getUserId())))
                .forEach(notificationRepository::delete);
        for (String orderId : createdOrderIds) {
            orderItemRepository.deleteAll(orderItemRepository.findByOrderIdOrderById(orderId));
            orderRepository.findById(orderId).ifPresent(orderRepository::delete);
        }
        createdOrderIds.clear();
        for (String token : cartTokens) cartItemRepository.deleteByCartToken(token);
        cartTokens.clear();
        for (String userId : createdUserIds) {
            userAddressRepository.findByUserId(userId).forEach(userAddressRepository::delete);
        }
        sessionRepository.findAll().stream()
                .filter(s -> createdUserIds.contains(s.getUserId()))
                .forEach(sessionRepository::delete);
        createdUserIds.forEach(id -> userRepository.findById(id).ifPresent(userRepository::delete));
        createdUserIds.clear();
        originalStocks.forEach((bookId, stock) -> bookRepository.findById(bookId).ifPresent(b -> {
            b.setStock(stock);
            bookRepository.save(b);
        }));
        originalStocks.clear();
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
                                "email", "idem@example.com", "address", "幂等测试地址 1 号"))))
                .andExpect(status().isOk()).andReturn();
        String userId = data(res).path("user").path("id").asText();
        createdUserIds.add(userId);
        return new TestUser("Bearer " + data(res).path("token").asText(), userId);
    }

    private String loginDemo() throws Exception {
        MvcResult res = mvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "username", "demo", "password", "demo123456"))))
                .andExpect(status().isOk()).andReturn();
        return "Bearer " + data(res).path("token").asText();
    }

    private String newCart(String bookId, int qty) throws Exception {
        String token = UUID.randomUUID().toString();
        cartTokens.add(token);
        mvc.perform(post("/api/cart/items")
                        .header("X-Cart-Token", token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("bookId", bookId, "quantity", qty))))
                .andExpect(status().isOk());
        return token;
    }

    private void addToCart(String token, String bookId, int qty) throws Exception {
        mvc.perform(post("/api/cart/items")
                        .header("X-Cart-Token", token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("bookId", bookId, "quantity", qty))))
                .andExpect(status().isOk());
    }

    private MockHttpServletRequestBuilder orderRequest(String auth, String cartToken,
                                                       String idempotencyKey, String addressId) throws Exception {
        Map<String, Object> body = new HashMap<>();
        if (cartToken != null) body.put("cartToken", cartToken);
        if (addressId != null) body.put("addressId", addressId);
        MockHttpServletRequestBuilder builder = post("/api/orders")
                .contentType(MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsString(body));
        if (auth != null) builder.header("Authorization", auth);
        if (cartToken != null) builder.header("X-Cart-Token", cartToken);
        if (idempotencyKey != null) builder.header("Idempotency-Key", idempotencyKey);
        return builder;
    }

    private MvcResult placeRaw(String auth, String cartToken, String idempotencyKey, String addressId) throws Exception {
        MvcResult res = mvc.perform(orderRequest(auth, cartToken, idempotencyKey, addressId)).andReturn();
        if (res.getResponse().getStatus() == 200) {
            String id = data(res).path("id").asText();
            if (!createdOrderIds.contains(id)) createdOrderIds.add(id);
        }
        return res;
    }

    private String placeOk(String auth, String cartToken, String idempotencyKey) throws Exception {
        MvcResult res = placeRaw(auth, cartToken, idempotencyKey, null);
        assertEquals(200, res.getResponse().getStatus(), "下单应成功，实际消息：" + messageOf(res));
        return data(res).path("id").asText();
    }

    private long myOrderCount(String auth) throws Exception {
        MvcResult res = mvc.perform(get("/api/orders").header("Authorization", auth))
                .andExpect(status().isOk()).andReturn();
        return data(res).path("totalElements").asLong();
    }

    private long unreadCount(String auth) throws Exception {
        MvcResult res = mvc.perform(get("/api/notifications/unread-count").header("Authorization", auth))
                .andExpect(status().isOk()).andReturn();
        return data(res).path("count").asLong();
    }

    private long createdNotificationCount(String orderId) {
        return notificationRepository.findAll().stream()
                .filter(n -> orderId.equals(n.getRelatedOrderId()) && "ORDER_CREATED".equals(n.getType()))
                .count();
    }

    private Integer stockOf(String bookId) {
        return bookRepository.findById(bookId).map(BookEntity::getStock).orElse(null);
    }

    private void setStock(String bookId, int stock) {
        BookEntity b = bookRepository.findById(bookId).orElseThrow();
        b.setStock(stock);
        bookRepository.save(b);
    }

    private int cartQty(String cartToken, String bookId) {
        return cartItemRepository.findByCartTokenOrderByCreatedAtAscIdAsc(cartToken).stream()
                .filter(i -> bookId.equals(i.getBookId()))
                .mapToInt(i -> i.getQuantity())
                .sum();
    }

    @Test
    void demoAcceptanceFlowSameKeyReturnsSameOrderStockOnceNotificationOnceAndNewKeyCreatesNew() throws Exception {
        String auth = loginDemo();
        assertNotNull(stockOf(BOOK1), "demo-book-01 演示库存已知");
        setStock(BOOK1, 30);
        int baseStock = stockOf(BOOK1);
        long baseOrders = myOrderCount(auth);
        long baseUnread = unreadCount(auth);

        String cart = newCart(BOOK1, 1);
        String key = UUID.randomUUID().toString();

        // 1. 带 Idempotency-Key 首次下单：订单 +1、库存 -1、未读通知 +1
        String orderId1 = placeOk(auth, cart, key);
        assertEquals(baseOrders + 1, myOrderCount(auth));
        assertEquals(baseStock - 1, stockOf(BOOK1));
        assertEquals(baseUnread + 1, unreadCount(auth));
        assertEquals(1, createdNotificationCount(orderId1));
        assertEquals(key, orderRepository.findById(orderId1).orElseThrow().getIdempotencyKey());

        // 2. 同键同体重发（哪怕连发两次）：同一订单号，订单数/库存/通知数都不再变化
        for (int i = 0; i < 2; i++) {
            MvcResult replay = placeRaw(auth, cart, key, null);
            assertEquals(200, replay.getResponse().getStatus());
            assertEquals(orderId1, data(replay).path("id").asText());
        }
        assertEquals(baseOrders + 1, myOrderCount(auth));
        assertEquals(baseStock - 1, stockOf(BOOK1));
        assertEquals(baseUnread + 1, unreadCount(auth));
        assertEquals(1, createdNotificationCount(orderId1));

        // 3. 重放绝不重复清购物车造成副作用：重新加购相同商品后重放旧键，仍返回首单且购物车不被清空
        addToCart(cart, BOOK1, 1);
        MvcResult replayWithRefilledCart = placeRaw(auth, cart, key, null);
        assertEquals(200, replayWithRefilledCart.getResponse().getStatus());
        assertEquals(orderId1, data(replayWithRefilledCart).path("id").asText());
        assertEquals(1, cartQty(cart, BOOK1), "幂等重放不应清掉用户后来重新加购的购物车商品");
        assertEquals(baseStock - 1, stockOf(BOOK1));
        assertEquals(1, createdNotificationCount(orderId1));

        // 4. 换新幂等键下单：创建新订单，订单数与库存按新单再变化一次
        String cart2 = newCart(BOOK1, 1);
        String orderId2 = placeOk(auth, cart2, UUID.randomUUID().toString());
        assertNotEquals(orderId1, orderId2);
        assertEquals(baseOrders + 2, myOrderCount(auth));
        assertEquals(baseStock - 2, stockOf(BOOK1));
        assertEquals(baseUnread + 2, unreadCount(auth));
    }

    @Test
    void sameKeyDifferentBodyReturns409ConflictAndKeepsFirstOrderIntact() throws Exception {
        TestUser user = registerUser("idem409");
        setStock(BOOK1, 30);
        int baseStock = stockOf(BOOK1);

        String cart1 = newCart(BOOK1, 2);
        String key = UUID.randomUUID().toString();
        String firstId = placeOk(user.auth(), cart1, key);
        assertEquals(baseStock - 2, stockOf(BOOK1));

        // 同键同体（空购物车重放）→ 返回首单
        assertEquals(firstId, placeOk(user.auth(), cart1, key));
        assertEquals(1, myOrderCount(user.auth()));

        // 同键但换了收货地址 → 409 冲突人话
        MvcResult addrRes = mvc.perform(post("/api/addresses")
                        .header("Authorization", user.auth())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "receiver", "测试收货人", "phone", "13800138000",
                                "province", "浙江省", "city", "杭州市",
                                "district", "西湖区", "detail", "文三路 100 号", "label", "公司"))))
                .andExpect(status().isOk()).andReturn();
        String otherAddressId = data(addrRes).path("id").asText();
        MvcResult diffAddr = placeRaw(user.auth(), cart1, key, otherAddressId);
        assertEquals(409, diffAddr.getResponse().getStatus(), "同键异收货地址应 409");
        assertEquals(409, mapper.readTree(diffAddr.getResponse().getContentAsString()).path("code").asInt());
        assertTrue(messageOf(diffAddr).contains("幂等键"));
        assertEquals(firstId, orderRepository.findByUser_IdAndIdempotencyKey(user.userId(), key).orElseThrow().getId());

        // 同键但购物车非空且商品数量与首单不一致 → 409，且不清空当前购物车
        String cart2 = newCart(BOOK1, 1);
        MvcResult diffCart = placeRaw(user.auth(), cart2, key, null);
        assertEquals(409, diffCart.getResponse().getStatus(), "同键异购物车内容应 409");
        assertTrue(messageOf(diffCart).contains("幂等键"));
        assertEquals(1, cartQty(cart2, BOOK1));

        // 全程只一单、库存只扣一次、ORDER_CREATED 通知只有 1 条
        assertEquals(1, myOrderCount(user.auth()));
        assertEquals(baseStock - 2, stockOf(BOOK1));
        assertEquals(1, createdNotificationCount(firstId));
    }

    @Test
    void noKeyLegacyCheckoutKeepsWorkingAndMultipleNullsDoNotConflict() throws Exception {
        TestUser user = registerUser("idem-null");
        setStock(BOOK1, 20);
        int baseStock = stockOf(BOOK1);

        String c1 = newCart(BOOK1, 1);
        String c2 = newCart(BOOK1, 1);
        String o1 = placeOk(user.auth(), c1, null);
        String o2 = placeOk(user.auth(), c2, null);
        assertNotEquals(o1, o2, "不带 Idempotency-Key 的两次下单仍各自创建新订单");
        assertNull(orderRepository.findById(o1).orElseThrow().getIdempotencyKey());
        assertNull(orderRepository.findById(o2).orElseThrow().getIdempotencyKey());
        assertEquals(2, myOrderCount(user.auth()));
        assertEquals(baseStock - 2, stockOf(BOOK1));

        // 显式传空白键 → 400 人话（不静默当无键处理）
        String c3 = newCart(BOOK1, 1);
        MvcResult blank = placeRaw(user.auth(), c3, "   ", null);
        assertEquals(400, blank.getResponse().getStatus());
        assertTrue(messageOf(blank).contains("Idempotency-Key"));
        assertEquals(baseStock - 2, stockOf(BOOK1));
    }

    @Test
    void differentUsersWithSameKeyAreIsolated() throws Exception {
        TestUser a = registerUser("idem-ua");
        TestUser b = registerUser("idem-ub");
        setStock(BOOK1, 20);
        int baseStock = stockOf(BOOK1);
        String sharedKey = UUID.randomUUID().toString();

        String orderA = placeOk(a.auth(), newCart(BOOK1, 1), sharedKey);
        String orderB = placeOk(b.auth(), newCart(BOOK1, 1), sharedKey);

        assertNotEquals(orderA, orderB);
        assertEquals(a.userId(), orderRepository.findById(orderA).orElseThrow().getUserId());
        assertEquals(b.userId(), orderRepository.findById(orderB).orElseThrow().getUserId());
        assertEquals(sharedKey, orderRepository.findById(orderA).orElseThrow().getIdempotencyKey());
        assertEquals(sharedKey, orderRepository.findById(orderB).orElseThrow().getIdempotencyKey());
        assertEquals(1, myOrderCount(a.auth()));
        assertEquals(1, myOrderCount(b.auth()));
        assertEquals(baseStock - 2, stockOf(BOOK1));

        // 重放各自同键只返回各自订单
        assertEquals(orderA, placeOk(a.auth(), null, sharedKey));
        assertEquals(orderB, placeOk(b.auth(), null, sharedKey));
        assertEquals(baseStock - 2, stockOf(BOOK1));
    }

    @Test
    void failedFirstAttemptDoesNotOccupyKeyAndRetryWithSameKeySucceeds() throws Exception {
        TestUser user = registerUser("idem-retry");
        setStock(BOOK2, 10);
        String cart = newCart(BOOK2, 2); // 库存充足时先加购 2 本
        String key = UUID.randomUUID().toString();

        // 下单前库存被别人买剩 1 本 → 首次库存不足 400
        setStock(BOOK2, 1);
        MvcResult fail = placeRaw(user.auth(), cart, key, null);
        assertEquals(400, fail.getResponse().getStatus());
        assertTrue(messageOf(fail).contains("库存不足"));
        assertEquals(0, myOrderCount(user.auth()), "失败不占键也不建单");
        assertEquals(1, stockOf(BOOK2).intValue(), "扣库存失败已回滚");
        assertEquals(2, cartQty(cart, BOOK2), "扣库存失败购物车回滚保留");
        assertEquals(0, notificationRepository.findAll().stream()
                .filter(n -> user.userId().equals(n.getUserId())).count());

        // 补货后用同一个 Idempotency-Key 原样重试 → 正常下单成功
        setStock(BOOK2, 10);
        String orderId = placeOk(user.auth(), cart, key);
        assertEquals(1, myOrderCount(user.auth()));
        assertEquals(8, stockOf(BOOK2).intValue());
        assertEquals(1, createdNotificationCount(orderId));

        // 显式 addressId 非法导致首次 400 也不占键：换有效地址参数用同键重试成功
        String key2 = UUID.randomUUID().toString();
        String cart2 = newCart(BOOK2, 1);
        MvcResult badAddr = placeRaw(user.auth(), cart2, key2, "no-such-address-id");
        assertEquals(400, badAddr.getResponse().getStatus());
        assertEquals(1, myOrderCount(user.auth()));
        String order2 = placeOk(user.auth(), cart2, key2);
        assertNotEquals(orderId, order2);
        assertEquals(2, myOrderCount(user.auth()));
        assertEquals(7, stockOf(BOOK2).intValue());
    }

    @Test
    void illegalOrTooLongIdempotencyKeyReturns400And64CharBoundaryWorks() throws Exception {
        TestUser user = registerUser("idem-bad");
        setStock(BOOK1, 20);
        int baseStock = stockOf(BOOK1);
        String cart = newCart(BOOK1, 1);

        List<String> badKeys = List.of(
                "a".repeat(65),
                "has space inside",
                "中文幂等键",
                "bad'quote",
                "   ",
                "-leading-dash-not-alnum");
        for (String bad : badKeys) {
            MvcResult res = placeRaw(user.auth(), cart, bad, null);
            assertEquals(400, res.getResponse().getStatus(), "非法键应 400: " + bad);
            assertTrue(messageOf(res).contains("Idempotency-Key"));
        }
        assertEquals(0, myOrderCount(user.auth()));
        assertEquals(baseStock, stockOf(BOOK1).intValue());

        String key64 = "a".repeat(64);
        String okId = placeOk(user.auth(), cart, key64);
        assertEquals(key64, orderRepository.findById(okId).orElseThrow().getIdempotencyKey());
        assertEquals(1, myOrderCount(user.auth()));
    }

    @Test
    void unauthenticatedWithIdempotencyKeyReturns401() throws Exception {
        long beforeCount = orderRepository.count();
        mvc.perform(post("/api/orders")
                        .header("X-Cart-Token", "some-cart-token")
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isUnauthorized());
        assertEquals(beforeCount, orderRepository.count());
    }

    @Test
    void dbUniqueConstraintRejectsDuplicateUserKeyButAllowsMultipleNulls() throws Exception {
        TestUser u = registerUser("idem-uc");
        UserEntity userEntity = userRepository.findById(u.userId()).orElseThrow();
        String key = "db-uniq-" + UUID.randomUUID().toString().substring(0, 12);

        OrderEntity first = bareOrder(userEntity, key);
        orderRepository.saveAndFlush(first);
        createdOrderIds.add(first.getId());

        OrderEntity duplicate = bareOrder(userEntity, key);
        createdOrderIds.add(duplicate.getId());
        assertThrows(DataIntegrityViolationException.class,
                () -> orderRepository.saveAndFlush(duplicate),
                "同一用户同一 idempotency_key 直接落库也应被数据库唯一约束拒绝");

        OrderEntity nullKey1 = bareOrder(userEntity, null);
        OrderEntity nullKey2 = bareOrder(userEntity, null);
        orderRepository.saveAndFlush(nullKey1);
        orderRepository.saveAndFlush(nullKey2);
        createdOrderIds.add(nullKey1.getId());
        createdOrderIds.add(nullKey2.getId());
        assertNotNull(orderRepository.findById(nullKey1.getId()).orElseThrow());
        assertNotNull(orderRepository.findById(nullKey2.getId()).orElseThrow());
    }

    private OrderEntity bareOrder(UserEntity user, String key) {
        OrderEntity o = new OrderEntity();
        o.setId(UUID.randomUUID().toString());
        o.setOrdertime(LocalDateTime.now(clock));
        o.setPrice(10.0);
        o.applyStatus(OrderStatus.PENDING);
        o.setUser(user);
        o.setIdempotencyKey(key);
        return o;
    }
}
