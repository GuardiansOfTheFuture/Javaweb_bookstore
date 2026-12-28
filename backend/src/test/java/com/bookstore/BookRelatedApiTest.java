package com.bookstore;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.bookstore.domain.BookEntity;
import com.bookstore.domain.BookReviewEntity;
import com.bookstore.domain.CategoryEntity;
import com.bookstore.repository.BookRepository;
import com.bookstore.repository.BookReviewRepository;
import com.bookstore.repository.CategoryRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/**
 * 相关推荐接口：真实 H2 + MockMvc，公开访问，不写登录态。
 * 测试自建唯一 UUID 分类/书名/作者与真实评价行，用后按 id 清理，不碰 demo 种子与其它测试数据；
 * 候选池排序与 reason 断言均限定在测试自建数据可确定的范围内。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
class BookRelatedApiTest {
    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper mapper;
    @Autowired private BookRepository bookRepository;
    @Autowired private CategoryRepository categoryRepository;
    @Autowired private BookReviewRepository reviewRepository;
    @Autowired private Clock clock;

    private final List<String> createdReviewIds = new ArrayList<>();
    private final List<String> createdBookIds = new ArrayList<>();
    private final List<String> createdCategoryIds = new ArrayList<>();

    @AfterEach
    void tearDown() {
        reviewRepository.deleteAllById(createdReviewIds);
        reviewRepository.flush();
        bookRepository.deleteAllById(createdBookIds);
        bookRepository.flush();
        categoryRepository.deleteAllById(createdCategoryIds);
        categoryRepository.flush();
        createdReviewIds.clear();
        createdBookIds.clear();
        createdCategoryIds.clear();
    }

    @Test
    void sameCategoryPrioritizedSelfExcludedAndPopularLabeledHonestly() throws Exception {
        CategoryEntity catA = newCategory();
        CategoryEntity catB = newCategory();
        String targetAuthor = uniqueAuthor("目标作者");
        String otherAuthor = uniqueAuthor("其他作者");
        BookEntity target = newBook("目标书", targetAuthor, catA);
        BookEntity c1 = newBook("同类一", otherAuthor, catA);
        BookEntity c2 = newBook("同类二", otherAuthor, catA);
        BookEntity p1 = newBook("他类高分补齐", otherAuthor, catB);
        review(p1.getId(), 5);
        review(p1.getId(), 4);

        List<JsonNode> rows = related(target.getId(), "5", status().isOk());
        assertEquals(5, rows.size(), "不足部分应由其他图书补齐到 limit");
        List<String> ids = ids(rows);
        assertFalse(ids.contains(target.getId()), "推荐绝不能包含本书自身");
        assertEquals(5, new HashSet<>(ids).size(), "候选合并后不得重复");

        assertEquals(Set.of(c1.getId(), c2.getId()),
                Set.of(rows.get(0).path("id").asText(), rows.get(1).path("id").asText()),
                "前两位必须都是同分类图书");
        assertEquals("SAME_CATEGORY", rows.get(0).path("reason").asText());
        assertEquals("SAME_CATEGORY", rows.get(1).path("reason").asText());

        for (int i = 2; i < rows.size(); i++) {
            JsonNode row = rows.get(i);
            assertEquals("POPULAR", row.path("reason").asText(), "补齐项必须如实标注 POPULAR");
            assertTrue(row.path("categoryId").isNull()
                            || !catA.getId().equals(row.path("categoryId").asText()),
                    "POPULAR 补齐项不得冒充目标分类");
        }
        JsonNode p1Node = findRow(rows, p1.getId());
        assertEquals("POPULAR", p1Node.path("reason").asText());
        assertEquals(4.5, p1Node.path("averageRating").asDouble(), 0.0001);
        assertEquals(2, p1Node.path("reviewCount").asInt());
    }

    @Test
    void sameAuthorCrossCategoryWeightedFirstAndReasonPrecedence() throws Exception {
        CategoryEntity catA = newCategory();
        CategoryEntity catB = newCategory();
        String author = uniqueAuthor("同作者加权");
        BookEntity target = newBook("目标", author, catA);
        BookEntity bothMatch = newBook("同作者且同分类", author, catA);
        review(bothMatch.getId(), 3);
        BookEntity crossAuthorUnrated = newBook("同作者跨分类无评价", author, catB);
        BookEntity sameCatRated = newBook("同分类五星", uniqueAuthor("另一作者"), catA);
        review(sameCatRated.getId(), 5);

        List<JsonNode> rows = related(target.getId(), "6", status().isOk());
        assertEquals(List.of(bothMatch.getId(), crossAuthorUnrated.getId(), sameCatRated.getId()),
                ids(rows).subList(0, 3),
                "同作者优先于同分类与评分：同作者跨分类即使无评价也排五星同分类之前");
        assertEquals("SAME_AUTHOR", rows.get(0).path("reason").asText(),
                "同作者且同分类应归 SAME_AUTHOR 而非 SAME_CATEGORY");
        assertEquals("SAME_AUTHOR", rows.get(1).path("reason").asText());
        assertEquals("SAME_CATEGORY", rows.get(2).path("reason").asText());
        assertTrue(rows.get(1).path("averageRating").isNull(), "跨分类同作者书无评价仍为 null，不编造");
        assertEquals(0, rows.get(1).path("reviewCount").asInt());
    }

    @Test
    void popularFillRanksByRealRatingAndUnratedLastWithNullAverage() throws Exception {
        CategoryEntity catA = newCategory();
        CategoryEntity catB = newCategory();
        BookEntity target = newBook("独立分类目标", uniqueAuthor("独占作者"), catA);
        String otherAuthor = uniqueAuthor("补齐作者");
        // 故意让无评价书名以 AAA 开头（字典序最小），验证真实平均分优先、null 在最后而非名字靠前。
        BookEntity unratedA = newBook("AAA", otherAuthor, catB);
        BookEntity unratedB = newBook("AAB", otherAuthor, catB);
        BookEntity ratedHigh = newBook("ZZA", otherAuthor, catB);
        BookEntity ratedLow = newBook("ZZB", otherAuthor, catB);
        review(ratedHigh.getId(), 5);
        review(ratedHigh.getId(), 4);
        review(ratedLow.getId(), 3);

        List<JsonNode> all = related(target.getId(), "12", status().isOk());
        Set<String> mine = Set.of(unratedA.getId(), unratedB.getId(),
                ratedHigh.getId(), ratedLow.getId());
        List<JsonNode> mineRows = new ArrayList<>();
        for (JsonNode row : all) {
            if (mine.contains(row.path("id").asText())) mineRows.add(row);
        }
        assertEquals(List.of(ratedHigh.getId(), ratedLow.getId(), unratedA.getId(), unratedB.getId()),
                ids(mineRows), "POPULAR 组内按真实平均分降序、无评价排有分之后，最后书名稳定排序");
        assertEquals(4.5, mineRows.get(0).path("averageRating").asDouble(), 0.0001);
        assertEquals(2, mineRows.get(0).path("reviewCount").asInt());
        assertEquals(3.0, mineRows.get(1).path("averageRating").asDouble(), 0.0001);
        assertEquals(1, mineRows.get(1).path("reviewCount").asInt());
        for (int i = 2; i < 4; i++) {
            assertEquals("POPULAR", mineRows.get(i).path("reason").asText());
            assertTrue(mineRows.get(i).path("averageRating").isNull(),
                    "无评价书 averageRating 必须为 null，绝不编造 0 分");
            assertEquals(0, mineRows.get(i).path("reviewCount").asInt());
        }
    }

    @Test
    void limitDefaultsToSixAndExplicitLimitsApply() throws Exception {
        CategoryEntity catA = newCategory();
        BookEntity target = newBook("limit目标", uniqueAuthor("limit作者"), catA);

        assertEquals(6, related(target.getId(), null, status().isOk()).size(), "不传 limit 默认 6");
        assertEquals(1, related(target.getId(), "1", status().isOk()).size());
        assertEquals(4, related(target.getId(), "4", status().isOk()).size());
        assertEquals(12, related(target.getId(), "12", status().isOk()).size());
    }

    @Test
    void invalidLimitValuesReturnHuman400NotServerError() throws Exception {
        CategoryEntity catA = newCategory();
        BookEntity target = newBook("非法limit目标", uniqueAuthor("非法limit作者"), catA);

        for (String bad : List.of("0", "-1", "-5", "13", "99", "abc", "1.5", "99999999999999999999")) {
            MvcResult res = mvc.perform(get("/api/books/" + target.getId() + "/related")
                            .param("limit", bad))
                    .andExpect(status().isBadRequest()).andReturn();
            String message = mapper.readTree(res.getResponse().getContentAsString())
                    .path("message").asText();
            assertTrue(message.contains("limit") && message.length() > 5,
                    "非法 limit=" + bad + " 应返回人话提示，实际：" + message);
        }
        MvcResult empty = mvc.perform(get("/api/books/" + target.getId() + "/related")
                        .param("limit", ""))
                .andExpect(status().isBadRequest()).andReturn();
        assertFalse(mapper.readTree(empty.getResponse().getContentAsString())
                .path("message").asText().isBlank());
    }

    @Test
    void missingBookReturnsHuman404AndEndpointIsPublic() throws Exception {
        MvcResult res = mvc.perform(get("/api/books/no-such-related-book-000/related"))
                .andExpect(status().isNotFound()).andReturn();
        JsonNode body = mapper.readTree(res.getResponse().getContentAsString());
        assertTrue(body.path("message").asText().contains("不存在"),
                "不存在图书应返回 404 人话，实际：" + body.path("message").asText());

        // 无 Authorization 头仍返回 200，证明与图书详情同为公开接口。
        CategoryEntity catA = newCategory();
        BookEntity target = newBook("公开接口目标", uniqueAuthor("公开接口作者"), catA);
        related(target.getId(), null, status().isOk());
    }

    private List<JsonNode> related(String bookId, String limit, org.springframework.test.web.servlet.ResultMatcher statusMatcher)
            throws Exception {
        var builder = get("/api/books/" + bookId + "/related");
        if (limit != null) builder = builder.param("limit", limit);
        MvcResult res = mvc.perform(builder).andExpect(statusMatcher).andReturn();
        List<JsonNode> rows = new ArrayList<>();
        mapper.readTree(res.getResponse().getContentAsString()).path("data").forEach(rows::add);
        return rows;
    }

    private List<String> ids(List<JsonNode> rows) {
        return rows.stream().map(r -> r.path("id").asText()).toList();
    }

    private JsonNode findRow(List<JsonNode> rows, String id) {
        return rows.stream().filter(r -> id.equals(r.path("id").asText())).findFirst()
                .orElseThrow(() -> new AssertionError("相关推荐结果缺少图书 " + id));
    }

    private String uniqueAuthor(String prefix) {
        return prefix + "-" + UUID.randomUUID().toString().substring(0, 8);
    }

    private CategoryEntity newCategory() {
        String token = UUID.randomUUID().toString().replace("-", "");
        CategoryEntity category = new CategoryEntity();
        category.setId("rel-c-" + token.substring(0, 24));
        category.setName("相关推荐测试分类-" + token.substring(0, 12));
        category.setDescription("测试隔离数据，用后清理");
        CategoryEntity saved = categoryRepository.saveAndFlush(category);
        createdCategoryIds.add(saved.getId());
        return saved;
    }

    private BookEntity newBook(String namePrefix, String author, CategoryEntity category) {
        String token = UUID.randomUUID().toString().replace("-", "");
        BookEntity book = new BookEntity();
        book.setId("rel-b-" + token.substring(0, 24));
        book.setName(namePrefix + "-" + token.substring(0, 12));
        book.setAuthor(author);
        book.setPrice(39.0);
        book.setStock(5);
        book.setDescription("相关推荐测试数据");
        book.setCategory(category);
        BookEntity saved = bookRepository.saveAndFlush(book);
        createdBookIds.add(saved.getId());
        return saved;
    }

    private void review(String bookId, int rating) {
        String token = UUID.randomUUID().toString().replace("-", "");
        LocalDateTime now = LocalDateTime.now(clock);
        BookReviewEntity review = new BookReviewEntity();
        review.setId("rel-r-" + token.substring(0, 24));
        review.setBookId(bookId);
        review.setUserId("rel-u-" + token.substring(0, 20));
        review.setUsername("推荐测试读者");
        review.setRating(rating);
        review.setContent("相关推荐测试评价");
        review.setCreatedAt(now);
        review.setUpdatedAt(now);
        reviewRepository.saveAndFlush(review);
        createdReviewIds.add(review.getId());
    }
}
