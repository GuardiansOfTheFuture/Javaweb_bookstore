package com.bookstore.service;

import com.bookstore.common.BusinessException;
import com.bookstore.dto.AdminRequests.BookImportRow;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/**
 * 后台图书导入文件解析与 Excel 模板生成（零第三方依赖）。
 *
 * <p>为什么不用 Apache POI：本地 Maven 仓无 POI 且代理拉取失败，引入新依赖会让离线构建/CI
 * 多一层风险；.xlsx 本质是 zip+XML，JDK 自带能力足够完成「读第一个数据表 + 生成带样式模板」。
 * .xls 是老二进制 BIFF 格式，零依赖无法可靠解析，明确给人话提示另存为 .xlsx，绝不假装支持。
 *
 * <p>口径与 CSV 粘贴导入完全一致：表头中英文映射、逐行交给 BookImportService 校验、
 * 好行入库坏行跳过；行号用文件实际行号（含表头，Excel 里看到的第几行就是第几行）。
 * 模板示例行（书名以「示例占位」开头）与纯空行自动跳过，填写说明 sheet 中明示。
 */
public final class BookImportFileParser {

    /** 解析结果：rows 与 displayIndexes 一一对应（文件实际行号，含表头）。 */
    public record ParsedFile(List<BookImportRow> rows, List<Integer> displayIndexes, String format) {}

    private static final int MAX_ZIP_ENTRIES = 200;
    private static final long MAX_UNCOMPRESSED_BYTES = 20L * 1024 * 1024;
    private static final String EXAMPLE_PREFIX = "示例占位";

    /** 表头别名 → 标准字段。键已小写去空格；中文别名同样走此表。 */
    private static final Map<String, String> HEADER_ALIASES = buildHeaderAliases();

    private BookImportFileParser() {}

    private static Map<String, String> buildHeaderAliases() {
        Map<String, String> m = new HashMap<>();
        alias(m, "name", "name", "title", "书名", "图书名称", "名称", "书籍名称");
        alias(m, "author", "author", "作者", "著者");
        alias(m, "price", "price", "价格", "售价", "定价");
        alias(m, "categoryName", "categoryname", "category", "分类", "分类名", "分类名称", "类别");
        alias(m, "categoryId", "categoryid", "分类id", "分类编号");
        alias(m, "stock", "stock", "库存", "库存数量", "数量");
        alias(m, "description", "description", "desc", "简介", "描述", "图书简介");
        alias(m, "image", "image", "cover", "封面", "封面文件名", "封面图", "图片");
        return Map.copyOf(m);
    }

    private static void alias(Map<String, String> m, String field, String... names) {
        for (String n : names) {
            m.put(normalizeHeader(n), field);
        }
    }

    /** 表头归一：去 BOM/空格/必填星号/括号说明，小写。模板表头如「书名 *」也能识别。 */
    static String normalizeHeader(String raw) {
        if (raw == null) {
            return "";
        }
        String s = raw.replace("\uFEFF", "").trim().toLowerCase(Locale.ROOT);
        s = s.replace("*", "").replace("＊", "").trim();
        int paren = s.indexOf('(');
        int parenCn = s.indexOf('（');
        int cut = paren < 0 ? parenCn : (parenCn < 0 ? paren : Math.min(paren, parenCn));
        if (cut > 0) {
            s = s.substring(0, cut).trim();
        }
        return s.replaceAll("\\s+", "");
    }

    /**
     * 按扩展名+文件头分发解析。fileName 仅用于判断格式与人话提示，不落盘。
     * 坏文件/不支持格式抛 BusinessException(400) 人话，绝不 500。
     */
    public static ParsedFile parse(byte[] content, String fileName) {
        if (content == null || content.length == 0) {
            throw BusinessException.badRequest("导入文件为空，请选择包含表头和数据的 Excel（.xlsx）或 CSV 文件");
        }
        String lower = fileName == null ? "" : fileName.toLowerCase(Locale.ROOT);
        boolean zipMagic = content.length >= 4
                && content[0] == 'P' && content[1] == 'K' && content[2] == 3 && content[3] == 4;
        if (lower.endsWith(".xls") && !lower.endsWith(".xlsx")) {
            throw BusinessException.badRequest(
                    "暂不支持老版 .xls 格式：请在 Excel/WPS 中「另存为」.xlsx 后再导入，或改用 CSV 模板");
        }
        if (lower.endsWith(".xlsx") || zipMagic) {
            if (!zipMagic) {
                throw BusinessException.badRequest(
                        "这个 .xlsx 文件已损坏或不是真正的 Excel 文件，请重新另存为 .xlsx 后再导入");
            }
            return parseXlsx(content);
        }
        if (lower.endsWith(".csv") || lower.endsWith(".txt")) {
            return parseCsv(new String(content, StandardCharsets.UTF_8));
        }
        throw BusinessException.badRequest("只支持 .xlsx 或 .csv 文件导入（当前文件：" 
                + (fileName == null || fileName.isBlank() ? "未命名" : fileName) + "），请下载模板后按模板填写");
    }

    // ------------------------------------------------------------------ xlsx 读取

    private static ParsedFile parseXlsx(byte[] content) {
        Map<String, byte[]> entries = unzip(content);
        byte[] workbookXml = entries.get("xl/workbook.xml");
        if (workbookXml == null) {
            throw BusinessException.badRequest("这个 .xlsx 文件结构不完整（缺少工作簿），请重新另存为 .xlsx 后再导入");
        }
        List<String> sharedStrings = parseSharedStrings(entries.get("xl/sharedStrings.xml"));
        String sheetPath = resolveSheetPath(entries, workbookXml);
        byte[] sheetXml = entries.get(sheetPath);
        if (sheetXml == null) {
            throw BusinessException.badRequest("这个 .xlsx 文件里找不到数据工作表，请确认第一张表是图书数据后重试");
        }
        List<SheetRow> sheetRows = parseSheetRows(sheetXml, sharedStrings);
        return rowsToImport(sheetRows, "Excel");
    }

    private record SheetRow(int rowNumber, Map<Integer, String> cells) {}

    private static Map<String, byte[]> unzip(byte[] content) {
        Map<String, byte[]> entries = new LinkedHashMap<>();
        long total = 0;
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(content))) {
            ZipEntry entry;
            int count = 0;
            byte[] buf = new byte[8192];
            while ((entry = zip.getNextEntry()) != null) {
                if (++count > MAX_ZIP_ENTRIES) {
                    throw BusinessException.badRequest("这个 .xlsx 文件内部条目过多，疑似异常文件，已拒绝导入");
                }
                if (entry.isDirectory()) {
                    continue;
                }
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                int n;
                while ((n = zip.read(buf)) > 0) {
                    total += n;
                    if (total > MAX_UNCOMPRESSED_BYTES) {
                        throw BusinessException.badRequest("这个 .xlsx 文件解压后过大（超过 20MB），请拆分后再导入");
                    }
                    out.write(buf, 0, n);
                }
                entries.put(entry.getName(), out.toByteArray());
            }
        } catch (IOException e) {
            throw BusinessException.badRequest("这个 .xlsx 文件已损坏，无法读取，请重新另存为 .xlsx 后再导入");
        }
        if (entries.isEmpty()) {
            throw BusinessException.badRequest("这个 .xlsx 文件已损坏（内容为空），请重新另存为 .xlsx 后再导入");
        }
        return entries;
    }

    /** 优先选名为「图书导入」的工作表，否则第一张可见表；通过 workbook.xml.rels 映射 r:id → 路径。 */
    private static String resolveSheetPath(Map<String, byte[]> entries, byte[] workbookXml) {
        Document doc = parseXml(workbookXml);
        Map<String, String> relTargets = new HashMap<>();
        byte[] relsXml = entries.get("xl/_rels/workbook.xml.rels");
        if (relsXml != null) {
            NodeList rels = parseXml(relsXml).getElementsByTagName("Relationship");
            for (int i = 0; i < rels.getLength(); i++) {
                Element rel = (Element) rels.item(i);
                relTargets.put(rel.getAttribute("Id"), rel.getAttribute("Target"));
            }
        }
        NodeList sheets = doc.getElementsByTagName("sheet");
        String firstPath = null;
        for (int i = 0; i < sheets.getLength(); i++) {
            Element sheet = (Element) sheets.item(i);
            String name = sheet.getAttribute("name");
            String state = sheet.getAttribute("state");
            String rid = sheet.getAttribute("r:id");
            if (rid == null || rid.isBlank()) {
                rid = sheet.getAttributeNS(
                        "http://schemas.openxmlformats.org/officeDocument/2006/relationships", "id");
            }
            String target = relTargets.get(rid);
            String path = normalizeSheetTarget(target, i);
            if (firstPath == null && !"hidden".equals(state) && !"veryHidden".equals(state)) {
                firstPath = path;
            }
            if ("图书导入".equals(name)) {
                return path;
            }
        }
        return firstPath != null ? firstPath : "xl/worksheets/sheet1.xml";
    }

    private static String normalizeSheetTarget(String target, int index) {
        if (target == null || target.isBlank()) {
            return "xl/worksheets/sheet" + (index + 1) + ".xml";
        }
        String t = target.replace('\\', '/');
        if (t.startsWith("/")) {
            return t.substring(1);
        }
        if (t.startsWith("xl/")) {
            return t;
        }
        return "xl/" + t;
    }

    private static List<String> parseSharedStrings(byte[] xml) {
        List<String> strings = new ArrayList<>();
        if (xml == null) {
            return strings;
        }
        NodeList items = parseXml(xml).getElementsByTagName("si");
        for (int i = 0; i < items.getLength(); i++) {
            strings.add(collectText((Element) items.item(i)));
        }
        return strings;
    }

    /** 拼接 si/is 下所有 t 文本（富文本多段）。 */
    private static String collectText(Element parent) {
        StringBuilder sb = new StringBuilder();
        NodeList texts = parent.getElementsByTagName("t");
        for (int i = 0; i < texts.getLength(); i++) {
            sb.append(texts.item(i).getTextContent());
        }
        return sb.toString();
    }

    private static List<SheetRow> parseSheetRows(byte[] sheetXml, List<String> sharedStrings) {
        Document doc = parseXml(sheetXml);
        NodeList rowNodes = doc.getElementsByTagName("row");
        List<SheetRow> rows = new ArrayList<>();
        for (int i = 0; i < rowNodes.getLength(); i++) {
            Element rowEl = (Element) rowNodes.item(i);
            int rowNumber = parseIntOr(rowEl.getAttribute("r"), i + 1);
            Map<Integer, String> cells = new HashMap<>();
            NodeList cellNodes = rowEl.getElementsByTagName("c");
            for (int j = 0; j < cellNodes.getLength(); j++) {
                Element cell = (Element) cellNodes.item(j);
                int col = columnIndex(cell.getAttribute("r"), j);
                cells.put(col, cellValue(cell, sharedStrings));
            }
            rows.add(new SheetRow(rowNumber, cells));
        }
        return rows;
    }

    private static String cellValue(Element cell, List<String> sharedStrings) {
        String type = cell.getAttribute("t");
        if ("inlineStr".equals(type)) {
            NodeList is = cell.getElementsByTagName("is");
            return is.getLength() > 0 ? collectText((Element) is.item(0)) : "";
        }
        NodeList values = cell.getElementsByTagName("v");
        if (values.getLength() == 0) {
            return "";
        }
        String v = values.item(0).getTextContent();
        if (v == null) {
            return "";
        }
        v = v.trim();
        if ("s".equals(type)) {
            int idx = parseIntOr(v, -1);
            return idx >= 0 && idx < sharedStrings.size() ? sharedStrings.get(idx) : "";
        }
        if ("b".equals(type)) {
            return "1".equals(v) ? "TRUE" : "FALSE";
        }
        // n / str（公式缓存值）/ e（错误值原样交逐行校验报错）均原样返回
        return v;
    }

    /** A=0, B=1, ..., Z=25, AA=26；无 r 属性时用顺序兜底。 */
    static int columnIndex(String cellRef, int fallback) {
        if (cellRef == null || cellRef.isBlank()) {
            return fallback;
        }
        int col = 0;
        boolean seen = false;
        for (int i = 0; i < cellRef.length(); i++) {
            char ch = Character.toUpperCase(cellRef.charAt(i));
            if (ch < 'A' || ch > 'Z') {
                break;
            }
            col = col * 26 + (ch - 'A' + 1);
            seen = true;
        }
        return seen ? col - 1 : fallback;
    }

    private static int parseIntOr(String raw, int fallback) {
        try {
            return Integer.parseInt(raw.trim());
        } catch (Exception e) {
            return fallback;
        }
    }

    /** 安全 XML 解析：禁 DTD/外部实体防 XXE；解析失败统一人话 400。 */
    private static Document parseXml(byte[] xml) {
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setNamespaceAware(true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
            factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            factory.setXIncludeAware(false);
            factory.setExpandEntityReferences(false);
            return factory.newDocumentBuilder().parse(new ByteArrayInputStream(xml));
        } catch (Exception e) {
            throw BusinessException.badRequest("这个 .xlsx 文件已损坏（内部 XML 无法解析），请重新另存为 .xlsx 后再导入");
        }
    }

    // ------------------------------------------------------------------ CSV 读取

    private static ParsedFile parseCsv(String text) {
        List<SheetRow> rows = new ArrayList<>();
        List<List<String>> records = tokenizeCsv(text);
        for (int i = 0; i < records.size(); i++) {
            Map<Integer, String> cells = new HashMap<>();
            List<String> rec = records.get(i);
            for (int j = 0; j < rec.size(); j++) {
                cells.put(j, rec.get(j));
            }
            rows.add(new SheetRow(i + 1, cells));
        }
        return rowsToImport(rows, "CSV");
    }

    /** RFC4180 子集：双引号包裹、"" 转义、字段内换行；与前端粘贴解析同口径。 */
    static List<List<String>> tokenizeCsv(String text) {
        List<List<String>> records = new ArrayList<>();
        List<String> fields = new ArrayList<>();
        StringBuilder field = new StringBuilder();
        boolean inQuotes = false;
        boolean recordHasContent = false;
        String s = text == null ? "" : text;
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (inQuotes) {
                if (ch == '"') {
                    if (i + 1 < s.length() && s.charAt(i + 1) == '"') {
                        field.append('"');
                        i++;
                    } else {
                        inQuotes = false;
                    }
                } else {
                    field.append(ch);
                }
                continue;
            }
            if (ch == '"' && field.toString().trim().isEmpty()) {
                inQuotes = true;
                field.setLength(0);
                recordHasContent = true;
            } else if (ch == ',') {
                fields.add(field.toString());
                field.setLength(0);
                recordHasContent = true;
            } else if (ch == '\r' || ch == '\n') {
                if (ch == '\r' && i + 1 < s.length() && s.charAt(i + 1) == '\n') {
                    i++;
                }
                fields.add(field.toString());
                field.setLength(0);
                if (recordHasContent || fields.stream().anyMatch(f -> !f.isBlank())) {
                    records.add(fields);
                }
                fields = new ArrayList<>();
                recordHasContent = false;
            } else {
                field.append(ch);
                if (!Character.isWhitespace(ch)) {
                    recordHasContent = true;
                }
            }
        }
        if (inQuotes) {
            throw BusinessException.badRequest("CSV 文件存在未闭合的双引号，请检查引号配对后重新导入");
        }
        fields.add(field.toString());
        if (recordHasContent || fields.stream().anyMatch(f -> !f.isBlank())) {
            records.add(fields);
        }
        return records;
    }

    // ------------------------------------------------------------------ 行映射

    private static ParsedFile rowsToImport(List<SheetRow> sheetRows, String format) {
        // 第一行非空行作表头
        int headerIdx = -1;
        Map<Integer, String> columnField = new HashMap<>();
        for (int i = 0; i < sheetRows.size(); i++) {
            SheetRow row = sheetRows.get(i);
            if (row.cells().values().stream().allMatch(v -> v == null || v.isBlank())) {
                continue;
            }
            headerIdx = i;
            for (Map.Entry<Integer, String> e : row.cells().entrySet()) {
                String field = HEADER_ALIASES.get(normalizeHeader(e.getValue()));
                if (field != null) {
                    columnField.putIfAbsent(e.getKey(), field);
                }
            }
            break;
        }
        if (headerIdx < 0) {
            throw BusinessException.badRequest(format + " 文件为空：请按模板填写表头和至少 1 行图书数据");
        }
        List<String> missing = new ArrayList<>();
        if (!columnField.containsValue("name")) missing.add("书名（name）");
        if (!columnField.containsValue("author")) missing.add("作者（author）");
        if (!columnField.containsValue("price")) missing.add("价格（price）");
        if (!columnField.containsValue("categoryName") && !columnField.containsValue("categoryId")) {
            missing.add("分类（categoryName）");
        }
        if (!missing.isEmpty()) {
            throw BusinessException.badRequest(format + " 表头缺少必需列：" + String.join("、", missing)
                    + "。标准表头：书名、作者、价格、分类、库存、简介、封面（英文 name/author/price/categoryName/stock/description/image 亦可），建议下载模板填写");
        }

        List<BookImportRow> rows = new ArrayList<>();
        List<Integer> indexes = new ArrayList<>();
        for (int i = headerIdx + 1; i < sheetRows.size(); i++) {
            SheetRow row = sheetRows.get(i);
            Map<String, String> byField = new HashMap<>();
            for (Map.Entry<Integer, String> e : columnField.entrySet()) {
                byField.put(e.getValue(), row.cells().getOrDefault(e.getKey(), ""));
            }
            if (byField.values().stream().allMatch(v -> v == null || v.isBlank())) {
                continue; // 纯空行跳过
            }
            String name = trimOrNull(byField.get("name"));
            if (name != null && name.startsWith(EXAMPLE_PREFIX)) {
                continue; // 模板示例行跳过（填写说明明示）
            }
            rows.add(new BookImportRow(
                    name,
                    trimOrNull(byField.get("author")),
                    cellNumber(byField.get("price")),
                    trimOrNull(byField.get("categoryId")),
                    trimOrNull(byField.get("categoryName")),
                    cellNumber(byField.get("stock")),
                    trimOrNull(byField.get("description")),
                    trimOrNull(byField.get("image"))));
            indexes.add(row.rowNumber());
        }
        if (rows.isEmpty()) {
            throw BusinessException.badRequest(format + " 文件里没有可导入的数据行（空行与模板示例行已跳过），请至少填写 1 行真实图书");
        }
        return new ParsedFile(rows, indexes, format);
    }

    /** 数字单元格转 Double 交 service 校验；非数字保留原字符串按行报错；空为 null。 */
    private static Object cellNumber(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String t = raw.trim().replace("¥", "").replace("￥", "").replace(",", "");
        try {
            double d = Double.parseDouble(t);
            return Double.isFinite(d) ? d : raw.trim();
        } catch (NumberFormatException e) {
            return raw.trim();
        }
    }

    private static String trimOrNull(String raw) {
        if (raw == null) {
            return null;
        }
        String t = raw.trim();
        // Excel 数字型书名/作者可能带 .0，纯整数形态去掉尾巴
        if (t.matches("-?\\d+\\.0")) {
            t = t.substring(0, t.length() - 2);
        }
        return t.isEmpty() ? null : t;
    }

    // ------------------------------------------------------------------ Excel 模板生成

    /**
     * 生成认真设计过的导入模板 .xlsx：
     * 「图书导入」墨黑冷灰表头+必填星号+示例行+冻结首行+筛选+列宽+分类下拉/价格库存校验；
     * 「填写说明」字段表与规则；「分类选项」隐藏表供下拉引用现有分类名。
     */
    public static byte[] buildTemplateXlsx(List<String> categoryNames) {
        List<String> categories = categoryNames == null ? List.of() : categoryNames;
        String firstCategory = categories.isEmpty() ? "请替换为现有分类名" : categories.get(0);
        Map<String, String> parts = new LinkedHashMap<>();
        parts.put("[Content_Types].xml", """
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/><Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/><Override PartName="/xl/worksheets/sheet2.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/><Override PartName="/xl/worksheets/sheet3.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/><Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/></Types>""");
        parts.put("_rels/.rels", """
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/></Relationships>""");
        parts.put("xl/workbook.xml", """
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><bookViews><workbookView activeTab="0"/></bookViews><sheets><sheet name="图书导入" sheetId="1" r:id="rId1"/><sheet name="填写说明" sheetId="2" r:id="rId2"/><sheet name="分类选项" sheetId="3" state="hidden" r:id="rId3"/></sheets></workbook>""");
        parts.put("xl/_rels/workbook.xml.rels", """
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/><Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet2.xml"/><Relationship Id="rId3" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet3.xml"/><Relationship Id="rId4" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/></Relationships>""");
        parts.put("xl/styles.xml", stylesXml());
        parts.put("xl/worksheets/sheet1.xml", importSheetXml(firstCategory, categories.size()));
        parts.put("xl/worksheets/sheet2.xml", guideSheetXml(categories));
        parts.put("xl/worksheets/sheet3.xml", categorySheetXml(categories));

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(out, StandardCharsets.UTF_8)) {
            for (Map.Entry<String, String> e : parts.entrySet()) {
                zip.putNextEntry(new ZipEntry(e.getKey()));
                zip.write(e.getValue().getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
        } catch (IOException e) {
            throw new IllegalStateException("生成 Excel 模板失败", e);
        }
        return out.toByteArray();
    }

    /**
     * 样式表：墨黑 #151618 表头白字、必填列钢蓝灰 #3C5A6B 区分、示例行冷灰斜体、
     * 说明标题/小节/表头、细边框 #CED3D6。cellXfs 索引：0默认 1表头 2必填表头 3示例 4标题 5小节 6说明表头 7说明正文 8数字 9居中。
     */
    private static String stylesXml() {
        return """
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
                <fonts count="6">
                <font><sz val="11"/><name val="Microsoft YaHei"/></font>
                <font><b/><sz val="11"/><color rgb="FFFFFFFF"/><name val="Microsoft YaHei"/></font>
                <font><i/><sz val="11"/><color rgb="FF62676B"/><name val="Microsoft YaHei"/></font>
                <font><b/><sz val="16"/><color rgb="FF151618"/><name val="Microsoft YaHei"/></font>
                <font><b/><sz val="12"/><color rgb="FF151618"/><name val="Microsoft YaHei"/></font>
                <font><sz val="11"/><color rgb="FF3C4449"/><name val="Microsoft YaHei"/></font>
                </fonts>
                <fills count="6">
                <fill><patternFill patternType="none"/></fill>
                <fill><patternFill patternType="gray125"/></fill>
                <fill><patternFill patternType="solid"><fgColor rgb="FF151618"/><bgColor rgb="FF151618"/></patternFill></fill>
                <fill><patternFill patternType="solid"><fgColor rgb="FF3C5A6B"/><bgColor rgb="FF3C5A6B"/></patternFill></fill>
                <fill><patternFill patternType="solid"><fgColor rgb="FFF2F4F5"/><bgColor rgb="FFF2F4F5"/></patternFill></fill>
                <fill><patternFill patternType="solid"><fgColor rgb="FFEEF0F1"/><bgColor rgb="FFEEF0F1"/></patternFill></fill>
                </fills>
                <borders count="2">
                <border><left/><right/><top/><bottom/><diagonal/></border>
                <border><left style="thin"><color rgb="FFCED3D6"/></left><right style="thin"><color rgb="FFCED3D6"/></right><top style="thin"><color rgb="FFCED3D6"/></top><bottom style="thin"><color rgb="FFCED3D6"/></bottom><diagonal/></border>
                </borders>
                <cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs>
                <cellXfs count="10">
                <xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0"/>
                <xf numFmtId="0" fontId="1" fillId="2" borderId="1" xfId="0" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="center" vertical="center" wrapText="1"/></xf>
                <xf numFmtId="0" fontId="1" fillId="3" borderId="1" xfId="0" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="center" vertical="center" wrapText="1"/></xf>
                <xf numFmtId="0" fontId="2" fillId="4" borderId="1" xfId="0" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment vertical="center" wrapText="1"/></xf>
                <xf numFmtId="0" fontId="3" fillId="0" borderId="0" xfId="0" applyFont="1" applyAlignment="1"><alignment vertical="center"/></xf>
                <xf numFmtId="0" fontId="4" fillId="5" borderId="0" xfId="0" applyFont="1" applyFill="1" applyAlignment="1"><alignment vertical="center"/></xf>
                <xf numFmtId="0" fontId="1" fillId="2" borderId="1" xfId="0" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="center" vertical="center" wrapText="1"/></xf>
                <xf numFmtId="0" fontId="5" fillId="0" borderId="1" xfId="0" applyFont="1" applyBorder="1" applyAlignment="1"><alignment vertical="center" wrapText="1"/></xf>
                <xf numFmtId="2" fontId="0" fillId="0" borderId="1" xfId="0" applyNumberFormat="1" applyBorder="1" applyAlignment="1"><alignment horizontal="right" vertical="center"/></xf>
                <xf numFmtId="0" fontId="0" fillId="0" borderId="1" xfId="0" applyBorder="1" applyAlignment="1"><alignment horizontal="center" vertical="center"/></xf>
                </cellXfs>
                <cellStyles count="1"><cellStyle name="Normal" xfId="0" builtinId="0"/></cellStyles>
                </styleSheet>""";
    }

    private static String importSheetXml(String firstCategory, int categoryCount) {
        StringBuilder sb = new StringBuilder();
        sb.append("""
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
                <sheetPr><pageSetUpPr fitToPage="1"/></sheetPr>
                <sheetViews><sheetView workbookViewId="0"><pane ySplit="1" topLeftCell="A2" activePane="bottomLeft" state="frozen"/><selection pane="bottomLeft" activeCell="A2" sqref="A2"/></sheetView></sheetViews>
                <sheetFormatPr defaultRowHeight="20"/>
                <cols>
                <col min="1" max="1" width="34" customWidth="1"/>
                <col min="2" max="2" width="20" customWidth="1"/>
                <col min="3" max="3" width="14" customWidth="1"/>
                <col min="4" max="4" width="20" customWidth="1"/>
                <col min="5" max="5" width="12" customWidth="1"/>
                <col min="6" max="6" width="44" customWidth="1"/>
                <col min="7" max="7" width="22" customWidth="1"/>
                </cols>
                <sheetData>
                """);
        // 表头：必填列（书名/作者/价格/分类）钢蓝灰+星号，选填墨黑
        sb.append(rowXml(1, 30,
                strCell("A1", 2, "书名 *"), strCell("B1", 2, "作者 *"),
                strCell("C1", 2, "价格 *"), strCell("D1", 2, "分类 *"),
                strCell("E1", 1, "库存"), strCell("F1", 1, "简介"), strCell("G1", 1, "封面")));
        // 示例行（导入时自动跳过）
        sb.append(rowXml(2, 28,
                strCell("A2", 3, "示例占位书名A（自动跳过）"),
                strCell("B2", 3, "示例作者A"), numCell("C2", 3, "39.90"),
                strCell("D2", 3, firstCategory), strCell("E2", 3, ""),
                strCell("F2", 3, "示例简介可留空；真实导入请从第 4 行开始填写"), strCell("G2", 3, "")));
        sb.append(rowXml(3, 28,
                strCell("A3", 3, "示例占位书名B（自动跳过）"),
                strCell("B3", 3, "示例作者B"), numCell("C3", 3, "59.00"),
                strCell("D3", 3, firstCategory), numCell("E3", 3, "10"),
                strCell("F3", 3, "库存留空=未知，0=缺货"), strCell("G3", 3, "")));
        // 预留 30 行空白带边框，方便直接填
        for (int r = 4; r <= 33; r++) {
            sb.append(rowXml(r, 20,
                    strCell("A" + r, 7, ""), strCell("B" + r, 7, ""), strCell("C" + r, 8, ""),
                    strCell("D" + r, 7, ""), strCell("E" + r, 9, ""), strCell("F" + r, 7, ""),
                    strCell("G" + r, 7, "")));
        }
        sb.append("</sheetData>");
        sb.append("<autoFilter ref=\"A1:G33\"/>");
        // 数据校验：分类下拉（引用隐藏表）、价格>0、库存非负整数；范围覆盖到 203 行（单次上限 200 数据行）
        sb.append("<dataValidations count=\"").append(categoryCount > 0 ? 3 : 2).append("\">");
        if (categoryCount > 0) {
            sb.append("<dataValidation type=\"list\" allowBlank=\"1\" showDropDown=\"0\" showErrorMessage=\"1\" ")
                    .append("errorTitle=\"分类不存在\" error=\"请从下拉中选择现有分类，或先在后台新建分类\" ")
                    .append("promptTitle=\"选择分类\" prompt=\"分类必须与后台现有分类名一致\" showInputMessage=\"1\" sqref=\"D4:D203\">")
                    .append("<formula1>分类选项!$A$2:$A$").append(categoryCount + 1).append("</formula1></dataValidation>");
        }
        sb.append("""
                <dataValidation type="decimal" operator="greaterThan" allowBlank="1" showErrorMessage="1" errorTitle="价格不正确" error="价格必须大于 0" promptTitle="填写价格" prompt="单位：元，如 39.90" showInputMessage="1" sqref="C4:C203"><formula1>0</formula1></dataValidation>
                <dataValidation type="whole" operator="greaterThanOrEqual" allowBlank="1" showErrorMessage="1" errorTitle="库存不正确" error="库存必须是非负整数，留空表示未知" promptTitle="填写库存" prompt="留空=未知，0=缺货" showInputMessage="1" sqref="E4:E203"><formula1>0</formula1></dataValidation>
                </dataValidations>""");
        sb.append("<pageSetup orientation=\"landscape\" paperSize=\"9\" fitToWidth=\"1\" fitToHeight=\"0\"/>");
        sb.append("</worksheet>");
        return sb.toString();
    }

    private static String guideSheetXml(List<String> categories) {
        StringBuilder sb = new StringBuilder();
        sb.append("""
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
                <sheetPr><pageSetUpPr fitToPage="1"/></sheetPr>
                <sheetViews><sheetView workbookViewId="0" showGridLines="0"/></sheetViews>
                <sheetFormatPr defaultRowHeight="20"/>
                <cols>
                <col min="1" max="1" width="18" customWidth="1"/>
                <col min="2" max="2" width="14" customWidth="1"/>
                <col min="3" max="3" width="72" customWidth="1"/>
                </cols>
                <sheetData>
                """);
        List<String> merges = new ArrayList<>(List.of(
                "A1:C1", "A2:C2", "A4:C4", "A14:C14",
                "A15:C15", "A16:C16", "A17:C17", "A18:C18", "A19:C19", "A20:C20",
                "A22:C22", "A23:C23"));
        int r = 1;
        sb.append(rowXml(r++, 34, strCell("A1", 4, "纸间书店 · 图书导入模板填写说明")));
        sb.append(rowXml(r++, 36, strCell("A2", 7, "在「图书导入」表从第 4 行开始填写真实图书，保存后到后台「批量导入图书」拖入本文件，先预检再一键导入入库。")));
        r++;
        sb.append(rowXml(r++, 26, strCell("A" + (r - 1), 5, "字段说明")));
        sb.append(rowXml(r++, 24,
                strCell("A" + (r - 1), 6, "列"), strCell("B" + (r - 1), 6, "必填"),
                strCell("C" + (r - 1), 6, "填写规则")));
        String[][] fields = {
                {"书名", "必填", "≤100 字；与库中已有书名或本批其它行重名，该行会被跳过并说明原因"},
                {"作者", "必填", "≤100 字"},
                {"价格", "必填", "大于 0 的数字，单位元，如 39.90；不要写「元」字"},
                {"分类", "必填", "从下拉选择后台现有分类（精确匹配，不会自动新建）；没有的分类请先在后台新建"},
                {"库存", "选填", "非负整数；留空 = 库存未知，0 = 缺货"},
                {"简介", "选填", "≤255 字"},
                {"封面", "选填", "封面文件名 ≤100 字，留空则无封面"},
        };
        for (String[] f : fields) {
            sb.append(rowXml(r++, 24,
                    strCell("A" + (r - 1), 7, f[0]), strCell("B" + (r - 1), 9, f[1]),
                    strCell("C" + (r - 1), 7, f[2])));
        }
        r++;
        sb.append(rowXml(r++, 26, strCell("A" + (r - 1), 5, "导入规则")));
        String[] rules = {
                "单次最多导入 200 行数据，超过请拆成多个文件分批导入。",
                "第 2、3 行是示例行（书名以「示例占位」开头），导入时自动跳过，不用删除。",
                "纯空行自动跳过；某一行填错只跳过该行，其余好行照常入库，报告会按 Excel 行号逐行说明。",
                "表头也支持英文：name / author / price / categoryName / stock / description / image，大小写不敏感。",
                "只支持 .xlsx 与 .csv；老版 .xls 请另存为 .xlsx 后再导入。",
                "建议先点「先校验（不导入）」预检，确认无误后再一键导入入库。",
        };
        for (String rule : rules) {
            sb.append(rowXml(r++, 36, strCell("A" + (r - 1), 7, "· " + rule)));
        }
        r++;
        sb.append(rowXml(r++, 26, strCell("A" + (r - 1), 5, "当前现有分类（下拉选项）")));
        if (categories.isEmpty()) {
            sb.append(rowXml(r++, 24, strCell("A" + (r - 1), 7,
                    "当前还没有分类：请先在后台「分类管理」新建分类，再重新下载模板，下拉里就会出现。")));
        } else {
            sb.append(rowXml(r++, 24, strCell("A" + (r - 1), 7, String.join("、", categories))));
        }
        sb.append("</sheetData>");
        // 长文本行合并 A:C 显示（标题/小节/规则/分类），字段表保持三列
        sb.append("<mergeCells count=\"" + merges.size() + "\">");
        for (String merge : merges) {
            sb.append("<mergeCell ref=\"").append(merge).append("\"/>");
        }
        sb.append("</mergeCells>");
        sb.append("<pageSetup orientation=\"landscape\" paperSize=\"9\" fitToWidth=\"1\" fitToHeight=\"1\"/>");
        sb.append("</worksheet>");
        return sb.toString();
    }

    private static String categorySheetXml(List<String> categories) {
        StringBuilder sb = new StringBuilder();
        sb.append("""
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
                <sheetData>
                """);
        sb.append(rowXml(1, 20, strCell("A1", 6, "分类名")));
        int r = 2;
        for (String name : categories) {
            sb.append(rowXml(r, 20, strCell("A" + r, 7, name)));
            r++;
        }
        if (categories.isEmpty()) {
            sb.append(rowXml(2, 20, strCell("A2", 7, "请先新建分类")));
        }
        sb.append("</sheetData></worksheet>");
        return sb.toString();
    }

    private static String rowXml(int rowNumber, int height, String... cells) {
        return "<row r=\"" + rowNumber + "\" ht=\"" + height + "\" customHeight=\"1\">"
                + String.join("", cells) + "</row>";
    }

    private static String strCell(String ref, int style, String value) {
        if (value == null || value.isEmpty()) {
            return "<c r=\"" + ref + "\" s=\"" + style + "\"/>";
        }
        return "<c r=\"" + ref + "\" s=\"" + style + "\" t=\"inlineStr\"><is><t xml:space=\"preserve\">"
                + escapeXml(value) + "</t></is></c>";
    }

    private static String numCell(String ref, int style, String value) {
        return "<c r=\"" + ref + "\" s=\"" + style + "\"><v>" + value + "</v></c>";
    }

    static String escapeXml(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;").replace("'", "&apos;");
    }
}
