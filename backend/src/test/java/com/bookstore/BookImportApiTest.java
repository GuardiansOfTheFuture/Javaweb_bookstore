package com.bookstore;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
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
import java.nio.charset.StandardCharsets;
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

/** 后台图书批量导入真实 H2 + MockMvc 集成测试：逐行校验、部分成功、dry-run、批内重名、请求级 400 与鉴权。 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
class BookImportApiTest {
    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper mapper;
    @Autowired private BookRepository bookRepository;
    @Autowired private CategoryRepository categoryRepository;
    @Autowired private AdminAuditLogRepository auditRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private AuthSessionRepository sessionRepository;

    private final Set<String> trackedBookIds = new HashSet<>();
    private final Set<String> createdUserIds = new HashSet<>();

    @AfterEach
    void tearDown() {
        // 清理本测试类产生的 BOOK_IMPORT 审计行（target_id 为 null，按 action 清理即可，无其它测试产生该动作）。
        auditRepository.findAll().stream()
                .filter(row -> "BOOK_IMPORT".equals(row.getAction()))
                .forEach(auditRepository::delete);
        trackedBookIds.forEach(id -> bookRepository.findById(id).ifPresent(bookRepository::delete));
        trackedBookIds.clear();
        sessionRepository.findAll().stream()
                .filter(s -> createdUserIds.contains(s.getUserId()))
                .forEach(sessionRepository::delete);
        createdUserIds.forEach(id -> userRepository.findById(id).ifPresent(userRepository::delete));
        createdUserIds.clear();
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

    private String registerNonAdmin() throws Exception {
        String username = "import-user-" + UUID.randomUUID().toString().substring(0, 8);
        MvcResult res = mvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "username", username, "password", "secret123",
                                "phone", "010-44444445", "cellphone", "13900000005",
                                "email", username + "@example.com", "address", "演示地址 9 号"))))
                .andExpect(status().isOk())
                .andReturn();
        createdUserIds.add(data(res).path("user").path("id").asText());
        return "Bearer " + data(res).path("token").asText();
    }

    private JsonNode data(MvcResult result) throws Exception {
        return mapper.readTree(result.getResponse().getContentAsString()).path("data");
    }

    private CategoryEntity anyCategory() {
        return categoryRepository.findById("demo-cat-tech")
                .orElseGet(() -> categoryRepository.findAll().get(0));
    }

    private Map<String, Object> row(String name, Object price, String categoryName) {
        Map<String, Object> m = new HashMap<>();
        m.put("name", name);
        m.put("author", "批量测试作者");
        m.put("price", price);
        if (categoryName != null) {
            m.put("categoryName", categoryName);
        }
        return m;
    }

    private MvcResult postImport(String token, Object body, int expectedStatus) throws Exception {
        var request = post("/api/admin/books/import")
                .contentType(MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsString(body));
        if (token != null) {
            request = request.header("Authorization", token);
        }
        MvcResult res = mvc.perform(request)
                .andExpect(status().is(expectedStatus))
                .andReturn();
        // 成功响应立即把返回的 bookId 纳入清理集合，后续断言失败也不留脏书。
        for (JsonNode item : data(res).path("results")) {
            String id = bookIdOf(item);
            if (id != null && !id.isBlank()) {
                trackedBookIds.add(id);
            }
        }
        return res;
    }

    private static String bookIdOf(JsonNode item) {
        JsonNode node = item.path("bookId");
        return node.isNull() || node.isMissingNode() ? null : node.asText();
    }

    private long importAuditCount() {
        return auditRepository.findAll().stream()
                .filter(row -> "BOOK_IMPORT".equals(row.getAction()))
                .count();
    }

    @Test
    void mixedBatchNonDryRunImportsGoodRowsAndSkipsBadRowsWithPerLineMessages() throws Exception {
        String admin = login("demo", "demo123456");
        CategoryEntity cat = anyCategory();
        String suffix = UUID.randomUUID().toString().substring(0, 6);
        String goodName1 = "批量好书甲" + suffix;
        String goodName2 = "批量好书乙" + suffix;
        String existingName = "库中已有重名" + suffix;
        String noCatName = "分类不存在书" + suffix;
        String badPriceName = "价格非法书" + suffix;
        String longName = "超".repeat(101);

        // 预置一本库中已有书，验证「书名与库中已有书重名」跳过。
        BookEntity existing = new BookEntity();
        existing.setId(UUID.randomUUID().toString());
        existing.setName(existingName);
        existing.setAuthor("原作者");
        existing.setPrice(30.0);
        existing.setCategory(cat);
        bookRepository.save(existing);
        trackedBookIds.add(existing.getId());

        List<Object> rows = new ArrayList<>();
        rows.add(row(goodName1, 39.5, cat.getName()));                  // 1 好行（categoryName + stock 缺省）
        rows.add(row(existingName, 20.0, cat.getName()));               // 2 库中重名
        rows.add(row(noCatName, 20.0, "不存在的分类" + suffix));          // 3 分类不存在
        rows.add(row(badPriceName, -5, cat.getName()));                 // 4 价格非法（<=0）
        Map<String, Object> good2 = row(goodName2, 58.0, null);         // 5 好行（categoryId + stock=9）
        good2.put("categoryId", cat.getId());
        good2.put("stock", 9);
        good2.put("description", "批量导入简介");
        good2.put("image", "batch-cover.jpg");
        rows.add(good2);
        rows.add(row(longName, 10.0, cat.getName()));                   // 6 书名超 100 字

        MvcResult res = postImport(admin, Map.of("dryRun", false, "books", rows), 200);
        JsonNode envelope = mapper.readTree(res.getResponse().getContentAsString());
        assertEquals(0, envelope.path("code").asInt());
        JsonNode data = envelope.path("data");
        assertFalse(data.path("dryRun").asBoolean());
        assertEquals(6, data.path("total").asInt());
        assertEquals(2, data.path("successCount").asInt());
        assertEquals(4, data.path("failureCount").asInt());

        JsonNode results = data.path("results");
        assertEquals(6, results.size());
        for (int i = 0; i < 6; i++) {
            assertEquals(i + 1, results.get(i).path("index").asInt(), "index 为 1 起行号且顺序与输入一致");
            assertTrue(results.get(i).path("message").asText().contains("第 " + (i + 1) + " 行"),
                    "每条 message 必须含行号");
        }
        assertTrue(results.get(0).path("success").asBoolean());
        assertNotNull(bookIdOf(results.get(0)));
        assertEquals(goodName1, results.get(0).path("name").asText());

        assertFalse(results.get(1).path("success").asBoolean());
        assertNull(bookIdOf(results.get(1)));
        assertTrue(results.get(1).path("message").asText().contains("已存在"));

        assertFalse(results.get(2).path("success").asBoolean());
        assertTrue(results.get(2).path("message").asText().contains("不存在"));
        assertNull(bookIdOf(results.get(2)));

        assertFalse(results.get(3).path("success").asBoolean());
        assertTrue(results.get(3).path("message").asText().contains("价格"));

        assertTrue(results.get(4).path("success").asBoolean());
        assertNotNull(bookIdOf(results.get(4)));

        assertFalse(results.get(5).path("success").asBoolean());
        assertTrue(results.get(5).path("message").asText().contains("100"));
        assertNull(bookIdOf(results.get(5)));

        // 好行真实入库可查，stock 留空保持 null 不编造，映射字段与 createBook 一致；坏行均不在库。
        BookEntity b1 = bookRepository.findByName(goodName1).orElseThrow();
        assertEquals(cat.getId(), b1.getCategoryId());
        assertNull(b1.getStock(), "stock 留空必须保持 null，不能编造成 0");
        assertEquals("批量测试作者", b1.getAuthor());

        BookEntity b2 = bookRepository.findByName(goodName2).orElseThrow();
        assertEquals(cat.getId(), b2.getCategoryId());
        assertEquals(Integer.valueOf(9), b2.getStock());
        assertEquals("批量导入简介", b2.getDescription());
        assertEquals("batch-cover.jpg", b2.getImage());

        assertTrue(bookRepository.findByName(noCatName).isEmpty());
        assertTrue(bookRepository.findByName(badPriceName).isEmpty());
        assertTrue(bookRepository.findByName(longName).isEmpty());
        assertEquals(existing.getId(), bookRepository.findByName(existingName).orElseThrow().getId());

        // 非 dryRun 且 successCount>0：按惯例写一条 BOOK_IMPORT 审计，含成功/失败数。
        List<com.bookstore.domain.AdminAuditLogEntity> audits = auditRepository.findAll().stream()
                .filter(r -> "BOOK_IMPORT".equals(r.getAction())).toList();
        assertEquals(1, audits.size());
        assertEquals("demo", audits.get(0).getAdminUsername());
        assertTrue(audits.get(0).getSummary().contains("成功 2"));
        assertTrue(audits.get(0).getSummary().contains("跳过 4"));
    }

    @Test
    void dryRunTrueValidatesWithSameRulesWithoutPersistingOrAuditing() throws Exception {
        String admin = login("demo", "demo123456");
        CategoryEntity cat = anyCategory();
        String suffix = UUID.randomUUID().toString().substring(0, 6);
        String n1 = "预检好书" + suffix;
        String n4 = "预检库存坏" + suffix;
        long auditBefore = importAuditCount();

        List<Object> rows = new ArrayList<>();
        rows.add(row(n1, 25.0, cat.getName()));                         // 1 通过（未导入）
        rows.add(row("预检价格字符串坏" + suffix, "免费", cat.getName())); // 2 价格非数字字符串：行错误而非整批 400
        rows.add(row(n1, 30.0, cat.getName()));                         // 3 批内重名
        Map<String, Object> r4 = row(n4, 10.0, cat.getName());
        r4.put("stock", -1);
        rows.add(r4);                                                  // 4 库存负数

        Map<String, Object> body = new HashMap<>();
        body.put("dryRun", true);
        body.put("books", rows);
        MvcResult res = postImport(admin, body, 200);
        JsonNode data = data(res);

        assertTrue(data.path("dryRun").asBoolean());
        assertEquals(4, data.path("total").asInt());
        assertEquals(1, data.path("successCount").asInt());
        assertEquals(3, data.path("failureCount").asInt());
        for (JsonNode item : data.path("results")) {
            assertNull(bookIdOf(item), "dryRun 成功/失败行 bookId 都必须为 null");
        }
        assertTrue(data.path("results").get(0).path("success").asBoolean());
        assertTrue(data.path("results").get(0).path("message").asText().contains("校验通过（未导入）"));
        assertTrue(data.path("results").get(1).path("message").asText().contains("价格"));
        assertTrue(data.path("results").get(2).path("message").asText().contains("第 1 行"));
        assertTrue(data.path("results").get(3).path("message").asText().contains("库存"));

        assertTrue(bookRepository.findByName(n1).isEmpty(), "dryRun 不得落库");
        assertTrue(bookRepository.findByName(n4).isEmpty(), "dryRun 不得落库");
        assertEquals(auditBefore, importAuditCount(), "dryRun 不写导入审计");
    }

    @Test
    void duplicateNameWithinBatchSecondFailsAndDryRunDefaultsToFalseAndCategoryIdWins() throws Exception {
        String admin = login("demo", "demo123456");
        CategoryEntity cat = anyCategory();
        String suffix = UUID.randomUUID().toString().substring(0, 6);
        String dupName = "批内重名书" + suffix;
        String idWinsName = "分类ID优先书" + suffix;
        String badIdName = "分类ID无效书" + suffix;

        List<Object> rows = new ArrayList<>();
        rows.add(row(dupName, 19.0, cat.getName()));                    // 1 首次出现，dryRun 缺省按 false 入库
        rows.add(row(dupName, 29.0, cat.getName()));                    // 2 批内第二次出现
        Map<String, Object> idWins = row(idWinsName, 21.0, "乱写的分类名");
        idWins.put("categoryId", cat.getId());
        rows.add(idWins);                                              // 3 categoryId 优先，忽略错误 categoryName
        Map<String, Object> badId = row(badIdName, 21.0, cat.getName());
        badId.put("categoryId", "missing-category-" + suffix);
        rows.add(badId);                                               // 4 categoryId 非空但不存在：不回落 categoryName

        Map<String, Object> body = new HashMap<>();
        body.put("books", rows); // 不传 dryRun，验证默认 false
        MvcResult res = postImport(admin, body, 200);
        JsonNode data = data(res);
        assertFalse(data.path("dryRun").asBoolean(), "dryRun 可空，默认 false");
        assertEquals(4, data.path("total").asInt());
        assertEquals(2, data.path("successCount").asInt());
        assertEquals(2, data.path("failureCount").asInt());

        JsonNode results = data.path("results");
        assertTrue(results.get(0).path("success").asBoolean());
        assertFalse(results.get(1).path("success").asBoolean());
        String dupMsg = results.get(1).path("message").asText();
        assertTrue(dupMsg.contains("第 2 行") && dupMsg.contains("第 1 行") && dupMsg.contains("重复"),
                "批内重名需注明与第几行重复：" + dupMsg);

        assertTrue(results.get(2).path("success").asBoolean(), "categoryId 有效时应优先使用 categoryId");
        assertFalse(results.get(3).path("success").asBoolean(), "categoryId 非空无效时报该行错，不静默改用 categoryName");
        assertTrue(results.get(3).path("message").asText().contains("分类"));

        BookEntity saved = bookRepository.findByName(dupName).orElseThrow();
        assertEquals(bookIdOf(results.get(0)), saved.getId());
        assertTrue(bookRepository.findByName(badIdName).isEmpty());
    }

    @Test
    void nullRowAndFieldLengthsAndStockTypesAreValidatedPerRow() throws Exception {
        String admin = login("demo", "demo123456");
        CategoryEntity cat = anyCategory();
        String suffix = UUID.randomUUID().toString().substring(0, 6);

        List<Object> rows = new ArrayList<>();
        Map<String, Object> maxBoundary = row("界".repeat(100), 10.0, null);
        maxBoundary.put("categoryId", cat.getId());
        maxBoundary.put("stock", 0); // 0 合法（缺货），不与未知混淆
        maxBoundary.put("description", "简".repeat(255));
        maxBoundary.put("image", "i".repeat(100));
        rows.add(maxBoundary);                                          // 1 边界值全合法

        Map<String, Object> descLong = row("简介超长" + suffix, 10.0, cat.getName());
        descLong.put("description", "简".repeat(256));
        rows.add(descLong);                                             // 2 description 256 字

        Map<String, Object> imgLong = row("封面超长" + suffix, 10.0, cat.getName());
        imgLong.put("image", "i".repeat(101));
        rows.add(imgLong);                                              // 3 image 101 字

        Map<String, Object> floatStock = row("库存小数" + suffix, 10.0, cat.getName());
        floatStock.put("stock", 1.5);
        rows.add(floatStock);                                           // 4 stock 小数

        Map<String, Object> blankAuthor = row("作者为空" + suffix, 10.0, cat.getName());
        blankAuthor.put("author", "   ");
        rows.add(blankAuthor);                                          // 5 author 空白

        rows.add(null);                                                 // 6 null 行元素

        Map<String, Object> unknownStock = row("库存未知合法" + suffix, 12.0, cat.getName());
        unknownStock.put("stock", null);
        rows.add(unknownStock);                                         // 7 stock 显式 null 合法

        MvcResult res = postImport(admin, Map.of("books", rows), 200);
        JsonNode data = data(res);
        assertEquals(7, data.path("total").asInt());
        assertEquals(2, data.path("successCount").asInt());
        assertEquals(5, data.path("failureCount").asInt());

        assertTrue(data.path("results").get(0).path("success").asBoolean());
        assertFalse(data.path("results").get(1).path("success").asBoolean());
        assertFalse(data.path("results").get(2).path("success").asBoolean());
        assertFalse(data.path("results").get(3).path("success").asBoolean());
        assertFalse(data.path("results").get(4).path("success").asBoolean());
        assertFalse(data.path("results").get(5).path("success").asBoolean());
        assertTrue(data.path("results").get(5).path("message").asText().contains("第 6 行"));
        assertTrue(data.path("results").get(6).path("success").asBoolean());
        assertEquals("库存未知合法" + suffix, data.path("results").get(6).path("name").asText());

        assertEquals(Integer.valueOf(0), bookRepository.findByName("界".repeat(100)).orElseThrow().getStock());
        assertNull(bookRepository.findByName("库存未知合法" + suffix).orElseThrow().getStock());
        assertTrue(bookRepository.findByName("简介超长" + suffix).isEmpty());
    }

    @Test
    void emptyOversizedOrMissingBooksAreRejectedWith400HumanMessage() throws Exception {
        String admin = login("demo", "demo123456");
        CategoryEntity cat = anyCategory();

        MvcResult empty = postImport(admin, Map.of("dryRun", false, "books", List.of()), 400);
        String emptyMsg = mapper.readTree(empty.getResponse().getContentAsString()).path("message").asText();
        assertFalse(emptyMsg.isBlank());

        List<Object> tooMany = new ArrayList<>();
        for (int i = 0; i < 201; i++) {
            tooMany.add(row("超批上限书" + i, 10.0, cat.getName()));
        }
        MvcResult over = postImport(admin, Map.of("books", tooMany), 400);
        JsonNode overBody = mapper.readTree(over.getResponse().getContentAsString());
        assertEquals(400, overBody.path("code").asInt());
        assertTrue(overBody.path("message").asText().contains("200"));
        assertTrue(bookRepository.findByName("超批上限书0").isEmpty(), "请求级 400 不得入库任何行");

        MvcResult missing = postImport(admin, Map.of("dryRun", true), 400);
        String missingMsg = mapper.readTree(missing.getResponse().getContentAsString()).path("message").asText();
        assertFalse(missingMsg.isBlank());

        Map<String, Object> nullBooks = new HashMap<>();
        nullBooks.put("books", null);
        MvcResult nullRes = postImport(admin, nullBooks, 400);
        assertFalse(mapper.readTree(nullRes.getResponse().getContentAsString())
                .path("message").asText().isBlank());
    }

    @Test
    void anonymousAndNonAdminAreRejectedConsistentlyWithOtherAdminEndpoints() throws Exception {
        CategoryEntity cat = anyCategory();
        String name = "鉴权拦截书" + UUID.randomUUID().toString().substring(0, 6);
        Map<String, Object> body = Map.of("books", List.of(row(name, 18.0, cat.getName())));

        MvcResult anon = postImport(null, body, 401);
        assertEquals("请先登录管理员账号",
                mapper.readTree(anon.getResponse().getContentAsString()).path("message").asText());

        String userToken = registerNonAdmin();
        MvcResult nonAdmin = postImport(userToken, body, 403);
        assertEquals("没有后台管理权限",
                mapper.readTree(nonAdmin.getResponse().getContentAsString()).path("message").asText());

        assertTrue(bookRepository.findByName(name).isEmpty(), "未授权请求绝不落库");
    }

    @Test
    void adminCanDownloadCsvImportTemplateWithBomHeaderAndPlaceholderExamples() throws Exception {
        String admin = login("demo", "demo123456");

        MvcResult res = mvc.perform(get("/api/admin/books/import-template")
                        .header("Authorization", admin))
                .andExpect(status().isOk())
                .andReturn();

        String contentType = res.getResponse().getContentType();
        assertNotNull(contentType);
        assertTrue(contentType.contains("text/csv"), "Content-Type 需为 text/csv：" + contentType);
        String disposition = res.getResponse().getHeader("Content-Disposition");
        assertNotNull(disposition);
        assertTrue(disposition.contains("book-import-template.csv"),
                "Content-Disposition 需含 book-import-template.csv：" + disposition);

        byte[] body = res.getResponse().getContentAsByteArray();
        assertTrue(body.length > 3, "模板正文不能为空");
        assertEquals((byte) 0xEF, body[0]);
        assertEquals((byte) 0xBB, body[1]);
        assertEquals((byte) 0xBF, body[2]);

        String text = new String(body, StandardCharsets.UTF_8);
        assertTrue(text.startsWith("\uFEFF"), "正文必须以 UTF-8 BOM 开头");
        String[] lines = text.substring(1).split("\\r?\\n");
        assertTrue(lines.length >= 3, "模板需含一行表头和至少两行示例");
        assertEquals("name,author,price,categoryName,stock,description,image", lines[0]);
        assertTrue(text.contains("示例占位书名") && text.contains("非真实图书"),
                "示例书名必须明确标注占位、非真实图书");
        assertTrue(text.contains("请替换为现有分类名"), "categoryName 列需提示替换为现有分类名");
        assertTrue(lines[2].contains("\"示例占位书名B（含,逗号）\"")
                        && lines[2].contains("\"含英文逗号,的简介需用双引号包裹\""),
                "含英文逗号字段需按 RFC 4180 用双引号包裹");
    }

    @Test
    void templateDownloadRejectsAnonymousWith401AndNonAdminWith403() throws Exception {
        mvc.perform(get("/api/admin/books/import-template"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("请先登录管理员账号"));

        String userToken = registerNonAdmin();
        mvc.perform(get("/api/admin/books/import-template")
                        .header("Authorization", userToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("没有后台管理权限"));
    }
}
