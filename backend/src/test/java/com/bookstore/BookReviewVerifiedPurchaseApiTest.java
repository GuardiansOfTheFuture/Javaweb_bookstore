package com.bookstore;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.bookstore.domain.BookEntity;
import com.bookstore.domain.OrderEntity;
import com.bookstore.domain.OrderItemEntity;
import com.bookstore.repository.AuthSessionRepository;
import com.bookstore.repository.BookRepository;
import com.bookstore.repository.BookReviewRepository;
import com.bookstore.repository.CategoryRepository;
import com.bookstore.repository.OrderItemRepository;
import com.bookstore.repository.OrderRepository;
import com.bookstore.repository.UserRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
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
 * 「已购评价」verifiedPurchase 判定：真实 H2 + MockMvc 端到端。
 * 口径：作者有该书未取消订单（status='CANCELLED' 排除、status=null 老行计入）才为 true；
 * 未购买不禁止发表、只是无标。订单行直接落库构造四种状态（下单/取消主链路已有专测覆盖）。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
class BookReviewVerifiedPurchaseApiTest {
    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper mapper;
    @Autowired private Clock clock;
    @Autowired private BookReviewRepository reviewRepository;
    @Autowired private BookRepository bookRepository;
    @Autowired private CategoryRepository categoryRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private AuthSessionRepository sessionRepository;
    @Autowired private OrderRepository orderRepository;
    @Autowired private OrderItemRepository orderItemRepository;

    private final List<String> createdUserIds = new ArrayList<>();
    private final List<String> createdOrderIds = new ArrayList<>();
    private String createdBookId;

    @AfterEach
    void tearDown() {
        reviewRepository.findAll().stream()
                .filter(row -> createdUserIds.contains(row.getUserId()))
                .forEach(reviewRepository::delete);
        createdOrderIds.forEach(id -> {
            orderItemRepository.findByOrderIdOrderById(id).forEach(orderItemRepository::delete);
            orderRepository.findById(id).ifPresent(orderRepository::delete);
        });
        createdOrderIds.clear();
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

    /** 返回 [Bearer 令牌, username, userId]。 */
    private String[] registerUser() throws Exception {
        String username = "vp-user-" + UUID.randomUUID().toString().substring(0, 8);
        MvcResult res = mvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "username", username, "password", "secret123",
                                "phone", "010-55555555", "cellphone", "13900000009",
                                "email", "vp-user@example.com", "address", "演示地址 9 号"))))
                .andExpect(status().isOk())
                .andReturn();
        String userId = data(res).path("user").path("id").asText();
        createdUserIds.add(userId);
        return new String[]{"Bearer " + data(res).path("token").asText(), username, userId};
    }

    private String createBook() {
        BookEntity book = new BookEntity();
        book.setId("vp-book-" + UUID.randomUUID().toString().substring(0, 8));
        book.setName("已购判定测试书");
        book.setAuthor("测试作者");
        book.setPrice(42.0);
        book.setStock(10);
        book.setCategory(categoryRepository.findAll().get(0));
        bookRepository.save(book);
        createdBookId = book.getId();
        return book.getId();
    }

    /** 直接落一笔含该书的订单行；status=null 模拟未回填的老行（state=true）。 */
    private void createOrder(String userId, String bookId, String status) {
        OrderEntity order = new OrderEntity();
        order.setId("vp-order-" + UUID.randomUUID().toString().substring(0, 12));
        order.setOrdertime(LocalDateTime.now(clock));
        order.setPrice(42.0);
        order.setStatus(status);
        order.setState(status == null ? Boolean.TRUE : "SHIPPED".equals(status) || "COMPLETED".equals(status));
        order.setUser(userRepository.findById(userId).orElseThrow());
        orderRepository.save(order);
        createdOrderIds.add(order.getId());

        OrderItemEntity item = new OrderItemEntity();
        item.setId("vp-item-" + UUID.randomUUID().toString().substring(0, 12));
        item.setQuantity(1);
        item.setPrice(42.0);
        item.setOrder(order);
        item.setBook(bookRepository.findById(bookId).orElseThrow());
        orderItemRepository.save(item);
    }

    private JsonNode saveReview(String auth, String bookId, String content) throws Exception {
        return data(mvc.perform(post("/api/books/" + bookId + "/reviews")
                        .header("Authorization", auth)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("rating", 5, "content", content))))
                .andExpect(status().isOk()).andReturn());
    }

    private JsonNode summary(String bookId, String auth) throws Exception {
        var request = get("/api/books/" + bookId + "/reviews").param("size", "50");
        if (auth != null) {
            request.header("Authorization", auth);
        }
        return data(mvc.perform(request).andExpect(status().isOk()).andReturn());
    }

    private boolean verifiedOf(JsonNode summary, String username) {
        for (JsonNode row : summary.path("reviews")) {
            if (username.equals(row.path("username").asText())) {
                assertFalse(row.has("userId"), "公开评价绝不返回 userId");
                return row.path("verifiedPurchase").asBoolean();
            }
        }
        throw new AssertionError("评价列表里找不到 " + username);
    }

    @Test
    void verifiedPurchaseReflectsUncancelledOrdersOnly() throws Exception {
        String bookId = createBook();
        String[] buyer = registerUser();
        String[] passerby = registerUser();
        String[] cancelledBuyer = registerUser();
        String[] legacyBuyer = registerUser();
        createOrder(buyer[2], bookId, "PENDING");
        createOrder(cancelledBuyer[2], bookId, "CANCELLED");
        createOrder(legacyBuyer[2], bookId, null);

        // upsert 返回值即带真实判定
        assertTrue(saveReview(buyer[0], bookId, "买过，值得一读").path("verifiedPurchase").asBoolean());
        assertFalse(saveReview(passerby[0], bookId, "路过看看").path("verifiedPurchase").asBoolean());
        assertFalse(saveReview(cancelledBuyer[0], bookId, "下单又取消了").path("verifiedPurchase").asBoolean());
        assertTrue(saveReview(legacyBuyer[0], bookId, "老订单买的").path("verifiedPurchase").asBoolean());

        // 公开列表（未登录）四人口径一致
        JsonNode publicSummary = summary(bookId, null);
        assertEquals(4, publicSummary.path("reviewCount").asInt());
        assertTrue(verifiedOf(publicSummary, buyer[1]));
        assertFalse(verifiedOf(publicSummary, passerby[1]));
        assertFalse(verifiedOf(publicSummary, cancelledBuyer[1]));
        assertTrue(verifiedOf(publicSummary, legacyBuyer[1]));

        // mine 与列表判定一致
        JsonNode mineSummary = summary(bookId, buyer[0]);
        assertTrue(mineSummary.path("mine").path("verifiedPurchase").asBoolean());
        JsonNode passerbySummary = summary(bookId, passerby[0]);
        assertFalse(passerbySummary.path("mine").path("verifiedPurchase").asBoolean());
    }

    @Test
    void buyingAfterReviewingTurnsBadgeOn() throws Exception {
        String bookId = createBook();
        String[] user = registerUser();
        assertFalse(saveReview(user[0], bookId, "先评后买").path("verifiedPurchase").asBoolean());
        assertFalse(verifiedOf(summary(bookId, null), user[1]));

        createOrder(user[2], bookId, "COMPLETED");
        assertTrue(verifiedOf(summary(bookId, null), user[1]),
                "判定按当前订单实时计算，不在发表时冻结");
    }
}
