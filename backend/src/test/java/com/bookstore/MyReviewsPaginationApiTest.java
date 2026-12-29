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
import com.bookstore.domain.BookReviewEntity;
import com.bookstore.repository.AuthSessionRepository;
import com.bookstore.repository.BookRepository;
import com.bookstore.repository.BookReviewRepository;
import com.bookstore.repository.CategoryRepository;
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
 * 「我的评价」服务端分页 + 关键词搜索：真实 H2 + MockMvc 端到端（与收藏/到货提醒分页同一口径）。
 * 核心口径：totalElements 为筛选后条数，失效行不返回幽灵书且被清理，他人评价不串，
 * DTO 含书名/作者/封面/评分/内容/时间且不含 userId，删除本人评价后列表同步。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
class MyReviewsPaginationApiTest {
    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper mapper;
    @Autowired private BookReviewRepository reviewRepository;
    @Autowired private BookRepository bookRepository;
    @Autowired private CategoryRepository categoryRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private AuthSessionRepository sessionRepository;

    private final List<String> createdUserIds = new ArrayList<>();
    private final List<String> createdBookIds = new ArrayList<>();
    private final Set<String> touchedUserIds = new HashSet<>();

    @AfterEach
    void tearDown() {
        reviewRepository.findAll().stream()
                .filter(row -> touchedUserIds.contains(row.getUserId()))
                .forEach(reviewRepository::delete);
        touchedUserIds.clear();
        createdBookIds.forEach(id -> bookRepository.findById(id).ifPresent(bookRepository::delete));
        createdBookIds.clear();
        sessionRepository.findAll().stream()
                .filter(s -> createdUserIds.contains(s.getUserId()))
                .forEach(sessionRepository::delete);
        createdUserIds.forEach(id -> userRepository.findById(id).ifPresent(userRepository::delete));
        createdUserIds.clear();
    }

    private record TestUser(String auth, String userId, String username) {}

    private JsonNode data(MvcResult result) throws Exception {
        return mapper.readTree(result.getResponse().getContentAsString()).path("data");
    }

    private TestUser registerUser() throws Exception {
        String username = "myrev-" + UUID.randomUUID().toString().substring(0, 8);
        MvcResult res = mvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "username", username, "password", "secret123",
                                "phone", "010-55555555", "cellphone", "13900000009",
                                "email", "myrev@example.com", "address", "演示地址 9 号"))))
                .andExpect(status().isOk())
                .andReturn();
        String userId = data(res).path("user").path("id").asText();
        createdUserIds.add(userId);
        touchedUserIds.add(userId);
        return new TestUser("Bearer " + data(res).path("token").asText(), userId, username);
    }

    private String createBook(String name, String author) {
        BookEntity book = new BookEntity();
        book.setId(UUID.randomUUID().toString());
        book.setName(name);
        book.setAuthor(author);
        book.setPrice(42.0);
        book.setStock(5);
        book.setImage("cover-test.jpg");
        book.setCategory(categoryRepository.findById("demo-cat-tech").orElseThrow());
        bookRepository.save(book);
        createdBookIds.add(book.getId());
        return book.getId();
    }

    /** 直接落一行评价，createdAt/updatedAt 由调用方控制排序。 */
    private void insertReview(TestUser user, String bookId, int rating, String content,
                              LocalDateTime createdAt, LocalDateTime updatedAt) {
        BookReviewEntity row = new BookReviewEntity();
        row.setId(UUID.randomUUID().toString());
        row.setUserId(user.userId());
        row.setUsername(user.username());
        row.setBookId(bookId);
        row.setRating(rating);
        row.setContent(content);
        row.setCreatedAt(createdAt);
        row.setUpdatedAt(updatedAt);
        reviewRepository.save(row);
    }

    /** 建 count 本书并按序评价（updatedAt 递增），返回 bookId 列表（倒序首条是最后一本）。 */
    private List<String> reviewBooks(TestUser user, int count, String namePrefix, String author) {
        LocalDateTime base = LocalDateTime.of(2026, 12, 1, 10, 0);
        List<String> ids = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            String bookId = createBook(namePrefix + "-" + i + "-" + UUID.randomUUID().toString().substring(0, 6), author);
            insertReview(user, bookId, 5, "评价内容 " + i, base.plusMinutes(i), base.plusMinutes(i));
            ids.add(bookId);
        }
        return ids;
    }

    private JsonNode page(TestUser user, String query) throws Exception {
        return data(mvc.perform(get("/api/profile/reviews" + query).header("Authorization", user.auth()))
                .andExpect(status().isOk()).andReturn());
    }

    private JsonNode pageQ(TestUser user, String q) throws Exception {
        return data(mvc.perform(get("/api/profile/reviews").param("q", q)
                        .header("Authorization", user.auth()))
                .andExpect(status().isOk()).andReturn());
    }

    private List<String> itemBookIds(JsonNode pageData) {
        List<String> ids = new ArrayList<>();
        pageData.path("items").forEach(item -> ids.add(item.path("bookId").asText()));
        return ids;
    }

    @Test
    void paginationSplitsInUpdatedDescOrderWithDefaults() throws Exception {
        TestUser user = registerUser();
        List<String> books = reviewBooks(user, 5, "我的评价分页书", "分页作者");

        JsonNode first = page(user, "?page=1&size=2");
        assertEquals(1, first.path("page").asInt());
        assertEquals(2, first.path("size").asInt());
        assertEquals(5, first.path("totalElements").asLong());
        assertEquals(3, first.path("totalPages").asInt());
        assertEquals(List.of(books.get(4), books.get(3)), itemBookIds(first));

        assertEquals(List.of(books.get(2), books.get(1)), itemBookIds(page(user, "?page=2&size=2")));
        assertEquals(List.of(books.get(0)), itemBookIds(page(user, "?page=3&size=2")));

        // 不带参数：默认第 1 页、每页 12，5 条全在第一页。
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
        reviewBooks(user, 3, "我的评价钳制书", "钳制作者");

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
        mvc.perform(get("/api/profile/reviews?page=abc").header("Authorization", user.auth()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400))
                .andExpect(jsonPath("$.message").value(containsString("请求参数不正确")));
        mvc.perform(get("/api/profile/reviews?size=1.5").header("Authorization", user.auth()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("请求参数不正确")));
    }

    @Test
    void keywordMatchesNameAuthorAndContentCaseInsensitively() throws Exception {
        TestUser user = registerUser();
        String byName = createBook("Alpha 我的评价搜索书" + UUID.randomUUID().toString().substring(0, 6), "甲作者");
        String byAuthor = createBook("普通书名" + UUID.randomUUID().toString().substring(0, 6), "Beta 作者");
        String byContent = createBook("另一本书" + UUID.randomUUID().toString().substring(0, 6), "丙作者");
        String other = createBook("无关图书" + UUID.randomUUID().toString().substring(0, 6), "丁作者");
        LocalDateTime base = LocalDateTime.of(2026, 12, 1, 10, 0);
        insertReview(user, byName, 5, "写得不错", base, base);
        insertReview(user, byAuthor, 4, "值得一读", base.plusMinutes(1), base.plusMinutes(1));
        insertReview(user, byContent, 3, "Gamma 结尾很意外", base.plusMinutes(2), base.plusMinutes(2));
        insertReview(user, other, 2, "一般般", base.plusMinutes(3), base.plusMinutes(3));

        // 书名命中（大小写不敏感、trim 生效），totalElements 为筛选后条数。
        JsonNode nameHit = pageQ(user, " alpha ");
        assertEquals(List.of(byName), itemBookIds(nameHit));
        assertEquals(1, nameHit.path("totalElements").asLong());

        // 作者命中。
        assertEquals(List.of(byAuthor), itemBookIds(pageQ(user, "beta")));

        // 评价内容命中（大小写不敏感）。
        assertEquals(List.of(byContent), itemBookIds(pageQ(user, "gamma")));

        // 无匹配 0 条。
        JsonNode none = pageQ(user, "不存在的关键词xyz");
        assertEquals(0, none.path("items").size());
        assertEquals(0, none.path("totalElements").asLong());
        assertEquals(0, none.path("totalPages").asInt());

        // 空 q 不筛选。
        assertEquals(4, pageQ(user, "  ").path("totalElements").asLong());
    }

    @Test
    void keywordWildcardsAreEscapedLiterally() throws Exception {
        TestUser user = registerUser();
        String percent = createBook("百分号%书" + UUID.randomUUID().toString().substring(0, 6), "戊作者");
        String underscore = createBook("普通书" + UUID.randomUUID().toString().substring(0, 6), "己作者");
        String plain = createBook("普通评价书" + UUID.randomUUID().toString().substring(0, 6), "庚作者");
        LocalDateTime base = LocalDateTime.of(2026, 12, 1, 10, 0);
        insertReview(user, percent, 5, "内容一", base, base);
        insertReview(user, underscore, 4, "下划线_内容", base.plusMinutes(1), base.plusMinutes(1));
        insertReview(user, plain, 3, "内容三", base.plusMinutes(2), base.plusMinutes(2));

        // % 按字面匹配，只命中书名真含 % 的一条，不误伤全部。
        assertEquals(List.of(percent), itemBookIds(pageQ(user, "%")));
        // _ 按字面匹配，只命中评价内容真含 _ 的一条。
        assertEquals(List.of(underscore), itemBookIds(pageQ(user, "_")));
    }

    @Test
    void listRequiresAuth() throws Exception {
        mvc.perform(get("/api/profile/reviews"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(401))
                .andExpect(jsonPath("$.message").value("请先登录后再操作"));
    }

    @Test
    void reviewsAreIsolatedBetweenUsers() throws Exception {
        TestUser alice = registerUser();
        TestUser bob = registerUser();
        List<String> aliceBooks = reviewBooks(alice, 2, "甲的评价书", "甲作者");
        List<String> bobBooks = reviewBooks(bob, 1, "乙的评价书", "乙作者");

        assertEquals(new HashSet<>(aliceBooks), new HashSet<>(itemBookIds(page(alice, ""))));
        assertEquals(2, page(alice, "").path("totalElements").asLong());
        assertEquals(bobBooks, itemBookIds(page(bob, "")));
        assertEquals(1, page(bob, "").path("totalElements").asLong());

        // 前端伪造 userId 参数完全无效，仍只看本人。
        JsonNode forged = page(alice, "?userId=" + bob.userId());
        assertEquals(2, forged.path("totalElements").asLong());
    }

    @Test
    void staleReviewExcludedFromPageAndCleaned() throws Exception {
        TestUser user = registerUser();
        String alive = createBook("存活评价书" + UUID.randomUUID().toString().substring(0, 6), "辛作者");
        String deleted = createBook("将删评价书" + UUID.randomUUID().toString().substring(0, 6), "壬作者");
        LocalDateTime base = LocalDateTime.of(2026, 12, 1, 10, 0);
        insertReview(user, alive, 5, "还在", base, base);
        insertReview(user, deleted, 4, "书要没了", base.plusMinutes(1), base.plusMinutes(1));
        bookRepository.deleteById(deleted);
        createdBookIds.remove(deleted);

        JsonNode result = page(user, "");
        assertEquals(List.of(alive), itemBookIds(result));
        assertEquals(1, result.path("totalElements").asLong());
        assertEquals(0, reviewRepository.findAll().stream()
                .filter(r -> user.userId().equals(r.getUserId()) && deleted.equals(r.getBookId()))
                .count(), "失效行被清理");
    }

    @Test
    void itemFieldsCompleteWithoutUserIdAndDeleteSyncs() throws Exception {
        TestUser user = registerUser();
        String keep = createBook("字段完整评价书" + UUID.randomUUID().toString().substring(0, 6), "癸作者");
        String drop = createBook("待删评价书" + UUID.randomUUID().toString().substring(0, 6), "子作者");
        LocalDateTime base = LocalDateTime.of(2026, 12, 1, 10, 0);
        insertReview(user, keep, 5, "非常值得推荐", base, base.plusHours(1));
        insertReview(user, drop, 1, "不太合口味", base.plusMinutes(1), base.plusMinutes(1));

        JsonNode result = page(user, "");
        assertEquals(2, result.path("totalElements").asLong());

        // updatedAt 倒序：keep（+1h）排第一，字段完整且不含 userId。
        JsonNode item = result.path("items").get(0);
        assertEquals(keep, item.path("bookId").asText());
        assertFalse(item.path("id").asText().isBlank());
        assertTrue(item.path("bookName").asText().startsWith("字段完整评价书"));
        assertEquals("癸作者", item.path("author").asText());
        assertEquals("cover-test.jpg", item.path("image").asText());
        assertEquals(5, item.path("rating").asInt());
        assertEquals("非常值得推荐", item.path("content").asText());
        assertFalse(item.path("createdAt").asText().isBlank());
        assertFalse(item.path("updatedAt").asText().isBlank());
        assertFalse(item.has("userId"), "不回传 userId");

        // 删除本人评价后列表同步少一条；重复删除幂等。
        mvc.perform(delete("/api/books/" + drop + "/reviews/mine").header("Authorization", user.auth()))
                .andExpect(status().isOk());
        assertEquals(1, page(user, "").path("totalElements").asLong());
        assertEquals(List.of(keep), itemBookIds(page(user, "")));
        mvc.perform(delete("/api/books/" + drop + "/reviews/mine").header("Authorization", user.auth()))
                .andExpect(status().isOk());
        assertEquals(1, page(user, "").path("totalElements").asLong());
    }
}
