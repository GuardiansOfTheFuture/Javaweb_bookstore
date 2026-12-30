package com.bookstore;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.bookstore.domain.BookEntity;
import com.bookstore.repository.AuthSessionRepository;
import com.bookstore.repository.BookRepository;
import com.bookstore.repository.CategoryRepository;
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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/**
 * 后台删书依赖清理（DELETE /api/admin/books/{id}）：真实 H2 + MockMvc 集成测试。
 * 无订单的书删书时同事务清购物车/收藏/评价/到货提醒四类软引用依赖行；
 * 有订单明细的书 409 人话拒绝且什么都不删（orderitem 真实外键、订单历史保留）。
 * 自建图书/用户/订单用 UUID 隔离并在 @AfterEach 清理，不动演示种子。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
class AdminDeleteBookCleanupApiTest {
    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper mapper;
    @Autowired private JdbcTemplate jdbcTemplate;
    @Autowired private BookRepository bookRepository;
    @Autowired private CategoryRepository categoryRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private AuthSessionRepository sessionRepository;

    private final List<String> createdBookIds = new ArrayList<>();
    private final List<String> createdUserIds = new ArrayList<>();
    private final List<String> createdOrderIds = new ArrayList<>();

    @AfterEach
    void tearDown() {
        for (String orderId : createdOrderIds) {
            jdbcTemplate.update("delete from orderitem where order_id = ?", orderId);
            jdbcTemplate.update("delete from orders where id = ?", orderId);
        }
        createdOrderIds.clear();
        for (String bookId : createdBookIds) {
            jdbcTemplate.update("delete from cart_item where book_id = ?", bookId);
            jdbcTemplate.update("delete from user_favorite where book_id = ?", bookId);
            jdbcTemplate.update("delete from book_review where book_id = ?", bookId);
            jdbcTemplate.update("delete from stock_alert_subscription where book_id = ?", bookId);
            jdbcTemplate.update("delete from admin_audit_log where target_id = ?", bookId);
            jdbcTemplate.update("delete from book where id = ?", bookId);
        }
        createdBookIds.clear();
        for (String userId : createdUserIds) {
            jdbcTemplate.update("delete from user_notification where user_id = ?", userId);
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

    private String adminLogin() throws Exception {
        MvcResult res = mvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "username", "demo", "password", "demo123456"))))
                .andExpect(status().isOk()).andReturn();
        return "Bearer " + data(res).path("token").asText();
    }

    private String registerUser() throws Exception {
        String username = "del-book-" + UUID.randomUUID().toString().substring(0, 8);
        MvcResult res = mvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "username", username, "password", "secret123",
                                "phone", "010-66667777", "cellphone", "13900000077",
                                "email", "del-book@example.com", "address", "删书测试地址 1 号"))))
                .andExpect(status().isOk()).andReturn();
        createdUserIds.add(data(res).path("user").path("id").asText());
        return "Bearer " + data(res).path("token").asText();
    }

    /** 直接经 JPA 造一本库存可控的独立测试书，避免与其他测试相互干扰。 */
    private BookEntity newBook(Integer stock) {
        BookEntity book = new BookEntity();
        book.setId(UUID.randomUUID().toString());
        book.setName("删书清理测试书" + UUID.randomUUID().toString().substring(0, 6));
        book.setAuthor("删书清理测试作者");
        book.setPrice(49.0);
        book.setImage("cover-test.jpg");
        book.setStock(stock);
        book.setCategory(categoryRepository.findById("demo-cat-tech").orElseThrow());
        bookRepository.save(book);
        createdBookIds.add(book.getId());
        return book;
    }

    private long countRows(String table, String bookId) {
        Long count = jdbcTemplate.queryForObject(
                "select count(*) from " + table + " where book_id = ?", Long.class, bookId);
        return count == null ? 0 : count;
    }

    private void adminSetStock(String adminAuth, BookEntity book, Integer newStock) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("name", book.getName());
        body.put("author", book.getAuthor());
        body.put("price", book.getPrice());
        body.put("image", book.getImage());
        body.put("description", book.getDescription());
        body.put("categoryId", book.getCategory().getId());
        body.put("stock", newStock);
        mvc.perform(put("/api/admin/books/" + book.getId()).header("Authorization", adminAuth)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(body)))
                .andExpect(status().isOk());
    }

    @Test
    void deleteBookWithoutOrdersCleansAllDependentRows() throws Exception {
        String admin = adminLogin();
        String user = registerUser();
        BookEntity book = newBook(5);
        String bookId = book.getId();

        // 四类依赖行各造一行：购物车（匿名 token）/ 收藏 / 评价 / 到货提醒（需先改缺货）。
        mvc.perform(post("/api/cart/items")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"bookId\":\"" + bookId + "\",\"quantity\":1}"))
                .andExpect(status().isOk());
        mvc.perform(post("/api/favorites/" + bookId).header("Authorization", user))
                .andExpect(status().isOk());
        mvc.perform(post("/api/books/" + bookId + "/reviews").header("Authorization", user)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "rating", 5, "content", "删书清理测试评价"))))
                .andExpect(status().isOk());
        adminSetStock(admin, book, 0);
        mvc.perform(post("/api/books/" + bookId + "/stock-alert").header("Authorization", user))
                .andExpect(status().isOk());
        assertEquals(1, countRows("cart_item", bookId));
        assertEquals(1, countRows("user_favorite", bookId));
        assertEquals(1, countRows("book_review", bookId));
        assertEquals(1, countRows("stock_alert_subscription", bookId));

        mvc.perform(delete("/api/admin/books/" + bookId).header("Authorization", admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("图书已删除"));

        assertEquals(0, countRows("cart_item", bookId), "购物车依赖行应被同事务清理");
        assertEquals(0, countRows("user_favorite", bookId), "收藏依赖行应被同事务清理");
        assertEquals(0, countRows("book_review", bookId), "评价依赖行应被同事务清理");
        assertEquals(0, countRows("stock_alert_subscription", bookId), "到货提醒依赖行应被同事务清理");
        mvc.perform(get("/api/books/" + bookId)).andExpect(status().isNotFound());
    }

    @Test
    void deleteBookWithOrdersIsRejectedAndDeletesNothing() throws Exception {
        String admin = adminLogin();
        String user = registerUser();
        BookEntity book = newBook(5);
        String bookId = book.getId();

        mvc.perform(post("/api/favorites/" + bookId).header("Authorization", user))
                .andExpect(status().isOk());
        MvcResult cartRes = mvc.perform(post("/api/cart/items")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"bookId\":\"" + bookId + "\",\"quantity\":1}"))
                .andExpect(status().isOk()).andReturn();
        String cartToken = data(cartRes).path("cartToken").asText();
        MvcResult orderRes = mvc.perform(post("/api/orders")
                        .header("Authorization", user)
                        .header("X-Cart-Token", cartToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isOk()).andReturn();
        createdOrderIds.add(data(orderRes).path("id").asText());

        mvc.perform(delete("/api/admin/books/" + bookId).header("Authorization", admin))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value(409))
                .andExpect(jsonPath("$.message").value("这本书已有订单记录，不能删除"));

        // 拒绝后什么都不删：图书还在、收藏依赖行还在、订单明细还在。
        assertTrue(bookRepository.existsById(bookId));
        assertEquals(1, countRows("user_favorite", bookId));
        assertEquals(1, countRows("orderitem", bookId));
        mvc.perform(get("/api/books/" + bookId)).andExpect(status().isOk());
    }

    @Test
    void deleteNonexistentBookReturns404() throws Exception {
        String admin = adminLogin();
        mvc.perform(delete("/api/admin/books/no-such-book-" + UUID.randomUUID())
                        .header("Authorization", admin))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("图书不存在"));
    }
}
