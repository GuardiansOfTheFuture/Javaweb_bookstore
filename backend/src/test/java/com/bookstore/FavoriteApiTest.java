package com.bookstore;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.bookstore.domain.BookEntity;
import com.bookstore.domain.UserFavoriteEntity;
import com.bookstore.repository.AuthSessionRepository;
import com.bookstore.repository.BookRepository;
import com.bookstore.repository.CategoryRepository;
import com.bookstore.repository.UserFavoriteRepository;
import com.bookstore.repository.UserRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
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

/** 收藏/心愿单：真实 H2 + MockMvc 端到端测试，覆盖幂等、鉴权、用户隔离与失效行清理。 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
class FavoriteApiTest {
    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper mapper;
    @Autowired private Clock clock;
    @Autowired private UserFavoriteRepository favoriteRepository;
    @Autowired private BookRepository bookRepository;
    @Autowired private CategoryRepository categoryRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private AuthSessionRepository sessionRepository;

    private final List<String> createdUserIds = new ArrayList<>();
    private final List<String> createdBookIds = new ArrayList<>();
    /** 本测试类写过的收藏行所属用户（含 demo-user-01），逐测试清理以免污染共享 H2 上下文。 */
    private final Set<String> touchedUserIds = new HashSet<>();

    @AfterEach
    void tearDown() {
        favoriteRepository.findAll().stream()
                .filter(row -> touchedUserIds.contains(row.getUserId()))
                .forEach(favoriteRepository::delete);
        touchedUserIds.clear();
        createdBookIds.forEach(id -> bookRepository.findById(id).ifPresent(bookRepository::delete));
        createdBookIds.clear();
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
        touchedUserIds.add("demo-user-01");
        return login("demo", "demo123456");
    }

    private String registerUser() throws Exception {
        String username = "fav-user-" + UUID.randomUUID().toString().substring(0, 8);
        MvcResult res = mvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "username", username, "password", "secret123",
                                "phone", "010-55555555", "cellphone", "13900000009",
                                "email", "fav-user@example.com", "address", "演示地址 6 号"))))
                .andExpect(status().isOk())
                .andReturn();
        String userId = data(res).path("user").path("id").asText();
        createdUserIds.add(userId);
        touchedUserIds.add(userId);
        return "Bearer " + data(res).path("token").asText();
    }

    private List<JsonNode> list(String auth) throws Exception {
        MvcResult res = mvc.perform(get("/api/favorites").header("Authorization", auth))
                .andExpect(status().isOk())
                .andReturn();
        List<JsonNode> rows = new ArrayList<>();
        data(res).path("items").forEach(rows::add);
        return rows;
    }

    private JsonNode item(List<JsonNode> rows, String bookId) {
        return rows.stream().filter(r -> bookId.equals(r.path("book").path("id").asText()))
                .findFirst().orElseThrow(() -> new AssertionError("收藏列表缺少图书 " + bookId));
    }

    private long rowsOf(String userId, String bookId) {
        return favoriteRepository.findAll().stream()
                .filter(r -> userId.equals(r.getUserId()) && bookId.equals(r.getBookId()))
                .count();
    }

    @Test
    void favoriteListShowsRealStockFullBookInfoAndFavoritedAtInDescOrder() throws Exception {
        String demo = demoLogin();
        mvc.perform(post("/api/favorites/demo-book-01").header("Authorization", demo))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("已收藏"))
                .andExpect(jsonPath("$.data.book.id").value("demo-book-01"))
                .andExpect(jsonPath("$.data.book.stock").value(12))
                .andExpect(jsonPath("$.data.favoritedAt").isNotEmpty());
        // 缺货书也可以收藏（收藏不是下单），stock 必须是真实的 0。
        mvc.perform(post("/api/favorites/demo-book-06").header("Authorization", demo))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.book.stock").value(0));

        // 确定地拉开收藏时间，验证列表按收藏时间倒序（不受同一毫秒影响）。
        LocalDateTime now = LocalDateTime.now(clock);
        for (UserFavoriteEntity row : favoriteRepository.findAll()) {
            if (!"demo-user-01".equals(row.getUserId())) continue;
            row.setCreatedAt("demo-book-01".equals(row.getBookId()) ? now.minusDays(1) : now);
            favoriteRepository.save(row);
        }

        List<JsonNode> rows = list(demo);
        assertEquals(2, rows.size());
        assertEquals("demo-book-06", rows.get(0).path("book").path("id").asText());
        assertEquals("demo-book-01", rows.get(1).path("book").path("id").asText());
        JsonNode inStock = item(rows, "demo-book-01");
        assertEquals("深入理解计算机系统", inStock.path("book").path("name").asText());
        assertEquals(89.0, inStock.path("book").path("price").asDouble(), 0.0001);
        assertEquals(12, inStock.path("book").path("stock").asInt());
        assertFalse(inStock.path("favoritedAt").asText().isBlank());
        JsonNode outOfStock = item(rows, "demo-book-06");
        assertEquals(0, outOfStock.path("book").path("stock").asInt());
        assertFalse(outOfStock.path("favoritedAt").asText().isBlank());
    }

    @Test
    void demoFlowFavoriteTwoBooksCheckRealStockDuplicateAndCancelOne() throws Exception {
        String demo = demoLogin();
        // 收藏一本在售书（stock=12）与一本缺货书（stock=0）。
        mvc.perform(post("/api/favorites/demo-book-01").header("Authorization", demo))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.book.stock").value(12));
        mvc.perform(post("/api/favorites/demo-book-06").header("Authorization", demo))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.book.stock").value(0));

        // GET /api/favorites 两本都在，且 stock 为真实值（不是写死的假数据）。
        MvcResult res = mvc.perform(get("/api/favorites").header("Authorization", demo))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items.length()").value(2))
                .andExpect(jsonPath("$.data.totalElements").value(2))
                .andReturn();
        List<JsonNode> rows = new ArrayList<>();
        data(res).path("items").forEach(rows::add);
        assertEquals(12, item(rows, "demo-book-01").path("book").path("stock").asInt());
        assertEquals(0, item(rows, "demo-book-06").path("book").path("stock").asInt());

        // 重复收藏不产生重复行。
        mvc.perform(post("/api/favorites/demo-book-01").header("Authorization", demo))
                .andExpect(status().isOk());
        assertEquals(1, rowsOf("demo-user-01", "demo-book-01"));
        assertEquals(2, list(demo).size());

        // 取消一本后只剩一本。
        mvc.perform(delete("/api/favorites/demo-book-06").header("Authorization", demo))
                .andExpect(status().isOk());
        List<JsonNode> left = list(demo);
        assertEquals(1, left.size());
        assertEquals("demo-book-01", left.get(0).path("book").path("id").asText());

        // 未登录 GET /api/favorites 返回 401 人话提示。
        mvc.perform(get("/api/favorites"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("请先登录后再操作"));
    }

    @Test
    void duplicateFavoriteIsIdempotentAndReturnsTheSameItem() throws Exception {
        String demo = demoLogin();
        String firstAt = "";
        for (int i = 0; i < 3; i++) {
            MvcResult res = mvc.perform(post("/api/favorites/demo-book-03").header("Authorization", demo))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.book.id").value("demo-book-03"))
                    .andReturn();
            String at = data(res).path("favoritedAt").asText();
            if (i == 0) firstAt = at;
            assertEquals(firstAt, at, "重复收藏不产生新行，收藏时间不变");
        }
        assertEquals(1, rowsOf("demo-user-01", "demo-book-03"), "同一用户同一本书只有一行");
        assertEquals(1, list(demo).size());
    }

    @Test
    void cancelFavoriteRemovesItAndRepeatedCancelStillSucceeds() throws Exception {
        String demo = demoLogin();
        mvc.perform(post("/api/favorites/demo-book-01").header("Authorization", demo))
                .andExpect(status().isOk());
        assertEquals(1, list(demo).size());

        mvc.perform(delete("/api/favorites/demo-book-01").header("Authorization", demo))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("已取消收藏"));
        assertTrue(list(demo).isEmpty());
        assertEquals(0, rowsOf("demo-user-01", "demo-book-01"));

        mvc.perform(delete("/api/favorites/demo-book-01").header("Authorization", demo))
                .andExpect(status().isOk());
        assertTrue(list(demo).isEmpty());
    }

    @Test
    void favoriteMissingBookReturns404WithHumanMessage() throws Exception {
        String demo = demoLogin();
        mvc.perform(post("/api/favorites/no-such-book").header("Authorization", demo))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(404))
                .andExpect(jsonPath("$.message").value(containsString("图书不存在")));
        assertTrue(list(demo).isEmpty());
    }

    @Test
    void anonymousAccessToEveryEndpointReturns401() throws Exception {
        mvc.perform(get("/api/favorites"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(401))
                .andExpect(jsonPath("$.message").value("请先登录后再操作"));
        mvc.perform(post("/api/favorites/demo-book-01"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("请先登录后再操作"));
        mvc.perform(delete("/api/favorites/demo-book-01"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("请先登录后再操作"));
    }

    @Test
    void twoUsersFavoritesAreInvisibleToEachOtherAndUserIdCannotBeForged() throws Exception {
        String demo = demoLogin();
        String bob = registerUser();
        mvc.perform(post("/api/favorites/demo-book-01").header("Authorization", demo))
                .andExpect(status().isOk());
        mvc.perform(post("/api/favorites/demo-book-02").header("Authorization", bob))
                .andExpect(status().isOk());

        List<JsonNode> demoRows = list(demo);
        assertEquals(1, demoRows.size());
        assertEquals("demo-book-01", demoRows.get(0).path("book").path("id").asText());
        List<JsonNode> bobRows = list(bob);
        assertEquals(1, bobRows.size());
        assertEquals("demo-book-02", bobRows.get(0).path("book").path("id").asText());

        // 伪造 userId 的请求体不影响归属：控制器不接收请求体，目标用户只从登录会话取。
        mvc.perform(post("/api/favorites/demo-book-05").header("Authorization", bob)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userId\":\"demo-user-01\"}"))
                .andExpect(status().isOk());
        assertEquals(1, list(demo).size(), "demo 的收藏不变");
        assertEquals(2, list(bob).size());
        assertEquals(0, favoriteRepository.findAll().stream()
                .filter(r -> "demo-user-01".equals(r.getUserId()) && "demo-book-05".equals(r.getBookId()))
                .count());
    }

    @Test
    void deletedBookFavoriteIsFilteredAndCleanedWithout500() throws Exception {
        String demo = demoLogin();
        BookEntity book = new BookEntity();
        book.setId(UUID.randomUUID().toString());
        book.setName("收藏清理测试书" + UUID.randomUUID().toString().substring(0, 6));
        book.setAuthor("收藏测试作者");
        book.setPrice(42.0);
        book.setStock(2);
        book.setCategory(categoryRepository.findById("demo-cat-tech").orElseThrow());
        bookRepository.save(book);
        createdBookIds.add(book.getId());

        mvc.perform(post("/api/favorites/" + book.getId()).header("Authorization", demo))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.book.stock").value(2));
        assertEquals(1, rowsOf("demo-user-01", book.getId()));

        // 模拟后台删除图书（软引用无外键，删除不被收藏行阻塞）。
        bookRepository.deleteById(book.getId());
        createdBookIds.remove(book.getId());

        List<JsonNode> rows = list(demo);
        assertTrue(rows.stream().noneMatch(r -> book.getId().equals(r.path("book").path("id").asText())),
                "已删除图书的收藏行不出现在列表里");
        assertEquals(0, rowsOf("demo-user-01", book.getId()), "读取时顺带清理残留收藏行");
        mvc.perform(get("/api/favorites").header("Authorization", demo))
                .andExpect(status().isOk());
    }
}
