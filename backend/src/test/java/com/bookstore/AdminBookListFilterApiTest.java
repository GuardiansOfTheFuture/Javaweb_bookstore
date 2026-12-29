package com.bookstore;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.bookstore.domain.AdminAuditLogEntity;
import com.bookstore.domain.BookEntity;
import com.bookstore.domain.CategoryEntity;
import com.bookstore.repository.AdminAuditLogRepository;
import com.bookstore.repository.AuthSessionRepository;
import com.bookstore.repository.BookRepository;
import com.bookstore.repository.CategoryRepository;
import com.bookstore.repository.UserRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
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
 * 后台图书列表真分页 + categoryId/q/lowStock 筛选：真实 H2 + MockMvc。
 * 测试隔离：自建图书使用 UUID 唯一 id 与唯一书名并记录 id，@AfterEach 删除自建图书、
 * 临时注册用户及其会话；不修改演示种子图书与分类，只读列表不产生审计。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
class AdminBookListFilterApiTest {
    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper mapper;
    @Autowired private BookRepository bookRepository;
    @Autowired private CategoryRepository categoryRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private AuthSessionRepository sessionRepository;
    @Autowired private AdminAuditLogRepository auditRepository;

    private final List<String> createdBookIds = new ArrayList<>();
    private final List<String> createdUserIds = new ArrayList<>();
    private final Set<String> existingAuditIds = new HashSet<>();

    @BeforeEach
    void snapshotAudit() {
        existingAuditIds.clear();
        auditRepository.findAll().forEach(row -> existingAuditIds.add(row.getId()));
    }

    @AfterEach
    void tearDown() {
        for (String bookId : createdBookIds) {
            bookRepository.findById(bookId).ifPresent(bookRepository::delete);
        }
        createdBookIds.clear();
        sessionRepository.findAll().stream()
                .filter(s -> createdUserIds.contains(s.getUserId()))
                .forEach(sessionRepository::delete);
        createdUserIds.forEach(id -> userRepository.findById(id).ifPresent(userRepository::delete));
        createdUserIds.clear();
        auditRepository.findAll().stream()
                .filter(row -> !existingAuditIds.contains(row.getId()))
                .forEach(auditRepository::delete);
    }

    private JsonNode data(MvcResult result) throws Exception {
        return mapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8)).path("data");
    }

    private List<JsonNode> items(MvcResult result) throws Exception {
        List<JsonNode> rows = new ArrayList<>();
        data(result).path("items").forEach(rows::add);
        return rows;
    }

    private Set<String> ids(List<JsonNode> rows) {
        Set<String> ids = new HashSet<>();
        for (JsonNode row : rows) ids.add(row.path("id").asText());
        return ids;
    }

    private List<String> names(List<JsonNode> rows) {
        List<String> names = new ArrayList<>();
        for (JsonNode row : rows) names.add(row.path("name").asText());
        return names;
    }

    private String demoAuth() throws Exception {
        MvcResult res = mvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "username", "demo", "password", "demo123456"))))
                .andExpect(status().isOk()).andReturn();
        return "Bearer " + data(res).path("token").asText();
    }

    private String registerNonAdmin() throws Exception {
        String username = "bklist-user-" + UUID.randomUUID().toString().substring(0, 8);
        MvcResult res = mvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "username", username, "password", "secret123",
                                "phone", "010-66777777", "cellphone", "13900000077",
                                "email", "bklist-user@example.com", "address", "列表筛选测试地址"))))
                .andExpect(status().isOk()).andReturn();
        createdUserIds.add(data(res).path("user").path("id").asText());
        return "Bearer " + data(res).path("token").asText();
    }

    private BookEntity createBook(String name, String author, String categoryId,
                                  String description, Integer stock) {
        CategoryEntity category = categoryRepository.findById(categoryId).orElseThrow();
        BookEntity book = new BookEntity();
        book.setId("bklist-" + UUID.randomUUID().toString().replace("-", "").substring(0, 16));
        book.setName(name);
        book.setAuthor(author);
        book.setPrice(39.8);
        book.setCategory(category);
        book.setDescription(description);
        book.setImage("list-test.jpg");
        book.setStock(stock);
        bookRepository.save(book);
        createdBookIds.add(book.getId());
        return book;
    }

    private MvcResult adminGet(String auth, MockHttpServletRequestBuilder req) throws Exception {
        MockHttpServletRequestBuilder withAuth = req.header("Authorization", auth);
        return mvc.perform(withAuth).andExpect(status().isOk()).andReturn();
    }

    private List<AdminAuditLogEntity> newAudits() {
        List<AdminAuditLogEntity> list = new ArrayList<>();
        for (AdminAuditLogEntity row : auditRepository.findAll()) {
            if (!existingAuditIds.contains(row.getId())) list.add(row);
        }
        return list;
    }

    @Test
    void categoryFilterReturnsOnlySelectedCategoryAndBlankMeansAll() throws Exception {
        String admin = demoAuth();
        createBook("分类筛选甲" + UUID.randomUUID(), "作者甲", "demo-cat-lit", "普通简介", 12);
        createBook("分类筛选乙" + UUID.randomUUID(), "作者乙", "demo-cat-lit", "普通简介", 20);
        createBook("分类筛选丙" + UUID.randomUUID(), "作者丙", "demo-cat-tech", "普通简介", 30);

        MvcResult res = adminGet(admin, get("/api/admin/books")
                .param("categoryId", "demo-cat-lit").param("size", "50"));
        List<JsonNode> rows = items(res);
        assertEquals(bookRepository.countByCategory_Id("demo-cat-lit"),
                data(res).path("totalElements").asLong(), "分类筛选 total 必须等于该分类真实本数");
        assertEquals(rows.size(), data(res).path("totalElements").asInt(), "本数未超一页时 items 与 total 一致");
        for (JsonNode row : rows) {
            assertEquals("demo-cat-lit", row.path("categoryId").asText(), "只含所选分类的图书");
        }

        MvcResult blank = adminGet(admin, get("/api/admin/books")
                .param("categoryId", "   ").param("page", "1").param("size", "50"));
        assertEquals(bookRepository.count(), data(blank).path("totalElements").asLong(),
                "空白 categoryId 视为全部分类");
        assertTrue(newAudits().isEmpty(), "只读列表不写审计");
    }

    @Test
    void keywordMatchesTitleAuthorDescriptionAndNoHitReturnsEmpty() throws Exception {
        String admin = demoAuth();
        String token = "KwList" + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        BookEntity byTitle = createBook("书名命中" + token, "普通作者甲", "demo-cat-lit", "普通简介", 12);
        BookEntity byAuthor = createBook("作者测试书" + UUID.randomUUID().toString().substring(0, 8),
                "作者" + token, "demo-cat-tech", "普通简介", 20);
        BookEntity byDesc = createBook("简介测试书" + UUID.randomUUID().toString().substring(0, 8),
                "普通作者丙", "demo-cat-life", "包含简介" + token + "字样", 30);
        createBook("无关图书" + UUID.randomUUID(), "普通作者丁", "demo-cat-tech", "完全无关的简介", null);

        MvcResult hit = adminGet(admin, get("/api/admin/books").param("q", token).param("size", "20"));
        assertEquals(3, data(hit).path("totalElements").asInt(), "书名/作者/简介任一命中即返回");
        assertEquals(Set.of(byTitle.getId(), byAuthor.getId(), byDesc.getId()), ids(items(hit)));

        String noHit = "NoHitList" + UUID.randomUUID().toString().replace("-", "");
        MvcResult empty = adminGet(admin, get("/api/admin/books").param("q", noHit));
        assertEquals(0, data(empty).path("totalElements").asInt());
        assertEquals(0, data(empty).path("totalPages").asInt());
        assertTrue(items(empty).isEmpty());
        assertTrue(newAudits().isEmpty());
    }

    @Test
    void nonexistentCategoryReturns404HumanMessageWithoutAudit() throws Exception {
        String admin = demoAuth();
        long countBefore = auditRepository.count();
        MvcResult res = mvc.perform(get("/api/admin/books")
                        .param("categoryId", "no-such-list-cat-" + UUID.randomUUID())
                        .param("lowStock", "true")
                        .header("Authorization", admin))
                .andExpect(status().isNotFound()).andReturn();
        JsonNode body = mapper.readTree(res.getResponse().getContentAsString(StandardCharsets.UTF_8));
        assertEquals("分类不存在", body.path("message").asText());
        assertEquals(countBefore, auditRepository.count(), "404 不记审计");
        assertTrue(newAudits().isEmpty());
    }

    @Test
    void lowStockOnlyReturnsNonNullAtMostFiveAndExcludesNullStock() throws Exception {
        String admin = demoAuth();
        String token = "LowList" + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        BookEntity zero = createBook("低库存0-" + token, "库存作者", "demo-cat-lit", "测试", 0);
        BookEntity five = createBook("低库存5-" + token, "库存作者", "demo-cat-lit", "测试", 5);
        BookEntity six = createBook("高库存6-" + token, "库存作者", "demo-cat-lit", "测试", 6);
        BookEntity unknown = createBook("未知库存-" + token, "库存作者", "demo-cat-lit", "测试", null);

        MvcResult low = adminGet(admin, get("/api/admin/books")
                .param("lowStock", "true").param("q", token).param("size", "20"));
        List<JsonNode> rows = items(low);
        assertEquals(2, data(low).path("totalElements").asInt(), "低库存筛选 total 只计 stock<=5 的非 null 行");
        assertEquals(Set.of(zero.getId(), five.getId()), ids(rows));
        for (JsonNode row : rows) {
            assertFalse(row.path("stock").isNull(), "stock=null 不得出现在低库存结果里");
            assertTrue(row.path("stock").asInt() <= 5);
        }

        MvcResult all = adminGet(admin, get("/api/admin/books")
                .param("lowStock", "false").param("q", token).param("size", "20"));
        assertEquals(4, data(all).path("totalElements").asInt(), "lowStock=false 不过滤库存");
        assertEquals(Set.of(zero.getId(), five.getId(), six.getId(), unknown.getId()), ids(items(all)));
        assertTrue(newAudits().isEmpty());
    }

    @Test
    void combinedFiltersPaginateAccuratelyAndKeepPageSizeClamps() throws Exception {
        String admin = demoAuth();
        String token = "PgList" + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        Set<String> expectedIds = new HashSet<>();
        for (int i = 0; i < 7; i++) {
            BookEntity b = createBook("Pg" + i + "-" + token, "分页作者", "demo-cat-tech", "分页测试", 2);
            expectedIds.add(b.getId());
        }
        // 同分类同关键词但高库存，或低库存但其它分类：均不得混入筛选后的 total 与分页。
        createBook("PgHigh-" + token, "分页作者", "demo-cat-tech", "分页测试", 20);
        createBook("PgOtherCat-" + token, "分页作者", "demo-cat-lit", "分页测试", 2);

        List<String> pagedIds = new ArrayList<>();
        int[] expectedSizes = {3, 3, 1};
        for (int page = 1; page <= 3; page++) {
            MvcResult res = adminGet(admin, get("/api/admin/books")
                    .param("categoryId", "demo-cat-tech").param("q", token)
                    .param("lowStock", "true").param("page", String.valueOf(page)).param("size", "3"));
            JsonNode d = data(res);
            assertEquals(expectedSizes[page - 1], d.path("items").size());
            assertEquals(7, d.path("totalElements").asInt(), "每页 totalElements 都是筛选后的真实总数 7");
            assertEquals(3, d.path("totalPages").asInt());
            assertEquals(page, d.path("page").asInt());
            assertEquals(3, d.path("size").asInt());
            for (JsonNode row : d.path("items")) pagedIds.add(row.path("id").asText());
        }
        assertEquals(7, new HashSet<>(pagedIds).size(), "跨页不重复");
        assertEquals(expectedIds, new HashSet<>(pagedIds), "跨页合并恰好等于全部匹配图书，无遗漏");

        // 原 admin 分页同样走 CatalogService.listBooks：page>=1、size 1~50 钳制，默认 size=20。
        MvcResult clampHigh = adminGet(admin, get("/api/admin/books").param("page", "0").param("size", "100"));
        assertEquals(1, data(clampHigh).path("page").asInt());
        assertEquals(50, data(clampHigh).path("size").asInt());
        MvcResult clampLow = adminGet(admin, get("/api/admin/books").param("size", "0"));
        assertEquals(1, data(clampLow).path("size").asInt());
        MvcResult defaults = adminGet(admin, get("/api/admin/books"));
        assertEquals(1, data(defaults).path("page").asInt());
        assertEquals(20, data(defaults).path("size").asInt());
        assertTrue(newAudits().isEmpty());
    }

    @Test
    void frontDeskSearchWithDefaultsDoesNotFilterLowStock() throws Exception {
        String token = "PubLow" + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        String nameA = "Alpha" + token;
        String nameB = "Beta" + token;
        BookEntity beta = createBook(nameB, "公开作者", "demo-cat-tech", "测试", 10);
        BookEntity alpha = createBook(nameA, "公开作者", "demo-cat-tech", "测试", 0);

        MvcResult publicRes = mvc.perform(get("/api/books").param("q", token).param("size", "20"))
                .andExpect(status().isOk()).andReturn();
        assertEquals(2, data(publicRes).path("totalElements").asInt(),
                "前台 /api/books 默认口径不启用低库存筛选，stock=0 仍正常返回");
        assertEquals(Set.of(alpha.getId(), beta.getId()), ids(items(publicRes)));
        assertEquals(List.of(nameA, nameB), names(items(publicRes)), "前台默认仍按书名升序");
    }

    @Test
    void unauthenticatedAndNonAdminAreRejectedWithoutAudit() throws Exception {
        mvc.perform(get("/api/admin/books").param("lowStock", "true"))
                .andExpect(status().isUnauthorized());
        String user = registerNonAdmin();
        mvc.perform(get("/api/admin/books").param("categoryId", "demo-cat-lit").header("Authorization", user))
                .andExpect(status().isForbidden());
        assertTrue(newAudits().isEmpty(), "401/403 拒绝不写审计");
    }
}
