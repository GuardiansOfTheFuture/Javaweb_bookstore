package com.bookstore;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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
 * 买家导出本人订单 CSV（GET /api/orders/export）：真实 H2 + MockMvc 端到端。
 * 口径：只导出本人订单（他人订单绝不出现）、status/q 筛选与「我的订单」列表同源、
 * 非法 status 400 人话、未登录 401、无订单只有表头、截断头始终返回。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
class MyOrderExportApiTest {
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

    /** 返回 Bearer 令牌。 */
    private String registerUser() throws Exception {
        String username = "export-user-" + UUID.randomUUID().toString().substring(0, 8);
        MvcResult res = mvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "username", username, "password", "secret123",
                                "phone", "010-55555555", "cellphone", "13900000009",
                                "email", "export-user@example.com", "address", "演示地址 9 号"))))
                .andExpect(status().isOk()).andReturn();
        createdUserIds.add(data(res).path("user").path("id").asText());
        return "Bearer " + data(res).path("token").asText();
    }

    private BookEntity createBook() {
        BookEntity book = new BookEntity();
        book.setId("export-book-" + UUID.randomUUID().toString().substring(0, 8));
        book.setName("导出测试书" + UUID.randomUUID().toString().substring(0, 6));
        book.setAuthor("测试作者");
        book.setPrice(42.0);
        book.setStock(10);
        book.setCategory(categoryRepository.findById("demo-cat-tech").orElseThrow());
        bookRepository.save(book);
        createdBookId = book.getId();
        return book;
    }

    private String placeOrder(String auth, String bookId) throws Exception {
        String token = UUID.randomUUID().toString();
        cartTokens.add(token);
        mvc.perform(post("/api/cart/items")
                        .header("X-Cart-Token", token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("bookId", bookId, "quantity", 1))))
                .andExpect(status().isOk());
        MvcResult res = mvc.perform(post("/api/orders")
                        .header("Authorization", auth)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "cartToken", token, "buyerRemark", "导出备注"))))
                .andExpect(status().isOk()).andReturn();
        String orderId = data(res).path("id").asText();
        createdOrderIds.add(orderId);
        return orderId;
    }

    private String exportCsv(String auth, String query) throws Exception {
        MvcResult res = mvc.perform(get("/api/orders/export" + query)
                        .header("Authorization", auth))
                .andExpect(status().isOk()).andReturn();
        assertEquals("false", res.getResponse().getHeader("X-Export-Truncated"));
        String disposition = res.getResponse().getHeader("Content-Disposition");
        assertTrue(disposition != null && disposition.contains("my-orders-"), disposition);
        assertTrue(res.getResponse().getContentType().startsWith("text/csv"));
        return new String(res.getResponse().getContentAsByteArray(), StandardCharsets.UTF_8);
    }

    @Test
    void exportsOnlyOwnOrdersWithFilters() throws Exception {
        BookEntity book = createBook();
        String authA = registerUser();
        String authB = registerUser();
        String orderA = placeOrder(authA, book.getId());
        String orderB = placeOrder(authB, book.getId());

        String csv = exportCsv(authA, "");
        assertTrue(csv.contains("订单号") && csv.contains("订单备注"), "表头应含订单号与订单备注列");
        assertTrue(csv.contains(orderA), "应含本人订单");
        assertTrue(csv.contains("导出备注"), "应含订单备注内容");
        assertFalse(csv.contains(orderB), "他人订单绝不能出现在导出里");

        // status 筛选与列表同口径：新订单为 PENDING，筛 SHIPPED 应为空（只有表头）
        String shipped = exportCsv(authA, "?status=SHIPPED");
        assertFalse(shipped.contains(orderA));
        String pending = exportCsv(authA, "?status=PENDING");
        assertTrue(pending.contains(orderA));

        // q 按书名筛选生效；不匹配关键词为空
        String byBook = exportCsv(authA, "?q=" + book.getName());
        assertTrue(byBook.contains(orderA));
        String noMatch = exportCsv(authA, "?q=不存在的关键词xyz");
        assertFalse(noMatch.contains(orderA));
    }

    @Test
    void rejectsInvalidStatusAndUnauthenticatedAndEmptyUserGetsHeaderOnly() throws Exception {
        String auth = registerUser();

        mvc.perform(get("/api/orders/export").param("status", "pending")
                        .header("Authorization", auth))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/orders/export"))
                .andExpect(status().isUnauthorized());

        String csv = exportCsv(auth, "");
        String[] lines = csv.replace("\r\n", "\n").trim().split("\n");
        assertEquals(1, lines.length, "无订单用户导出只有表头一行");
        assertTrue(lines[0].contains("订单号"));
    }
}
