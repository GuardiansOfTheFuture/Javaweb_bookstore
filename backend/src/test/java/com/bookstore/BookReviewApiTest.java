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

/** 图书评价/评分：真实 H2 + MockMvc 端到端测试，覆盖真实汇总、一人一书、鉴权与边界。 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
class BookReviewApiTest {
    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper mapper;
    @Autowired private Clock clock;
    @Autowired private BookReviewRepository reviewRepository;
    @Autowired private BookRepository bookRepository;
    @Autowired private CategoryRepository categoryRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private AuthSessionRepository sessionRepository;

    private final List<String> createdUserIds = new ArrayList<>();
    private final List<String> createdBookIds = new ArrayList<>();
    private final Set<String> touchedUserIds = new HashSet<>();

    private static final String BOOK = "demo-book-01";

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

    /** 返回 [Bearer token, username, userId]。 */
    private String[] registerUser() throws Exception {
        String username = "rev-user-" + UUID.randomUUID().toString().substring(0, 8);
        MvcResult res = mvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "username", username, "password", "secret123",
                                "phone", "010-55555555", "cellphone", "13900000009",
                                "email", "rev-user@example.com", "address", "演示地址 7 号"))))
                .andExpect(status().isOk())
                .andReturn();
        String userId = data(res).path("user").path("id").asText();
        createdUserIds.add(userId);
        touchedUserIds.add(userId);
        return new String[]{"Bearer " + data(res).path("token").asText(), username, userId};
    }

    private JsonNode summary(String bookId) throws Exception {
        return data(mvc.perform(get("/api/books/" + bookId + "/reviews"))
                .andExpect(status().isOk()).andReturn());
    }

    private JsonNode save(String auth, String bookId, int rating, String content) throws Exception {
        return data(mvc.perform(post("/api/books/" + bookId + "/reviews")
                        .header("Authorization", auth)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("rating", rating, "content", content))))
                .andExpect(status().isOk()).andReturn());
    }

    private long rowsOf(String userId, String bookId) {
        return reviewRepository.findAll().stream()
                .filter(r -> userId.equals(r.getUserId()) && bookId.equals(r.getBookId()))
                .count();
    }

    @Test
    void publishReviewShowsInPublicListWithRealAverageAndCount() throws Exception {
        String demo = demoLogin();
        // 无评价时是真实空状态：averageRating=null（不是编造的 0 分）、reviewCount=0。
        mvc.perform(get("/api/books/" + BOOK + "/reviews"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.reviewCount").value(0))
                .andExpect(jsonPath("$.data.reviews.length()").value(0));
        JsonNode initial = summary(BOOK);
        assertTrue(initial.path("averageRating").isNull(), "无评价时 averageRating=null，不编造 0 分");

        JsonNode saved = save(demo, BOOK, 5, "讲得很透，值得反复读。");
        assertEquals(5, saved.path("rating").asInt());
        assertEquals("demo", saved.path("username").asText());
        assertEquals("讲得很透，值得反复读。", saved.path("content").asText());
        assertFalse(saved.path("id").asText().isBlank());
        assertFalse(saved.path("createdAt").asText().isBlank());
        assertFalse(saved.path("updatedAt").asText().isBlank());
        // 公开响应绝不返回 user_id 等内部标识。
        assertTrue(saved.path("userId").isMissingNode());
        assertTrue(saved.path("user_id").isMissingNode());
        assertTrue(saved.path("bookId").isMissingNode());

        JsonNode list = summary(BOOK);
        assertEquals(5.0, list.path("averageRating").asDouble(), 0.0001);
        assertEquals(1, list.path("reviewCount").asInt());
        assertEquals(1, list.path("reviews").size());
        JsonNode row = list.path("reviews").get(0);
        assertEquals("demo", row.path("username").asText());
        assertEquals(5, row.path("rating").asInt());
        assertEquals("讲得很透，值得反复读。", row.path("content").asText());
        assertTrue(row.path("userId").isMissingNode(), "公开列表绝不返回 userId");
        assertTrue(row.path("createdAt").asText().length() > 0);
        assertTrue(row.path("updatedAt").asText().length() > 0);
    }

    @Test
    void repeatedPublishOnlyUpdatesTheSameRow() throws Exception {
        String demo = demoLogin();
        JsonNode first = save(demo, BOOK, 5, "初版评价");
        String id = first.path("id").asText();
        String createdAt = first.path("createdAt").asText();

        JsonNode second = save(demo, BOOK, 4, "读完第二遍，改四星。");
        assertEquals(id, second.path("id").asText(), "更新沿用同一行 id");
        assertEquals(createdAt, second.path("createdAt").asText(), "创建时间不变");
        assertEquals(4, second.path("rating").asInt());
        assertEquals("读完第二遍，改四星。", second.path("content").asText());
        assertEquals(1, rowsOf("demo-user-01", BOOK), "一人一书只有一行");

        JsonNode list = summary(BOOK);
        assertEquals(1, list.path("reviewCount").asInt());
        assertEquals(4.0, list.path("averageRating").asDouble(), 0.0001);
        assertEquals("读完第二遍，改四星。", list.path("reviews").get(0).path("content").asText());

        mvc.perform(delete("/api/books/" + BOOK + "/reviews/mine").header("Authorization", demo))
                .andExpect(status().isOk());
        JsonNode empty = summary(BOOK);
        assertEquals(0, empty.path("reviewCount").asInt());
        assertTrue(empty.path("averageRating").isNull(), "删除后 averageRating=null");
        assertTrue(empty.path("reviews").isEmpty());
    }

    @Test
    void twoUsersAverageIsRealAndListIsOrderedByUpdatedAtDesc() throws Exception {
        String demo = demoLogin();
        String[] bob = registerUser();
        save(demo, BOOK, 5, "demo 的评价");
        save(bob[0], BOOK, 3, "bob 的评价");

        JsonNode both = summary(BOOK);
        assertEquals(2, both.path("reviewCount").asInt());
        assertEquals(4.0, both.path("averageRating").asDouble(), 0.0001, "(5+3)/2=4.0");

        // 确定地拉开 updated_at，验证按 updated_at 倒序（不受同一毫秒影响）。
        LocalDateTime now = LocalDateTime.now(clock);
        for (BookReviewEntity row : reviewRepository.findAll()) {
            if (!BOOK.equals(row.getBookId())) continue;
            row.setUpdatedAt("demo-user-01".equals(row.getUserId()) ? now.minusDays(1) : now);
            reviewRepository.save(row);
        }
        JsonNode ordered = summary(BOOK);
        assertEquals(bob[1], ordered.path("reviews").get(0).path("username").asText(), "最新更新的排最前");
        assertEquals("demo", ordered.path("reviews").get(1).path("username").asText());

        // 改分后平均分立即按真实行重算。
        save(demo, BOOK, 4, "demo 改四星");
        assertEquals(3.5, summary(BOOK).path("averageRating").asDouble(), 0.0001, "(4+3)/2=3.5");
        assertEquals(1, rowsOf("demo-user-01", BOOK));
        assertEquals(1, rowsOf(bob[2], BOOK));
    }

    @Test
    void invalidRatingBlankContentAndForgedIdentityAreHandled() throws Exception {
        String demo = demoLogin();
        String url = "/api/books/" + BOOK + "/reviews";

        mvc.perform(post(url).header("Authorization", demo)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rating\":0,\"content\":\"还算可以\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("1 到 5 星")));
        mvc.perform(post(url).header("Authorization", demo)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rating\":6,\"content\":\"还算可以\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("1 到 5 星")));
        mvc.perform(post(url).header("Authorization", demo)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rating\":5,\"content\":\"   \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("评价内容")));
        mvc.perform(post(url).header("Authorization", demo)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"没有评分\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("评分")));
        mvc.perform(post(url).header("Authorization", demo)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rating\":5,\"content\":\"" + "字".repeat(1001) + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("1000")));
        assertEquals(0, rowsOf("demo-user-01", BOOK), "非法请求不产生评价行");
        assertEquals(0, summary(BOOK).path("reviewCount").asInt());

        // 请求体伪造 userId / username 一律忽略：归属只来自登录会话。
        JsonNode forged = data(mvc.perform(post(url).header("Authorization", demo)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rating\":5,\"content\":\"正常评价\",\"userId\":\"someone-else\",\"username\":\"冒名者\"}"))
                .andExpect(status().isOk()).andReturn());
        assertEquals("demo", forged.path("username").asText());
        assertEquals(1, rowsOf("demo-user-01", BOOK));
        assertTrue(summary(BOOK).path("reviews").get(0).path("username").asText().equals("demo"));
    }

    @Test
    void anonymousWriteReturns401ButPublicListStaysOpen() throws Exception {
        String url = "/api/books/" + BOOK + "/reviews";
        mvc.perform(get(url)).andExpect(status().isOk());
        mvc.perform(post(url).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rating\":5,\"content\":\"未登录也想评价\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(401))
                .andExpect(jsonPath("$.message").value("请先登录后再操作"));
        mvc.perform(delete(url + "/mine"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("请先登录后再操作"));
        assertEquals(0, summary(BOOK).path("reviewCount").asInt());
    }

    @Test
    void missingBookReturns404AndDeleteMineStaysIdempotent() throws Exception {
        String demo = demoLogin();
        mvc.perform(get("/api/books/no-such-book/reviews"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(404))
                .andExpect(jsonPath("$.message").value(containsString("这本书不存在或已下架")));
        mvc.perform(post("/api/books/no-such-book/reviews").header("Authorization", demo)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rating\":5,\"content\":\"给不存在的书评价\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value(containsString("这本书不存在或已下架")));
        // 删除接口不查书目、幂等，未评价过也成功。
        mvc.perform(delete("/api/books/no-such-book/reviews/mine").header("Authorization", demo))
                .andExpect(status().isOk());
    }

    @Test
    void deleteMineRemovesOnlyMyReviewAndIsIdempotent() throws Exception {
        String demo = demoLogin();
        String[] bob = registerUser();
        save(demo, BOOK, 5, "demo 的评价");
        save(bob[0], BOOK, 2, "bob 的评价");
        assertEquals(3.5, summary(BOOK).path("averageRating").asDouble(), 0.0001);

        mvc.perform(delete("/api/books/" + BOOK + "/reviews/mine").header("Authorization", demo))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("已删除我的评价"));
        JsonNode left = summary(BOOK);
        assertEquals(1, left.path("reviewCount").asInt());
        assertEquals(2.0, left.path("averageRating").asDouble(), 0.0001);
        assertEquals(bob[1], left.path("reviews").get(0).path("username").asText());
        assertEquals(0, rowsOf("demo-user-01", BOOK));
        assertEquals(1, rowsOf(bob[2], BOOK), "删我的不影响他人评价");

        // 重复删除不报错，且他人评价依然在。
        mvc.perform(delete("/api/books/" + BOOK + "/reviews/mine").header("Authorization", demo))
                .andExpect(status().isOk());
        assertEquals(1, summary(BOOK).path("reviewCount").asInt());

        mvc.perform(delete("/api/books/" + BOOK + "/reviews/mine").header("Authorization", bob[0]))
                .andExpect(status().isOk());
        JsonNode empty = summary(BOOK);
        assertEquals(0, empty.path("reviewCount").asInt());
        assertTrue(empty.path("averageRating").isNull());
        assertEquals(0, reviewRepository.findAll().stream()
                .filter(r -> BOOK.equals(r.getBookId())).count());
    }

    @Test
    void deletedBookDoesNotBlockDeletionAndPublicListReturns404() throws Exception {
        String demo = demoLogin();
        BookEntity book = new BookEntity();
        book.setId(UUID.randomUUID().toString());
        book.setName("评价清理测试书" + UUID.randomUUID().toString().substring(0, 6));
        book.setAuthor("评价测试作者");
        book.setPrice(42.0);
        book.setStock(2);
        book.setCategory(categoryRepository.findById("demo-cat-tech").orElseThrow());
        bookRepository.save(book);
        createdBookIds.add(book.getId());

        save(demo, book.getId(), 5, "给会被删除的书评价");
        assertEquals(1, summary(book.getId()).path("reviewCount").asInt());

        // 软引用无外键：后台删书不被评价行阻塞。
        bookRepository.deleteById(book.getId());
        createdBookIds.remove(book.getId());

        mvc.perform(get("/api/books/" + book.getId() + "/reviews"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value(containsString("这本书不存在或已下架")));
        // 残留行仍可由本人清理，接口不 500。
        mvc.perform(delete("/api/books/" + book.getId() + "/reviews/mine").header("Authorization", demo))
                .andExpect(status().isOk());
        assertEquals(0, rowsOf("demo-user-01", book.getId()));
    }
}
