package com.bookstore;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.bookstore.common.BusinessException;
import com.bookstore.domain.AdminAuditLogEntity;
import com.bookstore.domain.BookEntity;
import com.bookstore.domain.CategoryEntity;
import com.bookstore.repository.AdminAuditLogRepository;
import com.bookstore.repository.AuthSessionRepository;
import com.bookstore.repository.BookRepository;
import com.bookstore.repository.CategoryRepository;
import com.bookstore.repository.UserRepository;
import com.bookstore.service.CatalogService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.HashMap;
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

/**
 * 分类图书数聚合 + 安全删除空分类：真实 H2 + MockMvc。
 * 演示种子固定 4 分类、12 本全有分类：计算机与AI 5、文学小说 3、生活成长 2、商业财经 2（合计 12）。
 * 新增分类用唯一名，不修改任何演示分类/图书行；测试行、测试审计与测试用户均在 @AfterEach 清理。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
class CategoryAdminApiTest {
    private static final String ADMIN_URL = "/api/admin/categories";

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper mapper;
    @Autowired private BookRepository bookRepository;
    @Autowired private CategoryRepository categoryRepository;
    @Autowired private AdminAuditLogRepository auditRepository;
    @Autowired private AuthSessionRepository sessionRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private CatalogService catalogService;

    private final List<String> createdCategoryIds = new ArrayList<>();
    private final List<String> createdBookIds = new ArrayList<>();
    private final List<String> createdUserIds = new ArrayList<>();

    @AfterEach
    void tearDown() {
        // 先删测试图书解除 category_id 外键引用，再删测试分类，最后按分类 id 清理测试审计。
        for (String id : createdBookIds) {
            bookRepository.findById(id).ifPresent(bookRepository::delete);
        }
        for (String id : createdCategoryIds) {
            categoryRepository.findById(id).ifPresent(categoryRepository::delete);
        }
        auditRepository.findAll().stream()
                .filter(row -> row.getTargetId() != null && createdCategoryIds.contains(row.getTargetId()))
                .forEach(auditRepository::delete);
        sessionRepository.findAll().stream()
                .filter(s -> createdUserIds.contains(s.getUserId()))
                .forEach(sessionRepository::delete);
        createdUserIds.forEach(id -> userRepository.findById(id).ifPresent(userRepository::delete));
        createdBookIds.clear();
        createdCategoryIds.clear();
        createdUserIds.clear();
    }

    private JsonNode data(MvcResult result) throws Exception {
        return mapper.readTree(result.getResponse().getContentAsString()).path("data");
    }

    private String adminAuth() throws Exception {
        MvcResult res = mvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "username", "demo", "password", "demo123456"))))
                .andExpect(status().isOk()).andReturn();
        return "Bearer " + data(res).path("token").asText();
    }

    private String registerNonAdmin() throws Exception {
        String username = "cat-user-" + UUID.randomUUID().toString().substring(0, 8);
        MvcResult res = mvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "username", username, "password", "secret123",
                                "phone", "010-66667777", "cellphone", "13900000666",
                                "email", "cat-user@example.com", "address", "分类测试地址 6 号"))))
                .andExpect(status().isOk()).andReturn();
        createdUserIds.add(data(res).path("user").path("id").asText());
        return "Bearer " + data(res).path("token").asText();
    }

    private JsonNode createCategoryViaApi(String admin, String name) throws Exception {
        MvcResult res = mvc.perform(post(ADMIN_URL)
                        .header("Authorization", admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "name", name, "description", "分类删除测试描述"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.bookCount").value(0))
                .andReturn();
        JsonNode category = data(res);
        createdCategoryIds.add(category.path("id").asText());
        return category;
    }

    private BookEntity createBook(String label, CategoryEntity category) {
        BookEntity book = new BookEntity();
        book.setId("cat-book-" + UUID.randomUUID().toString().substring(0, 16));
        book.setName(label + "-" + UUID.randomUUID().toString().substring(0, 8));
        book.setAuthor("分类测试作者");
        book.setPrice(39.9);
        book.setStock(5);
        book.setCategory(category);
        bookRepository.save(book);
        createdBookIds.add(book.getId());
        return book;
    }

    private Map<String, Long> countsById(JsonNode rows) {
        Map<String, Long> counts = new HashMap<>();
        for (JsonNode row : rows) {
            assertTrue(row.path("bookCount").isNumber(), "bookCount 必须为数值字段");
            counts.put(row.path("id").asText(), row.path("bookCount").asLong());
        }
        return counts;
    }

    private List<String> idsInOrder(JsonNode rows) {
        List<String> ids = new ArrayList<>();
        for (JsonNode row : rows) ids.add(row.path("id").asText());
        return ids;
    }

    private List<String> repositoryNameOrderIds() {
        return categoryRepository.findAllByOrderByNameAsc().stream()
                .map(CategoryEntity::getId).toList();
    }

    private long categorizedBookCount() {
        return bookRepository.findAll().stream().filter(b -> b.getCategory() != null).count();
    }

    private List<AdminAuditLogEntity> deleteAuditsFor(String categoryId) {
        return auditRepository.findAll().stream()
                .filter(row -> "CATEGORY_DELETE".equals(row.getAction()))
                .filter(row -> categoryId.equals(row.getTargetId()))
                .toList();
    }

    @Test
    void listCategoriesAggregatesSeedCountsAndUncategorizedBooksExcludedAndNewEmptyIsZero() throws Exception {
        // 演示种子：4 个分类，5 / 3 / 2 / 2 本，全部有分类，bookCount 之和 = 12。
        MvcResult publicRes = mvc.perform(get("/api/categories"))
                .andExpect(status().isOk()).andReturn();
        JsonNode publicRows = data(publicRes);
        assertEquals(4, publicRows.size());
        Map<String, Long> seedCounts = countsById(publicRows);
        assertEquals(5L, seedCounts.get("demo-cat-tech").longValue());
        assertEquals(3L, seedCounts.get("demo-cat-lit").longValue());
        assertEquals(2L, seedCounts.get("demo-cat-life").longValue());
        assertEquals(2L, seedCounts.get("demo-cat-biz").longValue());
        long seedSum = seedCounts.values().stream().mapToLong(Long::longValue).sum();
        assertEquals(12L, seedSum);
        assertEquals(categorizedBookCount(), seedSum, "聚合之和应等于有分类的真实图书数");
        assertEquals(repositoryNameOrderIds(), idsInOrder(publicRows), "仍按分类名升序");

        // 新增一本 category_id = NULL 的图书：不计入任何分类，也不生成「未分类」伪分类。
        createBook("未分类测试书", null);
        JsonNode withUncategorized = data(mvc.perform(get("/api/categories"))
                .andExpect(status().isOk()).andReturn());
        assertEquals(4, withUncategorized.size());
        assertFalse(idsInOrder(withUncategorized).contains("未分类"));
        for (JsonNode row : withUncategorized) {
            assertFalse("未分类".equals(row.path("name").asText()));
        }
        assertEquals(12L, countsById(withUncategorized).values().stream()
                .mapToLong(Long::longValue).sum());
        assertEquals(12L, bookRepository.findAll().stream().filter(b -> b.getCategory() != null).count(),
                "未分类书不计入有分类图书数");

        // 后台列表与公开列表同一口径；新建空分类 bookCount=0 并出现在按名排序列表中。
        String admin = adminAuth();
        JsonNode adminBefore = data(mvc.perform(get(ADMIN_URL).header("Authorization", admin))
                .andExpect(status().isOk()).andReturn());
        assertEquals(seedCounts, countsById(adminBefore));

        String uniqueName = "空分类聚合测试-" + UUID.randomUUID().toString().substring(0, 8);
        JsonNode created = createCategoryViaApi(admin, uniqueName);
        String newId = created.path("id").asText();

        JsonNode adminAfter = data(mvc.perform(get(ADMIN_URL).header("Authorization", admin))
                .andExpect(status().isOk()).andReturn());
        assertEquals(5, adminAfter.size());
        assertEquals(0L, countsById(adminAfter).get(newId).longValue());
        assertEquals(repositoryNameOrderIds(), idsInOrder(adminAfter));
    }

    @Test
    void deleteEmptyCategoryReturns200RemovesFromListAndWritesExactlyOneAudit() throws Exception {
        String admin = adminAuth();
        String name = "待删除空分类-" + UUID.randomUUID().toString().substring(0, 8);
        String id = createCategoryViaApi(admin, name).path("id").asText();

        long auditsBefore = auditRepository.count();
        mvc.perform(delete(ADMIN_URL + "/{id}", id).header("Authorization", admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.message").value("空分类已删除"))
                .andExpect(jsonPath("$.data.id").value(id))
                .andExpect(jsonPath("$.data.name").value(name))
                .andExpect(jsonPath("$.data.bookCount").value(0));

        assertFalse(categoryRepository.findById(id).isPresent());
        JsonNode remaining = data(mvc.perform(get(ADMIN_URL).header("Authorization", admin))
                .andExpect(status().isOk()).andReturn());
        assertFalse(idsInOrder(remaining).contains(id));

        List<AdminAuditLogEntity> deleteAudits = deleteAuditsFor(id);
        assertEquals(1, deleteAudits.size(), "一次成功删除恰好写 1 条 CATEGORY_DELETE 审计");
        assertEquals(auditsBefore + 1, auditRepository.count());
        AdminAuditLogEntity audit = deleteAudits.get(0);
        assertEquals("CATEGORY", audit.getTargetType());
        assertEquals("demo", audit.getAdminUsername());
        assertTrue(audit.getSummary().contains(name), audit.getSummary());
    }

    @Test
    void deleteCategoryWithBooksReturns409AndLeavesCategoryBooksAndAuditUntouched() throws Exception {
        String admin = adminAuth();
        String name = "有书不可删分类-" + UUID.randomUUID().toString().substring(0, 8);
        String id = createCategoryViaApi(admin, name).path("id").asText();
        CategoryEntity category = categoryRepository.findById(id).orElseThrow();
        String originalDescription = category.getDescription();
        BookEntity first = createBook("有书分类书一", category);
        BookEntity second = createBook("有书分类书二", category);

        // 列表聚合即时反映新增的两本书。
        JsonNode beforeList = data(mvc.perform(get(ADMIN_URL).header("Authorization", admin))
                .andExpect(status().isOk()).andReturn());
        assertEquals(2L, countsById(beforeList).get(id).longValue());

        long auditsBefore = auditRepository.count();
        mvc.perform(delete(ADMIN_URL + "/{id}", id).header("Authorization", admin))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value(409))
                .andExpect(jsonPath("$.message").value(containsString(name)))
                .andExpect(jsonPath("$.message").value(containsString("2 本")))
                .andExpect(jsonPath("$.message").value(containsString("移走")));

        // 分类与图书原样未变：图书仍在该分类下，绝不级联删除或置空 category_id，也不写审计。
        CategoryEntity afterCategory = categoryRepository.findById(id).orElseThrow();
        assertEquals(name, afterCategory.getName());
        assertEquals(originalDescription, afterCategory.getDescription());
        for (String bookId : List.of(first.getId(), second.getId())) {
            BookEntity afterBook = bookRepository.findById(bookId).orElseThrow();
            assertEquals(id, afterBook.getCategoryId());
        }
        assertEquals(2L, bookRepository.countByCategory_Id(id));

        JsonNode afterList = data(mvc.perform(get(ADMIN_URL).header("Authorization", admin))
                .andExpect(status().isOk()).andReturn());
        assertEquals(2L, countsById(afterList).get(id).longValue());
        assertTrue(deleteAuditsFor(id).isEmpty());
        assertEquals(auditsBefore, auditRepository.count(), "409 失败不写任何审计");
    }

    @Test
    void deleteMissingOrBlankIdReturns404WithoutAudit() throws Exception {
        String admin = adminAuth();
        String missingId = "missing-category-" + UUID.randomUUID().toString().substring(0, 8);
        long auditsBefore = auditRepository.count();

        mvc.perform(delete(ADMIN_URL + "/{id}", missingId).header("Authorization", admin))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("分类不存在"));

        // 服务层空白 id 直接按不存在处理（不发起 findById）。
        BusinessException blankError = assertThrows(BusinessException.class,
                () -> catalogService.deleteCategory("   "));
        assertEquals(404, blankError.getStatus());
        assertEquals("分类不存在", blankError.getMessage());

        assertTrue(deleteAuditsFor(missingId).isEmpty());
        assertEquals(auditsBefore, auditRepository.count());
    }

    @Test
    void deleteCategoryAnonymousGets401NonAdminGets403AndNothingDeletedOrAudited() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 12);
        CategoryEntity category = new CategoryEntity();
        category.setId("cat-empty-" + suffix);
        category.setName("鉴权空分类-" + suffix);
        category.setDescription("仅用于 401/403 验证");
        categoryRepository.save(category);
        createdCategoryIds.add(category.getId());

        long auditsBefore = auditRepository.count();
        String url = ADMIN_URL + "/" + category.getId();
        mvc.perform(delete(url)).andExpect(status().isUnauthorized());

        String user = registerNonAdmin();
        mvc.perform(delete(url).header("Authorization", user)).andExpect(status().isForbidden());

        assertTrue(categoryRepository.findById(category.getId()).isPresent());
        assertTrue(deleteAuditsFor(category.getId()).isEmpty());
        assertEquals(auditsBefore, auditRepository.count());
    }
}
