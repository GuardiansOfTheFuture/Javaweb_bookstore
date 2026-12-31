package com.bookstore;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.bookstore.domain.BookEntity;
import com.bookstore.domain.StockAlertSubscriptionEntity;
import com.bookstore.repository.AdminAuditLogRepository;
import com.bookstore.repository.AuthSessionRepository;
import com.bookstore.repository.BookRepository;
import com.bookstore.repository.CategoryRepository;
import com.bookstore.repository.OrderItemRepository;
import com.bookstore.repository.OrderRepository;
import com.bookstore.repository.StockAlertSubscriptionRepository;
import com.bookstore.repository.UserNotificationRepository;
import com.bookstore.repository.UserRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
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

/** 缺货到货提醒订阅：真实 H2 + MockMvc 端到端覆盖订阅/取消/状态/列表/补货触发/幂等重订/权限隔离与全链路。 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
class StockAlertSubscriptionApiTest {
    private static final String DEMO_BOOK_OUT_OF_STOCK = "demo-book-06"; // 《三体》 seed 库存为 0

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper mapper;
    @Autowired private Clock clock;
    @Autowired private StockAlertSubscriptionRepository subscriptionRepository;
    @Autowired private UserNotificationRepository notificationRepository;
    @Autowired private BookRepository bookRepository;
    @Autowired private CategoryRepository categoryRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private AuthSessionRepository sessionRepository;
    @Autowired private AdminAuditLogRepository auditRepository;
    @Autowired private OrderRepository orderRepository;
    @Autowired private OrderItemRepository orderItemRepository;
    private final List<String> createdOrderIds = new ArrayList<>();

    private final List<String> createdUserIds = new ArrayList<>();
    private final List<String> createdBookIds = new ArrayList<>();
    private final Set<String> touchedUserIds = new HashSet<>();
    private final Set<String> touchedBookIds = new HashSet<>();
    private final Map<String, Integer> initialStockByBookId = new HashMap<>();

    @AfterEach
    void tearDown() {
        subscriptionRepository.findAll().stream()
                .filter(r -> touchedUserIds.contains(r.getUserId())
                        || touchedBookIds.contains(r.getBookId()))
                .forEach(subscriptionRepository::delete);
        notificationRepository.findAll().stream()
                .filter(n -> createdUserIds.contains(n.getUserId())
                        || (touchedUserIds.contains(n.getUserId())
                            && "STOCK_ARRIVED".equals(n.getType())))
                .forEach(notificationRepository::delete);
        auditRepository.findAll().stream()
                .filter(a -> a.getTargetId() != null && touchedBookIds.contains(a.getTargetId()))
                .forEach(auditRepository::delete);
        for (Map.Entry<String, Integer> e : initialStockByBookId.entrySet()) {
            bookRepository.findById(e.getKey()).ifPresent(b -> {
                b.setStock(e.getValue());
                bookRepository.save(b);
            });
        }
        for (String orderId : createdOrderIds) {
            orderItemRepository.deleteAll(orderItemRepository.findByOrderIdOrderById(orderId));
            orderRepository.findById(orderId).ifPresent(orderRepository::delete);
        }
        createdOrderIds.clear();
        createdBookIds.forEach(id -> bookRepository.findById(id).ifPresent(bookRepository::delete));
        sessionRepository.findAll().stream()
                .filter(s -> createdUserIds.contains(s.getUserId()))
                .forEach(sessionRepository::delete);
        createdUserIds.forEach(id -> userRepository.findById(id).ifPresent(userRepository::delete));

        createdUserIds.clear();
        createdBookIds.clear();
        touchedUserIds.clear();
        touchedBookIds.clear();
        initialStockByBookId.clear();
    }

    private record TestUser(String auth, String userId) {}

    private JsonNode data(MvcResult result) throws Exception {
        return mapper.readTree(result.getResponse().getContentAsString()).path("data");
    }

    private TestUser registerUser(String prefix) throws Exception {
        String username = prefix + "-" + UUID.randomUUID().toString().substring(0, 8);
        MvcResult res = mvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "username", username, "password", "secret123",
                                "phone", "010-66667777", "cellphone", "13900000077",
                                "email", "stock-alert@example.com", "address", "到货测试地址 8 号"))))
                .andExpect(status().isOk()).andReturn();
        String userId = data(res).path("user").path("id").asText();
        createdUserIds.add(userId);
        touchedUserIds.add(userId);
        return new TestUser("Bearer " + data(res).path("token").asText(), userId);
    }

    private String adminLogin() throws Exception {
        MvcResult res = mvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "username", "demo", "password", "demo123456"))))
                .andExpect(status().isOk()).andReturn();
        return "Bearer " + data(res).path("token").asText();
    }

    /** 直接经 JPA 造一本库存可控的独立测试书，避免与其他测试并发改同一本书相互干扰。 */
    private BookEntity newBook(String namePrefix, Integer stock) {
        BookEntity book = new BookEntity();
        book.setId(UUID.randomUUID().toString());
        book.setName(namePrefix + UUID.randomUUID().toString().substring(0, 6));
        book.setAuthor("到货提醒测试作者");
        book.setPrice(59.0);
        book.setImage("cover-test.jpg");
        book.setStock(stock);
        book.setCategory(categoryRepository.findById("demo-cat-tech").orElseThrow());
        bookRepository.save(book);
        createdBookIds.add(book.getId());
        touchedBookIds.add(book.getId());
        initialStockByBookId.put(book.getId(), stock);
        return book;
    }

    private void rememberExistingBookStock(String bookId) {
        bookRepository.findById(bookId).ifPresent(b -> {
            touchedBookIds.add(bookId);
            initialStockByBookId.putIfAbsent(bookId, b.getStock());
        });
    }

    private long rowsOf(String userId, String bookId) {
        return subscriptionRepository.findAll().stream()
                .filter(r -> r.getUserId().equals(userId) && r.getBookId().equals(bookId))
                .count();
    }

    private String putStockBody(BookEntity book, Integer newStock) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("name", book.getName());
        body.put("author", book.getAuthor());
        body.put("price", book.getPrice());
        body.put("image", book.getImage());
        body.put("description", book.getDescription());
        body.put("categoryId", book.getCategory().getId());
        body.put("stock", newStock);
        return mapper.writeValueAsString(body);
    }

    private void adminUpdateStock(String adminAuth, String bookId, Integer newStock) throws Exception {
        BookEntity book = bookRepository.findById(bookId).orElseThrow();
        mvc.perform(put("/api/admin/books/" + bookId).header("Authorization", adminAuth)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(putStockBody(book, newStock)))
                .andExpect(status().isOk());
    }

    private List<JsonNode> arrivalNotifications(String auth) throws Exception {
        MvcResult res = mvc.perform(get("/api/notifications").param("size", "50")
                        .header("Authorization", auth))
                .andExpect(status().isOk()).andReturn();
        List<JsonNode> rows = new ArrayList<>();
        for (JsonNode node : data(res).path("items")) {
            if ("STOCK_ARRIVED".equals(node.path("type").asText())) rows.add(node);
        }
        return rows;
    }

    private List<JsonNode> myAlerts(String auth) throws Exception {
        // 列表已改为分页契约 PageResponse：取默认第一页 items（本类用例订阅数远小于每页 12）。
        MvcResult res = mvc.perform(get("/api/profile/stock-alerts").header("Authorization", auth))
                .andExpect(status().isOk()).andReturn();
        List<JsonNode> rows = new ArrayList<>();
        data(res).path("items").forEach(rows::add);
        return rows;
    }

    @Test
    void subscribeOutOfStockSucceedsAndRepeatSubscribeIsStrictlyIdempotent() throws Exception {
        TestUser user = registerUser("sa-sub");
        BookEntity out = newBook("缺货订阅测试书", 0);

        MvcResult first = mvc.perform(post("/api/books/" + out.getId() + "/stock-alert")
                        .header("Authorization", user.auth()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.message").value("已订阅到货提醒"))
                .andExpect(jsonPath("$.data.bookId").value(out.getId()))
                .andExpect(jsonPath("$.data.bookName").value(out.getName()))
                .andExpect(jsonPath("$.data.image").value("cover-test.jpg"))
                .andExpect(jsonPath("$.data.stock").value(0))
                .andExpect(jsonPath("$.data.subscribed").value(true))
                .andExpect(jsonPath("$.data.notified").value(false))
                .andExpect(jsonPath("$.data.notifiedAt").value(nullValue()))
                .andExpect(jsonPath("$.data.createdAt").isNotEmpty())
                .andReturn();

        String id = data(first).path("id").asText();
        String createdAt = data(first).path("createdAt").asText();
        assertEquals(1, rowsOf(user.userId(), out.getId()));

        for (int i = 0; i < 3; i++) {
            mvc.perform(post("/api/books/" + out.getId() + "/stock-alert")
                            .header("Authorization", user.auth()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.id").value(id))
                    .andExpect(jsonPath("$.data.createdAt").value(createdAt))
                    .andExpect(jsonPath("$.data.notified").value(false));
        }
        assertEquals(1, rowsOf(user.userId(), out.getId()), "重复订阅只保留一行且 id/时间不变");
    }

    @Test
    void inStockBookSubscribeReturns409ExactMessageAndCreatesNoRow() throws Exception {
        TestUser user = registerUser("sa-409");
        BookEntity inStock = newBook("有货不可订阅书", 7);

        mvc.perform(post("/api/books/" + inStock.getId() + "/stock-alert")
                        .header("Authorization", user.auth()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value(409))
                .andExpect(jsonPath("$.message").value("这本书现在有货，可以直接购买"));
        assertEquals(0, rowsOf(user.userId(), inStock.getId()));
        assertEquals(7, bookRepository.findById(inStock.getId()).orElseThrow().getStock());
    }

    @Test
    void missingBookSubscribeAndStatusReturn404WithHumanMessage() throws Exception {
        TestUser user = registerUser("sa-404");
        mvc.perform(post("/api/books/no-such-stock-book/stock-alert")
                        .header("Authorization", user.auth()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(404))
                .andExpect(jsonPath("$.message").value(containsString("图书不存在")));

        mvc.perform(get("/api/books/no-such-stock-book/stock-alert"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value(containsString("图书不存在")));
        assertEquals(0, rowsOf(user.userId(), "no-such-stock-book"));
    }

    @Test
    void anonymousMutationsAndListReturn401WhileAnonymousStatusReturns200False() throws Exception {
        BookEntity out = newBook("匿名状态测试书", 0);
        mvc.perform(post("/api/books/" + out.getId() + "/stock-alert"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(401))
                .andExpect(jsonPath("$.message").value("请先登录后再操作"));
        mvc.perform(delete("/api/books/" + out.getId() + "/stock-alert"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("请先登录后再操作"));
        mvc.perform(get("/api/profile/stock-alerts"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("请先登录后再操作"));

        mvc.perform(get("/api/books/" + out.getId() + "/stock-alert"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.subscribed").value(false))
                .andExpect(jsonPath("$.data.notified").value(false))
                .andExpect(jsonPath("$.data.bookId").value(out.getId()));
        // 过期/伪造 token 视同匿名，不报错
        mvc.perform(get("/api/books/" + out.getId() + "/stock-alert")
                        .header("Authorization", "Bearer not-a-real-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.subscribed").value(false));
    }

    @Test
    void unsubscribeIsIdempotentAndUpdatesStatusAndList() throws Exception {
        TestUser user = registerUser("sa-del");
        BookEntity out = newBook("取消订阅测试书", 0);

        mvc.perform(post("/api/books/" + out.getId() + "/stock-alert")
                        .header("Authorization", user.auth()))
                .andExpect(status().isOk());
        mvc.perform(get("/api/books/" + out.getId() + "/stock-alert")
                        .header("Authorization", user.auth()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.subscribed").value(true));

        mvc.perform(delete("/api/books/" + out.getId() + "/stock-alert")
                        .header("Authorization", user.auth()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("已取消到货提醒"))
                .andExpect(jsonPath("$.data.subscribed").value(false));
        assertEquals(0, rowsOf(user.userId(), out.getId()));

        // 未订阅/重复取消仍成功
        mvc.perform(delete("/api/books/" + out.getId() + "/stock-alert")
                        .header("Authorization", user.auth()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.subscribed").value(false));

        mvc.perform(get("/api/books/" + out.getId() + "/stock-alert")
                        .header("Authorization", user.auth()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.subscribed").value(false))
                .andExpect(jsonPath("$.data.notified").value(false));
        assertTrue(myAlerts(user.auth()).isEmpty());
    }

    @Test
    void statusReflectsEachLoginUserAndDeletedBookRowsAreFilteredAndCleaned() throws Exception {
        TestUser alice = registerUser("sa-alice");
        TestUser bob = registerUser("sa-bob");
        BookEntity out = newBook("状态隔离测试书", 0);
        mvc.perform(post("/api/books/" + out.getId() + "/stock-alert")
                        .header("Authorization", alice.auth()))
                .andExpect(status().isOk());

        mvc.perform(get("/api/books/" + out.getId() + "/stock-alert")
                        .header("Authorization", alice.auth()))
                .andExpect(jsonPath("$.data.subscribed").value(true));
        mvc.perform(get("/api/books/" + out.getId() + "/stock-alert")
                        .header("Authorization", bob.auth()))
                .andExpect(jsonPath("$.data.subscribed").value(false));
        mvc.perform(get("/api/books/" + out.getId() + "/stock-alert"))
                .andExpect(jsonPath("$.data.subscribed").value(false));

        // 软引用无外键：图书被删除后列表不 500、不返回失效书，并顺带清理残留行
        bookRepository.deleteById(out.getId());
        createdBookIds.remove(out.getId());
        assertTrue(myAlerts(alice.auth()).isEmpty());
        assertEquals(0, rowsOf(alice.userId(), out.getId()));
    }

    @Test
    void myListIsOrderedDescHasRealFieldsAndIgnoresForgedUserId() throws Exception {
        TestUser alice = registerUser("sa-list-a");
        TestUser bob = registerUser("sa-list-b");
        BookEntity b1 = newBook("列表第一本", 0);
        BookEntity b2 = newBook("列表第二本", 0);

        // 伪造 userId 请求体被完全忽略，归属只从登录会话取
        mvc.perform(post("/api/books/" + b1.getId() + "/stock-alert")
                        .header("Authorization", alice.auth())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userId\":\"" + bob.userId() + "\"}"))
                .andExpect(status().isOk());
        mvc.perform(post("/api/books/" + b2.getId() + "/stock-alert")
                        .header("Authorization", alice.auth()))
                .andExpect(status().isOk());
        assertEquals(0, rowsOf(bob.userId(), b1.getId()));

        // 固定时间确保排序断言不依赖毫秒精度
        LocalDateTime base = LocalDateTime.now(clock).minusDays(1);
        subscriptionRepository.findByUserIdAndBookId(alice.userId(), b1.getId()).ifPresent(r -> {
            r.setCreatedAt(base.minusHours(1));
            subscriptionRepository.save(r);
        });
        subscriptionRepository.findByUserIdAndBookId(alice.userId(), b2.getId()).ifPresent(r -> {
            r.setCreatedAt(base);
            subscriptionRepository.save(r);
        });

        List<JsonNode> rows = myAlerts(alice.auth());
        assertEquals(2, rows.size());
        assertEquals(b2.getId(), rows.get(0).path("bookId").asText(), "按订阅时间倒序");
        assertEquals(b1.getId(), rows.get(1).path("bookId").asText());
        JsonNode first = rows.get(0);
        assertEquals(b2.getName(), first.path("bookName").asText());
        assertEquals(0, first.path("stock").asInt());
        assertTrue(first.path("subscribed").asBoolean());
        assertFalse(first.path("notified").asBoolean());
        assertFalse(first.path("createdAt").asText().isBlank());
        assertFalse(first.has("userId"), "列表项不泄露 userId");
        assertTrue(myAlerts(bob.auth()).isEmpty(), "bob 未订阅任何书，列表为空");
    }

    @Test
    void adminStockZeroToPositiveNotifiesOnceAndFurtherStockChangesDoNotResend() throws Exception {
        String admin = adminLogin();
        TestUser u1 = registerUser("sa-r1");
        TestUser u2 = registerUser("sa-r2");
        BookEntity out = newBook("到货触发测试书", 0);
        for (TestUser u : List.of(u1, u2)) {
            mvc.perform(post("/api/books/" + out.getId() + "/stock-alert")
                            .header("Authorization", u.auth()))
                    .andExpect(status().isOk());
        }

        // 有货 → 仍缺货不通知
        adminUpdateStock(admin, out.getId(), 0);
        assertTrue(arrivalNotifications(u1.auth()).isEmpty());

        // 0 → >0：两人各收到 1 条到货通知，notified_at 置位
        adminUpdateStock(admin, out.getId(), 5);
        for (TestUser u : List.of(u1, u2)) {
            mvc.perform(get("/api/books/" + out.getId() + "/stock-alert")
                            .header("Authorization", u.auth()))
                    .andExpect(jsonPath("$.data.subscribed").value(true))
                    .andExpect(jsonPath("$.data.notified").value(true))
                    .andExpect(jsonPath("$.data.notifiedAt").isNotEmpty());
            List<JsonNode> notices = arrivalNotifications(u.auth());
            assertEquals(1, notices.size());
            JsonNode n = notices.get(0);
            assertEquals("STOCK_ARRIVED", n.path("type").asText());
            assertEquals("订阅图书已到货", n.path("title").asText());
            assertTrue(n.path("content").asText().contains(out.getName()));
            assertTrue(n.path("content").asText().contains("已到货"));
            assertTrue(n.path("link").isTextual() && ("/books/" + out.getId()).equals(n.path("link").asText()),
                    "到货通知 link 指向图书详情页，实际为 " + n.path("link"));
            assertTrue(n.path("relatedOrderId").isNull(), "非订单通知 relatedOrderId 为 null");
            for (String banned : List.of("退款", "到账", "运费", "退换", "折扣", "优惠")) {
                assertFalse(n.path("content").asText().contains(banned), "文案不得编造：" + banned);
            }
        }

        // 有货 → 更多货（5 → 9）不重发
        adminUpdateStock(admin, out.getId(), 9);
        // 有货 → 缺货（9 → 0）本身不重发
        adminUpdateStock(admin, out.getId(), 0);
        assertEquals(1, arrivalNotifications(u1.auth()).size());

        // 再次 0 → >0 时，已通知过（notified_at 非空）且未重新订阅的用户也不重发
        mvc.perform(post("/api/admin/books/" + out.getId() + "/restock")
                        .header("Authorization", admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quantity\":4}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.stock").value(4));
        assertEquals(1, arrivalNotifications(u1.auth()).size());
        assertEquals(1, arrivalNotifications(u2.auth()).size());
    }

    @Test
    void outOfStockAgainAndResubscribeResetsNotifiedAtAndReceivesNewArrivalNotice() throws Exception {
        String admin = adminLogin();
        TestUser user = registerUser("sa-re");
        BookEntity out = newBook("重订测试书", 0);
        MvcResult first = mvc.perform(post("/api/books/" + out.getId() + "/stock-alert")
                        .header("Authorization", user.auth()))
                .andExpect(status().isOk()).andReturn();
        String rowId = data(first).path("id").asText();

        adminUpdateStock(admin, out.getId(), 3);
        assertEquals(1, arrivalNotifications(user.auth()).size());

        adminUpdateStock(admin, out.getId(), 0);
        StockAlertSubscriptionEntity existing = subscriptionRepository
                .findByUserIdAndBookId(user.userId(), out.getId()).orElseThrow();
        LocalDateTime oldTime = LocalDateTime.now(clock).minusHours(2);
        existing.setCreatedAt(oldTime);
        subscriptionRepository.save(existing);

        // 再次缺货后主动重新订阅：复用唯一行，notified_at 重置 null，createdAt 更新
        mvc.perform(post("/api/books/" + out.getId() + "/stock-alert")
                        .header("Authorization", user.auth()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(rowId))
                .andExpect(jsonPath("$.data.notified").value(false))
                .andExpect(jsonPath("$.data.notifiedAt").value(nullValue()));
        StockAlertSubscriptionEntity reloaded = subscriptionRepository
                .findByUserIdAndBookId(user.userId(), out.getId()).orElseThrow();
        assertNull(reloaded.getNotifiedAt());
        assertTrue(reloaded.getCreatedAt().isAfter(oldTime), "重新订阅更新订阅时间");
        assertEquals(1, rowsOf(user.userId(), out.getId()));

        // 再次到货：重新收到 1 条新通知
        adminUpdateStock(admin, out.getId(), 6);
        assertEquals(2, arrivalNotifications(user.auth()).size());
        assertTrue(subscriptionRepository.findByUserIdAndBookId(user.userId(), out.getId())
                .orElseThrow().getNotifiedAt() != null);
    }

    @Test
    void oneClickRestockAlsoTriggersArrivalNotificationOnlyOnce() throws Exception {
        String admin = adminLogin();
        TestUser user = registerUser("sa-rc");
        BookEntity out = newBook("一键补货触发书", 0);
        mvc.perform(post("/api/books/" + out.getId() + "/stock-alert")
                        .header("Authorization", user.auth()))
                .andExpect(status().isOk());

        mvc.perform(post("/api/admin/books/" + out.getId() + "/restock")
                        .header("Authorization", admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quantity\":3}"))
                .andExpect(status().isOk());
        assertEquals(1, arrivalNotifications(user.auth()).size());

        mvc.perform(post("/api/admin/books/" + out.getId() + "/restock")
                        .header("Authorization", admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quantity\":2}"))
                .andExpect(status().isOk());
        assertEquals(1, arrivalNotifications(user.auth()).size(), "有货继续补货不重发");
    }

    @Test
    void h2FullChainDemoSantiSubscribeAdminRestockNotificationListAndCancel() throws Exception {
        String admin = adminLogin();
        TestUser user = registerUser("sa-e2e");
        rememberExistingBookStock(DEMO_BOOK_OUT_OF_STOCK);
        BookEntity santi = bookRepository.findById(DEMO_BOOK_OUT_OF_STOCK).orElseThrow();
        assertEquals(0, santi.getStock(), "演示种子《三体》应为缺货 stock=0");
        santi.setStock(0);
        bookRepository.save(santi);

        // 1. 详情页订阅状态：匿名 false → 登录未订阅 false → 订阅后 true
        mvc.perform(get("/api/books/" + DEMO_BOOK_OUT_OF_STOCK + "/stock-alert"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.subscribed").value(false));
        mvc.perform(post("/api/books/" + DEMO_BOOK_OUT_OF_STOCK + "/stock-alert")
                        .header("Authorization", user.auth()))
                .andExpect(status().isOk());
        mvc.perform(get("/api/books/" + DEMO_BOOK_OUT_OF_STOCK + "/stock-alert")
                        .header("Authorization", user.auth()))
                .andExpect(jsonPath("$.data.subscribed").value(true));

        // 2. 后台编辑库存 0 → 8（补货）
        adminUpdateStock(admin, DEMO_BOOK_OUT_OF_STOCK, 8);

        // 3. 通知中心可见「已到货」通知且可标记已读，我的列表与状态同步为已通知
        List<JsonNode> notices = arrivalNotifications(user.auth());
        assertEquals(1, notices.size());
        assertNotNull(notices.get(0).path("id").asText());
        String noticeId = notices.get(0).path("id").asText();
        assertEquals("/books/" + DEMO_BOOK_OUT_OF_STOCK, notices.get(0).path("link").asText());

        mvc.perform(post("/api/notifications/" + noticeId + "/read")
                        .header("Authorization", user.auth()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.isRead").value(true));

        List<JsonNode> mine = myAlerts(user.auth());
        assertEquals(1, mine.size());
        assertEquals("三体", mine.get(0).path("bookName").asText());
        assertEquals(8, mine.get(0).path("stock").asInt());
        assertTrue(mine.get(0).path("notified").asBoolean());
        assertNotNull(mine.get(0).path("notifiedAt"));

        // 4. 取消订阅并恢复缺货，不留下测试残留
        mvc.perform(delete("/api/books/" + DEMO_BOOK_OUT_OF_STOCK + "/stock-alert")
                        .header("Authorization", user.auth()))
                .andExpect(status().isOk());
        mvc.perform(get("/api/books/" + DEMO_BOOK_OUT_OF_STOCK + "/stock-alert")
                        .header("Authorization", user.auth()))
                .andExpect(jsonPath("$.data.subscribed").value(false));
    }

    /** 取消订单回补库存使图书由缺货变有货时，同样触发到货提醒（不只后台编辑/补货）。 */
    @Test
    void cancelOrderRestoringOutOfStockBookNotifiesSubscribersOnce() throws Exception {
        TestUser buyer = registerUser("sa-cancel-buyer");
        TestUser watcher = registerUser("sa-cancel-watcher");
        BookEntity book = newBook("取消回补到货测试书", 1);

        // 买家买走最后一本，库存 1→0；订阅者在缺货时订阅到货提醒。
        String orderId = placeOrder(buyer, book.getId(), 1);
        assertEquals(0, bookRepository.findById(book.getId()).orElseThrow().getStock());
        mvc.perform(post("/api/books/" + book.getId() + "/stock-alert")
                        .header("Authorization", watcher.auth()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.notified").value(false));
        assertTrue(arrivalNotifications(watcher.auth()).isEmpty());

        // 买家取消订单回补 0→1：订阅者收到到货通知、notified_at 置位。
        mvc.perform(post("/api/orders/" + orderId + "/cancel")
                        .header("Authorization", buyer.auth()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("CANCELLED"));
        assertEquals(1, bookRepository.findById(book.getId()).orElseThrow().getStock());
        List<JsonNode> notices = arrivalNotifications(watcher.auth());
        assertEquals(1, notices.size(), "取消回补由缺货变有货应发一条到货通知");
        assertTrue(notices.get(0).path("content").asText().contains(book.getName()));
        StockAlertSubscriptionEntity row = subscriptionRepository
                .findByUserIdAndBookId(watcher.userId(), book.getId()).orElseThrow();
        assertNotNull(row.getNotifiedAt(), "到货通知发出后 notified_at 应置位");

        // 重复取消幂等：不重复回补、不重复发通知。
        mvc.perform(post("/api/orders/" + orderId + "/cancel")
                        .header("Authorization", buyer.auth()))
                .andExpect(status().isOk());
        assertEquals(1, bookRepository.findById(book.getId()).orElseThrow().getStock());
        assertEquals(1, arrivalNotifications(watcher.auth()).size());

        // 本来有货时取消不触发：库存 3 的书买 1 本再取消（回补前 2>0），新订阅者无通知。
        BookEntity inStock = newBook("有货取消不通知书", 3);
        TestUser watcher2 = registerUser("sa-cancel-watcher2");
        String order2 = placeOrder(buyer, inStock.getId(), 1);
        StockAlertSubscriptionEntity pending = new StockAlertSubscriptionEntity();
        pending.setId(UUID.randomUUID().toString());
        pending.setUserId(watcher2.userId());
        pending.setBookId(inStock.getId());
        pending.setCreatedAt(LocalDateTime.now(clock));
        subscriptionRepository.save(pending);
        mvc.perform(post("/api/orders/" + order2 + "/cancel")
                        .header("Authorization", buyer.auth()))
                .andExpect(status().isOk());
        assertEquals(3, bookRepository.findById(inStock.getId()).orElseThrow().getStock());
        assertTrue(arrivalNotifications(watcher2.auth()).isEmpty(),
                "回补前本来有货不应发到货通知");
        assertNull(subscriptionRepository
                .findByUserIdAndBookId(watcher2.userId(), inStock.getId())
                .orElseThrow().getNotifiedAt());
    }

    private String placeOrder(TestUser buyer, String bookId, int qty) throws Exception {
        MvcResult cart = mvc.perform(post("/api/cart/items")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("bookId", bookId, "quantity", qty))))
                .andExpect(status().isOk()).andReturn();
        String cartToken = data(cart).path("cartToken").asText();
        JsonNode order = data(mvc.perform(post("/api/orders")
                        .header("Authorization", buyer.auth())
                        .header("X-Cart-Token", cartToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PENDING"))
                .andReturn());
        createdOrderIds.add(order.path("id").asText());
        return order.path("id").asText();
    }
}
