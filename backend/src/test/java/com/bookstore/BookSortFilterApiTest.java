package com.bookstore;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.bookstore.repository.AuthSessionRepository;
import com.bookstore.repository.BookReviewRepository;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * 图书列表排序与筛选：真实 H2 + MockMvc，验证数据库层 ORDER BY + 分页的正确性。
 * 演示数据不含假评价行，评价均由测试通过真实接口写入；价格 / 库存 / 评分数全部取真实值。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
class BookSortFilterApiTest {
    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper mapper;
    @Autowired private BookReviewRepository reviewRepository;
    @Autowired private AuthSessionRepository sessionRepository;
    @Autowired private UserRepository userRepository;

    private final List<String> createdUserIds = new ArrayList<>();
    private final Set<String> touchedUserIds = new HashSet<>();

    @AfterEach
    void tearDown() {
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

    private String message(MvcResult result) throws Exception {
        return mapper.readTree(result.getResponse().getContentAsString()).path("message").asText();
    }

    private List<JsonNode> items(MvcResult result) throws Exception {
        List<JsonNode> rows = new ArrayList<>();
        data(result).path("items").forEach(rows::add);
        return rows;
    }

    private int total(MvcResult result) throws Exception {
        return data(result).path("totalElements").asInt();
    }

    private List<JsonNode> books(MockHttpServletRequestBuilder req) throws Exception {
        MvcResult res = mvc.perform(req).andExpect(status().isOk()).andReturn();
        return items(res);
    }

    private List<String> ids(List<JsonNode> rows) {
        return rows.stream().map(r -> r.path("id").asText()).toList();
    }

    private List<Double> prices(List<JsonNode> rows) {
        return rows.stream().map(r -> r.path("price").asDouble()).toList();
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

    /** 注册第二个/第三个真实用户（一人一书一条，用不同用户凑出真实评价条数）。 */
    private String registerUser() throws Exception {
        String username = "sort-user-" + UUID.randomUUID().toString().substring(0, 8);
        MvcResult res = mvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "username", username, "password", "secret123",
                                "phone", "010-55555555", "cellphone", "13900000009",
                                "email", "sort-user@example.com", "address", "演示地址 8 号"))))
                .andExpect(status().isOk())
                .andReturn();
        String userId = data(res).path("user").path("id").asText();
        createdUserIds.add(userId);
        touchedUserIds.add(userId);
        return "Bearer " + data(res).path("token").asText();
    }

    private void save(String auth, String bookId, int rating, String content) throws Exception {
        mvc.perform(post("/api/books/" + bookId + "/reviews")
                        .header("Authorization", auth)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("rating", rating, "content", content))))
                .andExpect(status().isOk());
    }

    /** 价格从低到高：首本必须就是全场最低价（demo 数据《小王子》32.0）。 */
    @Test
    void priceAscStartsWithGlobalCheapestAndIsAscending() throws Exception {
        MvcResult res = mvc.perform(get("/api/books").param("sort", "priceAsc").param("size", "12"))
                .andExpect(status().isOk()).andReturn();
        List<JsonNode> rows = items(res);
        assertEquals(12, rows.size());
        assertEquals(12, total(res));
        assertEquals("小王子", rows.get(0).path("name").asText());
        assertEquals(32.0, rows.get(0).path("price").asDouble(), 0.0001);
        for (int i = 1; i < rows.size(); i++) {
            assertTrue(rows.get(i - 1).path("price").asDouble() <= rows.get(i).path("price").asDouble(),
                    "价格必须非递减：" + rows.get(i - 1).path("name").asText() + " → " + rows.get(i).path("name").asText());
        }
    }

    /** 价格从高到低：首本是全场最高价（《深入理解计算机系统》89.0）。 */
    @Test
    void priceDescStartsWithGlobalHighestAndIsDescending() throws Exception {
        List<JsonNode> rows = books(get("/api/books").param("sort", "priceDesc").param("size", "12"));
        assertEquals(12, rows.size());
        assertEquals("深入理解计算机系统", rows.get(0).path("name").asText());
        assertEquals(89.0, rows.get(0).path("price").asDouble(), 0.0001);
        for (int i = 1; i < rows.size(); i++) {
            assertTrue(rows.get(i - 1).path("price").asDouble() >= rows.get(i).path("price").asDouble());
        }
    }

    /** 打 5 星后该书 ratingDesc 排第一；再给另一本 4 星，高分仍在前，无评价全在最后。 */
    @Test
    void ratingDescPutsReviewedFirstHighScoreFirstAndUnratedLast() throws Exception {
        String demo = demoLogin();
        save(demo, "demo-book-07", 5, "五星：写给大人的童话");

        List<JsonNode> oneRated = books(get("/api/books").param("sort", "ratingDesc").param("size", "12"));
        assertEquals("demo-book-07", oneRated.get(0).path("id").asText(), "唯一 5 星评价的书必须排第一");
        assertEquals(5.0, oneRated.get(0).path("averageRating").asDouble(), 0.0001);
        assertEquals(1, oneRated.get(0).path("reviewCount").asInt());

        save(demo, "demo-book-11", 4, "四星：创业思考");
        List<JsonNode> rows = books(get("/api/books").param("sort", "ratingDesc").param("size", "12"));
        assertEquals(12, rows.size());
        assertEquals(List.of("demo-book-07", "demo-book-11"), ids(rows).subList(0, 2));
        assertEquals(5.0, rows.get(0).path("averageRating").asDouble(), 0.0001);
        assertEquals(4.0, rows.get(1).path("averageRating").asDouble(), 0.0001);
        for (int i = 2; i < rows.size(); i++) {
            assertTrue(rows.get(i).path("averageRating").isNull(), "无评价图书必须排在有评价之后并保持 null");
            assertEquals(0, rows.get(i).path("reviewCount").asInt());
        }
    }

    /** 评价条数多→少：真实 3 / 2 / 1 条，其余 0 条在后，且平均分为真实汇总。 */
    @Test
    void reviewCountDescOrdersByRealCount() throws Exception {
        String demo = demoLogin();
        String bob = registerUser();
        String carol = registerUser();
        save(demo, "demo-book-03", 5, "算法经典");
        save(bob, "demo-book-03", 4, "值得细读");
        save(carol, "demo-book-03", 3, "有些章节偏难");
        save(demo, "demo-book-05", 5, "很好看");
        save(bob, "demo-book-05", 4, "视角独特");
        save(demo, "demo-book-08", 3, "实操性强");

        List<JsonNode> rows = books(get("/api/books").param("sort", "reviewCountDesc").param("size", "12"));
        assertEquals(12, rows.size());
        assertEquals(List.of("demo-book-03", "demo-book-05", "demo-book-08"), ids(rows).subList(0, 3));
        assertEquals(3, rows.get(0).path("reviewCount").asInt());
        assertEquals(4.0, rows.get(0).path("averageRating").asDouble(), 0.0001);
        assertEquals(2, rows.get(1).path("reviewCount").asInt());
        assertEquals(1, rows.get(2).path("reviewCount").asInt());
        for (int i = 3; i < rows.size(); i++) {
            assertEquals(0, rows.get(i).path("reviewCount").asInt());
            assertTrue(rows.get(i).path("averageRating").isNull());
        }
    }

    /** 仅看有货：只留 stock>0，0（三体）与 NULL（穷查理宝典）都排除，total 同步正确。 */
    @Test
    void inStockOnlyKeepsOnlyPositiveStock() throws Exception {
        MvcResult res = mvc.perform(get("/api/books").param("inStockOnly", "true").param("size", "12"))
                .andExpect(status().isOk()).andReturn();
        List<JsonNode> rows = items(res);
        assertEquals(10, rows.size());
        assertEquals(10, total(res));
        for (JsonNode row : rows) {
            assertFalse(row.path("stock").isNull(), row.path("name").asText() + " 库存未知不应出现在结果里");
            assertTrue(row.path("stock").asInt() > 0, row.path("name").asText() + " 缺货不应出现在结果里");
        }
        assertFalse(ids(rows).contains("demo-book-06"));
        assertFalse(ids(rows).contains("demo-book-10"));
    }

    /** 价格区间含边界：58.0 与 68.0 都要在结果里，并可与排序任意组合。 */
    @Test
    void priceRangeIncludesBothBoundsAndCombinesWithSort() throws Exception {
        MvcResult res = mvc.perform(get("/api/books")
                        .param("minPrice", "58").param("maxPrice", "68").param("size", "12"))
                .andExpect(status().isOk()).andReturn();
        List<JsonNode> rows = items(res);
        assertEquals(2, rows.size());
        assertEquals(2, total(res));
        assertEquals(Set.of("demo-book-03", "demo-book-06"), new HashSet<>(ids(rows)));
        assertTrue(prices(rows).contains(58.0), "下边界 58.0 应包含");
        assertTrue(prices(rows).contains(68.0), "上边界 68.0 应包含");

        List<JsonNode> sorted = books(get("/api/books").param("minPrice", "58")
                .param("maxPrice", "68").param("sort", "priceAsc").param("size", "12"));
        assertEquals(List.of(58.0, 68.0), prices(sorted));
    }

    /** 非法 sort、负价格、min>max 都是 400 人话报错，不静默忽略也不 500。 */
    @Test
    void invalidSortAndBadPriceRangeReturnHuman400() throws Exception {
        MvcResult badSort = mvc.perform(get("/api/books").param("sort", "cheapest"))
                .andExpect(status().isBadRequest()).andReturn();
        assertTrue(message(badSort).contains("可选值"));
        assertTrue(message(badSort).contains("sort"));

        MvcResult inverted = mvc.perform(get("/api/books")
                        .param("minPrice", "80").param("maxPrice", "20"))
                .andExpect(status().isBadRequest()).andReturn();
        assertTrue(message(inverted).contains("最低价不能高于最高价"), message(inverted));

        MvcResult negative = mvc.perform(get("/api/books").param("minPrice", "-1"))
                .andExpect(status().isBadRequest()).andReturn();
        assertTrue(message(negative).contains("价格区间"), message(negative));
    }

    /** sort 与 categoryId / q / 仅看有货 / 价格区间任意组合。 */
    @Test
    void sortCombinesWithCategoryKeywordAndOtherFilters() throws Exception {
        List<JsonNode> tech = books(get("/api/books").param("sort", "priceAsc")
                .param("categoryId", "demo-cat-tech").param("size", "12"));
        assertEquals(5, tech.size());
        assertEquals(List.of(58.0, 69.0, 76.5, 79.0, 89.0), prices(tech));

        MvcResult keyword = mvc.perform(get("/api/books").param("sort", "ratingDesc")
                        .param("q", "深入理解计算机系统").param("inStockOnly", "true")
                        .param("minPrice", "50").param("maxPrice", "90").param("size", "12"))
                .andExpect(status().isOk()).andReturn();
        assertEquals(1, items(keyword).size());
        assertEquals(1, total(keyword));
        assertEquals("demo-book-01", items(keyword).get(0).path("id").asText());
        assertEquals(12, items(keyword).get(0).path("stock").asInt());

        // 《三体》缺货，叠加「仅看有货」后应为空结果，total=0。
        MvcResult none = mvc.perform(get("/api/books").param("sort", "priceDesc")
                        .param("q", "三体").param("inStockOnly", "true").param("size", "12"))
                .andExpect(status().isOk()).andReturn();
        assertTrue(items(none).isEmpty());
        assertEquals(0, total(none));
    }

    /** 先排序再分页：第 1/2/3 页不重不漏，且与整页顺序完全一致，total 每页都是 12。 */
    @Test
    void paginationIsStableAcrossPagesForPriceSort() throws Exception {
        List<String> all = ids(books(get("/api/books").param("sort", "priceAsc").param("size", "12")));
        assertEquals(12, all.size());
        List<String> paged = new ArrayList<>();
        for (int p = 1; p <= 3; p++) {
            MvcResult res = mvc.perform(get("/api/books").param("sort", "priceAsc")
                            .param("page", String.valueOf(p)).param("size", "5"))
                    .andExpect(status().isOk()).andReturn();
            assertEquals(12, total(res));
            paged.addAll(ids(items(res)));
        }
        assertEquals(all, paged, "分页顺序必须与整页排序一致");
        assertEquals(12, new HashSet<>(paged).size(), "不得重复");
    }

    /** 评分排序 + 仅看有货 + 价格区间下分页同样稳定（无评价图书被书名/id 稳定兜底）。 */
    @Test
    void paginationIsStableWithRatingSortAndFilters() throws Exception {
        String demo = demoLogin();
        save(demo, "demo-book-07", 5, "五星推荐");

        List<String> all = ids(books(get("/api/books").param("sort", "ratingDesc")
                .param("inStockOnly", "true").param("maxPrice", "80").param("size", "12")));
        assertFalse(all.isEmpty());
        assertEquals("demo-book-07", all.get(0));
        assertTrue(all.size() > 4, "需要跨页才能验证稳定性");

        List<String> paged = new ArrayList<>();
        int pages = (all.size() + 3) / 4;
        for (int p = 1; p <= pages; p++) {
            MvcResult res = mvc.perform(get("/api/books").param("sort", "ratingDesc")
                            .param("inStockOnly", "true").param("maxPrice", "80")
                            .param("page", String.valueOf(p)).param("size", "4"))
                    .andExpect(status().isOk()).andReturn();
            assertEquals(all.size(), total(res));
            paged.addAll(ids(items(res)));
        }
        assertEquals(all, paged);
        assertEquals(all.size(), new HashSet<>(paged).size());
    }

    /** 不传新参数时与旧版完全一致：书名升序，分页与 total 不变。 */
    @Test
    void defaultParamsKeepOldNameOrder() throws Exception {
        MvcResult legacy = mvc.perform(get("/api/books").param("page", "1").param("size", "9"))
                .andExpect(status().isOk()).andReturn();
        assertEquals(9, items(legacy).size());
        assertEquals(12, total(legacy));
        assertEquals(ids(books(get("/api/books").param("sort", "name").param("size", "9"))),
                ids(items(legacy)));
    }
}
