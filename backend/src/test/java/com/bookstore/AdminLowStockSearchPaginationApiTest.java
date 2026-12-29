package com.bookstore;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.bookstore.domain.BookEntity;
import com.bookstore.domain.CategoryEntity;
import com.bookstore.repository.AdminAuditLogRepository;
import com.bookstore.repository.AuthSessionRepository;
import com.bookstore.repository.BookRepository;
import com.bookstore.repository.CategoryRepository;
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
 * 后台低库存预警关键词搜索 + 服务端分页：真实 H2 + MockMvc 覆盖排序分页/超页空页、
 * page/size 越界与非数字 400、q 三字段（书名/作者/分类名）不区分大小写命中与 %_! 字面转义、
 * q 过长与 threshold 非法 400、统计卡全量口径不受 q/分页影响、未登录 401/非管理员 403、
 * DTO 字段集与只读不写审计。用例以唯一标记词隔离种子行，不依赖演示书条数。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
class AdminLowStockSearchPaginationApiTest {
    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper mapper;
    @Autowired private BookRepository bookRepository;
    @Autowired private CategoryRepository categoryRepository;
    @Autowired private AdminAuditLogRepository auditRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private AuthSessionRepository sessionRepository;

    private final List<String> seededBookIds = new ArrayList<>();
    private final List<String> seededCategoryIds = new ArrayList<>();
    private final List<String> createdUserIds = new ArrayList<>();

    @AfterEach
    void tearDown() {
        seededBookIds.forEach(id -> bookRepository.findById(id).ifPresent(bookRepository::delete));
        seededBookIds.clear();
        seededCategoryIds.forEach(id -> categoryRepository.findById(id).ifPresent(categoryRepository::delete));
        seededCategoryIds.clear();
        sessionRepository.findAll().stream()
                .filter(s -> createdUserIds.contains(s.getUserId()))
                .forEach(sessionRepository::delete);
        createdUserIds.forEach(id -> userRepository.findById(id).ifPresent(userRepository::delete));
        createdUserIds.clear();
    }

    private JsonNode data(MvcResult result) throws Exception {
        return mapper.readTree(result.getResponse().getContentAsString()).path("data");
    }

    private String loginAdmin() throws Exception {
        MvcResult res = mvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "username", "demo", "password", "demo123456"))))
                .andExpect(status().isOk()).andReturn();
        return "Bearer " + data(res).path("token").asText();
    }

    private String seedBook(String name, String author, Integer stock, CategoryEntity category) {
        BookEntity e = new BookEntity();
        e.setId(UUID.randomUUID().toString());
        e.setName(name);
        e.setAuthor(author);
        e.setPrice(10.0);
        e.setStock(stock);
        e.setCategory(category);
        bookRepository.save(e);
        seededBookIds.add(e.getId());
        return e.getId();
    }

    private CategoryEntity seedCategory(String name) {
        CategoryEntity c = new CategoryEntity();
        c.setId(UUID.randomUUID().toString());
        c.setName(name);
        c.setSortOrder(999);
        categoryRepository.save(c);
        seededCategoryIds.add(c.getId());
        return c;
    }

    private JsonNode lowStock(String admin, MockHttpServletRequestBuilder req) throws Exception {
        MvcResult res = mvc.perform(req.header("Authorization", admin))
                .andExpect(status().isOk()).andReturn();
        return data(res);
    }

    private static List<String> ids(JsonNode page) {
        List<String> out = new ArrayList<>();
        page.path("items").forEach(item -> out.add(item.path("id").asText()));
        return out;
    }

    private static String marker() {
        return "LsMark" + UUID.randomUUID().toString().substring(0, 6);
    }

    @Test
    void paginationKeepsStockNameSortAndReportsFilteredTotal() throws Exception {
        String admin = loginAdmin();
        String marker = marker();
        List<String> expected = new ArrayList<>();
        // 12 本同库存 2、书名编号倒着入库，列表应按 stock/name/id 升序（与旧全量一致）
        for (int i = 12; i >= 1; i--) {
            String id = seedBook(marker + String.format("-%02d", i), "作者", 2, null);
            expected.add(0, id);
        }
        JsonNode page1 = lowStock(admin, get("/api/admin/books/low-stock")
                .param("q", marker).param("page", "1").param("size", "10"));
        assertEquals(12, page1.path("filteredTotal").asLong());
        assertEquals(2, page1.path("totalPages").asInt());
        assertEquals(1, page1.path("page").asInt());
        assertEquals(10, page1.path("size").asInt());
        assertEquals(expected.subList(0, 10), ids(page1));
        JsonNode page2 = lowStock(admin, get("/api/admin/books/low-stock")
                .param("q", marker).param("page", "2").param("size", "10"));
        assertEquals(expected.subList(10, 12), ids(page2));
        assertEquals(2, page2.path("page").asInt());
    }

    @Test
    void pageBeyondRangeReturnsEmptyItemsWithRealFilteredTotal() throws Exception {
        String admin = loginAdmin();
        String marker = marker();
        seedBook(marker + "唯一", "作者", 1, null);
        JsonNode page = lowStock(admin, get("/api/admin/books/low-stock")
                .param("q", marker).param("page", "9").param("size", "10"));
        assertEquals(1, page.path("filteredTotal").asLong());
        assertEquals(1, page.path("totalPages").asInt());
        assertEquals(0, page.path("items").size());
    }

    @Test
    void invalidPageAndSizeReturn400() throws Exception {
        String admin = loginAdmin();
        for (String[] kv : List.of(
                new String[] {"page", "0"}, new String[] {"page", "abc"},
                new String[] {"size", "0"}, new String[] {"size", "101"},
                new String[] {"size", "1.5"})) {
            MvcResult res = mvc.perform(get("/api/admin/books/low-stock")
                            .param(kv[0], kv[1]).header("Authorization", admin))
                    .andExpect(status().isBadRequest()).andReturn();
            String message = mapper.readTree(res.getResponse().getContentAsString())
                    .path("message").asText();
            assertTrue(message.contains(kv[0].equals("page") ? "页码" : "每页条数"), message);
        }
    }

    @Test
    void keywordMatchesNameAuthorCategoryCaseInsensitively() throws Exception {
        String admin = loginAdmin();
        String marker = marker();
        String byName = seedBook(marker + "Alpha书", "普通作者", 1, null);
        String byAuthor = seedBook("普通书名" + marker, marker + "Beta作者", 1, null);
        CategoryEntity cat = seedCategory(marker + "Gamma分类");
        String byCategory = seedBook("另一本" + marker, "普通作者", 1, cat);
        // 高库存同标记书不进预警，q 也不应命中
        seedBook(marker + "Alpha高库存", "普通作者", 99, null);

        JsonNode name = lowStock(admin, get("/api/admin/books/low-stock")
                .param("q", (marker + "alpha").toLowerCase()));
        assertEquals(List.of(byName), ids(name));
        JsonNode author = lowStock(admin, get("/api/admin/books/low-stock")
                .param("q", (marker + "BETA").toLowerCase()));
        assertEquals(List.of(byAuthor), ids(author));
        JsonNode category = lowStock(admin, get("/api/admin/books/low-stock")
                .param("q", (marker + "gamma").toLowerCase()));
        assertEquals(List.of(byCategory), ids(category));
    }

    @Test
    void likeWildcardsAreEscapedLiterally() throws Exception {
        String admin = loginAdmin();
        String marker = marker();
        String literal = seedBook(marker + "100%_!特价", "作者", 1, null);
        String decoy = seedBook(marker + "100XY特价", "作者", 1, null);
        JsonNode hit = lowStock(admin, get("/api/admin/books/low-stock")
                .param("q", marker + "100%_!"));
        assertEquals(List.of(literal), ids(hit));
        JsonNode percent = lowStock(admin, get("/api/admin/books/low-stock")
                .param("q", "100%"));
        assertTrue(ids(percent).contains(literal));
        assertFalse(ids(percent).contains(decoy));
    }

    @Test
    void tooLongKeywordAndInvalidThresholdReturn400() throws Exception {
        String admin = loginAdmin();
        mvc.perform(get("/api/admin/books/low-stock")
                        .param("q", "x".repeat(101)).header("Authorization", admin))
                .andExpect(status().isBadRequest());
        for (String bad : List.of("abc", "-1", "101", "1.5")) {
            MvcResult res = mvc.perform(get("/api/admin/books/low-stock")
                            .param("threshold", bad).header("Authorization", admin))
                    .andExpect(status().isBadRequest()).andReturn();
            String message = mapper.readTree(res.getResponse().getContentAsString())
                    .path("message").asText();
            assertTrue(message.contains("阈值"), message);
        }
    }

    @Test
    void statsStayFullScopeRegardlessOfKeywordAndPage() throws Exception {
        String admin = loginAdmin();
        JsonNode baseline = lowStock(admin, get("/api/admin/books/low-stock"));
        String marker = marker();
        seedBook(marker + "缺货", "作者", 0, null);
        seedBook(marker + "低一", "作者", 1, null);
        seedBook(marker + "低二", "作者", 2, null);
        seedBook(marker + "未知", "作者", null, null);
        seedBook(marker + "高库存", "作者", 99, null);

        JsonNode page = lowStock(admin, get("/api/admin/books/low-stock")
                .param("q", marker).param("page", "1").param("size", "1"));
        assertEquals(3, page.path("filteredTotal").asLong());
        assertEquals(1, page.path("items").size());
        assertEquals(baseline.path("total").asInt() + 3, page.path("total").asInt());
        assertEquals(baseline.path("outOfStockCount").asInt() + 1,
                page.path("outOfStockCount").asInt());
        assertEquals(baseline.path("lowStockCount").asInt() + 2,
                page.path("lowStockCount").asInt());
        assertEquals(baseline.path("unknownCount").asInt() + 1,
                page.path("unknownCount").asInt());
        assertEquals(page.path("total").asInt(),
                page.path("outOfStockCount").asInt() + page.path("lowStockCount").asInt());
    }

    @Test
    void requiresAdmin() throws Exception {
        mvc.perform(get("/api/admin/books/low-stock"))
                .andExpect(status().isUnauthorized());
        String username = "ls-user-" + UUID.randomUUID().toString().substring(0, 8);
        MvcResult res = mvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "username", username, "password", "secret123",
                                "phone", "010-55555555", "cellphone", "13900000009",
                                "email", "ls-user@example.com", "address", "演示地址 9 号"))))
                .andExpect(status().isOk()).andReturn();
        createdUserIds.add(data(res).path("user").path("id").asText());
        String user = "Bearer " + data(res).path("token").asText();
        mvc.perform(get("/api/admin/books/low-stock").header("Authorization", user))
                .andExpect(status().isForbidden());
    }

    @Test
    void dtoFieldSetAndReadOnlyDoesNotWriteAudit() throws Exception {
        String admin = loginAdmin();
        long auditBefore = auditRepository.count();
        JsonNode page = lowStock(admin, get("/api/admin/books/low-stock")
                .param("page", "1").param("size", "2"));
        Set<String> fields = new HashSet<>();
        page.fieldNames().forEachRemaining(fields::add);
        assertEquals(Set.of("threshold", "total", "outOfStockCount", "lowStockCount",
                "unknownCount", "filteredTotal", "page", "size", "totalPages", "items"), fields);
        assertEquals(auditBefore, auditRepository.count());
    }
}
