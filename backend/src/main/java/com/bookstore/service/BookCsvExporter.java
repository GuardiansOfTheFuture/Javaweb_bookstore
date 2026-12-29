package com.bookstore.service;

import com.bookstore.dto.BookDto;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * 后台图书 CSV 导出拼装（纯 JDK，无新依赖）：UTF-8 BOM + 中文表头 + CRLF 行尾。
 * 数据源固定为 CatalogService 复用 BookQuery/BookSearchCustomImpl 搜索后组装的 BookDto，
 * 不另写匹配规则、不编造库存或评分；单元格安全直接复用 {@link OrderCsvExporter#escapeCell(String)}，
 * 不复制第二份公式注入中和与 RFC 4180 引号转义逻辑。
 */
public final class BookCsvExporter {
    public static final int EXPORT_MAX_ROWS = 5000;
    private static final byte[] UTF8_BOM = {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF};
    private static final String HEADER =
            "图书ID,书名,作者,价格,分类ID,分类名,库存,平均评分,评价数,封面文件名,简介";

    private BookCsvExporter() {}

    /** 生成带 UTF-8 BOM 的完整字节流，Excel 直接双击打开中文不乱码。 */
    public static byte[] toCsvBytes(List<BookDto> books) {
        byte[] content = toCsv(books).getBytes(StandardCharsets.UTF_8);
        byte[] result = new byte[UTF8_BOM.length + content.length];
        System.arraycopy(UTF8_BOM, 0, result, 0, UTF8_BOM.length);
        System.arraycopy(content, 0, result, UTF8_BOM.length, content.length);
        return result;
    }

    /** 生成不含 BOM 的 CSV 文本（行尾 CRLF，空列表只输出一行表头）。 */
    public static String toCsv(List<BookDto> books) {
        StringBuilder sb = new StringBuilder(HEADER).append("\r\n");
        if (books == null) {
            return sb.toString();
        }
        for (BookDto book : books) {
            if (book == null) continue;
            sb.append(OrderCsvExporter.escapeCell(book.id())).append(',')
                    .append(OrderCsvExporter.escapeCell(book.name())).append(',')
                    .append(OrderCsvExporter.escapeCell(book.author())).append(',')
                    .append(OrderCsvExporter.escapeCell(formatPrice(book.price()))).append(',')
                    .append(OrderCsvExporter.escapeCell(book.categoryId())).append(',')
                    .append(OrderCsvExporter.escapeCell(book.categoryName())).append(',')
                    .append(OrderCsvExporter.escapeCell(formatStock(book.stock()))).append(',')
                    .append(OrderCsvExporter.escapeCell(formatRating(book.averageRating()))).append(',')
                    .append(OrderCsvExporter.escapeCell(String.valueOf(book.reviewCount()))).append(',')
                    .append(OrderCsvExporter.escapeCell(book.image())).append(',')
                    .append(OrderCsvExporter.escapeCell(book.description()))
                    .append("\r\n");
        }
        return sb.toString();
    }

    /** 库存：null=库存未知输出空串（绝不写 0），0 输出 0，正整数输出真实值。 */
    private static String formatStock(Integer stock) {
        return stock == null ? "" : String.valueOf(stock);
    }

    /** 平均评分：无评价（null）输出空串（不编造 0 分），有值保留一位小数。 */
    private static String formatRating(Double averageRating) {
        return averageRating == null ? ""
                : BigDecimal.valueOf(averageRating).setScale(1, RoundingMode.HALF_UP).toPlainString();
    }

    private static String formatPrice(double price) {
        return BigDecimal.valueOf(price).setScale(2, RoundingMode.HALF_UP).toPlainString();
    }
}
