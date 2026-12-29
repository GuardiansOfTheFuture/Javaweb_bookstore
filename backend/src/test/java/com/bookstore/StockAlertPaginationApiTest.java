package com.bookstore;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.bookstore.domain.BookEntity;
import com.bookstore.domain.StockAlertSubscriptionEntity;
import com.bookstore.repository.AuthSessionRepository;
import com.bookstore.repository.BookRepository;
import com.bookstore.repository.CategoryRepository;
import com.bookstore.repository.StockAlertSubscriptionRepository;
import com.bookstore.repository.UserRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDateTime;
import java.util.ArrayList;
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
 * 到货提醒服务端分页 + 关键词搜索：真实 H2 + MockMvc 端到端（与收藏分页同一口径）。
 * 核心口径：totalElements 为筛选后条数，失效行不返回幽灵书且被清理，他人订阅不串，
 * DTO 字段与旧全量列表一致（含 notified/notifiedAt 真实状态，不含 userId）。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
class StockAlertPaginationApiTest {
    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper mapper;
    @Autowired private StockAlertSubscriptionRepository subscriptionRepository;
    @Autowired private BookRepository bookRepository;
    @Autowired private CategoryRepository categoryRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private AuthSessionRepository sessionRepository;

    private final List<String> createdUserIds = new ArrayList<>();
    private final List<String> createdBookIds = new ArrayList<>();
    private final Set<String> touchedUserIds = new HashSet<>();

    @AfterEach
    void tearDown() {
        subscriptionRepository.findAll().stream()
                .filter(row -> touchedUserIds.contains(row.getUserId()))
                .forEach(subscriptionRepository::delete);
        touchedUserIds.clear();
        createdBookIds.forEach(id -> bookRepository.findById(id).ifPresent(bookRepository::delete));
        createdBookIds.clear();
        sessionRepository.findAll().stream()
                .filter(s -> createdUserIds.contains(s.getUserId()))
                .forEach(sessionRepository::delete);
        createdUserIds.forEach(id -> userRepository.findById(id).ifPresent(userRepository::delete));
        createdUserIds.clear();
    }

    private record TestUser(String auth, String userId) {}

    private JsonNode data(MvcResult result) throws Exception {
        return mapper.readTree(result.getResponse().getContentAsString()).path("data");
    }

    private TestUser registerUser() throws Exception {
        String username = "sapage-" + UUID.randomUUID().toString().substring(0, 8);
        MvcResult res = mvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "username", username, "password", "secret123",
                                "phone", "010-55555555", "cellphone", "13900000008",
                                "email", "sapage@example.com", "address", "演示地址 8 号"))))
                .andExpect(status().isOk())
                .andReturn();
        String userId = data(res).path("user").path("id").asText();
        createdUserIds.add(userId);
        touchedUserIds.add(userId);
        return new TestUser("Bearer " + data(res).path("token").asText(), userId);
    }

    private String createBook(String name, String author) {
        BookEntity book = new BookEntity();
        book.setId(UUID.randomUUID().toString());
        book.setName(name);
        book.setAuthor(author);
        book.setPrice(42.0);
        book.setStock(0);
        book.setImage("cover-test.jpg");
        book.setCategory(categoryRepository.findById("demo-cat-tech").orElseThrow());
        bookRepository.save(book);
        createdBookIds.add(book.getId());
        return book.getId();
    }

    /** 直接落一行订阅，createdAt/notifiedAt 由调用方控制排序与通知状态。 */
    private void insertSubscription(String userId, String bookId, LocalDateTime createdAt,
                                    LocalDateTime notifiedAt) {
        StockAlertSubscriptionEntity row = new StockAlertSubscriptionEntity();
        row.setId(UUID.randomUUID().toString());
        row.setUserId(userId);
        row.setBookId(bookId);
        row.setCreatedAt(createdAt);
        row.setNotifiedAt(notifiedAt);
        subscriptionRepository.save(row);
    }

    /** 建 count 本缺货书并按序订阅（订阅时间递增），返回 bookId 列表（倒序首条是最后一本）。 */
    private List<String> subscribeBooks(TestUser user, int count, String namePrefix, String author) {
        LocalDateTime base = LocalDateTime.of(2026, 12, 1, 10, 0);
        List<String> ids = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            String bookId = createBook(namePrefix + "-" + i + "-" + UUID.randomUUID().toString().substring(0, 6), author);
            insertSubscription(user.userId(), bookId, base.plusMinutes(i), null);
            ids.add(bookId);
        }
        return ids;
    }

    private JsonNode page(TestUser user, String query) throws Exception {
        return data(mvc.perform(get("/api/profile/stock-alerts" + query).header("Authorization", user.auth()))
                .andExpect(status().isOk()).andReturn());
    }

    private JsonNode pageQ(TestUser user, String q) throws Exception {
        return data(mvc.perform(get("/api/profile/stock-alerts").param("q", q)
                        .header("Authorization", user.auth()))
                .andExpect(status().isOk()).andReturn());
    }

    private List<String> itemBookIds(JsonNode pageData) {
        List<String> ids = new ArrayList<>();
        pageData.path("items").forEach(item -> ids.add(item.path("bookId").asText()));
        return ids;
    }

    @Test
    void paginationSplitsInDescOrderWithDefaults() throws Exception {
        TestUser user = registerUser();
        List<String> books = subscribeBooks(user, 5, "到货分页书", "分页作者");

        JsonNode first = page(user, "?page=1&size=2");
        assertEquals(1, first.path("page").asInt());
        assertEquals(2, first.path("size").asInt());
        assertEquals(5, first.path("totalElements").asLong());
        assertEquals(3, first.path("totalPages").asInt());
        assertEquals(List.of(books.get(4), books.get(3)), itemBookIds(first));

        JsonNode second = page(user, "?page=2&size=2");
        assertEquals(List.of(books.get(2), books.get(1)), itemBookIds(second));

        JsonNode third = page(user, "?page=3&size=2");
        assertEquals(List.of(books.get(0)), itemBookIds(third));

        // 不带参数：默认第 1 页、每页 12，5 本全在第一页。
        JsonNode defaults = page(user, "");
        assertEquals(1, defaults.path("page").asInt());
        assertEquals(12, defaults.path("size").asInt());
        assertEquals(5, defaults.path("items").size());
        assertEquals(5, defaults.path("totalElements").asLong());
        assertEquals(1, defaults.path("totalPages").asInt());
    }

    @Test
    void pageAndSizeAreClampedAndOverPageIsEmpty() throws Exception {
        TestUser user = registerUser();
        subscribeBooks(user, 3, "到货钳制书", "钳制作者");

        JsonNode clamped = page(user, "?page=0&size=999");
        assertEquals(1, clamped.path("page").asInt());
        assertEquals(50, clamped.path("size").asInt());
        assertEquals(3, clamped.path("items").size());

        JsonNode negative = page(user, "?page=-2&size=0");
        assertEquals(1, negative.path("page").asInt());
        assertEquals(1, negative.path("size").asInt());
        assertEquals(1, negative.path("items").size());
        assertEquals(3, negative.path("totalElements").asLong());

        JsonNode over = page(user, "?page=99&size=2");
        assertEquals(0, over.path("items").size());
        assertEquals(3, over.path("totalElements").asLong());
        assertEquals(2, over.path("totalPages").asInt());
    }

    @Test
    void nonNumericPageOrSizeReturns400HumanMessage() throws Exception {
        TestUser user = registerUser();
        mvc.perform(get("/api/profile/stock-alerts?page=abc").header("Authorization", user.auth()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400))
                .andExpect(jsonPath("$.message").value(containsString("请求参数不正确")));
        mvc.perform(get("/api/profile/stock-alerts?size=1.5").header("Authorization", user.auth()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("请求参数不正确")));
    }

    @Test
    void keywordMatchesNameAndAuthorCaseInsensitively() throws Exception {
        TestUser user = registerUser();
        String byName = createBook("Alpha 到货搜索书" + UUID.randomUUID().toString().substring(0, 6), "甲作者");
        String byAuthor = createBook("普通书名" + UUID.randomUUID().toString().substring(0, 6), "Beta 作者");
        String other = createBook("无关图书" + UUID.randomUUID().toString().substring(0, 6), "丙作者");
        LocalDateTime base = LocalDateTime.of(2026, 12, 1, 10, 0);
        insertSubscription(user.userId(), byName, base, null);
        insertSubscription(user.userId(), byAuthor, base.plusMinutes(1), null);
        insertSubscription(user.userId(), other, base.plusMinutes(2), null);

        // 书名命中（大小写不敏感、trim 生效），totalElements 为筛选后条数。
        JsonNode nameHit = pageQ(user, " alpha ");
        assertEquals(List.of(byName), itemBookIds(nameHit));
        assertEquals(1, nameHit.path("totalElements").asLong());

        // 作者命中。
        JsonNode authorHit = pageQ(user, "beta");
        assertEquals(List.of(byAuthor), itemBookIds(authorHit));
        assertEquals(1, authorHit.path("totalElements").asLong());

        // 无匹配 0 条。
        JsonNode none = pageQ(user, "不存在的关键词xyz");
        assertEquals(0, none.path("items").size());
        assertEquals(0, none.path("totalElements").asLong());
        assertEquals(0, none.path("totalPages").asInt());

        // 空 q 不筛选。
        JsonNode blank = pageQ(user, "  ");
        assertEquals(3, blank.path("totalElements").asLong());
    }

    @Test
    void keywordWildcardsAreEscapedLiterally() throws Exception {
        TestUser user = registerUser();
        String percent = createBook("百分号%书" + UUID.randomUUID().toString().substring(0, 6), "丁作者");
        String underscore = createBook("下划线_书" + UUID.randomUUID().toString().substring(0, 6), "戊作者");
        String plain = createBook("普通到货书" + UUID.randomUUID().toString().substring(0, 6), "己作者");
        LocalDateTime base = LocalDateTime.of(2026, 12, 1, 10, 0);
        insertSubscription(user.userId(), percent, base, null);
        insertSubscription(user.userId(), underscore, base.plusMinutes(1), null);
        insertSubscription(user.userId(), plain, base.plusMinutes(2), null);

        // % 按字面匹配，只命中书名真含 % 的一本，不误伤全部。
        assertEquals(List.of(percent), itemBookIds(pageQ(user, "%")));
        // _ 按字面匹配，只命中书名真含 _ 的一本。
        assertEquals(List.of(underscore), itemBookIds(pageQ(user, "_")));
    }

    @Test
    void listRequiresAuth() throws Exception {
        mvc.perform(get("/api/profile/stock-alerts"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(401))
                .andExpect(jsonPath("$.message").value("请先登录后再操作"));
    }

    @Test
    void subscriptionsAreIsolatedBetweenUsers() throws Exception {
        TestUser alice = registerUser();
        TestUser bob = registerUser();
        List<String> aliceBooks = subscribeBooks(alice, 2, "甲的到货书", "甲作者");
        List<String> bobBooks = subscribeBooks(bob, 1, "乙的到货书", "乙作者");

        assertEquals(new HashSet<>(aliceBooks), new HashSet<>(itemBookIds(page(alice, ""))));
        assertEquals(2, page(alice, "").path("totalElements").asLong());
        assertEquals(bobBooks, itemBookIds(page(bob, "")));
        assertEquals(1, page(bob, "").path("totalElements").asLong());
    }

    @Test
    void staleSubscriptionExcludedFromPageAndCleaned() throws Exception {
        TestUser user = registerUser();
        String alive = createBook("存活到货书" + UUID.randomUUID().toString().substring(0, 6), "庚作者");
        String deleted = createBook("将删到货书" + UUID.randomUUID().toString().substring(0, 6), "辛作者");
        LocalDateTime base = LocalDateTime.of(2026, 12, 1, 10, 0);
        insertSubscription(user.userId(), alive, base, null);
        insertSubscription(user.userId(), deleted, base.plusMinutes(1), null);
        bookRepository.deleteById(deleted);
        createdBookIds.remove(deleted);

        JsonNode result = page(user, "");
        assertEquals(List.of(alive), itemBookIds(result));
        assertEquals(1, result.path("totalElements").asLong());
        assertEquals(0, subscriptionRepository.findAll().stream()
                .filter(r -> user.userId().equals(r.getUserId()) && deleted.equals(r.getBookId()))
                .count(), "失效行被清理");
    }

    @Test
    void subscribeAndCancelSyncPageAndItemFieldsComplete() throws Exception {
        TestUser user = registerUser();
        String waiting = createBook("字段完整到货书" + UUID.randomUUID().toString().substring(0, 6), "壬作者");
        String notifiedBook = createBook("已通知到货书" + UUID.randomUUID().toString().substring(0, 6), "癸作者");
        LocalDateTime base = LocalDateTime.of(2026, 12, 1, 10, 0);
        insertSubscription(user.userId(), notifiedBook, base, base.plusHours(2));

        assertEquals(1, page(user, "").path("totalElements").asLong());
        mvc.perform(post("/api/books/" + waiting + "/stock-alert").header("Authorization", user.auth()))
                .andExpect(status().isOk());
        JsonNode result = page(user, "");
        assertEquals(2, result.path("totalElements").asLong());

        // 最新订阅在前：等待中行字段完整、notified 为真实 false。
        JsonNode item = result.path("items").get(0);
        assertEquals(waiting, item.path("bookId").asText());
        assertFalse(item.path("id").asText().isBlank());
        assertTrue(item.path("bookName").asText().startsWith("字段完整到货书"));
        assertEquals("cover-test.jpg", item.path("image").asText());
        assertEquals(0, item.path("stock").asInt());
        assertTrue(item.path("subscribed").asBoolean());
        assertFalse(item.path("notified").asBoolean());
        assertTrue(item.path("notifiedAt").isNull());
        assertFalse(item.path("createdAt").asText().isBlank());
        assertFalse(item.has("userId"), "不回传 userId");

        // 已通知行：notified/notifiedAt 为真实已通知状态。
        JsonNode notifiedItem = result.path("items").get(1);
        assertEquals(notifiedBook, notifiedItem.path("bookId").asText());
        assertTrue(notifiedItem.path("notified").asBoolean());
        assertFalse(notifiedItem.path("notifiedAt").asText().isBlank());

        mvc.perform(delete("/api/books/" + waiting + "/stock-alert").header("Authorization", user.auth()))
                .andExpect(status().isOk());
        assertEquals(1, page(user, "").path("totalElements").asLong());
        assertEquals(List.of(notifiedBook), itemBookIds(page(user, "")));
    }
}
