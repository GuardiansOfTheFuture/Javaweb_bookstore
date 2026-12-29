package com.bookstore;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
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
 * 分类图书数聚合 + 安全删除空分类 + 分类编辑（改名/改描述）：真实 H2 + MockMvc。
 * 演示种子固定 4 分类、12 本全有分类：计算机与AI 5、文学小说 3、生活成长 2、商业财经 2（合计 12）。
 * 新增与编辑分类一律使用 UUID 后缀唯一名（编辑对象均为本测试自建分类，绝不改演示种子分类名），
 * 不修改任何演示分类/图书行（排序断言统一对齐 findAllByOrderBySortOrderAscNameAsc 的展示顺序）；
 * 测试图书、测试分类、测试审计与测试用户均在 @AfterEach 按 id 清理。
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

    private List<String> repositoryDisplayOrderIds() {
        return categoryRepository.findAllByOrderBySortOrderAscNameAsc().stream()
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
        assertEquals(repositoryDisplayOrderIds(), idsInOrder(publicRows), "按 sort_order 升序、同值按名称升序");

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

        // 后台列表与公开列表同一口径；新建空分类 bookCount=0 并出现在展示顺序列表中。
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
        assertEquals(repositoryDisplayOrderIds(), idsInOrder(adminAfter));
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

    private List<AdminAuditLogEntity> updateAuditsFor(String categoryId) {
        return auditRepository.findAll().stream()
                .filter(row -> "CATEGORY_UPDATE".equals(row.getAction()))
                .filter(row -> categoryId.equals(row.getTargetId()))
                .toList();
    }

    /**
     * 改名 + 改描述成功：选用「有书分类」（自建分类 + 2 本测试书）验证返回 bookCount 为真实非 0 本数而非写死 0，
     * 并核对分类 id 与已关联图书 categoryId 均不变、列表按名升序、恰好 1 条 CATEGORY_UPDATE 审计。
     */
    @Test
    void updateCategoryRenamesAndUpdatesDescriptionWithRealBookCountAndOneAudit() throws Exception {
        String admin = adminAuth();
        String oldName = "编辑前分类-" + UUID.randomUUID().toString().substring(0, 8);
        String id = createCategoryViaApi(admin, oldName).path("id").asText();
        CategoryEntity category = categoryRepository.findById(id).orElseThrow();
        BookEntity first = createBook("编辑分类保留书一", category);
        BookEntity second = createBook("编辑分类保留书二", category);

        String newName = "编辑后分类-" + UUID.randomUUID().toString().substring(0, 8);
        String newDesc = "改名后的新描述 " + UUID.randomUUID().toString().substring(0, 6);
        long auditsBefore = auditRepository.count();

        mvc.perform(put(ADMIN_URL + "/{id}", id)
                        .header("Authorization", admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "name", "  " + newName + "  ",
                                "description", "  " + newDesc + "  "))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.message").value("分类已更新"))
                .andExpect(jsonPath("$.data.id").value(id))
                .andExpect(jsonPath("$.data.name").value(newName))
                .andExpect(jsonPath("$.data.description").value(newDesc))
                .andExpect(jsonPath("$.data.bookCount").value(2));

        CategoryEntity after = categoryRepository.findById(id).orElseThrow();
        assertEquals(id, after.getId(), "编辑不得改变分类 id");
        assertEquals(newName, after.getName());
        assertEquals(newDesc, after.getDescription());
        assertEquals(2L, bookRepository.countByCategory_Id(id), "真实本数应与编辑前一致");
        for (String bookId : List.of(first.getId(), second.getId())) {
            assertEquals(id, bookRepository.findById(bookId).orElseThrow().getCategoryId(),
                    "改名后图书仍关联原分类 id");
        }

        JsonNode list = data(mvc.perform(get(ADMIN_URL).header("Authorization", admin))
                .andExpect(status().isOk()).andReturn());
        Map<String, Long> counts = countsById(list);
        assertEquals(2L, counts.get(id).longValue(), "列表 bookCount 同样为真实本数");
        JsonNode editedRow = null;
        for (JsonNode row : list) {
            if (id.equals(row.path("id").asText())) editedRow = row;
        }
        assertEquals(newName, editedRow.path("name").asText());
        assertEquals(newDesc, editedRow.path("description").asText());
        assertEquals(repositoryDisplayOrderIds(), idsInOrder(list), "改名后仍按 sort_order+name 展示顺序");

        List<AdminAuditLogEntity> updateAudits = updateAuditsFor(id);
        assertEquals(1, updateAudits.size(), "一次成功编辑恰好写 1 条 CATEGORY_UPDATE 审计");
        assertEquals(auditsBefore + 1, auditRepository.count());
        AdminAuditLogEntity audit = updateAudits.get(0);
        assertEquals("CATEGORY", audit.getTargetType());
        assertEquals("demo", audit.getAdminUsername());
        assertTrue(audit.getSummary().contains(oldName), audit.getSummary());
        assertTrue(audit.getSummary().contains(newName), audit.getSummary());
        assertTrue(audit.getSummary().contains("→"), audit.getSummary());
    }

    @Test
    void updateCategoryDescriptionOnlyKeepsSameNameWithoutConflict() throws Exception {
        String admin = adminAuth();
        String name = "只改描述分类-" + UUID.randomUUID().toString().substring(0, 8);
        String id = createCategoryViaApi(admin, name).path("id").asText();
        String newDesc = "仅更新后的分类描述 " + UUID.randomUUID().toString().substring(0, 6);
        long auditsBefore = auditRepository.count();

        // 与自身同名（即使带首尾空格 trim 后同名）不算冲突，应正常保存新描述。
        mvc.perform(put(ADMIN_URL + "/{id}", id)
                        .header("Authorization", admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "name", " " + name + " ", "description", "  " + newDesc + "  "))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(id))
                .andExpect(jsonPath("$.data.name").value(name))
                .andExpect(jsonPath("$.data.description").value(newDesc))
                .andExpect(jsonPath("$.data.bookCount").value(0));

        CategoryEntity after = categoryRepository.findById(id).orElseThrow();
        assertEquals(name, after.getName());
        assertEquals(newDesc, after.getDescription());
        assertEquals(name, catalogService.listCategories().stream()
                .filter(c -> id.equals(c.id())).findFirst().orElseThrow().name());

        List<AdminAuditLogEntity> updateAudits = updateAuditsFor(id);
        assertEquals(1, updateAudits.size());
        assertEquals(auditsBefore + 1, auditRepository.count());
        assertTrue(updateAudits.get(0).getSummary().contains(name), updateAudits.get(0).getSummary());
        assertTrue(updateAudits.get(0).getSummary().contains("描述"), updateAudits.get(0).getSummary());
    }

    @Test
    void updateCategoryToOtherExistingNameReturns409LeavesUnchangedAndWritesNoAudit() throws Exception {
        String admin = adminAuth();
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        String nameA = "重名冲突甲-" + suffix;
        String nameB = "重名冲突乙-" + suffix;
        JsonNode createdA = createCategoryViaApi(admin, nameA);
        String idA = createdA.path("id").asText();
        createCategoryViaApi(admin, nameB);
        String originalDescA = createdA.path("description").asText();
        long auditsBefore = auditRepository.count();

        mvc.perform(put(ADMIN_URL + "/{id}", idA)
                        .header("Authorization", admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "name", "  " + nameB + "  ", "description", "不应落库的描述"))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value(409))
                .andExpect(jsonPath("$.message").value("该分类已存在"));

        CategoryEntity afterA = categoryRepository.findById(idA).orElseThrow();
        assertEquals(nameA, afterA.getName());
        assertEquals(originalDescA, afterA.getDescription());
        assertTrue(categoryRepository.findByName(nameB).isPresent());
        assertTrue(updateAuditsFor(idA).isEmpty(), "409 冲突不写 CATEGORY_UPDATE 审计");
        assertEquals(auditsBefore, auditRepository.count(), "409 失败不写任何审计");
    }

    @Test
    void updateMissingOrBlankIdReturns404WithoutAudit() throws Exception {
        String admin = adminAuth();
        String missingId = "missing-update-cat-" + UUID.randomUUID().toString().substring(0, 8);
        long auditsBefore = auditRepository.count();

        mvc.perform(put(ADMIN_URL + "/{id}", missingId)
                        .header("Authorization", admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "name", "不存在的新名-" + missingId, "description", "描述"))))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("分类不存在"));

        // 服务层空白 id 同样按 404 处理（不发起查询、不写审计）。
        BusinessException blankError = assertThrows(BusinessException.class,
                () -> catalogService.updateCategory("   ", "任意名", "描述"));
        assertEquals(404, blankError.getStatus());
        assertEquals("分类不存在", blankError.getMessage());

        assertTrue(updateAuditsFor(missingId).isEmpty());
        assertEquals(auditsBefore, auditRepository.count());
    }

    @Test
    void updateCategoryAnonymousGets401NonAdminGets403AndNothingChangedOrAudited() throws Exception {
        String admin = adminAuth();
        String name = "编辑鉴权分类-" + UUID.randomUUID().toString().substring(0, 8);
        String id = createCategoryViaApi(admin, name).path("id").asText();
        String url = ADMIN_URL + "/" + id;
        String body = mapper.writeValueAsString(Map.of("name", "越权改名不应生效", "description", "越权描述"));
        long auditsBefore = auditRepository.count();

        mvc.perform(put(url).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnauthorized());

        String user = registerNonAdmin();
        mvc.perform(put(url).header("Authorization", user)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden());

        CategoryEntity after = categoryRepository.findById(id).orElseThrow();
        assertEquals(name, after.getName());
        assertEquals("分类删除测试描述", after.getDescription());
        assertTrue(updateAuditsFor(id).isEmpty());
        assertEquals(auditsBefore, auditRepository.count(), "401/403 失败不写审计");
    }

    @Test
    void updateCategoryBlankNameReturns400ValidationMessageWithoutAudit() throws Exception {
        String admin = adminAuth();
        String name = "名称校验分类-" + UUID.randomUUID().toString().substring(0, 8);
        String id = createCategoryViaApi(admin, name).path("id").asText();
        String url = ADMIN_URL + "/" + id;
        long auditsBefore = auditRepository.count();

        for (String badName : List.of("", "   ")) {
            mvc.perform(put(url).header("Authorization", admin)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(mapper.writeValueAsString(Map.of(
                                    "name", badName, "description", "描述"))))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value(400))
                    .andExpect(jsonPath("$.message").value("请输入分类名称"));
        }

        CategoryEntity after = categoryRepository.findById(id).orElseThrow();
        assertEquals(name, after.getName());
        assertEquals("分类删除测试描述", after.getDescription());
        assertTrue(updateAuditsFor(id).isEmpty(), "400 校验失败不写审计");
        assertEquals(auditsBefore, auditRepository.count());
    }

    private List<AdminAuditLogEntity> mergeAuditsFor(String targetCategoryId) {
        return auditRepository.findAll().stream()
                .filter(row -> "CATEGORY_MERGE".equals(row.getAction()))
                .filter(row -> targetCategoryId.equals(row.getTargetId()))
                .toList();
    }

    private long mergeAuditCountForIds(String... ids) {
        List<String> idList = List.of(ids);
        return auditRepository.findAll().stream()
                .filter(row -> "CATEGORY_MERGE".equals(row.getAction()))
                .filter(row -> row.getTargetId() != null && idList.contains(row.getTargetId()))
                .count();
    }

    private void performMerge(String admin, String sourceId, String targetId, int expectedStatus,
                              String expectedMessage) throws Exception {
        var request = post(ADMIN_URL + "/{id}/merge", sourceId)
                .contentType(MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsString(Map.of("targetCategoryId", targetId)));
        if (admin != null) request.header("Authorization", admin);
        var result = mvc.perform(request).andExpect(status().is(expectedStatus));
        if (expectedMessage != null) {
            result.andExpect(jsonPath("$.message").value(expectedMessage));
        }
    }

    /**
     * 合并成功：源分类挂 2 本书、目标分类原有 1 本书（验证目标 bookCount 为合并后真实 3 而非写死值），
     * 合并后 movedCount=2、源分类删除、3 本书全部关联目标分类且总图书数不变，恰好 1 条 CATEGORY_MERGE 审计。
     */
    @Test
    void mergeCategoryWithBooksMovesAllToTargetDeletesSourceAndWritesOneAudit() throws Exception {
        String admin = adminAuth();
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        String sourceName = "合并源分类-" + suffix;
        String targetName = "合并目标分类-" + suffix;
        String sourceId = createCategoryViaApi(admin, sourceName).path("id").asText();
        String targetId = createCategoryViaApi(admin, targetName).path("id").asText();
        CategoryEntity sourceEntity = categoryRepository.findById(sourceId).orElseThrow();
        CategoryEntity targetEntity = categoryRepository.findById(targetId).orElseThrow();
        BookEntity first = createBook("合并迁移书一", sourceEntity);
        BookEntity second = createBook("合并迁移书二", sourceEntity);
        BookEntity existing = createBook("目标原有书", targetEntity);

        long totalBooksBefore = bookRepository.count();
        long auditsBefore = auditRepository.count();

        mvc.perform(post(ADMIN_URL + "/{id}/merge", sourceId)
                        .header("Authorization", admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("targetCategoryId", " " + targetId + " "))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.message").value("分类已合并"))
                .andExpect(jsonPath("$.data.sourceName").value(sourceName))
                .andExpect(jsonPath("$.data.targetCategory.id").value(targetId))
                .andExpect(jsonPath("$.data.targetCategory.name").value(targetName))
                .andExpect(jsonPath("$.data.targetCategory.bookCount").value(3))
                .andExpect(jsonPath("$.data.movedCount").value(2));

        assertFalse(categoryRepository.findById(sourceId).isPresent(), "合并后源分类行必须删除");
        assertEquals(totalBooksBefore, bookRepository.count(), "合并绝不删除图书");
        for (String bookId : List.of(first.getId(), second.getId(), existing.getId())) {
            BookEntity afterBook = bookRepository.findById(bookId).orElseThrow();
            assertEquals(targetId, afterBook.getCategoryId(), "全部图书关联目标分类且绝不置空");
        }
        assertEquals(0L, bookRepository.countByCategory_Id(sourceId));
        assertEquals(3L, bookRepository.countByCategory_Id(targetId));

        JsonNode list = data(mvc.perform(get(ADMIN_URL).header("Authorization", admin))
                .andExpect(status().isOk()).andReturn());
        assertFalse(idsInOrder(list).contains(sourceId), "分类列表不再包含源分类");
        assertTrue(idsInOrder(list).contains(targetId));
        assertEquals(3L, countsById(list).get(targetId).longValue(), "列表目标 bookCount 为合并后真实本数");

        List<AdminAuditLogEntity> mergeAudits = mergeAuditsFor(targetId);
        assertEquals(1, mergeAudits.size(), "一次成功合并恰好写 1 条 CATEGORY_MERGE 审计");
        assertEquals(auditsBefore + 1, auditRepository.count());
        AdminAuditLogEntity audit = mergeAudits.get(0);
        assertEquals("CATEGORY", audit.getTargetType());
        assertEquals("demo", audit.getAdminUsername());
        assertTrue(audit.getSummary().contains(sourceName), audit.getSummary());
        assertTrue(audit.getSummary().contains(targetName), audit.getSummary());
        assertTrue(audit.getSummary().contains("2 本"), audit.getSummary());

        JsonNode publicList = data(mvc.perform(get("/api/categories"))
                .andExpect(status().isOk()).andReturn());
        assertFalse(idsInOrder(publicList).contains(sourceId), "公开分类列表同样不再出现已合并源分类");
    }

    @Test
    void mergeEmptySourceCategorySucceedsWithMovedCountZeroAndDeletesSource() throws Exception {
        String admin = adminAuth();
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        String sourceName = "空源合并分类-" + suffix;
        String targetName = "空源合并目标-" + suffix;
        String sourceId = createCategoryViaApi(admin, sourceName).path("id").asText();
        String targetId = createCategoryViaApi(admin, targetName).path("id").asText();
        CategoryEntity targetEntity = categoryRepository.findById(targetId).orElseThrow();
        BookEntity targetBook = createBook("空源目标原有书", targetEntity);

        long auditsBefore = auditRepository.count();
        mvc.perform(post(ADMIN_URL + "/{id}/merge", sourceId)
                        .header("Authorization", admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("targetCategoryId", targetId))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.sourceName").value(sourceName))
                .andExpect(jsonPath("$.data.targetCategory.id").value(targetId))
                .andExpect(jsonPath("$.data.targetCategory.bookCount").value(1))
                .andExpect(jsonPath("$.data.movedCount").value(0));

        assertFalse(categoryRepository.findById(sourceId).isPresent());
        assertEquals(targetId, bookRepository.findById(targetBook.getId()).orElseThrow().getCategoryId());
        List<AdminAuditLogEntity> mergeAudits = mergeAuditsFor(targetId);
        assertEquals(1, mergeAudits.size());
        assertEquals(auditsBefore + 1, auditRepository.count());
        assertTrue(mergeAudits.get(0).getSummary().contains(sourceName));
        assertTrue(mergeAudits.get(0).getSummary().contains(targetName));
        assertTrue(mergeAudits.get(0).getSummary().contains("0 本"));
    }

    @Test
    void mergeCategoryToItselfReturns400LeavesCategoryAndBooksUnchangedWithoutAudit() throws Exception {
        String admin = adminAuth();
        String name = "不可自并分类-" + UUID.randomUUID().toString().substring(0, 8);
        String id = createCategoryViaApi(admin, name).path("id").asText();
        CategoryEntity entity = categoryRepository.findById(id).orElseThrow();
        BookEntity first = createBook("自并保留书一", entity);
        BookEntity second = createBook("自并保留书二", entity);

        long auditsBefore = auditRepository.count();
        performMerge(admin, id, id, 400, "不能合并到自身，请选择其他目标分类");
        performMerge(admin, id, "  " + id + "  ", 400, "不能合并到自身，请选择其他目标分类");

        assertTrue(categoryRepository.findById(id).isPresent());
        assertEquals(name, categoryRepository.findById(id).orElseThrow().getName());
        assertEquals(id, bookRepository.findById(first.getId()).orElseThrow().getCategoryId());
        assertEquals(id, bookRepository.findById(second.getId()).orElseThrow().getCategoryId());
        assertEquals(2L, bookRepository.countByCategory_Id(id));
        assertEquals(0L, mergeAuditCountForIds(id), "400 自并失败不写 CATEGORY_MERGE 审计");
        assertEquals(auditsBefore, auditRepository.count(), "400 自并失败不写任何审计");
    }

    @Test
    void mergeCategoryBlankTargetRequestReturns400ValidationWithoutAudit() throws Exception {
        String admin = adminAuth();
        String name = "目标校验源分类-" + UUID.randomUUID().toString().substring(0, 8);
        String sourceId = createCategoryViaApi(admin, name).path("id").asText();
        CategoryEntity sourceEntity = categoryRepository.findById(sourceId).orElseThrow();
        BookEntity book = createBook("目标校验保留书", sourceEntity);
        String url = ADMIN_URL + "/" + sourceId + "/merge";
        long auditsBefore = auditRepository.count();

        for (String badTarget : List.of("", "   ")) {
            mvc.perform(post(url).header("Authorization", admin)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(mapper.writeValueAsString(Map.of("targetCategoryId", badTarget))))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value(400))
                    .andExpect(jsonPath("$.message").value("请选择目标分类"));
        }
        mvc.perform(post(url).header("Authorization", admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400));

        assertTrue(categoryRepository.findById(sourceId).isPresent());
        assertEquals(sourceId, bookRepository.findById(book.getId()).orElseThrow().getCategoryId());
        assertEquals(0L, mergeAuditCountForIds(sourceId));
        assertEquals(auditsBefore, auditRepository.count(), "参数校验失败不写审计");
    }

    @Test
    void mergeMissingOrBlankSourceOrTargetReturns404LeavesSourceAndBooksUnchangedWithoutAudit() throws Exception {
        String admin = adminAuth();
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        String sourceName = "404源分类-" + suffix;
        String targetName = "404目标分类-" + suffix;
        String sourceId = createCategoryViaApi(admin, sourceName).path("id").asText();
        String targetId = createCategoryViaApi(admin, targetName).path("id").asText();
        CategoryEntity sourceEntity = categoryRepository.findById(sourceId).orElseThrow();
        BookEntity book = createBook("404保留书", sourceEntity);
        String missingSourceId = "missing-merge-src-" + suffix;
        String missingTargetId = "missing-merge-tgt-" + suffix;

        long auditsBefore = auditRepository.count();
        performMerge(admin, missingSourceId, targetId, 404, "分类不存在");
        performMerge(admin, sourceId, missingTargetId, 404, "目标分类不存在");

        // 服务层源/目标 id 空白同样按 404 人话处理，且不发起写操作。
        BusinessException blankSourceError = assertThrows(BusinessException.class,
                () -> catalogService.mergeCategory("   ", targetId));
        assertEquals(404, blankSourceError.getStatus());
        assertEquals("分类不存在", blankSourceError.getMessage());
        BusinessException blankTargetError = assertThrows(BusinessException.class,
                () -> catalogService.mergeCategory(sourceId, "   "));
        assertEquals(404, blankTargetError.getStatus());
        assertEquals("目标分类不存在", blankTargetError.getMessage());

        CategoryEntity afterSource = categoryRepository.findById(sourceId).orElseThrow();
        assertEquals(sourceName, afterSource.getName());
        assertEquals("分类删除测试描述", afterSource.getDescription());
        assertTrue(categoryRepository.findById(targetId).isPresent());
        assertEquals(sourceId, bookRepository.findById(book.getId()).orElseThrow().getCategoryId());
        assertEquals(1L, bookRepository.countByCategory_Id(sourceId));
        assertEquals(0L, mergeAuditCountForIds(sourceId, targetId, missingSourceId, missingTargetId));
        assertEquals(auditsBefore, auditRepository.count(), "404 失败不写任何审计");
    }

    @Test
    void mergeCategoryAnonymousGets401NonAdminGets403AndNothingMergedOrAudited() throws Exception {
        String admin = adminAuth();
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        String sourceId = createCategoryViaApi(admin, "合并鉴权源-" + suffix).path("id").asText();
        String targetId = createCategoryViaApi(admin, "合并鉴权目标-" + suffix).path("id").asText();
        CategoryEntity sourceEntity = categoryRepository.findById(sourceId).orElseThrow();
        BookEntity book = createBook("鉴权保留书", sourceEntity);

        String body = mapper.writeValueAsString(Map.of("targetCategoryId", targetId));
        long auditsBefore = auditRepository.count();
        mvc.perform(post(ADMIN_URL + "/{id}/merge", sourceId)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnauthorized());

        String user = registerNonAdmin();
        mvc.perform(post(ADMIN_URL + "/{id}/merge", sourceId)
                        .header("Authorization", user)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden());

        assertTrue(categoryRepository.findById(sourceId).isPresent());
        assertTrue(categoryRepository.findById(targetId).isPresent());
        assertEquals(sourceId, bookRepository.findById(book.getId()).orElseThrow().getCategoryId());
        assertEquals(0L, mergeAuditCountForIds(sourceId, targetId));
        assertEquals(auditsBefore, auditRepository.count(), "401/403 失败不写审计");
    }
}
