package com.bookstore;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.bookstore.repository.AuthSessionRepository;
import com.bookstore.repository.BookReviewRepository;
import com.bookstore.repository.UserFavoriteRepository;
import com.bookstore.repository.UserRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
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
 * 图书卡片平均分徽标：真实 H2 + MockMvc，验证列表/详情/收藏接口的 BookDto 内
 * averageRating / reviewCount 与详情页评价区口径一致，且无评价为真实空状态。
 * 演示数据不含假评价行，这里评价均由测试通过真实接口写入。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
class BookRatingBadgeApiTest {
    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper mapper;
    @Autowired private BookReviewRepository reviewRepository;
    @Autowired private UserFavoriteRepository favoriteRepository;
    @Autowired private AuthSessionRepository sessionRepository;
    @Autowired private UserRepository userRepository;

    private final List<String> createdUserIds = new ArrayList<>();
    private final Set<String> touchedUserIds = new HashSet<>();

    private static final String BOOK = "demo-book-01";
    private static final String OTHER = "demo-book-02";

    @AfterEach
    void tearDown() {
        favoriteRepository.findAll().stream()
                .filter(row -> touchedUserIds.contains(row.getUserId()))
                .forEach(favoriteRepository::delete);
        reviewRepository.findAll().stream()
                .filter(row -> touchedUserIds.contains(row.getUserId()))
                .forEach(reviewRepository::delete);
        touchedUserIds.clear();
        sessionRepository.findAll().stream()
                .filter(s -> createdUserIds.contains(s.getUserId()))
                .forEach(sessionRepository::delete);
        createdUserIds.forEach(id -> userRepository.findById(id).ifPresent(userRepository::delete));
        createdUserIds.clear();
    }

    private JsonNode data(MvcResult result) throws Exception {
        return mapper.readTree(result.getResponse().getContentAsString()).path("data");
    }

    private String demoLogin() throws Exception {
        touchedUserIds.add("demo-user-01");
        MvcResult res = mvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "username", "demo", "password", "demo123456"))))
                .andExpect(status().isOk())
                .andReturn();
        return "Bearer " + data(res).path("token").asText();
    }

    /** 注册第二个真实用户，返回 [Bearer token, userId]。 */
    private String[] registerUser() throws Exception {
        String username = "badge-user-" + UUID.randomUUID().toString().substring(0, 8);
        MvcResult res = mvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "username", username, "password", "secret123",
                                "phone", "010-55555555", "cellphone", "13900000009",
                                "email", "badge-user@example.com", "address", "演示地址 8 号"))))
                .andExpect(status().isOk())
                .andReturn();
        String userId = data(res).path("user").path("id").asText();
        createdUserIds.add(userId);
        touchedUserIds.add(userId);
        return new String[]{"Bearer " + data(res).path("token").asText(), userId};
    }

    private void save(String auth, String bookId, int rating, String content) throws Exception {
        mvc.perform(post("/api/books/" + bookId + "/reviews")
                        .header("Authorization", auth)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("rating", rating, "content", content))))
                .andExpect(status().isOk());
    }

    private List<JsonNode> books(String query) throws Exception {
        MvcResult res = mvc.perform(get("/api/books" + query))
                .andExpect(status().isOk())
                .andReturn();
        List<JsonNode> rows = new ArrayList<>();
        data(res).path("items").forEach(rows::add);
        return rows;
    }

    /** 中文关键词用 .param 传，避免手工 URL 编码被二次编码。 */
    private List<JsonNode> booksByKeyword(String keyword) throws Exception {
        MvcResult res = mvc.perform(get("/api/books").param("q", keyword).param("size", "12"))
                .andExpect(status().isOk())
                .andReturn();
        List<JsonNode> rows = new ArrayList<>();
        data(res).path("items").forEach(rows::add);
        return rows;
    }

    private JsonNode bookIn(List<JsonNode> rows, String id) {
        return rows.stream().filter(r -> id.equals(r.path("id").asText()))
                .findFirst().orElseThrow(() -> new AssertionError("列表缺少图书 " + id));
    }

    private JsonNode detail(String id) throws Exception {
        return data(mvc.perform(get("/api/books/" + id)).andExpect(status().isOk()).andReturn());
    }

    private JsonNode reviewSummary(String id) throws Exception {
        return data(mvc.perform(get("/api/books/" + id + "/reviews"))
                .andExpect(status().isOk()).andReturn());
    }

    @Test
    void listShowsRealAverageForReviewedBookAndEmptyStateForOthers() throws Exception {
        String demo = demoLogin();
        // 打 5 星前：全列表都是真实空状态。
        List<JsonNode> before = books("?page=1&size=12");
        assertEquals(12, before.size());
        assertTrue(bookIn(before, BOOK).path("averageRating").isNull());
        assertEquals(0, bookIn(before, BOOK).path("reviewCount").asInt());

        save(demo, BOOK, 5, "讲得很透，值得反复读。");

        List<JsonNode> rows = books("?page=1&size=12");
        assertEquals(12, rows.size());
        JsonNode rated = bookIn(rows, BOOK);
        assertEquals(5.0, rated.path("averageRating").asDouble(), 0.0001);
        assertEquals(1, rated.path("reviewCount").asInt());
        // 其它书未评价：绝不编造 0 分，条数真实为 0。
        for (JsonNode row : rows) {
            if (BOOK.equals(row.path("id").asText())) continue;
            assertTrue(row.path("averageRating").isNull(),
                    row.path("id").asText() + " 无评价时 averageRating 必须为 null");
            assertEquals(0, row.path("reviewCount").asInt());
        }
        // 与评价区汇总一致。
        assertEquals(5.0, reviewSummary(BOOK).path("averageRating").asDouble(), 0.0001);
        assertEquals(1, reviewSummary(BOOK).path("reviewCount").asInt());
    }

    @Test
    void listAverageOfTwoUsersIsFourPointFiveAndFilteredListsCarrySummary() throws Exception {
        String demo = demoLogin();
        String[] bob = registerUser();
        save(demo, BOOK, 5, "五星推荐");
        save(bob[0], BOOK, 4, "四星，读起来很顺");

        // (5+4)/2=4.5，批量汇总与评价区一致。
        JsonNode rated = bookIn(books("?page=1&size=12"), BOOK);
        assertEquals(4.5, rated.path("averageRating").asDouble(), 0.0001);
        assertEquals(2, rated.path("reviewCount").asInt());
        assertEquals(4.5, reviewSummary(BOOK).path("averageRating").asDouble(), 0.0001);

        // 分类页与搜索结果走同一个列表接口，同样带汇总（不是只有首页有）。
        List<JsonNode> byCategory = books("?categoryId=demo-cat-tech&size=12");
        assertEquals(4.5, bookIn(byCategory, BOOK).path("averageRating").asDouble(), 0.0001);
        assertEquals(2, bookIn(byCategory, BOOK).path("reviewCount").asInt());
        List<JsonNode> byKeyword = booksByKeyword("深入理解计算机系统");
        assertEquals(1, byKeyword.size());
        assertEquals(4.5, byKeyword.get(0).path("averageRating").asDouble(), 0.0001);
        assertEquals(2, byKeyword.get(0).path("reviewCount").asInt());

        // 删除其中一条后列表平均分按真实行立即变化，不缓存、不编造。
        mvc.perform(delete("/api/books/" + BOOK + "/reviews/mine").header("Authorization", bob[0]))
                .andExpect(status().isOk());
        JsonNode after = bookIn(books("?page=1&size=12"), BOOK);
        assertEquals(5.0, after.path("averageRating").asDouble(), 0.0001);
        assertEquals(1, after.path("reviewCount").asInt());
    }

    @Test
    void detailApiCarriesTheSameSummaryAsReviewSection() throws Exception {
        String demo = demoLogin();
        assertTrue(detail(BOOK).path("averageRating").isNull());
        assertEquals(0, detail(BOOK).path("reviewCount").asInt());

        save(demo, BOOK, 5, "口碑很好");
        JsonNode book = detail(BOOK);
        assertEquals(5.0, book.path("averageRating").asDouble(), 0.0001);
        assertEquals(1, book.path("reviewCount").asInt());
        assertEquals(reviewSummary(BOOK).path("averageRating").asDouble(),
                book.path("averageRating").asDouble(), 0.0001);
        assertEquals(reviewSummary(BOOK).path("reviewCount").asInt(),
                book.path("reviewCount").asInt());

        mvc.perform(delete("/api/books/" + BOOK + "/reviews/mine").header("Authorization", demo))
                .andExpect(status().isOk());
        assertTrue(detail(BOOK).path("averageRating").isNull());
        assertEquals(0, detail(BOOK).path("reviewCount").asInt());
    }

    @Test
    void favoriteListAndAddResponseCarryBatchSummary() throws Exception {
        String demo = demoLogin();
        mvc.perform(post("/api/favorites/" + BOOK).header("Authorization", demo))
                .andExpect(status().isOk());
        mvc.perform(post("/api/favorites/" + OTHER).header("Authorization", demo))
                .andExpect(status().isOk());
        save(demo, BOOK, 5, "收藏里也能看到星级");

        // 收藏成功响应里的 BookDto 同样带真实汇总。
        mvc.perform(post("/api/favorites/" + BOOK).header("Authorization", demo))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.book.averageRating").value(5.0))
                .andExpect(jsonPath("$.data.book.reviewCount").value(1));

        MvcResult res = mvc.perform(get("/api/favorites").header("Authorization", demo))
                .andExpect(status().isOk())
                .andReturn();
        List<JsonNode> rows = new ArrayList<>();
        data(res).path("items").forEach(rows::add);
        assertEquals(2, rows.size());
        JsonNode rated = rows.stream().filter(r -> BOOK.equals(r.path("book").path("id").asText()))
                .findFirst().orElseThrow();
        assertEquals(5.0, rated.path("book").path("averageRating").asDouble(), 0.0001);
        assertEquals(1, rated.path("book").path("reviewCount").asInt());
        JsonNode empty = rows.stream().filter(r -> OTHER.equals(r.path("book").path("id").asText()))
                .findFirst().orElseThrow();
        assertTrue(empty.path("book").path("averageRating").isNull());
        assertEquals(0, empty.path("book").path("reviewCount").asInt());
    }
}
