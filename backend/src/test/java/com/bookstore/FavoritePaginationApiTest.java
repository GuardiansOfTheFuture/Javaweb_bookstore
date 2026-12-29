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

/**
 * 收藏服务端分页 + 关键词搜索 + 轻量 ids 接口：真实 H2 + MockMvc 端到端。
 * 核心口径：totalElements 为筛选后条数，ids 返回本人全部已收藏 bookId（按钮状态来源），
 * 失效行在列表与 ids 都不返回幽灵书且被清理，他人收藏不串。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
class FavoritePaginationApiTest {
    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper mapper;
    @Autowired private UserFavoriteRepository favoriteRepository;
    @Autowired private BookRepository bookRepository;
    @Autowired private CategoryRepository categoryRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private AuthSessionRepository sessionRepository;

    private final List<String> createdUserIds = new ArrayList<>();
    private final List<String> createdBookIds = new ArrayList<>();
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

    private record TestUser(String auth, String userId) {}

    private JsonNode data(MvcResult result) throws Exception {
        return mapper.readTree(result.getResponse().getContentAsString()).path("data");
    }

    private TestUser registerUser() throws Exception {
        String username = "favpage-" + UUID.randomUUID().toString().substring(0, 8);
        MvcResult res = mvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "username", username, "password", "secret123",
                                "phone", "010-55555555", "cellphone", "13900000009",
                                "email", "favpage@example.com", "address", "演示地址 6 号"))))
                .andExpect(status().isOk())
                .andReturn();
        String userId = data(res).path("user").path("id").asText();
        createdUserIds.add(userId);
        touchedUserIds.add(userId);
        return new TestUser("Bearer " + data(res).path("token").asText(), userId);
    }

    private String createBook(String name, String author) {
        BookEntity book = new BookEntity();
        book.setId(UUID.randomUUID().toString());
        book.setName(name);
        book.setAuthor(author);
        book.setPrice(42.0);
        book.setStock(3);
        book.setCategory(categoryRepository.findById("demo-cat-tech").orElseThrow());
        bookRepository.save(book);
        createdBookIds.add(book.getId());
        return book.getId();
    }

    /** 直接落一行收藏，createdAt 由调用方控制排序。 */
    private void insertFavorite(String userId, String bookId, LocalDateTime createdAt) {
        UserFavoriteEntity row = new UserFavoriteEntity();
        row.setId(UUID.randomUUID().toString());
        row.setUserId(userId);
        row.setBookId(bookId);
        row.setCreatedAt(createdAt);
        favoriteRepository.save(row);
    }

    /** 建 count 本书并按序收藏（收藏时间递增），返回 bookId 列表（倒序首条是最后一本）。 */
    private List<String> favoriteBooks(TestUser user, int count, String namePrefix, String author) {
        LocalDateTime base = LocalDateTime.of(2026, 12, 1, 10, 0);
        List<String> ids = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            String bookId = createBook(namePrefix + "-" + i + "-" + UUID.randomUUID().toString().substring(0, 6), author);
            insertFavorite(user.userId(), bookId, base.plusMinutes(i));
            ids.add(bookId);
        }
        return ids;
    }

    private JsonNode page(TestUser user, String query) throws Exception {
        return data(mvc.perform(get("/api/favorites" + query).header("Authorization", user.auth()))
                .andExpect(status().isOk()).andReturn());
    }

    private JsonNode pageQ(TestUser user, String q) throws Exception {
        return data(mvc.perform(get("/api/favorites").param("q", q)
                        .header("Authorization", user.auth()))
                .andExpect(status().isOk()).andReturn());
    }

    private List<String> itemBookIds(JsonNode pageData) {
        List<String> ids = new ArrayList<>();
        pageData.path("items").forEach(item -> ids.add(item.path("book").path("id").asText()));
        return ids;
    }

    private List<String> ids(TestUser user) throws Exception {
        JsonNode node = data(mvc.perform(get("/api/favorites/ids").header("Authorization", user.auth()))
                .andExpect(status().isOk()).andReturn());
        List<String> result = new ArrayList<>();
        node.forEach(id -> result.add(id.asText()));
        return result;
    }

    @Test
    void paginationSplitsInDescOrderWithDefaults() throws Exception {
        TestUser user = registerUser();
        List<String> books = favoriteBooks(user, 5, "收藏分页书", "分页作者");

        JsonNode first = page(user, "?page=1&size=2");
        assertEquals(1, first.path("page").asInt());
        assertEquals(2, first.path("size").asInt());
        assertEquals(5, first.path("totalElements").asLong());
        assertEquals(3, first.path("totalPages").asInt());
        assertEquals(List.of(books.get(4), books.get(3)), itemBookIds(first));

        JsonNode second = page(user, "?page=2&size=2");
        assertEquals(List.of(books.get(2), books.get(1)), itemBookIds(second));

        JsonNode third = page(user, "?page=3&size=2");
        assertEquals(List.of(books.get(0)), itemBookIds(third));

        // 不带参数：默认第 1 页、每页 12，5 本全在第一页。
        JsonNode defaults = page(user, "");
        assertEquals(1, defaults.path("page").asInt());
        assertEquals(12, defaults.path("size").asInt());
        assertEquals(5, defaults.path("items").size());
        assertEquals(5, defaults.path("totalElements").asLong());
        assertEquals(1, defaults.path("totalPages").asInt());
    }

    @Test
    void pageAndSizeAreClampedAndOverPageIsEmpty() throws Exception {
        TestUser user = registerUser();
        favoriteBooks(user, 3, "收藏钳制书", "钳制作者");

        JsonNode clamped = page(user, "?page=0&size=999");
        assertEquals(1, clamped.path("page").asInt());
        assertEquals(50, clamped.path("size").asInt());
        assertEquals(3, clamped.path("items").size());

        JsonNode negative = page(user, "?page=-2&size=0");
        assertEquals(1, negative.path("page").asInt());
        assertEquals(1, negative.path("size").asInt());
        assertEquals(1, negative.path("items").size());
        assertEquals(3, negative.path("totalElements").asLong());

        JsonNode over = page(user, "?page=99&size=2");
        assertEquals(0, over.path("items").size());
        assertEquals(3, over.path("totalElements").asLong());
        assertEquals(2, over.path("totalPages").asInt());
    }

    @Test
    void nonNumericPageOrSizeReturns400HumanMessage() throws Exception {
        TestUser user = registerUser();
        mvc.perform(get("/api/favorites?page=abc").header("Authorization", user.auth()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400))
                .andExpect(jsonPath("$.message").value(containsString("请求参数不正确")));
        mvc.perform(get("/api/favorites?size=1.5").header("Authorization", user.auth()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("请求参数不正确")));
    }

    @Test
    void keywordMatchesNameAndAuthorCaseInsensitively() throws Exception {
        TestUser user = registerUser();
        String byName = createBook("Alpha 收藏搜索书" + UUID.randomUUID().toString().substring(0, 6), "甲作者");
        String byAuthor = createBook("普通书名" + UUID.randomUUID().toString().substring(0, 6), "Beta 作者");
        String other = createBook("无关图书" + UUID.randomUUID().toString().substring(0, 6), "丙作者");
        LocalDateTime base = LocalDateTime.of(2026, 12, 1, 10, 0);
        insertFavorite(user.userId(), byName, base);
        insertFavorite(user.userId(), byAuthor, base.plusMinutes(1));
        insertFavorite(user.userId(), other, base.plusMinutes(2));

        // 书名命中（大小写不敏感、trim 生效），totalElements 为筛选后条数。
        JsonNode nameHit = pageQ(user, " alpha ");
        assertEquals(List.of(byName), itemBookIds(nameHit));
        assertEquals(1, nameHit.path("totalElements").asLong());

        // 作者命中。
        JsonNode authorHit = pageQ(user, "beta");
        assertEquals(List.of(byAuthor), itemBookIds(authorHit));
        assertEquals(1, authorHit.path("totalElements").asLong());

        // 无匹配 0 条。
        JsonNode none = pageQ(user, "不存在的关键词xyz");
        assertEquals(0, none.path("items").size());
        assertEquals(0, none.path("totalElements").asLong());
        assertEquals(0, none.path("totalPages").asInt());

        // 空 q 不筛选。
        JsonNode blank = pageQ(user, "  ");
        assertEquals(3, blank.path("totalElements").asLong());
    }

    @Test
    void keywordWildcardsAreEscapedLiterally() throws Exception {
        TestUser user = registerUser();
        String percent = createBook("百分号%书" + UUID.randomUUID().toString().substring(0, 6), "丁作者");
        String underscore = createBook("下划线_书" + UUID.randomUUID().toString().substring(0, 6), "戊作者");
        String plain = createBook("普通收藏书" + UUID.randomUUID().toString().substring(0, 6), "己作者");
        LocalDateTime base = LocalDateTime.of(2026, 12, 1, 10, 0);
        insertFavorite(user.userId(), percent, base);
        insertFavorite(user.userId(), underscore, base.plusMinutes(1));
        insertFavorite(user.userId(), plain, base.plusMinutes(2));

        // % 按字面匹配，只命中书名真含 % 的一本，不误伤全部。
        assertEquals(List.of(percent), itemBookIds(pageQ(user, "%")));
        // _ 按字面匹配，只命中书名真含 _ 的一本。
        assertEquals(List.of(underscore), itemBookIds(pageQ(user, "_")));
    }

    @Test
    void idsReturnsAllOwnBookIdsAndRequiresAuth() throws Exception {
        TestUser user = registerUser();
        List<String> books = favoriteBooks(user, 4, "收藏ids书", "ids作者");

        List<String> result = ids(user);
        assertEquals(4, result.size());
        assertEquals(new HashSet<>(books), new HashSet<>(result));

        mvc.perform(get("/api/favorites/ids"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(401))
                .andExpect(jsonPath("$.message").value("请先登录后再操作"));
    }

    @Test
    void favoritesAndIdsAreIsolatedBetweenUsers() throws Exception {
        TestUser alice = registerUser();
        TestUser bob = registerUser();
        List<String> aliceBooks = favoriteBooks(alice, 2, "甲的收藏书", "甲作者");
        List<String> bobBooks = favoriteBooks(bob, 1, "乙的收藏书", "乙作者");

        assertEquals(new HashSet<>(aliceBooks), new HashSet<>(itemBookIds(page(alice, ""))));
        assertEquals(2, page(alice, "").path("totalElements").asLong());
        assertEquals(bobBooks, itemBookIds(page(bob, "")));
        assertEquals(new HashSet<>(aliceBooks), new HashSet<>(ids(alice)));
        assertEquals(bobBooks, ids(bob));
    }

    @Test
    void staleFavoriteExcludedFromPageAndIdsAndCleaned() throws Exception {
        TestUser user = registerUser();
        String alive = createBook("存活收藏书" + UUID.randomUUID().toString().substring(0, 6), "庚作者");
        String deleted = createBook("将删收藏书" + UUID.randomUUID().toString().substring(0, 6), "辛作者");
        LocalDateTime base = LocalDateTime.of(2026, 12, 1, 10, 0);
        insertFavorite(user.userId(), alive, base);
        insertFavorite(user.userId(), deleted, base.plusMinutes(1));
        bookRepository.deleteById(deleted);
        createdBookIds.remove(deleted);

        JsonNode result = page(user, "");
        assertEquals(List.of(alive), itemBookIds(result));
        assertEquals(1, result.path("totalElements").asLong());
        assertEquals(List.of(alive), ids(user));
        assertEquals(0, favoriteRepository.findAll().stream()
                .filter(r -> user.userId().equals(r.getUserId()) && deleted.equals(r.getBookId()))
                .count(), "失效行被清理");
    }

    @Test
    void addAndRemoveSyncIdsAndItemFieldsComplete() throws Exception {
        TestUser user = registerUser();
        String bookId = createBook("字段完整收藏书" + UUID.randomUUID().toString().substring(0, 6), "壬作者");

        assertTrue(ids(user).isEmpty());
        mvc.perform(post("/api/favorites/" + bookId).header("Authorization", user.auth()))
                .andExpect(status().isOk());
        assertEquals(List.of(bookId), ids(user));

        JsonNode item = page(user, "").path("items").get(0);
        assertEquals(bookId, item.path("book").path("id").asText());
        assertEquals(3, item.path("book").path("stock").asInt());
        assertTrue(item.path("book").has("averageRating"));
        assertEquals(0, item.path("book").path("reviewCount").asInt());
        assertFalse(item.path("favoritedAt").asText().isBlank());
        assertFalse(item.has("userId"), "不回传 userId");

        mvc.perform(delete("/api/favorites/" + bookId).header("Authorization", user.auth()))
                .andExpect(status().isOk());
        assertTrue(ids(user).isEmpty());
        assertEquals(0, page(user, "").path("totalElements").asLong());
    }
}
