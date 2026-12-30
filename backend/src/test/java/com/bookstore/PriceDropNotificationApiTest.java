package com.bookstore;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.bookstore.domain.BookEntity;
import com.bookstore.repository.AuthSessionRepository;
import com.bookstore.repository.BookRepository;
import com.bookstore.repository.CategoryRepository;
import com.bookstore.repository.UserFavoriteRepository;
import com.bookstore.repository.UserNotificationRepository;
import com.bookstore.repository.UserRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.LinkedHashMap;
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
 * 收藏降价提醒：真实 H2 + MockMvc 端到端。
 * 口径：后台单本编辑把价格调低（两位小数口径严格小于）才给该书收藏者各发一条
 * PRICE_DROP 站内通知（正文含真实书名与旧价→新价、relatedOrderId=null、link 跳图书详情）；
 * 未收藏者收不到，涨价/同价不发，改价主链路不受通知影响。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
class PriceDropNotificationApiTest {
    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper mapper;
    @Autowired private BookRepository bookRepository;
    @Autowired private CategoryRepository categoryRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private AuthSessionRepository sessionRepository;
    @Autowired private UserFavoriteRepository favoriteRepository;
    @Autowired private UserNotificationRepository notificationRepository;

    private final List<String> createdUserIds = new ArrayList<>();
    private String createdBookId;

    @AfterEach
    void tearDown() {
        notificationRepository.findAll().stream()
                .filter(row -> createdUserIds.contains(row.getUserId()))
                .forEach(notificationRepository::delete);
        favoriteRepository.findAll().stream()
                .filter(row -> createdUserIds.contains(row.getUserId()))
                .forEach(favoriteRepository::delete);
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

    /** 返回 [Bearer 令牌, userId]。 */
    private String[] registerUser() throws Exception {
        String username = "pd-user-" + UUID.randomUUID().toString().substring(0, 8);
        MvcResult res = mvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "username", username, "password", "secret123",
                                "phone", "010-55555555", "cellphone", "13900000008",
                                "email", "pd-user@example.com", "address", "演示地址 8 号"))))
                .andExpect(status().isOk())
                .andReturn();
        String userId = data(res).path("user").path("id").asText();
        createdUserIds.add(userId);
        return new String[]{"Bearer " + data(res).path("token").asText(), userId};
    }

    private String adminLogin() throws Exception {
        MvcResult res = mvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "username", "demo", "password", "demo123456"))))
                .andExpect(status().isOk()).andReturn();
        return "Bearer " + data(res).path("token").asText();
    }

    private BookEntity createBook(double price) {
        BookEntity book = new BookEntity();
        book.setId("pd-book-" + UUID.randomUUID().toString().substring(0, 8));
        book.setName("降价提醒测试书" + UUID.randomUUID().toString().substring(0, 6));
        book.setAuthor("测试作者");
        book.setPrice(price);
        book.setStock(10);
        book.setCategory(categoryRepository.findById("demo-cat-tech").orElseThrow());
        bookRepository.save(book);
        createdBookId = book.getId();
        return book;
    }

    private void adminSetPrice(String adminAuth, String bookId, double newPrice) throws Exception {
        BookEntity book = bookRepository.findById(bookId).orElseThrow();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("name", book.getName());
        body.put("author", book.getAuthor());
        body.put("price", newPrice);
        body.put("image", book.getImage());
        body.put("description", book.getDescription());
        body.put("categoryId", book.getCategory().getId());
        body.put("stock", book.getStock());
        mvc.perform(put("/api/admin/books/" + bookId).header("Authorization", adminAuth)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(body)))
                .andExpect(status().isOk());
    }

    private List<JsonNode> priceDropNotifications(String auth) throws Exception {
        MvcResult res = mvc.perform(get("/api/notifications").param("size", "50")
                        .header("Authorization", auth))
                .andExpect(status().isOk()).andReturn();
        List<JsonNode> rows = new ArrayList<>();
        for (JsonNode node : data(res).path("items")) {
            if ("PRICE_DROP".equals(node.path("type").asText())) rows.add(node);
        }
        return rows;
    }

    @Test
    void priceDropNotifiesFavoritersOnlyAndRaiseOrSamePriceDoesNot() throws Exception {
        BookEntity book = createBook(59.0);
        String[] fanA = registerUser();
        String[] fanB = registerUser();
        String[] bystander = registerUser();
        for (String[] fan : new String[][]{fanA, fanB}) {
            mvc.perform(post("/api/favorites/" + book.getId())
                            .header("Authorization", fan[0]))
                    .andExpect(status().isOk());
        }
        String admin = adminLogin();

        // 降价 59.00 → 49.90：两位收藏者各收一条，未收藏者收不到，价格已更新
        adminSetPrice(admin, book.getId(), 49.9);
        assertEquals(49.9, bookRepository.findById(book.getId()).orElseThrow().getPrice(), 0.001);
        for (String[] fan : new String[][]{fanA, fanB}) {
            List<JsonNode> rows = priceDropNotifications(fan[0]);
            assertEquals(1, rows.size(), "每位收藏者应恰好收到一条降价通知");
            JsonNode row = rows.get(0);
            assertEquals("收藏图书已降价", row.path("title").asText());
            assertTrue(row.path("content").asText().contains("《" + book.getName() + "》"),
                    row.path("content").asText());
            assertTrue(row.path("content").asText().contains("¥59.00 → ¥49.90"),
                    row.path("content").asText());
            assertTrue(row.path("relatedOrderId").isNull());
            assertEquals(false, row.path("isRead").asBoolean());
            assertEquals("/books/" + book.getId(), row.path("link").asText());
        }
        assertEquals(0, priceDropNotifications(bystander[0]).size(), "未收藏者不应收到降价通知");

        // 涨价与同价都不发新通知
        adminSetPrice(admin, book.getId(), 55.0);
        adminSetPrice(admin, book.getId(), 55.0);
        assertEquals(1, priceDropNotifications(fanA[0]).size(), "涨价/同价不应新增降价通知");
        assertEquals(0, priceDropNotifications(bystander[0]).size());
    }
}
