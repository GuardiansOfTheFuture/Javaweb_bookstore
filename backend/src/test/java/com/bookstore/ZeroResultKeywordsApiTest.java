package com.bookstore;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.bookstore.domain.SearchLogEntity;
import com.bookstore.repository.AuthSessionRepository;
import com.bookstore.repository.SearchLogRepository;
import com.bookstore.repository.UserRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * 后台零结果搜索词报表契约测试（真实 H2 + MockMvc）。
 * 时间窗口与排序数据直接向 searchLogRepository 塞入相对注入 Clock 偏移不同时间的行（截断到毫秒保证 H2 精确往返），
 * 不使用 sleep、不 mock 全局 Clock。
 * 数据隔离：search_log 为跨测试类共享内存表，每条用例前后清空 search_log，断言只针对本用例写入的行；
 * 自建非管理员用户与其会话在 @AfterEach 清理，不依赖也不污染其它测试残留。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
class ZeroResultKeywordsApiTest {
    private static final String URL = "/api/admin/search-zero-results";

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper mapper;
    @Autowired private SearchLogRepository searchLogRepository;
    @Autowired private AuthSessionRepository sessionRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private Clock clock;

    private final List<String> createdUserIds = new ArrayList<>();

    @BeforeEach
    void setUp() {
        searchLogRepository.deleteAll();
        searchLogRepository.flush();
    }

    @AfterEach
    void tearDown() {
        searchLogRepository.deleteAll();
        searchLogRepository.flush();
        sessionRepository.findAll().stream()
                .filter(s -> createdUserIds.contains(s.getUserId()))
                .forEach(sessionRepository::delete);
        sessionRepository.flush();
        createdUserIds.forEach(id -> userRepository.findById(id).ifPresent(userRepository::delete));
        userRepository.flush();
        createdUserIds.clear();
    }

    @Test
    void aggregatesOnlyZeroResultRowsAndMixedKeywordsCountOnlyZeroRows() throws Exception {
        LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.MILLIS);
        List<SearchLogEntity> seed = new ArrayList<>();
        // zero-alpha：3 次全为 0 结果
        addLog(seed, "zero-alpha", 0, now.minusHours(1));
        addLog(seed, "zero-alpha", 0, now.minusHours(2));
        addLog(seed, "zero-alpha", 0, now.minusHours(3));
        // zero-mixed：2 次 0 结果 + 4 次有结果（且最近一次 now-10m 是 result_count=7）→ 只数 2 次，lastSearchedAt 也取 0 结果行的最大值
        addLog(seed, "zero-mixed", 0, now.minusHours(5));
        addLog(seed, "zero-mixed", 0, now.minusHours(4));
        addLog(seed, "zero-mixed", 7, now.minusMinutes(10));
        addLog(seed, "zero-mixed", 3, now.minusHours(1));
        addLog(seed, "zero-mixed", 2, now.minusHours(2));
        addLog(seed, "zero-mixed", 1, now.minusHours(3));
        // 从未零结果的词绝不进报表（含 result_count=1 也排除）
        addLog(seed, "hits-only", 5, now.minusHours(1));
        addLog(seed, "hits-only", 2, now.minusHours(2));
        addLog(seed, "single-hit", 1, now.minusHours(1));
        searchLogRepository.saveAllAndFlush(seed);

        JsonNode data = zeroData(demoAuth(), null, null);
        assertEquals(2, data.size(), "只出现有 result_count=0 记录的两个词");
        assertEquals("zero-alpha", data.get(0).path("keyword").asText());
        assertEquals(3, data.get(0).path("count").asLong());
        assertEquals("zero-mixed", data.get(1).path("keyword").asText());
        assertEquals(2, data.get(1).path("count").asLong(), "同词混合时只数 result_count=0 的 2 次，不算 >0 的 4 次");

        LocalDateTime mixedLast = LocalDateTime.parse(data.get(1).path("lastSearchedAt").asText());
        assertEquals(now.minusHours(4), mixedLast, "lastSearchedAt 是零结果行的最近时间，不受同词 >0 结果行干扰");
        assertEquals(now.minusHours(1), LocalDateTime.parse(data.get(0).path("lastSearchedAt").asText()));

        Set<String> keywords = new HashSet<>();
        data.forEach(node -> {
            assertEquals(3, node.size(), "每项只含 keyword / count / lastSearchedAt 三个字段");
            assertTrue(node.hasNonNull("keyword") && node.hasNonNull("count") && node.hasNonNull("lastSearchedAt"));
            keywords.add(node.path("keyword").asText());
        });
        assertFalse(keywords.contains("hits-only"));
        assertFalse(keywords.contains("single-hit"));
    }

    @Test
    void sortsByCountDescThenLastSearchedAtDescThenKeywordAsc() throws Exception {
        LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.MILLIS);
        List<SearchLogEntity> seed = new ArrayList<>();
        // beta 3 次（count 第一）
        addLog(seed, "beta", 0, now.minusHours(1));
        addLog(seed, "beta", 0, now.minusHours(2));
        addLog(seed, "beta", 0, now.minusHours(3));
        // gamma 2 次，最近 now-20m（并列 count 时最近时间最新，排第二）
        addLog(seed, "gamma", 0, now.minusMinutes(20));
        addLog(seed, "gamma", 0, now.minusMinutes(90));
        // alpha 与 omega 各 2 次且最近一次完全同为 now-1h：keyword 升序 → alpha 在 omega 前
        addLog(seed, "alpha", 0, now.minusHours(1));
        addLog(seed, "alpha", 0, now.minusHours(3));
        addLog(seed, "omega", 0, now.minusHours(1));
        addLog(seed, "omega", 0, now.minusHours(4));
        // delta 仅 1 次但最近时间最新（now-5m）：证明 count 降序优先于时间
        addLog(seed, "delta", 0, now.minusMinutes(5));
        searchLogRepository.saveAllAndFlush(seed);

        JsonNode data = zeroData(demoAuth(), null, null);
        List<String> keywords = new ArrayList<>();
        List<Long> counts = new ArrayList<>();
        data.forEach(n -> {
            keywords.add(n.path("keyword").asText());
            counts.add(n.path("count").asLong());
        });
        assertEquals(List.of("beta", "gamma", "alpha", "omega", "delta"), keywords);
        assertEquals(List.of(3L, 2L, 2L, 2L, 1L), counts);
    }

    @Test
    void daysWindowExcludesOutsideRowsAndClampsDaysTo1To90WithDefault30Fallback() throws Exception {
        LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.MILLIS);
        List<SearchLogEntity> seed = new ArrayList<>();
        addLog(seed, "within2h", 0, now.minusHours(2));
        addLog(seed, "outside1d", 0, now.minusDays(2));
        addLog(seed, "outside1d", 0, now.minusDays(2).plusHours(1));
        addLog(seed, "outside7d", 0, now.minusDays(7).minusMinutes(1));
        addLog(seed, "edge7d", 0, now.minusDays(7).plusMinutes(1));
        for (int i = 0; i < 4; i++) addLog(seed, "outside30d", 0, now.minusDays(31).plusSeconds(i));
        addLog(seed, "outside90d", 0, now.minusDays(91));
        searchLogRepository.saveAllAndFlush(seed);

        // 不传 days 默认 30：within2h / outside1d / outside7d / edge7d 共 4 词（outside30d 与 outside90d 排除）
        JsonNode def = zeroData(demoAuth(), null, "50");
        assertEquals(4, def.size(), "默认近 30 天窗口");
        assertEquals(2, findByKeyword(def, "outside1d").path("count").asLong());

        // days=7：within2h（2 小时前）、outside1d（2 天前，在 7 天窗口内）与 edge7d（窗口内边界）计入；outside7d（7 天前再减 1 分钟）不计
        JsonNode d7 = zeroData(demoAuth(), "7", "50");
        assertEquals(3, d7.size());
        assertTrue(hasKeyword(d7, "within2h") && hasKeyword(d7, "edge7d"));
        assertTrue(hasKeyword(d7, "outside1d"));
        assertFalse(hasKeyword(d7, "outside7d"));

        // days=0 / -5 钳制到 1 天：只剩 2 小时前的 within2h
        assertEquals(1, zeroData(demoAuth(), "0", "50").size(), "days=0 钳制到 1");
        assertEquals(1, zeroData(demoAuth(), "-5", "50").size(), "days=-5 钳制到 1");
        assertEquals(1, zeroData(demoAuth(), "1", "50").size(), "days=1 边界合法");

        // days=200 超限钳制到 90：90 天内的 5 个词都计入，91 天前的 outside90d 仍不计
        JsonNode d90 = zeroData(demoAuth(), "200", "50");
        assertEquals(5, d90.size(), "days 超 90 钳制到 90");
        assertTrue(hasKeyword(d90, "outside30d"));
        assertFalse(hasKeyword(d90, "outside90d"));

        // 非整数 / 小数 / 空白回退默认 30（不 400）
        for (String bad : new String[] { "abc", "1.5", "", "  ", "99999999999999999999" }) {
            assertEquals(4, zeroData(demoAuth(), bad, "50").size(), "非法 days 回退默认 30：" + bad);
        }
    }

    @Test
    void limitClampsTo1To50WithDefault20FallbackAndDatabaseTopN() throws Exception {
        LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.MILLIS);
        List<SearchLogEntity> seed = new ArrayList<>();
        for (int i = 0; i < 60; i++) {
            addLog(seed, String.format("zlim-%02d", i), 0, now.minusSeconds(i * 30L + 5));
        }
        searchLogRepository.saveAllAndFlush(seed);

        String admin = demoAuth();
        JsonNode def = zeroData(admin, null, null);
        assertEquals(20, def.size(), "不传 limit 默认 Top 20");
        assertEquals("zlim-00", def.get(0).path("keyword").asText(), "最近搜索的排最前");
        assertEquals("zlim-19", def.get(19).path("keyword").asText());

        assertEquals(3, zeroData(admin, null, "3").size());
        assertEquals(1, zeroData(admin, null, "1").size());
        assertEquals(1, zeroData(admin, null, "0").size(), "limit=0 钳制到 1");
        assertEquals(1, zeroData(admin, null, "-8").size(), "负数 limit 钳制到 1");
        assertEquals(50, zeroData(admin, null, "50").size(), "limit=50 上限合法");
        assertEquals(50, zeroData(admin, null, "99").size(), "limit>50 钳制到 50");
        for (String bad : new String[] { "abc", "2.5", "", "99999999999999999999" }) {
            assertEquals(20, zeroData(admin, null, bad).size(), "非法 limit 回退默认 20：" + bad);
        }
    }

    @Test
    void returnsEmptyArrayWhenNoDataOrOnlyPositiveOrOutsideWindow() throws Exception {
        String admin = demoAuth();
        JsonNode empty = zeroData(admin, null, null);
        assertTrue(empty.isEmpty(), "完全无数据返回空数组 []，绝不塞演示词");

        LocalDateTime now = LocalDateTime.now(clock);
        List<SearchLogEntity> seed = new ArrayList<>();
        addLog(seed, "has-results", 12, now.minusDays(1));
        addLog(seed, "one-result", 1, now.minusHours(2));
        addLog(seed, "old-zero", 0, now.minusDays(31));
        searchLogRepository.saveAllAndFlush(seed);

        JsonNode stillEmpty = zeroData(admin, null, null);
        assertTrue(stillEmpty.isEmpty(), "只有 result_count>0 或窗口外 0 结果行时同样返回空数组 []");
    }

    @Test
    void requiresAdminReturns401UnauthenticatedAnd403NonAdmin() throws Exception {
        searchLogRepository.saveAllAndFlush(List.of(
                newLog("auth-zero", 0, LocalDateTime.now(clock).minusHours(2))));

        mvc.perform(get(URL)).andExpect(status().isUnauthorized());
        mvc.perform(get(URL).param("days", "7").param("limit", "10")).andExpect(status().isUnauthorized());

        String nonAdmin = registerNonAdmin();
        mvc.perform(get(URL).header("Authorization", nonAdmin))
                .andExpect(status().isForbidden());

        mvc.perform(get(URL).header("Authorization", demoAuth()))
                .andExpect(status().isOk());
    }

    private JsonNode zeroData(String auth, String days, String limit) throws Exception {
        MockHttpServletRequestBuilder builder = get(URL);
        if (auth != null) builder = builder.header("Authorization", auth);
        if (days != null) builder = builder.param("days", days);
        if (limit != null) builder = builder.param("limit", limit);
        MvcResult res = mvc.perform(builder).andExpect(status().isOk()).andReturn();
        JsonNode root = mapper.readTree(res.getResponse().getContentAsString());
        assertEquals(0, root.path("code").asInt(), "成功信封 code=0");
        assertTrue(root.path("data").isArray(), "data 必须是 JSON 数组");
        return root.path("data");
    }

    private JsonNode findByKeyword(JsonNode data, String keyword) {
        for (JsonNode node : data) {
            if (keyword.equals(node.path("keyword").asText())) return node;
        }
        throw new AssertionError("报表中未找到关键词 " + keyword);
    }

    private boolean hasKeyword(JsonNode data, String keyword) {
        for (JsonNode node : data) {
            if (keyword.equals(node.path("keyword").asText())) return true;
        }
        return false;
    }

    private void addLog(List<SearchLogEntity> batch, String keyword, int resultCount, LocalDateTime createdAt) {
        batch.add(newLog(keyword, resultCount, createdAt));
    }

    private SearchLogEntity newLog(String keyword, int resultCount, LocalDateTime createdAt) {
        SearchLogEntity e = new SearchLogEntity();
        e.setId(UUID.randomUUID().toString());
        e.setKeyword(keyword);
        e.setResultCount(resultCount);
        e.setCreatedAt(createdAt);
        return e;
    }

    private String demoAuth() throws Exception {
        MvcResult res = mvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "username", "demo", "password", "demo123456"))))
                .andExpect(status().isOk()).andReturn();
        return "Bearer " + mapper.readTree(res.getResponse().getContentAsString())
                .path("data").path("token").asText();
    }

    private String registerNonAdmin() throws Exception {
        String hex = UUID.randomUUID().toString().replace("-", "");
        String username = "zr-user-" + hex.substring(0, 10);
        MvcResult res = mvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "username", username, "password", "secret123",
                                "phone", "010-5555" + hex.substring(0, 4),
                                "cellphone", "139" + String.format(Locale.ROOT, "%08d", Math.abs(hex.hashCode() % 100000000)),
                                "email", "zr-" + hex.substring(0, 12).toLowerCase(Locale.ROOT) + "@example.com",
                                "address", "零结果测试地址 1 号"))))
                .andExpect(status().isOk()).andReturn();
        JsonNode data = mapper.readTree(res.getResponse().getContentAsString()).path("data");
        createdUserIds.add(data.path("user").path("id").asText());
        return "Bearer " + data.path("token").asText();
    }
}
