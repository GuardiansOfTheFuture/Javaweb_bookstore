package com.bookstore.service;

import com.bookstore.dto.OrderDto;
import com.bookstore.dto.OrderDto.OrderItemDto;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * 后台订单 CSV 导出拼装（纯 JDK，无新依赖）：UTF-8 BOM + 中文表头 + RFC 4180 引号转义 + 公式注入中和。
 * 数据源固定为 OrderService.listAdminOrdersForExport 返回的 OrderDto（与运营台订单列表同一筛选口径），不另写查询口径、不编造字段。
 */
public final class OrderCsvExporter {
    public static final int EXPORT_MAX_ROWS = 5000;
    private static final byte[] UTF8_BOM = {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF};
    private static final String HEADER =
            "订单号,下单时间,用户名,状态,总价,商品件数,商品明细,收货人,收货电话,收货地址,发货时间,完成时间,取消时间,订单备注";
    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private OrderCsvExporter() {}

    /** 生成带 UTF-8 BOM 的完整字节流，Excel 直接双击打开中文不乱码。 */
    public static byte[] toCsvBytes(List<OrderDto> orders) {
        byte[] content = toCsv(orders).getBytes(StandardCharsets.UTF_8);
        byte[] result = new byte[UTF8_BOM.length + content.length];
        System.arraycopy(UTF8_BOM, 0, result, 0, UTF8_BOM.length);
        System.arraycopy(content, 0, result, UTF8_BOM.length, content.length);
        return result;
    }

    /** 生成不含 BOM 的 CSV 文本（行尾 CRLF，空列表只输出一行表头）。 */
    public static String toCsv(List<OrderDto> orders) {
        StringBuilder sb = new StringBuilder(HEADER).append("\r\n");
        if (orders == null) {
            return sb.toString();
        }
        for (OrderDto order : orders) {
            if (order == null) continue;
            StringBuilder detail = new StringBuilder();
            int totalQty = 0;
            if (order.items() != null) {
                for (OrderItemDto item : order.items()) {
                    if (item == null) continue;
                    if (detail.length() > 0) detail.append(';');
                    detail.append(item.bookName() == null ? "" : item.bookName())
                            .append('×').append(item.quantity());
                    totalQty += item.quantity();
                }
            }
            String statusText = order.statusLabel() != null ? order.statusLabel()
                    : (order.status() == null ? "" : order.status());
            sb.append(escapeCell(order.id())).append(',')
                    .append(escapeCell(formatTime(order.ordertime()))).append(',')
                    .append(escapeCell(order.username())).append(',')
                    .append(escapeCell(statusText)).append(',')
                    .append(escapeCell(formatPrice(order.price()))).append(',')
                    .append(escapeCell(String.valueOf(totalQty))).append(',')
                    .append(escapeCell(detail.toString())).append(',')
                    .append(escapeCell(order.receiverName())).append(',')
                    .append(escapeCell(order.receiverPhone())).append(',')
                    .append(escapeCell(order.shippingAddress())).append(',')
                    .append(escapeCell(formatTime(order.shippedAt()))).append(',')
                    .append(escapeCell(formatTime(order.completedAt()))).append(',')
                    .append(escapeCell(formatTime(order.cancelledAt()))).append(',')
                    // 备注为买家自由文本：含逗号/换行/等号开头时 escapeCell 已做引号转义与公式注入中和
                    .append(escapeCell(order.buyerRemark()))
                    .append("\r\n");
        }
        return sb.toString();
    }

    /**
     * 单元格安全处理：
     * 1) null 输出空串；以 =、+、-、@、制表符、回车（或换行）开头时先加单引号 ' 中和公式注入；
     * 2) 含逗号、双引号、换行（\n 或 \r）时用双引号包裹，内部双引号双写。
     */
    public static String escapeCell(String raw) {
        String s = raw == null ? "" : raw;
        if (!s.isEmpty()) {
            char first = s.charAt(0);
            if (first == '=' || first == '+' || first == '-' || first == '@'
                    || first == '\t' || first == '\r' || first == '\n') {
                s = "'" + s;
            }
        }
        if (s.indexOf(',') >= 0 || s.indexOf('"') >= 0 || s.indexOf('\n') >= 0 || s.indexOf('\r') >= 0) {
            return "\"" + s.replace("\"", "\"\"") + "\"";
        }
        return s;
    }

    private static String formatTime(LocalDateTime time) {
        return time == null ? "" : TIME_FORMAT.format(time);
    }

    private static String formatPrice(double price) {
        return BigDecimal.valueOf(price).setScale(2, RoundingMode.HALF_UP).toPlainString();
    }
}
