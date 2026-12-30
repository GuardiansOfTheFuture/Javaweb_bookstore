package com.bookstore;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.bookstore.domain.BookEntity;
import com.bookstore.domain.OrderEntity;
import com.bookstore.domain.OrderItemEntity;
import com.bookstore.domain.OrderStatus;
import com.bookstore.domain.UserEntity;
import com.bookstore.repository.AdminAuditLogRepository;
import com.bookstore.repository.AuthSessionRepository;
import com.bookstore.repository.BookRepository;
import com.bookstore.repository.OrderItemRepository;
import com.bookstore.repository.OrderRepository;
import com.bookstore.repository.UserRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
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

/** 后台订单 CSV 导出：MockMvc + H2 覆盖 BOM/中文表头/鉴权、状态筛选与非法 status 一致、转义、公式注入、空结果与审计。 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
class AdminOrderExportApiTest {
    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper mapper;
    @Autowired private OrderRepository orderRepository;
    @Autowired private OrderItemRepository orderItemRepository;
    @Autowired private BookRepository bookRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private AuthSessionRepository sessionRepository;
    @Autowired private AdminAuditLogRepository auditRepository;

    private static final String BOOK_ID = "demo-book-01";
    private static final List<String> EXPECTED_HEADER = List.of(
            "订单号", "下单时间", "用户名", "状态", "总价", "商品件数", "商品明细",
            "收货人", "收货电话", "收货地址", "发货时间", "完成时间", "取消时间", "订单备注");

    private final List<String> createdOrderIds = new ArrayList<>();
    private final List<String> createdUserIds = new ArrayList<>();
    private final Set<String> existingAuditIds = new HashSet<>();

    @BeforeEach
    void snapshotAudit() {
        existingAuditIds.clear();
        auditRepository.findAll().forEach(row -> existingAuditIds.add(row.getId()));
    }

    @AfterEach
    void tearDown() {
        for (String orderId : createdOrderIds) {
            orderItemRepository.deleteAll(orderItemRepository.findByOrderIdOrderById(orderId));
            orderRepository.findById(orderId).ifPresent(orderRepository::delete);
        }
        createdOrderIds.clear();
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

    private String demoAuth() throws Exception {
        MvcResult res = mvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "username", "demo", "password", "demo123456"))))
                .andExpect(status().isOk()).andReturn();
        return "Bearer " + data(res).path("token").asText();
    }

    private String registerNonAdmin() throws Exception {
        String username = "exp-user-" + UUID.randomUUID().toString().substring(0, 8);
        MvcResult res = mvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "username", username, "password", "secret123",
                                "phone", "010-66666666", "cellphone", "13900000066",
                                "email", "exp-user@example.com", "address", "导出测试地址"))))
                .andExpect(status().isOk()).andReturn();
        createdUserIds.add(data(res).path("user").path("id").asText());
        return "Bearer " + data(res).path("token").asText();
    }

    private UserEntity createExportUser(String username) {
        UserEntity u = new UserEntity();
        u.setId("exp-u-" + UUID.randomUUID().toString().substring(0, 16));
        u.setUsername(username);
        u.setPassword("test-only-hash-placeholder");
        u.setPhone("010-12345678");
        u.setCellphone("13800000000");
        u.setEmail("exp@example.com");
        u.setAddress("测试地址");
        userRepository.save(u);
        createdUserIds.add(u.getId());
        return u;
    }

    private OrderEntity createOrder(UserEntity user, OrderStatus status, double price,
                                    String receiverName, String receiverPhone, String address,
                                    Integer itemQty) {
        OrderEntity o = new OrderEntity();
        o.setId("exp-order-" + UUID.randomUUID().toString().substring(0, 12));
        o.setOrdertime(LocalDateTime.of(2026, 12, 28, 10, 30, 15));
        o.setPrice(price);
        o.applyStatus(status);
        if (status == OrderStatus.SHIPPED) o.setShippedAt(LocalDateTime.of(2026, 12, 28, 11, 0, 0));
        o.setUser(user);
        o.setReceiverName(receiverName);
        o.setReceiverPhone(receiverPhone);
        o.setShippingAddress(address);
        orderRepository.save(o);
        createdOrderIds.add(o.getId());
        if (itemQty != null) {
            BookEntity book = bookRepository.findById(BOOK_ID).orElseThrow();
            OrderItemEntity item = new OrderItemEntity();
            item.setId("exp-item-" + UUID.randomUUID().toString().substring(0, 16));
            item.setOrder(o);
            item.setBook(book);
            item.setQuantity(itemQty);
            item.setPrice(price);
            orderItemRepository.save(item);
        }
        return o;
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

    /** 支持双引号包裹、双写引号与引号内换行/逗号的 CSV 解析器（仅测试用）。 */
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

    @Test
    void adminExportReturns200CsvWithBomChineseHeaderAndWritesAudit() throws Exception {
        String admin = demoAuth();
        MvcResult res = mvc.perform(get("/api/admin/orders/export")
                        .header("Authorization", admin))
                .andExpect(status().isOk()).andReturn();

        String contentType = res.getResponse().getContentType();
        assertNotNull(contentType);
        assertTrue(contentType.startsWith("text/csv"), "Content-Type 应为 text/csv，实际：" + contentType);
        assertTrue(contentType.toLowerCase().contains("utf-8"), "Content-Type 应声明 UTF-8：" + contentType);
        assertEquals("false", res.getResponse().getHeader("X-Export-Truncated"));
        String disposition = res.getResponse().getHeader("Content-Disposition");
        assertNotNull(disposition);
        assertTrue(disposition.matches("attachment; filename=\"orders-\\d{8}-\\d{6}\\.csv\""),
                "Content-Disposition 文件名格式不符：" + disposition);

        List<List<String>> rows = parseCsv(csvText(res));
        assertEquals(EXPECTED_HEADER, rows.get(0), "中文表头顺序与内容必须完全一致");
        MvcResult listRes = mvc.perform(get("/api/admin/orders")
                        .header("Authorization", admin))
                .andExpect(status().isOk()).andReturn();
        int listCount = data(listRes).path("totalElements").asInt();
        assertEquals(listCount + 1, rows.size(), "未筛选导出单数应与列表接口一致");
        for (List<String> row : rows) {
            assertEquals(14, row.size(), "每行必须恰好 14 列（含末列订单备注）");
        }
        if (!rows.isEmpty() && listCount > 0) {
            assertEquals(data(listRes).path("items").get(0).path("id").asText(), rows.get(1).get(0), "默认按下单时间倒序首单一致");
            assertTrue(rows.get(1).get(1).matches("\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2}"),
                    "下单时间格式应为 yyyy-MM-dd HH:mm:ss：" + rows.get(1).get(1));
        }

        assertTrue(auditRepository.findAll().stream()
                        .anyMatch(r -> "ORDER_EXPORT".equals(r.getAction())
                                && r.getSummary().contains("导出订单 CSV")
                                && r.getSummary().contains(String.valueOf(listCount)) && "demo".equals(r.getAdminUsername())),
                "导出成功必须写入 ORDER_EXPORT 审计并注明导出单数");
    }

    @Test
    void statusFilterExportsOnlyThatStatusAndIllegalStatusMatchesList() throws Exception {
        String admin = demoAuth();
        String filterUsername = "exp-filter-" + UUID.randomUUID().toString().substring(0, 6);
        UserEntity u = createExportUser(filterUsername);
        OrderEntity pending = createOrder(u, OrderStatus.PENDING, 50.0, "张三", "13800000001", "地址A", 1);
        OrderEntity shipped = createOrder(u, OrderStatus.SHIPPED, 80.0, "李四", "13800000002", "地址B", 2);

        MvcResult exportRes = mvc.perform(get("/api/admin/orders/export?status=SHIPPED&q=" + filterUsername)
                        .header("Authorization", admin))
                .andExpect(status().isOk()).andReturn();
        List<List<String>> rows = parseCsv(csvText(exportRes));
        assertTrue(rows.size() > 1, "status=SHIPPED 应至少导出刚创建的已发货测试单");
        assertEquals(rows.size() - 1, countStatus(rows, "已发货"), "除表头外所有行状态必须都是已发货");
        Set<String> exportedIds = new HashSet<>();
        for (int i = 1; i < rows.size(); i++) {
            exportedIds.add(rows.get(i).get(0));
            assertEquals("已发货", rows.get(i).get(3));
        }
        assertTrue(exportedIds.contains(shipped.getId()));
        assertFalse(exportedIds.contains(pending.getId()));

        MvcResult listRes = mvc.perform(get("/api/admin/orders?status=SHIPPED&q=" + filterUsername)
                        .header("Authorization", admin))
                .andExpect(status().isOk()).andReturn();
        Set<String> listIds = new HashSet<>();
        for (JsonNode n : data(listRes).path("items")) listIds.add(n.path("id").asText());
        assertEquals(listIds, exportedIds, "导出与列表 status 筛选口径必须完全一致");

        MvcResult badList = mvc.perform(get("/api/admin/orders?status=NOT_A_STATUS")
                .header("Authorization", admin)).andReturn();
        MvcResult badExport = mvc.perform(get("/api/admin/orders/export?status=NOT_A_STATUS")
                .header("Authorization", admin)).andReturn();
        assertEquals(400, badList.getResponse().getStatus());
        assertEquals(400, badExport.getResponse().getStatus(), "非法 status 必须与列表同样返回 400");
        assertEquals(mapper.readTree(badList.getResponse().getContentAsString()).path("message").asText(),
                mapper.readTree(badExport.getResponse().getContentAsString()).path("message").asText());
    }

    private int countStatus(List<List<String>> rows, String label) {
        int n = 0;
        for (int i = 1; i < rows.size(); i++) if (label.equals(rows.get(i).get(3))) n++;
        return n;
    }

    @Test
    void commaQuoteNewlineEscapedAndFormulaInjectionNeutralized() throws Exception {
        String admin = demoAuth();
        String evilUsername = "=cmd-" + UUID.randomUUID().toString().substring(0, 8);
        UserEntity u = createExportUser(evilUsername);
        String rawReceiver = "张,三\"四\"五\n收";
        String rawAddress = "上海市\"浦东\", 新区\n大道 1 号";
        OrderEntity order = createOrder(u, OrderStatus.PENDING, 123.4, rawReceiver, "+8613800138000", rawAddress, 3);

        MvcResult res = mvc.perform(get("/api/admin/orders/export?status=PENDING")
                        .header("Authorization", admin))
                .andExpect(status().isOk()).andReturn();
        String rawCsv = csvText(res);
        assertTrue(rawCsv.contains("\"张,三\"\"四\"\"五\n收\""), "含逗号/引号/换行字段应加双引号且内部引号双写，实际：" + rawCsv);

        List<List<String>> rows = parseCsv(rawCsv);
        List<String> target = null;
        for (List<String> row : rows) {
            if (order.getId().equals(row.get(0))) target = row;
        }
        assertNotNull(target, "导出中应包含测试订单");
        assertEquals("'" + evilUsername, target.get(2), "以 = 开头的用户名必须加单引号中和");
        assertEquals("123.40", target.get(4), "总价保留两位小数");
        assertEquals("3", target.get(5), "商品件数为数量总和");
        BookEntity book = bookRepository.findById(BOOK_ID).orElseThrow();
        assertEquals(book.getName() + "×3", target.get(6), "商品明细为 书名×数量");
        assertEquals(rawReceiver, target.get(7), "收货人转义解析后应还原原文");
        assertEquals("'+8613800138000", target.get(8), "以 + 开头的电话同样按公式注入规则中和");
        assertEquals(rawAddress, target.get(9), "收货地址换行与引号解析后应还原原文");
    }

    @Test
    void unauthenticatedAndNonAdminCannotExport() throws Exception {
        long auditCountBefore = auditRepository.count();
        mvc.perform(get("/api/admin/orders/export"))
                .andExpect(status().isUnauthorized());
        String user = registerNonAdmin();
        mvc.perform(get("/api/admin/orders/export").header("Authorization", user))
                .andExpect(status().isForbidden());
        assertEquals(auditCountBefore, auditRepository.count(), "鉴权拒绝的导出不得写审计");
    }

    @Test
    void emptyResultReturnsHeaderOnlyWithoutError() throws Exception {
        String admin = demoAuth();
        List<OrderEntity> cancelled = orderRepository.findByStatusOrderByOrdertimeDesc("CANCELLED");
        List<Boolean> oldStates = new ArrayList<>();
        List<LocalDateTime> oldTimes = new ArrayList<>();
        for (OrderEntity o : cancelled) {
            oldStates.add(o.getState());
            oldTimes.add(o.getCancelledAt());
            o.applyStatus(OrderStatus.PENDING);
            orderRepository.save(o);
        }
        try {
            MvcResult res = mvc.perform(get("/api/admin/orders/export?status=CANCELLED")
                            .header("Authorization", admin))
                    .andExpect(status().isOk()).andReturn();
            assertEquals("false", res.getResponse().getHeader("X-Export-Truncated"));
            List<List<String>> rows = parseCsv(csvText(res));
            assertEquals(1, rows.size(), "空结果必须只有一行表头，不报错");
            assertEquals(EXPECTED_HEADER, rows.get(0));
        } finally {
            for (int i = 0; i < cancelled.size(); i++) {
                OrderEntity fresh = orderRepository.findById(cancelled.get(i).getId()).orElseThrow();
                fresh.setStatus("CANCELLED");
                fresh.setState(oldStates.get(i));
                fresh.setCancelledAt(oldTimes.get(i));
                orderRepository.save(fresh);
            }
        }
    }
}
