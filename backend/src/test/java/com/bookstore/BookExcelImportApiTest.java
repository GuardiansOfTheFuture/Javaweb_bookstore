package com.bookstore;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.bookstore.repository.AdminAuditLogRepository;
import com.bookstore.repository.BookRepository;
import com.bookstore.repository.CategoryRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/** Excel/CSV 文件一键导入集成测试：造 xlsx 真跑成功/错误行/坏文件/模板结构/鉴权。 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
class BookExcelImportApiTest {
    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper mapper;
    @Autowired private BookRepository bookRepository;
    @Autowired private CategoryRepository categoryRepository;
    @Autowired private AdminAuditLogRepository auditRepository;

    private final Set<String> trackedBookIds = new HashSet<>();

    @AfterEach
    void tearDown() {
        auditRepository.findAll().stream()
                .filter(row -> "BOOK_IMPORT".equals(row.getAction()))
                .forEach(auditRepository::delete);
        trackedBookIds.forEach(id -> bookRepository.findById(id).ifPresent(bookRepository::delete));
        trackedBookIds.clear();
    }

    private String loginAdmin() throws Exception {
        MvcResult res = mvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "username", "demo", "password", "demo123456"))))
                .andExpect(status().isOk()).andReturn();
        return "Bearer " + mapper.readTree(res.getResponse().getContentAsString())
                .path("data").path("token").asText();
    }

    private String anyCategoryName() {
        return categoryRepository.findById("demo-cat-tech")
                .orElseGet(() -> categoryRepository.findAll().get(0)).getName();
    }

    /** 造最小 xlsx：中文表头 + sharedStrings + 数字单元格，模拟 Excel/WPS 真实产物。 */
    private byte[] buildXlsx(List<List<String>> rows) throws Exception {
        List<String> shared = new java.util.ArrayList<>();
        StringBuilder sheet = new StringBuilder(
                "<?xml version=\"1.0\" encoding=\"UTF-8\"?><worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\"><sheetData>");
        for (int r = 0; r < rows.size(); r++) {
            sheet.append("<row r=\"").append(r + 1).append("\">");
            List<String> row = rows.get(r);
            for (int c = 0; c < row.size(); c++) {
                String v = row.get(c);
                if (v == null || v.isEmpty()) continue;
                String ref = "" + (char) ('A' + c) + (r + 1);
                if (v.matches("-?\\d+(\\.\\d+)?") && r > 0) {
                    sheet.append("<c r=\"").append(ref).append("\"><v>").append(v).append("</v></c>");
                } else {
                    int idx = shared.indexOf(v);
                    if (idx < 0) { shared.add(v); idx = shared.size() - 1; }
                    sheet.append("<c r=\"").append(ref).append("\" t=\"s\"><v>").append(idx).append("</v></c>");
                }
            }
            sheet.append("</row>");
        }
        sheet.append("</sheetData></worksheet>");
        StringBuilder ss = new StringBuilder(
                "<?xml version=\"1.0\" encoding=\"UTF-8\"?><sst xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">");
        for (String s : shared) {
            ss.append("<si><t>").append(esc(s)).append("</t></si>");
        }
        ss.append("</sst>");
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(out, StandardCharsets.UTF_8)) {
            put(zip, "[Content_Types].xml", "<?xml version=\"1.0\"?><Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\"><Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/><Default Extension=\"xml\" ContentType=\"application/xml\"/><Override PartName=\"/xl/workbook.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml\"/></Types>");
            put(zip, "_rels/.rels", "<?xml version=\"1.0\"?><Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\"><Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"xl/workbook.xml\"/></Relationships>");
            put(zip, "xl/workbook.xml", "<?xml version=\"1.0\"?><workbook xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\" xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\"><sheets><sheet name=\"图书导入\" sheetId=\"1\" r:id=\"rId1\"/></sheets></workbook>");
            put(zip, "xl/_rels/workbook.xml.rels", "<?xml version=\"1.0\"?><Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\"><Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet\" Target=\"worksheets/sheet1.xml\"/></Relationships>");
            put(zip, "xl/sharedStrings.xml", ss.toString());
            put(zip, "xl/worksheets/sheet1.xml", sheet.toString());
        }
        return out.toByteArray();
    }

    private static void put(ZipOutputStream zip, String name, String content) throws Exception {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(content.getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }

    private static String esc(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private MvcResult upload(String token, String filename, byte[] content, boolean dryRun, int expected)
            throws Exception {
        MockMultipartFile file = new MockMultipartFile("file", filename,
                "application/octet-stream", content);
        var req = multipart("/api/admin/books/import-file").file(file)
                .param("dryRun", String.valueOf(dryRun));
        if (token != null) req = req.header("Authorization", token);
        MvcResult res = mvc.perform(req).andExpect(status().is(expected)).andReturn();
        for (JsonNode item : mapper.readTree(res.getResponse().getContentAsString())
                .path("data").path("results")) {
            JsonNode id = item.path("bookId");
            if (!id.isNull() && !id.isMissingNode() && !id.asText().isBlank()) {
                trackedBookIds.add(id.asText());
            }
        }
        return res;
    }

    @Test
    void xlsxImportGoodRowsAndSkipsBadRowsWithExcelRowNumbers() throws Exception {
        String admin = loginAdmin();
        String cat = anyCategoryName();
        String suffix = UUID.randomUUID().toString().substring(0, 6);
        byte[] xlsx = buildXlsx(List.of(
                List.of("书名 *", "作者 *", "价格 *", "分类 *", "库存", "简介", "封面"),
                List.of("示例占位书名A（非真实图书）", "示例作者", "39.90", cat, "", "", ""),
                List.of("Excel好书" + suffix, "作者甲", "45.50", cat, "7", "简介甲", ""),
                List.of("Excel坏价书" + suffix, "作者乙", "不是数字", cat, "", "", ""),
                List.of("Excel无分类书" + suffix, "作者丙", "20", "不存在的分类xyz", "", "", "")));
        MvcResult res = upload(admin, "books.xlsx", xlsx, false, 200);
        JsonNode data = mapper.readTree(res.getResponse().getContentAsString()).path("data");
        assertEquals(3, data.path("total").asInt(), "示例行应跳过不计入");
        assertEquals(1, data.path("successCount").asInt());
        assertEquals(2, data.path("failureCount").asInt());
        assertEquals(3, data.path("results").get(0).path("index").asInt(), "好行应报 Excel 第3行");
        assertTrue(data.path("results").get(0).path("success").asBoolean());
        assertEquals(4, data.path("results").get(1).path("index").asInt());
        assertTrue(data.path("results").get(1).path("message").asText().contains("价格"));
        assertTrue(data.path("results").get(2).path("message").asText().contains("分类"));
        assertTrue(bookRepository.findByNameIn(Set.of("Excel好书" + suffix)).size() == 1);
        assertTrue(auditRepository.findAll().stream().anyMatch(a ->
                "BOOK_IMPORT".equals(a.getAction()) && a.getSummary().contains("Excel")));
    }

    @Test
    void xlsxDryRunDoesNotPersist() throws Exception {
        String admin = loginAdmin();
        String suffix = UUID.randomUUID().toString().substring(0, 6);
        byte[] xlsx = buildXlsx(List.of(
                List.of("name", "author", "price", "categoryName"),
                List.of("DryRunExcel书" + suffix, "作者", "30", anyCategoryName())));
        MvcResult res = upload(admin, "dry.xlsx", xlsx, true, 200);
        JsonNode data = mapper.readTree(res.getResponse().getContentAsString()).path("data");
        assertEquals(1, data.path("successCount").asInt());
        assertTrue(bookRepository.findByNameIn(Set.of("DryRunExcel书" + suffix)).isEmpty());
    }

    @Test
    void csvFileUploadAlsoWorks() throws Exception {
        String admin = loginAdmin();
        String suffix = UUID.randomUUID().toString().substring(0, 6);
        String csv = "书名,作者,价格,分类,库存\nCsv文件书" + suffix + ",作者丁,28.00,"
                + anyCategoryName() + ",3\n";
        MvcResult res = upload(admin, "books.csv", csv.getBytes(StandardCharsets.UTF_8), false, 200);
        JsonNode data = mapper.readTree(res.getResponse().getContentAsString()).path("data");
        assertEquals(1, data.path("successCount").asInt());
        assertEquals(2, data.path("results").get(0).path("index").asInt());
    }

    @Test
    void badFileAndXlsAndMissingHeaderAreHuman400() throws Exception {
        String admin = loginAdmin();
        upload(admin, "broken.xlsx", "not a zip".getBytes(StandardCharsets.UTF_8), false, 400);
        MvcResult xls = upload(admin, "old.xls", new byte[]{1, 2, 3}, false, 400);
        assertTrue(xls.getResponse().getContentAsString().contains("另存为"));
        byte[] noHeader = buildXlsx(List.of(List.of("随便", "两列"), List.of("a", "b")));
        MvcResult res = upload(admin, "noheader.xlsx", noHeader, false, 400);
        assertTrue(res.getResponse().getContentAsString().contains("表头缺少必需列"));
    }

    @Test
    void unauthenticatedUploadIs401() throws Exception {
        byte[] xlsx = buildXlsx(List.of(
                List.of("书名", "作者", "价格", "分类"),
                List.of("未登录书", "作者", "10", anyCategoryName())));
        upload(null, "books.xlsx", xlsx, false, 401);
    }

    @Test
    void excelTemplateHasGuideDropdownFreezeAndStyles() throws Exception {
        String admin = loginAdmin();
        MvcResult res = mvc.perform(get("/api/admin/books/import-template-excel")
                        .header("Authorization", admin))
                .andExpect(status().isOk()).andReturn();
        assertTrue(res.getResponse().getContentType().contains("spreadsheetml"));
        Map<String, String> parts = new java.util.HashMap<>();
        try (ZipInputStream zip = new ZipInputStream(
                new ByteArrayInputStream(res.getResponse().getContentAsByteArray()))) {
            ZipEntry e;
            while ((e = zip.getNextEntry()) != null) {
                parts.put(e.getName(), new String(zip.readAllBytes(), StandardCharsets.UTF_8));
            }
        }
        String workbook = parts.get("xl/workbook.xml");
        assertTrue(workbook.contains("图书导入") && workbook.contains("填写说明")
                && workbook.contains("分类选项"), "模板应含导入/说明/分类三表");
        String sheet1 = parts.get("xl/worksheets/sheet1.xml");
        assertTrue(sheet1.contains("书名 *") && sheet1.contains("示例占位"), "表头必填星号+示例行");
        assertTrue(sheet1.contains("state=\"frozen\""), "冻结首行");
        assertTrue(sheet1.contains("dataValidation") && sheet1.contains("分类选项!"),
                "分类下拉校验引用隐藏表");
        assertTrue(parts.get("xl/worksheets/sheet2.xml").contains("字段说明"), "填写说明字段表");
        assertTrue(parts.get("xl/styles.xml").contains("FF151618"), "墨黑表头样式");
        assertTrue(parts.get("xl/worksheets/sheet3.xml").contains(anyCategoryName()),
                "分类选项应含现有分类名");
    }
}
