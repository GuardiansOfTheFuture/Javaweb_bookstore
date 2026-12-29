package com.bookstore;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.bookstore.domain.BookEntity;
import com.bookstore.domain.UserAddressEntity;
import com.bookstore.repository.AuthSessionRepository;
import com.bookstore.repository.BookRepository;
import com.bookstore.repository.CartItemRepository;
import com.bookstore.repository.OrderItemRepository;
import com.bookstore.repository.OrderRepository;
import com.bookstore.repository.UserAddressRepository;
import com.bookstore.repository.UserRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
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
import org.springframework.test.web.servlet.ResultActions;

/**
 * 收货地址簿 + 下单收货快照：真实 H2 + MockMvc 端到端测试。
 * 覆盖 CRUD、默认互斥、第一个地址自动默认、删默认升最早、越权 404、未登录 401、
 * 校验 400、10 条上限，以及 addressId 快照 / 默认地址 / 回退注册地址 / 整单失败不扣库存。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
class AddressApiTest {
    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper mapper;
    @Autowired private Clock clock;
    @Autowired private UserAddressRepository addressRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private AuthSessionRepository sessionRepository;
    @Autowired private BookRepository bookRepository;
    @Autowired private CartItemRepository cartItemRepository;
    @Autowired private OrderRepository orderRepository;
    @Autowired private OrderItemRepository orderItemRepository;

    private final List<String> createdUserIds = new ArrayList<>();
    private final Set<String> touchedUserIds = new HashSet<>();
    private final List<String> createdOrderIds = new ArrayList<>();
    private final List<String> cartTokens = new ArrayList<>();

    private static final String DEMO_USER = "demo-user-01";
    private static final String BOOK = "demo-book-01";

    @AfterEach
    void tearDown() {
        // 订单项先删（外键），再删订单；购物车行按 token 清；库存恢复演示值。
        for (String orderId : createdOrderIds) {
            orderItemRepository.deleteAll(orderItemRepository.findByOrderIdOrderById(orderId));
            orderRepository.findById(orderId).ifPresent(orderRepository::delete);
        }
        createdOrderIds.clear();
        for (String token : cartTokens) cartItemRepository.deleteByCartToken(token);
        cartTokens.clear();
        bookRepository.findById(BOOK).ifPresent(b -> {
            b.setStock(12);
            bookRepository.save(b);
        });
        addressRepository.findAll().stream()
                .filter(r -> touchedUserIds.contains(r.getUserId()))
                .forEach(addressRepository::delete);
        touchedUserIds.clear();
        sessionRepository.findAll().stream()
                .filter(s -> createdUserIds.contains(s.getUserId()))
                .forEach(sessionRepository::delete);
        createdUserIds.forEach(id -> userRepository.findById(id).ifPresent(userRepository::delete));
        createdUserIds.clear();
    }

    private JsonNode data(MvcResult result) throws Exception {
        return mapper.readTree(result.getResponse().getContentAsString()).path("data");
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

    private String demoLogin() throws Exception {
        touchedUserIds.add(DEMO_USER);
        return login("demo", "demo123456");
    }

    /** 返回 [Bearer token, username, userId]。 */
    private String[] registerUser() throws Exception {
        String username = "addr-user-" + UUID.randomUUID().toString().substring(0, 8);
        MvcResult res = mvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "username", username, "password", "secret123",
                                "phone", "010-55555555", "cellphone", "13900000009",
                                "email", "addr-user@example.com", "address", "注册地址 8 号"))))
                .andExpect(status().isOk())
                .andReturn();
        String userId = data(res).path("user").path("id").asText();
        createdUserIds.add(userId);
        touchedUserIds.add(userId);
        return new String[]{"Bearer " + data(res).path("token").asText(), username, userId};
    }

    private Map<String, Object> addr(String receiver, String phone, String province, String city,
                                     String district, String detail, String label, Boolean isDefault) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("receiver", receiver);
        m.put("phone", phone);
        m.put("province", province);
        m.put("city", city);
        m.put("district", district);
        m.put("detail", detail);
        if (label != null) m.put("label", label);
        if (isDefault != null) m.put("isDefault", isDefault);
        return m;
    }

    private Map<String, Object> addr(String detail) {
        return addr("张三", "13800000001", "北京市", "北京市", "海淀区", detail, null, null);
    }

    private Map<String, Object> addr(String detail, Boolean isDefault) {
        return addr("张三", "13800000001", "北京市", "北京市", "海淀区", detail, null, isDefault);
    }

    private Map<String, Object> addr(String detail, String label, Boolean isDefault) {
        return addr("张三", "13800000001", "北京市", "北京市", "海淀区", detail, label, isDefault);
    }

    private JsonNode createAddress(String auth, Map<String, Object> payload) throws Exception {
        return data(mvc.perform(post("/api/addresses").header("Authorization", auth)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(payload)))
                .andExpect(status().isOk()).andReturn());
    }

    private JsonNode updateAddress(String auth, String id, Map<String, Object> payload) throws Exception {
        return data(mvc.perform(put("/api/addresses/" + id).header("Authorization", auth)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(payload)))
                .andExpect(status().isOk()).andReturn());
    }

    private List<JsonNode> list(String auth) throws Exception {
        MvcResult res = mvc.perform(get("/api/addresses").header("Authorization", auth))
                .andExpect(status().isOk()).andReturn();
        List<JsonNode> rows = new ArrayList<>();
        data(res).path("items").forEach(rows::add);
        return rows;
    }

    private long rowsOf(String userId) {
        return addressRepository.findAll().stream().filter(r -> userId.equals(r.getUserId())).count();
    }

    private long defaultCountOf(String userId) {
        return addressRepository.findAll().stream()
                .filter(r -> userId.equals(r.getUserId()) && Boolean.TRUE.equals(r.getIsDefault()))
                .count();
    }

    private void setCreatedAt(String id, LocalDateTime at) {
        UserAddressEntity row = addressRepository.findById(id).orElseThrow();
        row.setCreatedAt(at);
        addressRepository.save(row);
    }

    private String addToCart(String bookId, int quantity) throws Exception {
        MvcResult res = mvc.perform(post("/api/cart/items")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("bookId", bookId, "quantity", quantity))))
                .andExpect(status().isOk()).andReturn();
        String token = data(res).path("cartToken").asText();
        cartTokens.add(token);
        return token;
    }

    private ResultActions orderAttempt(String auth, String token, String addressId) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        if (addressId != null) body.put("addressId", addressId);
        return mvc.perform(post("/api/orders").header("Authorization", auth)
                .header("X-Cart-Token", token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsString(body)));
    }

    private JsonNode orderOk(String auth, String token, String addressId) throws Exception {
        JsonNode order = data(orderAttempt(auth, token, addressId)
                .andExpect(status().isOk()).andReturn());
        createdOrderIds.add(order.path("id").asText());
        return order;
    }

    private JsonNode orderDetail(String auth, String orderId) throws Exception {
        return data(mvc.perform(get("/api/orders/" + orderId).header("Authorization", auth))
                .andExpect(status().isOk()).andReturn());
    }

    // ---------------------------------------------------------------- 地址簿

    @Test
    void crudFullFlowDefaultFirstAndOnlyOneDefault() throws Exception {
        String demo = demoLogin();
        assertTrue(list(demo).isEmpty(), "演示数据不灌假地址，地址簿是真实空状态");

        JsonNode first = createAddress(demo, addr("中关村大街 1 号"));
        assertTrue(first.path("isDefault").asBoolean(), "第一个地址自动设为默认");
        assertEquals("张三", first.path("receiver").asText());
        assertEquals("北京市 北京市 海淀区", first.path("province").asText() + " "
                + first.path("city").asText() + " " + first.path("district").asText());
        assertTrue(first.path("label").isNull(), "标签可空");

        JsonNode second = createAddress(demo, addr("学院路 2 号", "学校", true));
        assertTrue(second.path("isDefault").asBoolean());
        assertEquals("学校", second.path("label").asText());
        assertEquals(1, defaultCountOf(DEMO_USER), "同事务清其他默认，至多一个默认");

        List<JsonNode> rows = list(demo);
        assertEquals(2, rows.size());
        assertEquals(second.path("id").asText(), rows.get(0).path("id").asText(), "默认地址排第一");
        assertFalse(rows.get(1).path("isDefault").asBoolean());
        assertTrue(rows.get(1).path("createdAt").asText().length() > 0);
        assertTrue(rows.get(1).path("updatedAt").asText().length() > 0);

        JsonNode updated = updateAddress(demo, first.path("id").asText(),
                addr("中关村大街 99 号", "家", false));
        assertEquals("中关村大街 99 号", updated.path("detail").asText());
        assertEquals("家", updated.path("label").asText());
        assertEquals(2, rowsOf(DEMO_USER));

        mvc.perform(delete("/api/addresses/" + second.path("id").asText())
                        .header("Authorization", demo))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("收货地址已删除"));
        List<JsonNode> left = list(demo);
        assertEquals(1, left.size());
        assertEquals(first.path("id").asText(), left.get(0).path("id").asText());
        assertTrue(left.get(0).path("isDefault").asBoolean(), "删默认后剩余地址自动升默认");
    }

    @Test
    void firstAddressAlwaysDefaultEvenWithFalseOrMissingFlag() throws Exception {
        String demo = demoLogin();
        JsonNode first = createAddress(demo, addr("第一条 1 号", false));
        assertTrue(first.path("isDefault").asBoolean(), "不认 isDefault=false，首个地址仍自动默认");
        assertEquals(1, defaultCountOf(DEMO_USER));

        mvc.perform(delete("/api/addresses/" + first.path("id").asText())
                .header("Authorization", demo)).andExpect(status().isOk());
        assertEquals(0, rowsOf(DEMO_USER));

        JsonNode again = createAddress(demo, addr("又一条 2 号"));
        assertTrue(again.path("isDefault").asBoolean(), "不传 isDefault 时也自动默认");
        assertEquals(1, defaultCountOf(DEMO_USER));
    }

    @Test
    void setDefaultAndUpdateKeepExactlyOneDefault() throws Exception {
        String demo = demoLogin();
        JsonNode a = createAddress(demo, addr("甲 1 号"));
        JsonNode b = createAddress(demo, addr("乙 2 号"));
        JsonNode c = createAddress(demo, addr("丙 3 号"));
        assertTrue(a.path("isDefault").asBoolean());

        mvc.perform(post("/api/addresses/" + c.path("id").asText() + "/default")
                        .header("Authorization", demo))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("已设为默认地址"))
                .andExpect(jsonPath("$.data.isDefault").value(true));
        assertEquals(1, defaultCountOf(DEMO_USER));
        assertEquals(c.path("id").asText(), list(demo).get(0).path("id").asText());

        JsonNode madeDefault = updateAddress(demo, b.path("id").asText(), addr("乙 22 号", true));
        assertTrue(madeDefault.path("isDefault").asBoolean());
        assertEquals(1, defaultCountOf(DEMO_USER));
        assertEquals(b.path("id").asText(), list(demo).get(0).path("id").asText());

        // 设默认接口重复调用仍只有一个默认。
        mvc.perform(post("/api/addresses/" + b.path("id").asText() + "/default")
                .header("Authorization", demo)).andExpect(status().isOk());
        assertEquals(1, defaultCountOf(DEMO_USER));
        assertEquals(3, rowsOf(DEMO_USER));
    }

    @Test
    void deletingDefaultPromotesEarliestCreatedRemainingAddress() throws Exception {
        String demo = demoLogin();
        JsonNode oldest = createAddress(demo, addr("最早 1 号"));
        JsonNode middle = createAddress(demo, addr("中间 2 号"));
        JsonNode newest = createAddress(demo, addr("最新 3 号", true));
        LocalDateTime now = LocalDateTime.now(clock);
        setCreatedAt(oldest.path("id").asText(), now.minusDays(3));
        setCreatedAt(middle.path("id").asText(), now.minusDays(2));
        setCreatedAt(newest.path("id").asText(), now.minusDays(1));
        assertEquals(1, defaultCountOf(DEMO_USER));

        mvc.perform(delete("/api/addresses/" + newest.path("id").asText())
                .header("Authorization", demo)).andExpect(status().isOk());
        assertEquals(oldest.path("id").asText(), list(demo).get(0).path("id").asText(),
                "删掉默认后创建时间最早的一条升为默认，且排第一");
        assertTrue(list(demo).get(0).path("isDefault").asBoolean());
        assertEquals(1, defaultCountOf(DEMO_USER));

        mvc.perform(delete("/api/addresses/" + oldest.path("id").asText())
                .header("Authorization", demo)).andExpect(status().isOk());
        List<JsonNode> left = list(demo);
        assertEquals(1, left.size());
        assertEquals(middle.path("id").asText(), left.get(0).path("id").asText());
        assertTrue(left.get(0).path("isDefault").asBoolean());

        mvc.perform(delete("/api/addresses/" + middle.path("id").asText())
                .header("Authorization", demo)).andExpect(status().isOk());
        assertTrue(list(demo).isEmpty());
        assertEquals(0, defaultCountOf(DEMO_USER), "没有地址时也没有默认，是真实空状态");
    }

    @Test
    void othersAddressCannotBeUpdatedDeletedOrSetDefault() throws Exception {
        String demo = demoLogin();
        String[] bob = registerUser();
        JsonNode bobs = createAddress(bob[0], addr("bob 专属 1 号", true));
        String bobId = bobs.path("id").asText();

        mvc.perform(put("/api/addresses/" + bobId).header("Authorization", demo)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(addr("越权改动"))))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(404))
                .andExpect(jsonPath("$.message").value(containsString("收货地址不存在或不属于你")));
        mvc.perform(delete("/api/addresses/" + bobId).header("Authorization", demo))
                .andExpect(status().isNotFound());
        mvc.perform(post("/api/addresses/" + bobId + "/default").header("Authorization", demo))
                .andExpect(status().isNotFound());
        mvc.perform(put("/api/addresses/no-such-id").header("Authorization", demo)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(addr("不存在的 id"))))
                .andExpect(status().isNotFound());

        assertEquals(0, rowsOf(DEMO_USER), "越权请求不产生任何行");
        List<JsonNode> bobRows = list(bob[0]);
        assertEquals(1, bobRows.size());
        assertEquals("bob 专属 1 号", bobRows.get(0).path("detail").asText());
        assertTrue(bobRows.get(0).path("isDefault").asBoolean(), "他人数据完全不变");
        assertEquals(1, defaultCountOf(bob[2]));
    }

    @Test
    void anonymousAccessToEveryEndpointReturns401() throws Exception {
        mvc.perform(get("/api/addresses"))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.message").value("请先登录后再操作"));
        mvc.perform(post("/api/addresses").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
        mvc.perform(put("/api/addresses/x").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
        mvc.perform(delete("/api/addresses/x"))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/addresses/x/default"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void invalidFieldsReturn400WithHumanMessages() throws Exception {
        String demo = demoLogin();
        assertBad(demo, addr("", "13800000001", "北京市", "北京市", "海淀区", "详细 1 号", null, null), "收货人");
        assertBad(demo, addr("字".repeat(51), "13800000001", "北京市", "北京市", "海淀区", "详细 1 号", null, null), "50");
        assertBad(demo, addr("张三", "abcde", "北京市", "北京市", "海淀区", "详细 1 号", null, null), "联系电话");
        assertBad(demo, addr("张三", "1234", "北京市", "北京市", "海淀区", "详细 1 号", null, null), "联系电话");
        assertBad(demo, addr("张三", "1".repeat(21), "北京市", "北京市", "海淀区", "详细 1 号", null, null), "联系电话");
        assertBad(demo, addr("张三", "13800000001", "", "北京市", "海淀区", "详细 1 号", null, null), "省份");
        assertBad(demo, addr("张三", "13800000001", "北京市", "", "海淀区", "详细 1 号", null, null), "城市");
        assertBad(demo, addr("张三", "13800000001", "北京市", "北京市", "", "详细 1 号", null, null), "区/县");
        assertBad(demo, addr("张三", "13800000001", "北京市", "北京市", "海淀区", "", null, null), "详细地址");
        assertBad(demo, addr("张三", "13800000001", "北京市", "北京市", "海淀区", "字".repeat(201), null, null), "200");
        assertBad(demo, addr("张三", "13800000001", "北京市", "北京市", "海淀区", "详细 1 号", "字".repeat(21), null), "标签");
        mvc.perform(post("/api/addresses").header("Authorization", demo)
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
        assertEquals(0, rowsOf(DEMO_USER), "非法请求不产生地址行");

        // 合法边界：含 + - 空格的电话、去空白后落库、可空标签。
        JsonNode ok = createAddress(demo,
                addr("  李四  ", "  +86 138-0000-0002  ", "上海市", "上海市", "浦东新区", "  世纪大道 8 号  ", null, null));
        assertEquals("李四", ok.path("receiver").asText());
        assertEquals("+86 138-0000-0002", ok.path("phone").asText());
        assertEquals("世纪大道 8 号", ok.path("detail").asText());
    }

    private void assertBad(String auth, Map<String, Object> payload, String expected) throws Exception {
        mvc.perform(post("/api/addresses").header("Authorization", auth)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(payload)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString(expected)));
    }

    @Test
    void eleventhAddressRejectedWithHumanMessage() throws Exception {
        String demo = demoLogin();
        for (int i = 1; i <= 10; i++) {
            createAddress(demo, addr("第 " + i + " 条地址"));
        }
        assertEquals(10, rowsOf(DEMO_USER));
        assertEquals(1, defaultCountOf(DEMO_USER));

        mvc.perform(post("/api/addresses").header("Authorization", demo)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(addr("第 11 条地址"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("最多只能保存 10 条")))
                .andExpect(jsonPath("$.message").value(containsString("先删除旧地址")));
        assertEquals(10, rowsOf(DEMO_USER));
    }

    @Test
    void forgedUserIdInBodyIsIgnored() throws Exception {
        String demo = demoLogin();
        String[] bob = registerUser();
        Map<String, Object> forged = addr("伪造归属 1 号");
        forged.put("userId", bob[2]);
        forged.put("id", "fake-id");
        JsonNode created = createAddress(demo, forged);
        assertFalse("fake-id".equals(created.path("id").asText()));
        assertEquals(1, list(demo).size());
        assertTrue(list(bob[0]).isEmpty(), "请求体伪造 userId 被忽略，地址只属于登录会话用户");
    }

    // ---------------------------------------------------------------- 下单快照

    @Test
    void demoFlowAddressBookCartOrderSnapshotThenDeleteDefault() throws Exception {
        String demo = demoLogin();
        JsonNode first = createAddress(demo, addr("书店路 1 号"));
        JsonNode second = createAddress(demo, addr("书店路 2 号", true));

        List<JsonNode> rows = list(demo);
        assertEquals(2, rows.size());
        assertEquals(second.path("id").asText(), rows.get(0).path("id").asText(), "默认在前");
        assertEquals(1, defaultCountOf(DEMO_USER), "只有一个默认");

        String token = addToCart(BOOK, 1);
        JsonNode order = orderOk(demo, token, first.path("id").asText());
        String orderId = order.path("id").asText();
        assertEquals("张三", order.path("receiverName").asText());
        assertEquals("13800000001", order.path("receiverPhone").asText());
        assertEquals("北京市 北京市 海淀区 书店路 1 号", order.path("shippingAddress").asText(),
                "快照是下单时选中的第一条地址（不是默认地址）");
        assertEquals("北京市 北京市 海淀区 书店路 1 号",
                orderDetail(demo, orderId).path("shippingAddress").asText());

        updateAddress(demo, first.path("id").asText(), addr("书店路 999 号"));
        assertEquals("北京市 北京市 海淀区 书店路 1 号",
                orderDetail(demo, orderId).path("shippingAddress").asText(), "改地址后订单快照不变");

        mvc.perform(delete("/api/addresses/" + second.path("id").asText())
                .header("Authorization", demo)).andExpect(status().isOk());
        List<JsonNode> left = list(demo);
        assertEquals(1, left.size());
        assertEquals(first.path("id").asText(), left.get(0).path("id").asText());
        assertTrue(left.get(0).path("isDefault").asBoolean(), "删默认后另一条自动升默认");
        assertEquals("北京市 北京市 海淀区 书店路 1 号",
                orderDetail(demo, orderId).path("shippingAddress").asText(), "删地址后订单快照仍不变");
    }

    @Test
    void orderWithOthersAddressIdFailsWholeOrderAndKeepsCartAndStock() throws Exception {
        String demo = demoLogin();
        String[] bob = registerUser();
        JsonNode bobs = createAddress(bob[0], addr("bob 的地址 1 号", true));
        String token = addToCart(BOOK, 1);
        long ordersBefore = orderRepository.count();
        int stockBefore = bookRepository.findById(BOOK).orElseThrow().getStock();

        orderAttempt(demo, token, bobs.path("id").asText())
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("不存在或不属于你")));
        orderAttempt(demo, token, "no-such-address")
                .andExpect(status().isBadRequest());

        assertEquals(ordersBefore, orderRepository.count(), "整单不创建");
        assertEquals(stockBefore, bookRepository.findById(BOOK).orElseThrow().getStock().intValue(), "库存不变");
        mvc.perform(get("/api/cart").header("X-Cart-Token", token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items.length()").value(1))
                .andExpect(jsonPath("$.data.totalQuantity").value(1));
    }

    @Test
    void orderWithoutAddressIdUsesDefaultAddress() throws Exception {
        String demo = demoLogin();
        createAddress(demo, addr("默认地址 1 号"));
        createAddress(demo, addr("普通地址 2 号"));
        String token = addToCart(BOOK, 1);

        JsonNode order = orderOk(demo, token, null);
        assertEquals("张三", order.path("receiverName").asText());
        assertEquals("北京市 北京市 海淀区 默认地址 1 号", order.path("shippingAddress").asText());
    }

    @Test
    void orderWithoutAddressBookFallsBackToRegisteredAddress() throws Exception {
        String demo = demoLogin();
        assertEquals(0, rowsOf(DEMO_USER));
        String registered = userRepository.findById(DEMO_USER).orElseThrow().getAddress();
        String token = addToCart(BOOK, 1);

        JsonNode order = orderOk(demo, token, null);
        assertEquals("demo", order.path("receiverName").asText(), "收货人用用户名");
        assertTrue(order.path("receiverPhone").isNull(), "电话可空");
        assertEquals(registered, order.path("shippingAddress").asText(), "回退注册 address 字符串，旧流程不断");
        assertEquals(registered, orderDetail(demo, order.path("id").asText()).path("shippingAddress").asText());
    }

    @Test
    void historicalOrdersHaveNullShippingSnapshot() throws Exception {
        String demo = demoLogin();
        JsonNode historical = orderDetail(demo, "demo-order-01");
        assertTrue(historical.path("receiverName").isNull());
        assertTrue(historical.path("receiverPhone").isNull());
        assertTrue(historical.path("shippingAddress").isNull());
        assertEquals(2, historical.path("items").size(), "历史订单明细照常返回");
    }
}
