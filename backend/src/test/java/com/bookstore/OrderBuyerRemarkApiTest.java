package com.bookstore;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.bookstore.domain.BookEntity;
import com.bookstore.repository.AuthSessionRepository;
import com.bookstore.repository.BookRepository;
import com.bookstore.repository.CartItemRepository;
import com.bookstore.repository.CategoryRepository;
import com.bookstore.repository.OrderItemRepository;
import com.bookstore.repository.OrderRepository;
import com.bookstore.repository.UserNotificationRepository;
import com.bookstore.repository.UserRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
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

/**
 * 买家下单备注：真实 H2 + MockMvc 端到端。
 * 口径：选填、trim 后存、最多 200 字（超长 400 不静默截断且整单不创建）；
 * 买家详情/列表、后台订单列表、订单 CSV 导出末列都能看到；
 * 同幂等键重放返回首单原备注，新请求备注不改写首单。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
class OrderBuyerRemarkApiTest {
    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper mapper;
    @Autowired private BookRepository bookRepository;
    @Autowired private CategoryRepository categoryRepository;
    @Autowired private CartItemRepository cartItemRepository;
    @Autowired private OrderItemRepository orderItemRepository;
    @Autowired private OrderRepository orderRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private AuthSessionRepository sessionRepository;
    @Autowired private UserNotificationRepository notificationRepository;

    private final List<String> createdOrderIds = new ArrayList<>();
    private final List<String> createdUserIds = new ArrayList<>();
    private final List<String> cartTokens = new ArrayList<>();
    private String createdBookId;

    @AfterEach
    void tearDown() {
        notificationRepository.findAll().stream()
                .filter(n -> createdUserIds.contains(n.getUserId()))
                .forEach(notificationRepository::delete);
        for (String orderId : createdOrderIds) {
            orderItemRepository.deleteAll(orderItemRepository.findByOrderIdOrderById(orderId));
            orderRepository.findById(orderId).ifPresent(orderRepository::delete);
        }
        createdOrderIds.clear();
        cartTokens.forEach(cartItemRepository::deleteByCartToken);
        cartTokens.clear();
        if (createdBookId != null) {
            bookRepository.findById(createdBookId).ifPresent(bookRepository::delete);
            createdBookId = null;
        }
        sessionRepository.findAll().stream()
                .filter(s -> createdUserIds.contains(s.getUserId()))
                .forEach(sessionRepository::delete);
        createdUserIds.forEach(id -> userRepository.findById(id).ifPresent(userRepository::delete));
        createdUserIds.clear();
    }

    private JsonNode data(MvcResult result) throws Exception {
        return mapper.readTree(result.getResponse().getContentAsString()).path("data");
    }

    /** 返回 [Bearer 令牌, userId, username]。 */
    private String[] registerUser() throws Exception {
        String username = "remark-user-" + UUID.randomUUID().toString().substring(0, 8);
        MvcResult res = mvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "username", username, "password", "secret123",
                                "phone", "010-55555555", "cellphone", "13900000009",
                                "email", "remark-user@example.com", "address", "演示地址 9 号"))))
                .andExpect(status().isOk()).andReturn();
        String userId = data(res).path("user").path("id").asText();
        createdUserIds.add(userId);
        return new String[]{"Bearer " + data(res).path("token").asText(), userId, username};
    }

    private String adminLogin() throws Exception {
        MvcResult res = mvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "username", "demo", "password", "demo123456"))))
                .andExpect(status().isOk()).andReturn();
        return "Bearer " + data(res).path("token").asText();
    }

    private BookEntity createBook() {
        BookEntity book = new BookEntity();
        book.setId("remark-book-" + UUID.randomUUID().toString().substring(0, 8));
        book.setName("备注测试书" + UUID.randomUUID().toString().substring(0, 6));
        book.setAuthor("测试作者");
        book.setPrice(42.0);
        book.setStock(10);
        book.setCategory(categoryRepository.findById("demo-cat-tech").orElseThrow());
        bookRepository.save(book);
        createdBookId = book.getId();
        return book;
    }

    private String newCart(String bookId) throws Exception {
        String token = UUID.randomUUID().toString();
        cartTokens.add(token);
        mvc.perform(post("/api/cart/items")
                        .header("X-Cart-Token", token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("bookId", bookId, "quantity", 1))))
                .andExpect(status().isOk());
        return token;
    }

    private MvcResult placeOrder(String auth, String cartToken, String idempotencyKey, String remark)
            throws Exception {
        Map<String, Object> body = new HashMap<>();
        body.put("cartToken", cartToken);
        if (remark != null) body.put("buyerRemark", remark);
        var builder = post("/api/orders")
                .header("Authorization", auth)
                .header("X-Cart-Token", cartToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsString(body));
        if (idempotencyKey != null) builder.header("Idempotency-Key", idempotencyKey);
        MvcResult res = mvc.perform(builder).andReturn();
        if (res.getResponse().getStatus() == 200) {
            String id = data(res).path("id").asText();
            if (!createdOrderIds.contains(id)) createdOrderIds.add(id);
        }
        return res;
    }

    @Test
    void remarkTrimmedVisibleEverywhereAndReplayKeepsOriginal() throws Exception {
        BookEntity book = createBook();
        String[] user = registerUser();
        String key = UUID.randomUUID().toString();
        // 备注含逗号与等号开头：同时验 CSV 引号转义与公式注入中和
        String remark = "=SUM(A1),请用纸箱包装";

        MvcResult placed = placeOrder(user[0], newCart(book.getId()), key, "  " + remark + "  ");
        assertEquals(200, placed.getResponse().getStatus());
        String orderId = data(placed).path("id").asText();
        assertEquals(remark, data(placed).path("buyerRemark").asText(), "首尾空格应被 trim");

        // 买家详情与我的订单列表
        MvcResult detail = mvc.perform(get("/api/orders/" + orderId).header("Authorization", user[0]))
                .andExpect(status().isOk()).andReturn();
        assertEquals(remark, data(detail).path("buyerRemark").asText());
        MvcResult mine = mvc.perform(get("/api/orders").param("size", "50")
                        .header("Authorization", user[0]))
                .andExpect(status().isOk()).andReturn();
        boolean foundInMine = false;
        for (JsonNode node : data(mine).path("items")) {
            if (orderId.equals(node.path("id").asText())) {
                foundInMine = remark.equals(node.path("buyerRemark").asText());
            }
        }
        assertTrue(foundInMine, "我的订单列表应带备注");

        // 后台订单列表（按用户名筛选）与 CSV 导出末列
        String admin = adminLogin();
        MvcResult adminList = mvc.perform(get("/api/admin/orders")
                        .param("q", user[2]).param("size", "50")
                        .header("Authorization", admin))
                .andExpect(status().isOk()).andReturn();
        boolean foundInAdmin = false;
        for (JsonNode node : data(adminList).path("items")) {
            if (orderId.equals(node.path("id").asText())) {
                foundInAdmin = remark.equals(node.path("buyerRemark").asText());
            }
        }
        assertTrue(foundInAdmin, "后台订单列表应带备注");

        MvcResult export = mvc.perform(get("/api/admin/orders/export")
                        .param("q", user[2])
                        .header("Authorization", admin))
                .andExpect(status().isOk()).andReturn();
        String csv = new String(export.getResponse().getContentAsByteArray(), StandardCharsets.UTF_8);
        assertTrue(csv.contains("订单备注"), "CSV 表头应含订单备注列");
        assertTrue(csv.contains("\"'=SUM(A1),请用纸箱包装\""),
                "备注含逗号应引号包裹、等号开头应单引号中和，实际 CSV：" + csv);

        // 同键重放带不同备注：返回首单、备注不被改写
        MvcResult replay = placeOrder(user[0], newCart(book.getId()), key, "重放时改的备注");
        assertEquals(200, replay.getResponse().getStatus());
        assertEquals(orderId, data(replay).path("id").asText());
        assertEquals(remark, data(replay).path("buyerRemark").asText(), "重放应返回首单原备注");
    }

    @Test
    void blankRemarkIsNullAndOverlongRemarkRejectedWithoutSideEffects() throws Exception {
        BookEntity book = createBook();
        String[] user = registerUser();

        // 纯空白备注归一化为 null，下单照常
        MvcResult placed = placeOrder(user[0], newCart(book.getId()), null, "   ");
        assertEquals(200, placed.getResponse().getStatus());
        assertTrue(data(placed).path("buyerRemark").isNull(), "纯空白备注应为 null");
        int stockAfterFirst = bookRepository.findById(book.getId()).orElseThrow().getStock();

        // 201 字超长：400 人话、不生成订单、购物车仍在、库存未扣
        String cartToken = newCart(book.getId());
        MvcResult rejected = placeOrder(user[0], cartToken, null, "备".repeat(201));
        assertEquals(400, rejected.getResponse().getStatus());
        String message = mapper.readTree(rejected.getResponse().getContentAsString())
                .path("message").asText();
        assertTrue(message.contains("最多 200 字"), message);
        assertEquals(stockAfterFirst,
                bookRepository.findById(book.getId()).orElseThrow().getStock().intValue(),
                "超长备注被拒时不应扣库存");
        MvcResult cart = mvc.perform(get("/api/cart").header("X-Cart-Token", cartToken))
                .andExpect(status().isOk()).andReturn();
        assertEquals(1, data(cart).path("items").size(), "超长备注被拒时购物车应保留");
        MvcResult mine = mvc.perform(get("/api/orders").param("size", "50")
                        .header("Authorization", user[0]))
                .andExpect(status().isOk()).andReturn();
        assertEquals(1, data(mine).path("totalElements").asLong(), "超长备注不应生成订单");
    }
}
