package com.bookstore;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.bookstore.domain.AdminAuditLogEntity;
import com.bookstore.domain.CategoryEntity;
import com.bookstore.repository.AdminAuditLogRepository;
import com.bookstore.repository.AuthSessionRepository;
import com.bookstore.repository.CategoryRepository;
import com.bookstore.repository.UserRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.HashMap;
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
 * 分类展示排序 sort_order 全链路集成测试（真实 H2 + MockMvc）：
 * 覆盖 sort_order+name 列表排序与 sortOrder 字段暴露、新建排末尾（max+1）、上移/下移交换与审计、
 * 首尾幂等（200 且不改顺序、不写审计）、坏 id 404、坏 direction 400、401/403 鉴权与全 0 历史数据规范化后上移生效。
 * 清理口径：自建分类按 id 删除；凡调用过移动接口的 id 记入 auditTargetIds 按目标清理审计；
 * 全 0 用例会把全表 sort_order 临时置 0，事先快照 originalSortOrders 并在 @AfterEach 原样恢复演示分类排序值。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
class CategoryReorderApiTest {
    private static final String ADMIN_URL = "/api/admin/categories";

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper mapper;
    @Autowired private CategoryRepository categoryRepository;
    @Autowired private AdminAuditLogRepository auditRepository;
    @Autowired private AuthSessionRepository sessionRepository;
    @Autowired private UserRepository userRepository;

    private final List<String> createdCategoryIds = new ArrayList<>();
    private final List<String> createdUserIds = new ArrayList<>();
    private final Set<String> auditTargetIds = new HashSet<>();
    private final Map<String, Integer> originalSortOrders = new HashMap<>();

    @AfterEach
    void tearDown() {
        // 先恢复被临时改动过的既有分类 sort_order（演示种子始终回到原值，不污染其它测试类）。
        for (Map.Entry<String, Integer> entry : originalSortOrders.entrySet()) {
            categoryRepository.findById(entry.getKey()).ifPresent(c -> {
                c.setSortOrder(entry.getValue());
                categoryRepository.save(c);
            });
        }
        originalSortOrders.clear();
        categoryRepository.flush();

        for (String id : createdCategoryIds) {
            categoryRepository.findById(id).ifPresent(categoryRepository::delete);
        }
        createdCategoryIds.clear();
        categoryRepository.flush();

        auditRepository.findAll().stream()
                .filter(row -> row.getTargetId() != null && auditTargetIds.contains(row.getTargetId()))
                .forEach(auditRepository::delete);
        auditTargetIds.clear();

        sessionRepository.findAll().stream()
                .filter(s -> createdUserIds.contains(s.getUserId()))
                .forEach(sessionRepository::delete);
        createdUserIds.forEach(id -> userRepository.findById(id).ifPresent(userRepository::delete));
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
        String username = "move-user-" + UUID.randomUUID().toString().substring(0, 8);
        MvcResult res = mvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "username", username, "password", "secret123",
                                "phone", "010-66668888", "cellphone", "13900000688",
                                "email", "move-user@example.com", "address", "排序测试地址 6 号"))))
                .andExpect(status().isOk()).andReturn();
        createdUserIds.add(data(res).path("user").path("id").asText());
        return "Bearer " + data(res).path("token").asText();
    }

    private JsonNode createCategoryViaApi(String admin, String name) throws Exception {
        MvcResult res = mvc.perform(post(ADMIN_URL)
                        .header("Authorization", admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "name", name, "description", "分类排序测试描述"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.bookCount").value(0))
                .andExpect(jsonPath("$.data.sortOrder").isNumber())
                .andReturn();
        JsonNode category = data(res);
        createdCategoryIds.add(category.path("id").asText());
        return category;
    }

    private CategoryEntity saveCategoryDirect(String name, int sortOrder) {
        CategoryEntity c = new CategoryEntity();
        c.setId("cat-sort-" + UUID.randomUUID().toString().substring(0, 16));
        c.setName(name);
        c.setDescription("直接造数验证 sort_order+name 排序");
        c.setSortOrder(sortOrder);
        categoryRepository.save(c);
        createdCategoryIds.add(c.getId());
        return c;
    }

    private JsonNode adminList(String admin) throws Exception {
        return data(mvc.perform(get(ADMIN_URL).header("Authorization", admin))
                .andExpect(status().isOk()).andReturn());
    }

    private JsonNode publicList() throws Exception {
        return data(mvc.perform(get("/api/categories"))
                .andExpect(status().isOk()).andReturn());
    }

    private List<String> idsInOrder(JsonNode rows) {
        List<String> ids = new ArrayList<>();
        for (JsonNode row : rows) ids.add(row.path("id").asText());
        return ids;
    }

    private List<String> relativeOrder(List<String> fullOrder, String... subsetIds) {
        Set<String> subset = Set.of(subsetIds);
        List<String> result = new ArrayList<>();
        for (String id : fullOrder) {
            if (subset.contains(id)) result.add(id);
        }
        return result;
    }

    private List<AdminAuditLogEntity> reorderAuditsFor(String categoryId) {
        return auditRepository.findAll().stream()
                .filter(row -> "CATEGORY_REORDER".equals(row.getAction()))
                .filter(row -> categoryId.equals(row.getTargetId()))
                .toList();
    }

    private void backupSortOrders() {
        for (CategoryEntity c : categoryRepository.findAll()) {
            originalSortOrders.putIfAbsent(c.getId(), c.getSortOrder());
        }
    }

    @Test
    void listOrdersBySortOrderThenNameAndReturnsSortOrderOnPublicAndAdmin() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        // sort_order 越小越靠前；同值 100020 时按 name 升序 SortTieA 在 SortTieB 之前。
        CategoryEntity b = saveCategoryDirect("SortTieB-" + suffix, 100020);
        CategoryEntity a = saveCategoryDirect("SortTieA-" + suffix, 100020);
        CategoryEntity low = saveCategoryDirect("SortLow-" + suffix, 100010);

        Map<String, Integer> expectedOrders = new HashMap<>();
        for (CategoryEntity c : categoryRepository.findAll()) {
            expectedOrders.put(c.getId(), c.getSortOrder());
        }
        List<String> expectedRepoIds = categoryRepository.findAllByOrderBySortOrderAscNameAsc().stream()
                .map(CategoryEntity::getId).toList();

        String admin = adminAuth();
        JsonNode adminRows = adminList(admin);
        JsonNode publicRows = publicList();
        assertEquals(expectedRepoIds, idsInOrder(adminRows), "后台列表按 sort_order ASC, name ASC");
        assertEquals(expectedRepoIds, idsInOrder(publicRows), "前台列表与后台列表同一顺序");
        for (JsonNode row : adminRows) {
            assertEquals(expectedOrders.get(row.path("id").asText()).intValue(), row.path("sortOrder").asInt());
        }
        for (JsonNode row : publicRows) {
            assertEquals(expectedOrders.get(row.path("id").asText()).intValue(), row.path("sortOrder").asInt());
        }

        assertEquals(List.of(low.getId(), a.getId(), b.getId()),
                relativeOrder(idsInOrder(adminRows), a.getId(), b.getId(), low.getId()));
    }

    @Test
    void createCategoryAppendsAtEndWithMaxPlusOneSortOrder() throws Exception {
        String admin = adminAuth();
        int maxBefore = categoryRepository.findAll().stream()
                .mapToInt(CategoryEntity::getSortOrder).max().orElse(0);

        String suffix = UUID.randomUUID().toString().substring(0, 8);
        JsonNode first = createCategoryViaApi(admin, "排序末尾甲-" + suffix);
        JsonNode second = createCategoryViaApi(admin, "排序末尾乙-" + suffix);
        int expectedFirstOrder = Math.max(0, maxBefore) + 1;
        assertEquals(expectedFirstOrder, first.path("sortOrder").asInt());
        assertEquals(expectedFirstOrder + 1, second.path("sortOrder").asInt());

        String id1 = first.path("id").asText();
        String id2 = second.path("id").asText();
        List<String> adminIds = idsInOrder(adminList(admin));
        List<String> publicIds = idsInOrder(publicList());
        assertEquals(List.of(id1, id2), adminIds.subList(adminIds.size() - 2, adminIds.size()),
                "连续新建的分类依次排在后台列表末尾");
        assertEquals(List.of(id1, id2), publicIds.subList(publicIds.size() - 2, publicIds.size()),
                "连续新建的分类同样排在前台列表末尾");
    }

    @Test
    void moveUpSwapsWithNeighborAndWritesExactlyOneReorderAudit() throws Exception {
        String admin = adminAuth();
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        String idA = createCategoryViaApi(admin, "上移甲-" + suffix).path("id").asText();
        String idB = createCategoryViaApi(admin, "上移乙-" + suffix).path("id").asText();
        String idC = createCategoryViaApi(admin, "上移丙-" + suffix).path("id").asText();
        auditTargetIds.add(idC);

        int orderBBefore = categoryRepository.findById(idB).orElseThrow().getSortOrder();
        int orderCBefore = categoryRepository.findById(idC).orElseThrow().getSortOrder();
        assertTrue(orderBBefore < orderCBefore);
        long auditsBefore = auditRepository.count();

        mvc.perform(post(ADMIN_URL + "/{id}/move", idC)
                        .header("Authorization", admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("direction", "up"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.message").value("分类已上移"))
                .andExpect(jsonPath("$.data.id").value(idC))
                .andExpect(jsonPath("$.data.sortOrder").value(orderBBefore));

        assertEquals(orderBBefore, categoryRepository.findById(idC).orElseThrow().getSortOrder(),
                "上移后取原相邻分类的 sort_order");
        assertEquals(orderCBefore, categoryRepository.findById(idB).orElseThrow().getSortOrder(),
                "原相邻分类取被移动分类的原 sort_order");
        assertEquals(List.of(idA, idC, idB),
                relativeOrder(idsInOrder(adminList(admin)), idA, idB, idC));
        assertEquals(List.of(idA, idC, idB),
                relativeOrder(idsInOrder(publicList()), idA, idB, idC), "前台列表同步反映交换后顺序");

        List<AdminAuditLogEntity> audits = reorderAuditsFor(idC);
        assertEquals(1, audits.size(), "一次真实上移恰好写 1 条 CATEGORY_REORDER 审计");
        assertEquals(auditsBefore + 1, auditRepository.count());
        AdminAuditLogEntity audit = audits.get(0);
        assertEquals("CATEGORY", audit.getTargetType());
        assertEquals("demo", audit.getAdminUsername());
        String catCName = categoryRepository.findById(idC).orElseThrow().getName();
        String catBName = categoryRepository.findById(idB).orElseThrow().getName();
        assertTrue(audit.getSummary().contains(catCName), audit.getSummary());
        assertTrue(audit.getSummary().contains(catBName), audit.getSummary());
        assertTrue(audit.getSummary().contains("上移"), audit.getSummary());
    }

    @Test
    void moveDownSwapsWithNeighborAndWritesExactlyOneReorderAudit() throws Exception {
        String admin = adminAuth();
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        String idA = createCategoryViaApi(admin, "下移甲-" + suffix).path("id").asText();
        String idB = createCategoryViaApi(admin, "下移乙-" + suffix).path("id").asText();
        String idC = createCategoryViaApi(admin, "下移丙-" + suffix).path("id").asText();
        auditTargetIds.add(idA);

        int orderABefore = categoryRepository.findById(idA).orElseThrow().getSortOrder();
        int orderBBefore = categoryRepository.findById(idB).orElseThrow().getSortOrder();
        long auditsBefore = auditRepository.count();

        mvc.perform(post(ADMIN_URL + "/{id}/move", idA)
                        .header("Authorization", admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("direction", "down"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.message").value("分类已下移"))
                .andExpect(jsonPath("$.data.id").value(idA))
                .andExpect(jsonPath("$.data.sortOrder").value(orderBBefore));

        assertEquals(orderBBefore, categoryRepository.findById(idA).orElseThrow().getSortOrder());
        assertEquals(orderABefore, categoryRepository.findById(idB).orElseThrow().getSortOrder());
        assertEquals(List.of(idB, idA, idC),
                relativeOrder(idsInOrder(adminList(admin)), idA, idB, idC));
        assertEquals(List.of(idB, idA, idC),
                relativeOrder(idsInOrder(publicList()), idA, idB, idC));

        List<AdminAuditLogEntity> audits = reorderAuditsFor(idA);
        assertEquals(1, audits.size(), "一次真实下移恰好写 1 条 CATEGORY_REORDER 审计");
        assertEquals(auditsBefore + 1, auditRepository.count());
        assertTrue(audits.get(0).getSummary().contains("下移"), audits.get(0).getSummary());
        assertTrue(audits.get(0).getSummary().contains("下移甲"), audits.get(0).getSummary());
        assertTrue(audits.get(0).getSummary().contains("下移乙"), audits.get(0).getSummary());
    }

    @Test
    void firstMoveUpAndLastMoveDownAreIdempotent200WithoutOrderChangeOrAudit() throws Exception {
        String admin = adminAuth();
        List<String> beforeIds = idsInOrder(adminList(admin));
        assertTrue(beforeIds.size() >= 2);
        String firstId = beforeIds.get(0);
        String lastId = beforeIds.get(beforeIds.size() - 1);
        auditTargetIds.add(firstId);
        auditTargetIds.add(lastId);
        long auditsBefore = auditRepository.count();

        mvc.perform(post(ADMIN_URL + "/{id}/move", firstId)
                        .header("Authorization", admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("direction", "up"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.id").value(firstId))
                .andExpect(jsonPath("$.data.name").isNotEmpty());

        mvc.perform(post(ADMIN_URL + "/{id}/move", lastId)
                        .header("Authorization", admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("direction", "down"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.id").value(lastId));

        assertEquals(beforeIds, idsInOrder(adminList(admin)), "首尾幂等移动后列表顺序不变");
        assertEquals(beforeIds, idsInOrder(publicList()), "公开列表顺序同样不变");
        assertTrue(categoryRepository.findById(firstId).isPresent());
        assertTrue(categoryRepository.findById(lastId).isPresent());
        assertTrue(reorderAuditsFor(firstId).isEmpty(), "首位再上移无实际变更不写审计");
        assertTrue(reorderAuditsFor(lastId).isEmpty(), "末位再下移无实际变更不写审计");
        assertEquals(auditsBefore, auditRepository.count(), "首尾幂等返回后审计表总数不变");
    }

    @Test
    void missingCategoryIdReturns404HumanMessageWithoutAudit() throws Exception {
        String admin = adminAuth();
        String missingId = "missing-move-cat-" + UUID.randomUUID().toString().substring(0, 8);
        long auditsBefore = auditRepository.count();

        mvc.perform(post(ADMIN_URL + "/{id}/move", missingId)
                        .header("Authorization", admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("direction", "up"))))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(404))
                .andExpect(jsonPath("$.message").value("分类不存在"));

        assertEquals(auditsBefore, auditRepository.count(), "404 不写审计");
    }

    @Test
    void badOrMissingDirectionReturns400HumanMessageWithoutOrderChangeOrAudit() throws Exception {
        String admin = adminAuth();
        String id = createCategoryViaApi(admin,
                "方向校验分类-" + UUID.randomUUID().toString().substring(0, 8)).path("id").asText();
        String url = ADMIN_URL + "/" + id + "/move";
        List<String> beforeIds = idsInOrder(adminList(admin));
        int sortBefore = categoryRepository.findById(id).orElseThrow().getSortOrder();
        long auditsBefore = auditRepository.count();

        for (String badBody : List.of(
                "{}",
                "{\"direction\":\"\"}",
                "{\"direction\":\"   \"}",
                "{\"direction\":\"left\"}",
                "{\"direction\":\"UP\"}")) {
            mvc.perform(post(url).header("Authorization", admin)
                            .contentType(MediaType.APPLICATION_JSON).content(badBody))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value(400))
                    .andExpect(jsonPath("$.message").isNotEmpty());
        }

        assertEquals(sortBefore, categoryRepository.findById(id).orElseThrow().getSortOrder());
        assertEquals(beforeIds, idsInOrder(adminList(admin)));
        assertEquals(auditsBefore, auditRepository.count(), "400 参数校验失败不写审计");
    }

    @Test
    void moveAnonymousGets401NonAdminGets403AndNothingChangedOrAudited() throws Exception {
        String admin = adminAuth();
        String name = "移动鉴权分类-" + UUID.randomUUID().toString().substring(0, 8);
        String id = createCategoryViaApi(admin, name).path("id").asText();
        String url = ADMIN_URL + "/" + id + "/move";
        String body = mapper.writeValueAsString(Map.of("direction", "up"));
        int sortBefore = categoryRepository.findById(id).orElseThrow().getSortOrder();
        long auditsBefore = auditRepository.count();

        mvc.perform(post(url).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnauthorized());

        String user = registerNonAdmin();
        mvc.perform(post(url).header("Authorization", user)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden());

        assertEquals(sortBefore, categoryRepository.findById(id).orElseThrow().getSortOrder());
        assertTrue(reorderAuditsFor(id).isEmpty());
        assertEquals(auditsBefore, auditRepository.count(), "401/403 不写审计");
    }

    @Test
    void allZeroLegacySortOrdersAreNormalizedBeforeSwapSoMoveUpTakesEffect() throws Exception {
        String admin = adminAuth();
        // 确保至少存在一个已知的自建分类；随后把全表 sort_order 临时置 0 模拟迁移后的历史数据。
        createCategoryViaApi(admin, "全零保底分类-" + UUID.randomUUID().toString().substring(0, 8));
        backupSortOrders();

        List<CategoryEntity> all = categoryRepository.findAll();
        for (CategoryEntity c : all) {
            c.setSortOrder(0);
        }
        categoryRepository.saveAll(all);
        categoryRepository.flush();

        List<String> beforeIds = idsInOrder(adminList(admin));
        assertEquals(all.size(), beforeIds.size(), "全 0 时仍完整返回全部分类（按 name 升序兜底）");
        String movedId = beforeIds.get(1);
        String neighborId = beforeIds.get(0);
        auditTargetIds.add(movedId);
        auditTargetIds.add(neighborId);
        long auditsBefore = auditRepository.count();

        // 全 0 历史数据下：若直接交换同值会无效果；先规范化为 1..n 再交换，原第 2 项上移到第 1 位并拿到 sort_order=1。
        mvc.perform(post(ADMIN_URL + "/{id}/move", movedId)
                        .header("Authorization", admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("direction", "up"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.id").value(movedId))
                .andExpect(jsonPath("$.data.sortOrder").value(1));

        List<String> afterIds = idsInOrder(adminList(admin));
        assertEquals(movedId, afterIds.get(0), "全 0 数据下上移必须真正改变展示顺序");
        assertEquals(neighborId, afterIds.get(1), "原首位与上移分类交换位置");
        assertEquals(beforeIds.subList(2, beforeIds.size()), afterIds.subList(2, afterIds.size()),
                "其它位置分类展示顺序保持原相对顺序");
        assertEquals(idsInOrder(publicList()), afterIds, "公开列表同样按规范化+交换后的顺序返回");

        List<CategoryEntity> afterAll = categoryRepository.findAll();
        Set<Integer> distinctValues = new HashSet<>();
        for (CategoryEntity c : afterAll) distinctValues.add(c.getSortOrder());
        assertEquals(afterAll.size(), distinctValues.size(), "规范化+交换后所有 sort_order 互不重复");
        for (int expected = 1; expected <= afterAll.size(); expected++) {
            assertTrue(distinctValues.contains(expected), "sort_order 应覆盖 1..n，缺 " + expected);
        }
        assertEquals(1, reorderAuditsFor(movedId).size(), "真实移动记 1 条 CATEGORY_REORDER 审计");
        assertEquals(auditsBefore + 1, auditRepository.count());
        assertTrue(reorderAuditsFor(neighborId).isEmpty(), "交换对象本身不额外记审计");
    }
}
