package com.bookstore;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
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

/**
 * 后台图书 CSV 导出：MockMvc + H2 覆盖 BOM/中文表头/种子书、分类与关键词口径、404/401/403 不写审计、
 * 公式注入与引号转义、stock=null 与 averageRating=null 留空。
 * 测试隔离：自建图书一律使用 UUID 唯一 id 与唯一书名并记录 id，@AfterEach 删除自建图书、临时注册用户
 * 及其会话、以及本测试新增的审计行；绝不修改演示种子图书与分类。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
class AdminBookExportApiTest {
    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper mapper;
    @Autowired private BookRepository bookRepository;
    @Autowired private CategoryRepository categoryRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private AuthSessionRepository sessionRepository;
    @Autowired private AdminAuditLogRepository auditRepository;

    private static final List<String> EXPECTED_HEADER = List.of(
            "图书ID", "书名", "作者", "价格", "分类ID", "分类名", "库存", "平均评分", "评价数", "封面文件名", "简介");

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
        return mapper.readTree(result.getResponse().getContentAsString()).path("data");
    }

    private List<AdminAuditLogEntity> newAudits() {
        List<AdminAuditLogEntity> list = new ArrayList<>();
        for (AdminAuditLogEntity row : auditRepository.findAll()) {
            if (!existingAuditIds.contains(row.getId())) list.add(row);
        }
        return list;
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
        String username = "bkexp-user-" + UUID.randomUUID().toString().substring(0, 8);
        MvcResult res = mvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "username", username, "password", "secret123",
                                "phone", "010-66666666", "cellphone", "13900000066",
                                "email", "bkexp-user@example.com", "address", "导出测试地址"))))
                .andExpect(status().isOk()).andReturn();
        createdUserIds.add(data(res).path("user").path("id").asText());
        return "Bearer " + data(res).path("token").asText();
    }

    private BookEntity createBook(String name, String author, double price, String categoryId,
                                  String description, String image, Integer stock) {
        CategoryEntity category = categoryRepository.findById(categoryId).orElseThrow();
        BookEntity book = new BookEntity();
        book.setId("bkexp-b-" + UUID.randomUUID().toString().replace("-", "").substring(0, 16));
        book.setName(name);
        book.setAuthor(author);
        book.setPrice(price);
        book.setCategory(category);
        book.setDescription(description);
        book.setImage(image);
        book.setStock(stock);
        bookRepository.save(book);
        createdBookIds.add(book.getId());
        return book;
    }

    /** 去掉前 3 字节 UTF-8 BOM 后按 UTF-8 解码。 */
    private String csvText(MvcResult res) {
        byte[] bytes = res.getResponse().getContentAsByteArray();
        assertTrue(bytes.length >= 3, "CSV 响应不能为空");
        assertEquals((byte) 0xEF, bytes[0], "必须含 UTF-8 BOM 首字节");
        assertEquals((byte) 0xBB, bytes[1], "必须含 UTF-8 BOM 次字节");
        assertEquals((byte) 0xBF, bytes[2], "必须含 UTF-8 BOM 第三字节");
        return new String(bytes, 3, bytes.length - 3, StandardCharsets.UTF_8);
    }

    /** 支持双引号包裹、双写引号与引号内逗号/换行的 CSV 解析器（仅测试用）。 */
    private List<List<String>> parseCsv(String csv) {
        List<List<String>> rows = new ArrayList<>();
        List<String> row = new ArrayList<>();
        StringBuilder field = new StringBuilder();
        boolean inQuotes = false;
        for (int i = 0; i < csv.length(); i++) {
            char c = csv.charAt(i);
            if (inQuotes) {
                if (c == '"') {
                    if (i + 1 < csv.length() && csv.charAt(i + 1) == '"') {
                        field.append('"');
                        i++;
                    } else {
                        inQuotes = false;
                    }
                } else {
                    field.append(c);
                }
            } else if (c == '"' && field.length() == 0) {
                inQuotes = true;
            } else if (c == ',') {
                row.add(field.toString());
                field.setLength(0);
            } else if (c == '\r') {
                // 行尾 CRLF 中的 \r 跳过；引号内 \r 在上方分支原样保留
            } else if (c == '\n') {
                row.add(field.toString());
                field.setLength(0);
                rows.add(row);
                row = new ArrayList<>();
            } else {
                field.append(c);
            }
        }
        assertFalse(inQuotes, "CSV 双引号必须闭合");
        if (field.length() > 0 || !row.isEmpty()) {
            row.add(field.toString());
            rows.add(row);
        }
        return rows;
    }

    private List<String> findRowByBookId(List<List<String>> rows, String bookId) {
        for (int i = 1; i < rows.size(); i++) {
            if (bookId.equals(rows.get(i).get(0))) return rows.get(i);
        }
        return null;
    }

    @Test
    void adminFullExportReturns200CsvBomChineseHeaderSeedBooksAndOneAudit() throws Exception {
        String admin = demoAuth();
        MvcResult res = mvc.perform(get("/api/admin/books/export")
                        .header("Authorization", admin))
                .andExpect(status().isOk()).andReturn();

        String contentType = res.getResponse().getContentType();
        assertNotNull(contentType);
        assertTrue(contentType.startsWith("text/csv"), "Content-Type 应为 text/csv，实际：" + contentType);
        assertTrue(contentType.toLowerCase().contains("utf-8"), "Content-Type 应声明 UTF-8：" + contentType);
        assertEquals("false", res.getResponse().getHeader("X-Export-Truncated"));
        String disposition = res.getResponse().getHeader("Content-Disposition");
        assertNotNull(disposition);
        assertTrue(disposition.matches("attachment; filename=\"books-\\d{8}-\\d{6}\\.csv\""),
                "Content-Disposition 文件名格式不符：" + disposition);

        List<List<String>> rows = parseCsv(csvText(res));
        assertEquals(EXPECTED_HEADER, rows.get(0), "中文表头顺序与内容必须完全一致");
        for (List<String> row : rows) {
            assertEquals(11, row.size(), "每行必须恰好 11 列");
        }
        // 种子书《三体》（demo-book-06）stock=0 必须输出 0
        List<String> threeBody = findRowByBookId(rows, "demo-book-06");
        assertNotNull(threeBody, "全量导出必须包含种子书《三体》");
        assertEquals("三体", threeBody.get(1));
        assertEquals("刘慈欣", threeBody.get(2));
        assertEquals("68.00", threeBody.get(3), "价格保留两位小数");
        assertEquals("demo-cat-lit", threeBody.get(4));
        assertEquals("文学小说", threeBody.get(5));
        assertEquals("0", threeBody.get(6), "stock=0 必须输出 0");
        assertEquals("demo-book-06.jpg", threeBody.get(9));

        // 种子书《穷查理宝典》（demo-book-10）stock=null 必须留空而不是写 0
        List<String> poorCharlie = findRowByBookId(rows, "demo-book-10");
        assertNotNull(poorCharlie, "全量导出必须包含种子书《穷查理宝典》");
        assertEquals("", poorCharlie.get(6), "库存未知 stock=null 必须输出空");

        List<AdminAuditLogEntity> newAudits = newAudits();
        assertEquals(1, newAudits.size(), "成功全量导出必须恰新增 1 条审计");
        AdminAuditLogEntity audit = newAudits.get(0);
        assertEquals("BOOK_EXPORT", audit.getAction());
        assertNull(audit.getTargetId(), "BOOK_EXPORT 的 targetId 应留空");
        assertEquals("demo", audit.getAdminUsername());
        assertTrue(audit.getSummary().contains(String.valueOf(rows.size() - 1)), "摘要含导出本数：" + audit.getSummary());
        assertTrue(audit.getSummary().contains("全部分类"), "摘要含全部分类：" + audit.getSummary());
        assertTrue(audit.getSummary().contains("未指定"), "摘要含未指定关键词：" + audit.getSummary());
    }

    @Test
    void categoryFilterExportsOnlyThatCategoryAndCorrectCategoryName() throws Exception {
        String admin = demoAuth();
        MvcResult res = mvc.perform(get("/api/admin/books/export?categoryId=demo-cat-lit")
                        .header("Authorization", admin))
                .andExpect(status().isOk()).andReturn();

        assertEquals("false", res.getResponse().getHeader("X-Export-Truncated"));
        List<List<String>> rows = parseCsv(csvText(res));
        assertEquals(EXPECTED_HEADER, rows.get(0));
        assertEquals(bookRepository.countByCategory_Id("demo-cat-lit"), (long) rows.size() - 1,
                "按分类导出本数应与该分类真实本数一致");

        Set<String> ids = new HashSet<>();
        for (int i = 1; i < rows.size(); i++) {
            List<String> row = rows.get(i);
            assertEquals("demo-cat-lit", row.get(4), "只含所选分类的图书");
            assertEquals("文学小说", row.get(5), "分类名列必须正确");
            ids.add(row.get(0));
        }
        assertTrue(ids.contains("demo-book-06"), "文学小说应含《三体》");
        assertTrue(ids.contains("demo-book-05"), "文学小说应含《人类简史》");
        assertFalse(ids.contains("demo-book-01"), "不应含计算机与AI分类的图书");

        List<AdminAuditLogEntity> newAudits = newAudits();
        assertEquals(1, newAudits.size());
        assertEquals("BOOK_EXPORT", newAudits.get(0).getAction());
        assertTrue(newAudits.get(0).getSummary().contains("文学小说"));
    }

    @Test
    void keywordFilterMatchesTitleOrAuthorAndNoHitReturnsHeaderOnly() throws Exception {
        String admin = demoAuth();
        String token = "KwExp" + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        BookEntity byTitle = createBook("书名命中" + token, "普通作者甲", 25.0, "demo-cat-lit",
                "普通简介", "kw-a.jpg", 5);
        BookEntity byAuthor = createBook("纯作者测试书" + UUID.randomUUID().toString().substring(0, 8),
                "作者" + token, 30.0, "demo-cat-tech", "普通简介", "kw-b.jpg", 3);

        MvcResult hitRes = mvc.perform(get("/api/admin/books/export?q=" + token)
                        .header("Authorization", admin))
                .andExpect(status().isOk()).andReturn();
        assertEquals("false", hitRes.getResponse().getHeader("X-Export-Truncated"));
        List<List<String>> hitRows = parseCsv(csvText(hitRes));
        assertEquals(3, hitRows.size(), "关键词只导出书名/作者/简介命中的书（表头 + 2 本）");
        Set<String> hitIds = Set.of(hitRows.get(1).get(0), hitRows.get(2).get(0));
        assertEquals(Set.of(byTitle.getId(), byAuthor.getId()), hitIds);

        List<AdminAuditLogEntity> auditsAfterHit = newAudits();
        assertEquals(1, auditsAfterHit.size());
        assertTrue(auditsAfterHit.get(0).getSummary().contains(token), "审计摘要含关键词");

        String noHit = "NoHit" + UUID.randomUUID().toString().replace("-", "");
        MvcResult emptyRes = mvc.perform(get("/api/admin/books/export?q=" + noHit)
                        .header("Authorization", admin))
                .andExpect(status().isOk()).andReturn();
        assertEquals("false", emptyRes.getResponse().getHeader("X-Export-Truncated"));
        List<List<String>> emptyRows = parseCsv(csvText(emptyRes));
        assertEquals(1, emptyRows.size(), "q 无命中时 200 只返回一行表头，不报错");
        assertEquals(EXPECTED_HEADER, emptyRows.get(0));
    }

    @Test
    void nonexistentCategoryReturns404HumanMessageAndNoAudit() throws Exception {
        String admin = demoAuth();
        long countBefore = auditRepository.count();
        MvcResult res = mvc.perform(get("/api/admin/books/export?categoryId=no-such-cat-" + UUID.randomUUID())
                        .header("Authorization", admin))
                .andExpect(status().isNotFound()).andReturn();
        JsonNode body = mapper.readTree(res.getResponse().getContentAsString(StandardCharsets.UTF_8));
        assertTrue(body.path("message").asText().contains("分类不存在"),
                "404 人话应提示分类不存在：" + body);
        assertEquals(countBefore, auditRepository.count(), "404 不得写审计");
        assertTrue(newAudits().isEmpty());
    }

    @Test
    void unauthenticatedAndNonAdminCannotExportAndWriteNoAudit() throws Exception {
        long countBefore = auditRepository.count();
        mvc.perform(get("/api/admin/books/export"))
                .andExpect(status().isUnauthorized());
        String user = registerNonAdmin();
        mvc.perform(get("/api/admin/books/export").header("Authorization", user))
                .andExpect(status().isForbidden());
        assertEquals(countBefore, auditRepository.count(), "401/403 拒绝的导出不得写审计");
        assertTrue(newAudits().isEmpty());
    }

    @Test
    void csvEscapingFormulaNeutralizationAndNullStockAndRatingAreHandled() throws Exception {
        String admin = demoAuth();
        String token = "SafeExp" + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        String rawName = "=公式,书名\"引号\"" + token;
        String rawDescription = "=2+5,测试\"引号\"";
        BookEntity book = createBook(rawName, "安全测试作者", 39.8, "demo-cat-life",
                rawDescription, "cover-exp.jpg", null);

        MvcResult res = mvc.perform(get("/api/admin/books/export?q=" + token)
                        .header("Authorization", admin))
                .andExpect(status().isOk()).andReturn();
        String rawCsv = csvText(res);
        assertTrue(rawCsv.contains("\"\r\n") || rawCsv.contains("\r\n"), "行尾应为 CRLF");
        assertTrue(rawCsv.contains("\"'=公式,书名\"\"引号\"\"" + token + "\""),
                "以 = 开头且含逗号/双引号的书名必须公式中和并 RFC4180 转义，实际：" + rawCsv);
        assertTrue(rawCsv.contains("\"'=2+5,测试\"\"引号\"\"\""),
                "以 = 开头且含逗号/引号的简介必须输出 \"'=2+5,测试\"\"引号\"\"\"，实际：" + rawCsv);

        List<List<String>> rows = parseCsv(rawCsv);
        assertEquals(2, rows.size(), "唯一关键词只导出这一本测试书");
        List<String> target = findRowByBookId(rows, book.getId());
        assertNotNull(target);
        assertEquals("'" + rawName, target.get(1), "解析后书名应为加单引号中和的原文");
        assertEquals("39.80", target.get(3), "价格两位小数");
        assertEquals("", target.get(6), "stock=null 导出为空");
        assertEquals("", target.get(7), "averageRating 无评价导出为空、不编造 0 分");
        assertEquals("0", target.get(8), "reviewCount 为真实值 0");
        assertEquals("cover-exp.jpg", target.get(9));
        assertEquals("'" + rawDescription, target.get(10), "解析后简介应为加单引号中和的原文");
    }
}
