package com.bookstore;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.bookstore.domain.UserNotificationEntity;
import com.bookstore.repository.AuthSessionRepository;
import com.bookstore.repository.UserNotificationRepository;
import com.bookstore.repository.UserRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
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
 * 站内通知关键词搜索 + 服务端分页：真实 H2 + MockMvc 覆盖倒序分页/超页空页、既有 page/size
 * 越界 400 口径、q 多字段（标题/正文/类型/关联订单 id）不区分大小写命中与 %_! 字面转义、
 * q 与 unreadOnly 叠加后的 totalElements、q 过长 400、未登录 401、两用户隔离与 DTO 字段集。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
class NotificationSearchPaginationApiTest {
    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper mapper;
    @Autowired private Clock clock;
    @Autowired private UserNotificationRepository notificationRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private AuthSessionRepository sessionRepository;

    private final List<String> createdUserIds = new ArrayList<>();
    private final List<String> seededIds = new ArrayList<>();

    @AfterEach
    void tearDown() {
        seededIds.forEach(id -> notificationRepository.findById(id).ifPresent(notificationRepository::delete));
        seededIds.clear();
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

    private TestUser registerUser(String prefix) throws Exception {
        String username = prefix + "-" + UUID.randomUUID().toString().substring(0, 8);
        MvcResult res = mvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "username", username, "password", "secret123",
                                "phone", "010-22223333", "cellphone", "13900000088",
                                "email", "notify-search@example.com", "address", "通知搜索测试地址 1 号"))))
                .andExpect(status().isOk()).andReturn();
        String userId = data(res).path("user").path("id").asText();
        createdUserIds.add(userId);
        return new TestUser("Bearer " + data(res).path("token").asText(), userId);
    }

    private String seed(TestUser user, String type, String title, String content,
                        String relatedOrderId, boolean read, LocalDateTime createdAt) {
        UserNotificationEntity e = new UserNotificationEntity();
        e.setId(UUID.randomUUID().toString());
        e.setUserId(user.userId());
        e.setType(type);
        e.setTitle(title);
        e.setContent(content);
        e.setRelatedOrderId(relatedOrderId);
        e.setIsRead(read);
        if (read) e.setReadAt(createdAt);
        e.setCreatedAt(createdAt);
        notificationRepository.save(e);
        seededIds.add(e.getId());
        return e.getId();
    }

    private JsonNode list(String auth, String... params) throws Exception {
        var req = get("/api/notifications").header("Authorization", auth);
        for (int i = 0; i + 1 < params.length; i += 2) req = req.param(params[i], params[i + 1]);
        return data(mvc.perform(req).andExpect(status().isOk()).andReturn());
    }

    private static List<String> idsOf(JsonNode page) {
        List<String> ids = new ArrayList<>();
        page.path("items").forEach(item -> ids.add(item.path("id").asText()));
        return ids;
    }

    @Test
    void pagingIsCreatedAtDescAndOverPageReturnsEmptyWithTotal() throws Exception {
        TestUser user = registerUser("ntfs-page");
        LocalDateTime base = LocalDateTime.now(clock).minusHours(1);
        List<String> ids = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            ids.add(seed(user, "ORDER_CREATED", "搜索分页通知 " + i, "正文 " + i,
                    "rel-" + i, false, base.plusMinutes(i)));
        }
        JsonNode p1 = list(user.auth(), "page", "1", "size", "10");
        assertEquals(12, p1.path("totalElements").asLong());
        assertEquals(2, p1.path("totalPages").asInt());
        assertEquals(10, p1.path("items").size());
        assertEquals(ids.get(11), p1.path("items").get(0).path("id").asText());
        assertEquals(ids.get(2), p1.path("items").get(9).path("id").asText());

        JsonNode p2 = list(user.auth(), "page", "2", "size", "10");
        assertEquals(List.of(ids.get(1), ids.get(0)), idsOf(p2));

        JsonNode over = list(user.auth(), "page", "3", "size", "10");
        assertEquals(0, over.path("items").size());
        assertEquals(12, over.path("totalElements").asLong());
    }

    @Test
    void pageAndSizeOutOfRangeOrNonNumericReturn400() throws Exception {
        TestUser user = registerUser("ntfs-clamp");
        for (String bad : List.of("0", "-1", "abc")) {
            mvc.perform(get("/api/notifications").header("Authorization", user.auth()).param("page", bad))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.message").value("页码必须是大于等于 1 的整数，请检查后重试"));
        }
        for (String bad : List.of("0", "-1", "101", "abc")) {
            mvc.perform(get("/api/notifications").header("Authorization", user.auth()).param("size", bad))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.message").value("每页条数必须是 1 到 100 之间的整数，请检查后重试"));
        }
    }

    @Test
    void keywordMatchesTitleContentTypeAndRelatedOrderIdCaseInsensitively() throws Exception {
        TestUser user = registerUser("ntfs-fields");
        LocalDateTime base = LocalDateTime.now(clock).minusHours(1);
        String byTitle = seed(user, "ORDER_CREATED", "Alpha 标题命中", "普通正文", null, false, base);
        String byContent = seed(user, "ORDER_SHIPPED", "普通标题", "正文含 Beta 词", null, false, base.plusMinutes(1));
        String byType = seed(user, "STOCK_ARRIVED", "到货提醒", "普通正文二", null, false, base.plusMinutes(2));
        String byOrder = seed(user, "ORDER_COMPLETED", "完成提醒", "普通正文三", "Order-XYZ-9", false, base.plusMinutes(3));
        seed(user, "ORDER_CANCELLED", "无关通知", "无关正文", "other-1", false, base.plusMinutes(4));

        assertEquals(List.of(byTitle), idsOf(list(user.auth(), "q", "alpha")));
        assertEquals(List.of(byContent), idsOf(list(user.auth(), "q", "BETA")));
        assertEquals(List.of(byType), idsOf(list(user.auth(), "q", "stock_arrived")));
        assertEquals(List.of(byOrder), idsOf(list(user.auth(), "q", "xyz-9")));
        // 前后空格 trim 后仍命中；空 q 不筛选
        assertEquals(List.of(byTitle), idsOf(list(user.auth(), "q", "  Alpha  ")));
        assertEquals(5, list(user.auth(), "q", "   ").path("totalElements").asLong());
    }

    @Test
    void keywordEscapesLikeWildcardsLiterally() throws Exception {
        TestUser user = registerUser("ntfs-escape");
        LocalDateTime base = LocalDateTime.now(clock).minusHours(1);
        String literal = seed(user, "CUSTOM", "折扣 100%_! 标记", "正文", null, false, base);
        seed(user, "CUSTOM", "折扣 1000 标记", "正文", null, false, base.plusMinutes(1));

        assertEquals(List.of(literal), idsOf(list(user.auth(), "q", "100%_!")));
        assertEquals(List.of(literal), idsOf(list(user.auth(), "q", "%")));
        assertEquals(List.of(literal), idsOf(list(user.auth(), "q", "_")));
        assertEquals(List.of(literal), idsOf(list(user.auth(), "q", "!")));
    }

    @Test
    void keywordAndUnreadOnlyStackAndTotalReflectsFilter() throws Exception {
        TestUser user = registerUser("ntfs-stack");
        LocalDateTime base = LocalDateTime.now(clock).minusHours(1);
        String unreadHit = seed(user, "ORDER_CREATED", "叠加命中未读", "正文", null, false, base.plusMinutes(2));
        seed(user, "ORDER_CREATED", "叠加命中已读", "正文", null, true, base.plusMinutes(1));
        seed(user, "ORDER_CREATED", "无关未读", "正文", null, false, base);

        JsonNode both = list(user.auth(), "q", "叠加命中", "unreadOnly", "true");
        assertEquals(1, both.path("totalElements").asLong());
        assertEquals(List.of(unreadHit), idsOf(both));
        assertEquals(2, list(user.auth(), "q", "叠加命中").path("totalElements").asLong());
        assertEquals(2, list(user.auth(), "unreadOnly", "true").path("totalElements").asLong());
    }

    @Test
    void keywordLongerThan100CharsReturns400() throws Exception {
        TestUser user = registerUser("ntfs-long");
        mvc.perform(get("/api/notifications").header("Authorization", user.auth())
                        .param("q", "字".repeat(101)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("搜索关键词过长，请缩短后重试"));
        // 恰好 100 字不报错（无命中为空页）
        JsonNode ok = list(user.auth(), "q", "字".repeat(100));
        assertEquals(0, ok.path("totalElements").asLong());
    }

    @Test
    void anonymousSearchReturns401() throws Exception {
        mvc.perform(get("/api/notifications").param("q", "订单"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void keywordSearchIsIsolatedBetweenUsers() throws Exception {
        TestUser a = registerUser("ntfs-iso-a");
        TestUser b = registerUser("ntfs-iso-b");
        LocalDateTime base = LocalDateTime.now(clock).minusHours(1);
        String marker = "隔离标记" + UUID.randomUUID().toString().substring(0, 6);
        String mine = seed(a, "ORDER_CREATED", marker + " 甲的通知", "正文", null, false, base);
        seed(b, "ORDER_CREATED", marker + " 乙的通知", "正文", null, false, base.plusMinutes(1));

        assertEquals(List.of(mine), idsOf(list(a.auth(), "q", marker)));
        JsonNode bPage = list(b.auth(), "q", marker);
        assertEquals(1, bPage.path("totalElements").asLong());
        assertFalse(idsOf(bPage).contains(mine));
    }

    @Test
    void dtoFieldSetHasNoUserId() throws Exception {
        TestUser user = registerUser("ntfs-dto");
        seed(user, "ORDER_CREATED", "字段集通知", "正文", "rel-dto", false,
                LocalDateTime.now(clock).minusMinutes(1));
        JsonNode item = list(user.auth(), "q", "字段集").path("items").get(0);
        Set<String> fields = new HashSet<>();
        item.fieldNames().forEachRemaining(fields::add);
        assertEquals(Set.of("id", "type", "title", "content", "relatedOrderId",
                "isRead", "createdAt", "readAt", "link"), fields);
        assertTrue(item.path("isRead").isBoolean());
    }
}
