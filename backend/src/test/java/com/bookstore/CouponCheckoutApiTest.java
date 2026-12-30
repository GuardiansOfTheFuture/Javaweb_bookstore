package com.bookstore;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.bookstore.domain.BookEntity;
import com.bookstore.domain.CouponEntity;
import com.bookstore.domain.UserCouponEntity;
import com.bookstore.repository.AuthSessionRepository;
import com.bookstore.repository.BookRepository;
import com.bookstore.repository.CartItemRepository;
import com.bookstore.repository.CategoryRepository;
import com.bookstore.repository.CouponRepository;
import com.bookstore.repository.OrderItemRepository;
import com.bookstore.repository.OrderRepository;
import com.bookstore.repository.UserCouponRepository;
import com.bookstore.repository.UserNotificationRepository;
import com.bookstore.repository.UserRepository;
import com.bookstore.service.ContentCache;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDateTime;
import java.time.ZoneId;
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

/** 优惠券发放、领取限领/库存、下单核销、取消回退的端到端验证（真实 H2 + MockMvc）。 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
class CouponCheckoutApiTest {
    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper mapper;
    @Autowired private BookRepository bookRepository;
    @Autowired private CategoryRepository categoryRepository;
    @Autowired private CouponRepository couponRepository;
    @Autowired private UserCouponRepository userCouponRepository;
    @Autowired private OrderRepository orderRepository;
    @Autowired private OrderItemRepository orderItemRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private AuthSessionRepository sessionRepository;
    @Autowired private UserNotificationRepository notificationRepository;
    @Autowired private CartItemRepository cartItemRepository;
    @Autowired private ContentCache contentCache;

    private final List<String> createdUserIds = new ArrayList<>();
    private final List<String> createdCouponIds = new ArrayList<>();
    private final List<String> createdBookIds = new ArrayList<>();
    private final List<String> createdCartTokens = new ArrayList<>();

    @AfterEach
    void tearDown() {
        contentCache.evict("coupons:available");
        for (String userId : createdUserIds) {
            notificationRepository.findAll().stream()
                    .filter(n -> userId.equals(n.getUserId())).forEach(notificationRepository::delete);
            orderRepository.findAll().stream().filter(o -> userId.equals(o.getUserId()))
                    .forEach(o -> {
                        orderItemRepository.findByOrderIdOrderById(o.getId()).forEach(orderItemRepository::delete);
                        orderRepository.delete(o);
                    });
        }
        userCouponRepository.findAll().stream()
                .filter(uc -> createdCouponIds.contains(uc.getCouponId()))
                .forEach(userCouponRepository::delete);
        createdCouponIds.forEach(id -> couponRepository.findById(id).ifPresent(couponRepository::delete));
        createdCouponIds.clear();
        createdCartTokens.forEach(cartItemRepository::deleteByCartToken);
        createdCartTokens.clear();
        createdBookIds.forEach(id -> bookRepository.findById(id).ifPresent(bookRepository::delete));
        createdBookIds.clear();
        for (String userId : createdUserIds) {
            sessionRepository.deleteAll(sessionRepository.findByUserId(userId));
            userRepository.findById(userId).ifPresent(userRepository::delete);
        }
        createdUserIds.clear();
    }

    private String body(Object value) throws Exception {
        return mapper.writeValueAsString(value);
    }

    private JsonNode data(MvcResult result) throws Exception {
        return mapper.readTree(result.getResponse().getContentAsString()).path("data");
    }

    private String adminLogin() throws Exception {
        MvcResult res = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(body(Map.of("username", "demo", "password", "demo123456"))))
                .andExpect(status().isOk()).andReturn();
        return "Bearer " + data(res).path("token").asText();
    }

    private String registerUser() throws Exception {
        String username = "coupon-user-" + UUID.randomUUID().toString().substring(0, 8);
        MvcResult res = mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content(body(Map.of(
                                "username", username, "password", "secret123",
                                "phone", "010-99999999", "cellphone", "13900000013",
                                "email", "coupon-user@example.com", "address", "测试地址 13 号"))))
                .andExpect(status().isOk()).andReturn();
        String userId = data(res).path("user").path("id").asText();
        createdUserIds.add(userId);
        return "Bearer " + data(res).path("token").asText();
    }

    private BookEntity createBook() {
        BookEntity book = new BookEntity();
        book.setId("coupon-book-" + UUID.randomUUID().toString().substring(0, 8));
        book.setName("领券测试书" + UUID.randomUUID().toString().substring(0, 6));
        book.setAuthor("测试作者");
        book.setPrice(60.0);
        book.setStock(10);
        book.setCategory(categoryRepository.findById("demo-cat-tech").orElseThrow());
        bookRepository.save(book);
        createdBookIds.add(book.getId());
        return book;
    }

    private String addCart(String bookId, int quantity) throws Exception {
        String token = UUID.randomUUID().toString();
        createdCartTokens.add(token);
        mvc.perform(post("/api/cart/items").header("X-Cart-Token", token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(Map.of("bookId", bookId, "quantity", quantity))))
                .andExpect(status().isOk());
        return token;
    }

    @Test
    void couponCanBeClaimedOncePerUserSoldOutAndUsedThenRestoredOnCancel() throws Exception {
        BookEntity book = createBook();
        String admin = adminLogin();
        LocalDateTime now = LocalDateTime.now(ZoneId.of("Asia/Shanghai")).withNano(0);
        MvcResult created = mvc.perform(post("/api/admin/coupons")
                        .header("Authorization", admin).contentType(MediaType.APPLICATION_JSON)
                        .content(body(Map.of(
                                "name", "满 50 减 10 测试券", "description", "测试发放",
                                "type", "FIXED", "thresholdAmount", 50, "value", 10,
                                "totalCount", 1, "perUserLimit", 1,
                                "validFrom", now.minusHours(1).toString(),
                                "validUntil", now.plusDays(1).toString()))))
                .andExpect(status().isOk()).andReturn();
        String couponId = data(created).path("id").asText();
        createdCouponIds.add(couponId);
        assertEquals("CLAIMABLE", data(created).path("phase").asText());
        assertEquals(1, data(created).path("remainingCount").asInt());

        String userA = registerUser();
        String userB = registerUser();
        MvcResult claimed = mvc.perform(post("/api/coupons/" + couponId + "/claim")
                        .header("Authorization", userA))
                .andExpect(status().isOk()).andReturn();
        JsonNode userCoupon = data(claimed);
        assertEquals("UNUSED", userCoupon.path("status").asText());
        assertEquals("满 50 减 10 测试券", userCoupon.path("name").asText());

        mvc.perform(post("/api/coupons/" + couponId + "/claim").header("Authorization", userA))
                .andExpect(status().isConflict());
        mvc.perform(post("/api/coupons/" + couponId + "/claim").header("Authorization", userB))
                .andExpect(status().isConflict());
        CouponEntity template = couponRepository.findById(couponId).orElseThrow();
        assertEquals(1, template.getIssuedCount(), "发完 1 张后不得超发");

        MvcResult available = mvc.perform(get("/api/coupons/available")).andExpect(status().isOk()).andReturn();
        for (JsonNode c : data(available)) {
            if (couponId.equals(c.path("id").asText())) {
                assertEquals("SOLD_OUT", c.path("phase").asText());
            }
        }

        String cartToken = addCart(book.getId(), 1);
        MvcResult placed = mvc.perform(post("/api/orders")
                        .header("Authorization", userA).header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(Map.of("cartToken", cartToken, "couponId", userCoupon.path("id").asText()))))
                .andExpect(status().isOk()).andReturn();
        JsonNode order = data(placed);
        assertEquals(50.0, order.path("price").asDouble(), 0.0001);
        assertEquals(10.0, order.path("discountAmount").asDouble(), 0.0001);
        assertEquals("满 50 减 10 测试券", order.path("couponName").asText());
        assertEquals(couponId, order.path("couponId").asText());
        assertEquals("NORMAL", order.path("source").asText());

        // 已核销的券不再出现在可用列表
        MvcResult usable = mvc.perform(get("/api/coupons/usable").header("Authorization", userA))
                .andExpect(status().isOk()).andReturn();
        boolean stillUsable = false;
        for (JsonNode c : data(usable)) {
            if (couponId.equals(c.path("couponId").asText())) stillUsable = true;
        }
        assertFalse(stillUsable, "USED 的券不能再用于下一单");

        // 取消订单后回退为 UNUSED，可再次使用
        mvc.perform(post("/api/orders/" + order.path("id").asText() + "/cancel")
                        .header("Authorization", userA))
                .andExpect(status().isOk());
        UserCouponEntity afterCancel = userCouponRepository.findById(userCoupon.path("id").asText()).orElseThrow();
        assertEquals("UNUSED", afterCancel.getStatus());
        MvcResult usableAgain = mvc.perform(get("/api/coupons/usable").header("Authorization", userA))
                .andExpect(status().isOk()).andReturn();
        boolean restored = false;
        for (JsonNode c : data(usableAgain)) {
            if (couponId.equals(c.path("couponId").asText())) restored = true;
        }
        assertTrue(restored, "取消订单应回退优惠券");
    }
}
