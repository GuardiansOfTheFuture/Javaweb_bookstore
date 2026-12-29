package com.bookstore;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * 读者评价服务端分页 + 星级筛选 + mine + 星级分布：真实 H2 + MockMvc 端到端。
 * 核心口径：averageRating / reviewCount / ratingDistribution 永远全量，
 * totalElements 是筛选后条数，mine 只认登录会话本人（公开响应不含 userId）。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
class BookReviewPaginationApiTest {
    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper mapper;
    @Autowired private BookReviewRepository reviewRepository;
    @Autowired private BookRepository bookRepository;
    @Autowired private CategoryRepository categoryRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private AuthSessionRepository sessionRepository;

    private final List<String> createdBookIds = new ArrayList<>();
    private final List<String> createdUserIds = new ArrayList<>();

    @AfterEach
    void tearDown() {
        createdBookIds.forEach(bookId -> reviewRepository.findAll().stream()
                .filter(row -> bookId.equals(row.getBookId()))
                .forEach(reviewRepository::delete));
        createdBookIds.forEach(id -> bookRepository.findById(id).ifPresent(bookRepository::delete));
        createdBookIds.clear();
        sessionRepository.findAll().stream()
                .filter(s -> createdUserIds.contains(s.getUserId()))
                .forEach(sessionRepository::delete);
        createdUserIds.forEach(id -> userRepository.findById(id).ifPresent(userRepository::delete));
        createdUserIds.clear();
    }

    private String createBook() {
        BookEntity book = new BookEntity();
        book.setId(UUID.randomUUID().toString());
        book.setName("评价分页测试书" + UUID.randomUUID().toString().substring(0, 6));
        book.setAuthor("评价分页作者");
        book.setPrice(42.0);
        book.setStock(2);
        book.setCategory(categoryRepository.findById("demo-cat-tech").orElseThrow());
        bookRepository.save(book);
        createdBookIds.add(book.getId());
        return book.getId();
    }

    /** 直接落一行评价（user_id 软引用无外键），updatedAt 由调用方控制排序。 */
    private void insertReview(String bookId, String userId, String username, int rating,
                              String content, LocalDateTime updatedAt) {
        BookReviewEntity row = new BookReviewEntity();
        row.setId(UUID.randomUUID().toString());
        row.setUserId(userId);
        row.setUsername(username);
        row.setBookId(bookId);
        row.setRating(rating);
        row.setContent(content);
        row.setCreatedAt(updatedAt);
        row.setUpdatedAt(updatedAt);
        reviewRepository.save(row);
    }

    /** 灌入 count 条评价：第 i 条（0 起）updated_at 递增、内容为「评价-i」，故倒序首条是最后一条。 */
    private String bookWithReviews(int count, int... ratings) {
        String bookId = createBook();
        LocalDateTime base = LocalDateTime.of(2026, 12, 1, 10, 0);
        for (int i = 0; i < count; i++) {
            int rating = ratings.length == 0 ? 5 : ratings[i % ratings.length];
            insertReview(bookId, "seed-user-" + i, "读者" + i, rating,
                    "评价-" + i, base.plusMinutes(i));
        }
        return bookId;
    }

    private JsonNode data(MvcResult result) throws Exception {
        return mapper.readTree(result.getResponse().getContentAsString()).path("data");
    }

    private JsonNode reviews(String bookId, String query) throws Exception {
        return data(mvc.perform(get("/api/books/" + bookId + "/reviews" + query))
                .andExpect(status().isOk()).andReturn());
    }

    private JsonNode reviewsAs(String bookId, String query, String auth) throws Exception {
        MockHttpServletRequestBuilder request = get("/api/books/" + bookId + "/reviews" + query);
        if (auth != null) {
            request.header("Authorization", auth);
        }
        return data(mvc.perform(request).andExpect(status().isOk()).andReturn());
    }

    /** 返回 [Bearer token, username, userId]。 */
    private String[] registerUser() throws Exception {
        String username = "rev-page-" + UUID.randomUUID().toString().substring(0, 8);
        MvcResult res = mvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "username", username, "password", "secret123",
                                "phone", "010-55555555", "cellphone", "13900000009",
                                "email", "rev-page@example.com", "address", "演示地址 7 号"))))
                .andExpect(status().isOk())
                .andReturn();
        String userId = data(res).path("user").path("id").asText();
        createdUserIds.add(userId);
        return new String[]{"Bearer " + data(res).path("token").asText(), username, userId};
    }

    @Test
    void paginationSplitsInUpdatedAtDescOrderWithDefaults() throws Exception {
        String bookId = bookWithReviews(25);

        JsonNode first = reviews(bookId, "");
        assertEquals(1, first.path("page").asInt());
        assertEquals(10, first.path("size").asInt(), "默认每页 10 条");
        assertEquals(25, first.path("totalElements").asLong());
        assertEquals(3, first.path("totalPages").asInt());
        assertEquals(25, first.path("reviewCount").asInt());
        assertEquals(10, first.path("reviews").size());
        assertEquals("评价-24", first.path("reviews").get(0).path("content").asText(),
                "updated_at 倒序：最新在最前");
        assertEquals("评价-15", first.path("reviews").get(9).path("content").asText());

        JsonNode second = reviews(bookId, "?page=2&size=10");
        assertEquals("评价-14", second.path("reviews").get(0).path("content").asText());
        assertEquals("评价-5", second.path("reviews").get(9).path("content").asText());

        JsonNode third = reviews(bookId, "?page=3&size=10");
        assertEquals(5, third.path("reviews").size());
        assertEquals("评价-0", third.path("reviews").get(4).path("content").asText());
    }

    @Test
    void pageAndSizeAreClampedLikeOrders() throws Exception {
        String bookId = bookWithReviews(25);

        JsonNode clamped = reviews(bookId, "?page=0&size=100");
        assertEquals(1, clamped.path("page").asInt(), "page 钳制到 ≥1");
        assertEquals(50, clamped.path("size").asInt(), "size 钳制到 ≤50");
        assertEquals(25, clamped.path("reviews").size());

        JsonNode tiny = reviews(bookId, "?page=-3&size=0");
        assertEquals(1, tiny.path("page").asInt());
        assertEquals(1, tiny.path("size").asInt(), "size 钳制到 ≥1");
        assertEquals(1, tiny.path("reviews").size());
        assertEquals(25, tiny.path("totalPages").asInt());
    }

    @Test
    void beyondLastPageReturnsEmptyListButRealTotals() throws Exception {
        String bookId = bookWithReviews(25);

        JsonNode beyond = reviews(bookId, "?page=99&size=10");
        assertEquals(99, beyond.path("page").asInt());
        assertEquals(0, beyond.path("reviews").size(), "超页返回空列表不报错");
        assertEquals(25, beyond.path("totalElements").asLong());
        assertEquals(3, beyond.path("totalPages").asInt());
        assertEquals(25, beyond.path("reviewCount").asInt(), "全量汇总不受超页影响");
        assertEquals(5.0, beyond.path("averageRating").asDouble(), 0.0001);
    }

    @Test
    void nonNumericPageOrSizeReturns400HumanMessage() throws Exception {
        String bookId = bookWithReviews(1);
        mvc.perform(get("/api/books/" + bookId + "/reviews?page=abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("请求参数不正确")));
        mvc.perform(get("/api/books/" + bookId + "/reviews?size=1.5"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("请求参数不正确")));
    }

    @Test
    void ratingFilterNarrowsListButSummaryAndDistributionStayFull() throws Exception {
        // 8 条：5,5,5,4,4,3,2,1 → 总分 29，平均 3.6，分布 5:3 4:2 3:1 2:1 1:1。
        String bookId = bookWithReviews(8, 5, 5, 5, 4, 4, 3, 2, 1);

        JsonNode fiveStar = reviews(bookId, "?rating=5");
        assertEquals(3, fiveStar.path("totalElements").asLong(), "totalElements 是筛选后条数");
        assertEquals(3, fiveStar.path("reviews").size());
        fiveStar.path("reviews").forEach(row ->
                assertEquals(5, row.path("rating").asInt(), "筛选后只含该星级"));
        assertEquals(8, fiveStar.path("reviewCount").asInt(), "reviewCount 永远全量");
        assertEquals(3.6, fiveStar.path("averageRating").asDouble(), 0.0001,
                "averageRating 不受筛选影响");
        JsonNode distribution = fiveStar.path("ratingDistribution");
        assertEquals(3, distribution.path("5").asLong());
        assertEquals(2, distribution.path("4").asLong());
        assertEquals(1, distribution.path("3").asLong());
        assertEquals(1, distribution.path("2").asLong());
        assertEquals(1, distribution.path("1").asLong());

        // 筛选 + 分页叠加：5 星共 3 条，每页 2 条第 2 页只剩 1 条。
        JsonNode paged = reviews(bookId, "?rating=5&page=2&size=2");
        assertEquals(1, paged.path("reviews").size());
        assertEquals(2, paged.path("totalPages").asInt());
        assertEquals(8, paged.path("reviewCount").asInt());
    }

    @Test
    void ratingFilterWithNoMatchReturnsEmptyButFullSummary() throws Exception {
        String bookId = bookWithReviews(3, 5, 4, 5);

        JsonNode none = reviews(bookId, "?rating=1");
        assertEquals(0, none.path("totalElements").asLong());
        assertEquals(0, none.path("totalPages").asInt());
        assertEquals(0, none.path("reviews").size());
        assertEquals(3, none.path("reviewCount").asInt());
        assertEquals(0, none.path("ratingDistribution").path("1").asLong(),
                "分布含 0 的星级也出现");
        assertEquals(2, none.path("ratingDistribution").path("5").asLong());
    }

    @Test
    void invalidRatingReturns400AndEmptyRatingMeansNoFilter() throws Exception {
        String bookId = bookWithReviews(2);
        for (String bad : List.of("0", "6", "-1", "3.5", "abc")) {
            mvc.perform(get("/api/books/" + bookId + "/reviews?rating=" + bad))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.message").value(containsString("星级筛选只能是 1 到 5 星")));
        }
        JsonNode empty = reviews(bookId, "?rating=");
        assertEquals(2, empty.path("totalElements").asLong(), "空 rating 视为不筛选");
    }

    @Test
    void mineOnlyForLoggedInOwnerAndNeverLeaksUserId() throws Exception {
        String bookId = bookWithReviews(3, 5, 5, 5);
        String[] alice = registerUser();
        String[] bob = registerUser();
        mvc.perform(post("/api/books/" + bookId + "/reviews")
                        .header("Authorization", alice[0])
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "rating", 2, "content", "alice 的两星评价"))))
                .andExpect(status().isOk());

        JsonNode anonymous = reviews(bookId, "");
        assertTrue(anonymous.path("mine").isNull(), "未登录 mine=null");
        assertEquals(4, anonymous.path("reviewCount").asInt());

        JsonNode asAlice = reviewsAs(bookId, "", alice[0]);
        assertEquals("alice 的两星评价", asAlice.path("mine").path("content").asText());
        assertEquals(2, asAlice.path("mine").path("rating").asInt());
        assertEquals(alice[1], asAlice.path("mine").path("username").asText());
        assertFalse(asAlice.path("mine").has("userId"), "mine 不含 userId");
        asAlice.path("reviews").forEach(row ->
                assertFalse(row.has("userId"), "公开评价行不含 userId"));

        JsonNode asBob = reviewsAs(bookId, "", bob[0]);
        assertTrue(asBob.path("mine").isNull(), "他人评价绝不串入 mine");

        JsonNode badToken = reviewsAs(bookId, "", "Bearer not-a-real-token");
        assertTrue(badToken.path("mine").isNull(), "无效 token 视同匿名、不 401");
    }

    @Test
    void mineSurvivesRatingFilterAndBeyondPage() throws Exception {
        String bookId = bookWithReviews(12, 5);
        String[] alice = registerUser();
        mvc.perform(post("/api/books/" + bookId + "/reviews")
                        .header("Authorization", alice[0])
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "rating", 2, "content", "筛选外也要回填"))))
                .andExpect(status().isOk());

        JsonNode filtered = reviewsAs(bookId, "?rating=5", alice[0]);
        assertEquals(12, filtered.path("totalElements").asLong());
        assertEquals("筛选外也要回填", filtered.path("mine").path("content").asText(),
                "mine 不受星级筛选影响，前端靠它回填编辑框");

        JsonNode beyond = reviewsAs(bookId, "?page=99", alice[0]);
        assertEquals(0, beyond.path("reviews").size());
        assertEquals("筛选外也要回填", beyond.path("mine").path("content").asText(),
                "mine 不受分页影响");
    }

    @Test
    void emptyBookHasNullAverageZeroDistributionAndCompleteFields() throws Exception {
        String bookId = createBook();

        JsonNode empty = reviews(bookId, "");
        assertTrue(empty.path("averageRating").isNull(), "无评价 averageRating=null，不编造 0 分");
        assertEquals(0, empty.path("reviewCount").asInt());
        assertEquals(0, empty.path("reviews").size());
        assertEquals(1, empty.path("page").asInt());
        assertEquals(10, empty.path("size").asInt());
        assertEquals(0, empty.path("totalElements").asLong());
        assertEquals(0, empty.path("totalPages").asInt());
        assertTrue(empty.path("mine").isNull());
        for (int star = 1; star <= 5; star++) {
            assertEquals(0, empty.path("ratingDistribution").path(String.valueOf(star)).asLong(),
                    "空评价分布各星级为 0");
        }
    }

    @Test
    void missingBookReturns404EvenWithPagingParams() throws Exception {
        mvc.perform(get("/api/books/no-such-book/reviews?page=2&size=5&rating=5"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value(containsString("这本书不存在或已下架")));
    }

    @Test
    void sameUpdatedAtFallsBackToIdDesc() throws Exception {
        String bookId = createBook();
        LocalDateTime same = LocalDateTime.of(2026, 12, 2, 10, 0);
        String prefix = UUID.randomUUID().toString().substring(0, 8);
        for (String suffix : List.of("a", "b", "c")) {
            BookReviewEntity row = new BookReviewEntity();
            row.setId(prefix + "-" + suffix);
            row.setUserId("tie-user-" + suffix);
            row.setUsername("并列读者" + suffix);
            row.setBookId(bookId);
            row.setRating(4);
            row.setContent("并列-" + suffix);
            row.setCreatedAt(same);
            row.setUpdatedAt(same);
            reviewRepository.save(row);
        }

        JsonNode result = reviews(bookId, "");
        assertEquals("并列-c", result.path("reviews").get(0).path("content").asText(),
                "同一 updated_at 用 id 倒序兜底");
        assertEquals("并列-a", result.path("reviews").get(2).path("content").asText());
    }
}
