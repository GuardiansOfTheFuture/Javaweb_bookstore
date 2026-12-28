package com.bookstore;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.bookstore.common.ApiResponse;
import com.bookstore.common.PageResponse;
import com.bookstore.controller.CatalogController;
import com.bookstore.domain.BookEntity;
import com.bookstore.domain.CategoryEntity;
import com.bookstore.domain.SearchLogEntity;
import com.bookstore.dto.BookDto;
import com.bookstore.dto.BookQuery;
import com.bookstore.repository.BookRepository;
import com.bookstore.repository.CategoryRepository;
import com.bookstore.repository.SearchLogRepository;
import com.bookstore.service.CatalogService;
import com.bookstore.service.SearchLogService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.SimpleTransactionStatus;

/**
 * 热门搜索词与搜索日志契约测试（真实 H2 + MockMvc 公开无 Authorization 访问，外加纯单元故障隔离）。
 * H2 profile 由 JPA ddl-auto=create-drop 自动创建 search_log 表。
 * 时间窗口测试通过直接向 repository 写入指定 createdAt 的历史行构造（相对注入 Clock 的当前时间偏移），
 * 60 秒去重超期通过把已落库行 created_at 回拨 61 秒验证，不依赖 sleep、不 mock 全局 Clock。
 * search_log 为跨测试类共享内存表，本类每条测试前后清空 search_log，关键词用 UUID token 隔离，不依赖其它测试残留。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
class HotKeywordsApiTest {
    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper mapper;
    @Autowired private SearchLogRepository searchLogRepository;
    @Autowired private BookRepository bookRepository;
    @Autowired private CategoryRepository categoryRepository;
    @Autowired private Clock clock;

    private final List<String> createdBookIds = new ArrayList<>();
    private final List<String> createdCategoryIds = new ArrayList<>();

    @BeforeEach
    void setUp() {
        searchLogRepository.deleteAll();
        searchLogRepository.flush();
    }

    @AfterEach
    void tearDown() {
        searchLogRepository.deleteAll();
        searchLogRepository.flush();
        bookRepository.deleteAllById(createdBookIds);
        bookRepository.flush();
        categoryRepository.deleteAllById(createdCategoryIds);
        categoryRepository.flush();
        createdBookIds.clear();
        createdCategoryIds.clear();
    }

    @Test
    void recordsOnlyPageOneNonBlankQueryAndNeverSuggestOrEmptyQ() throws Exception {
        CategoryEntity cat = newCategory();
        String token = token();
        newBook("热门词测试书" + token, "普通作者", cat);
        newBook("联想专用书" + token + "sg", "普通作者", cat);

        // ① page=1 带非空 q 记一次，result_count 等于本次搜索真实 totalElements
        MvcResult r1 = mvc.perform(get("/api/books").param("q", token).param("page", "1"))
                .andExpect(status().isOk()).andReturn();
        long total = mapper.readTree(r1.getResponse().getContentAsString())
                .path("data").path("totalElements").asLong();
        assertTrue(total >= 1, "自建书名应被 q 命中");
        List<SearchLogEntity> rows = rowsForKeyword(token);
        assertEquals(1, rows.size(), "page=1 带 q 记一次");
        assertEquals((int) total, rows.get(0).getResultCount(), "result_count 记本次真实总结果数");

        // ② page=2 翻页不记（用全新词，排除 60 秒去重干扰）
        String pageTwoToken = token() + "p2";
        newBook("翻页不记测试书" + pageTwoToken, "普通作者", cat);
        mvc.perform(get("/api/books").param("q", pageTwoToken).param("page", "2"))
                .andExpect(status().isOk());
        assertEquals(0, rowsForKeyword(pageTwoToken).size(), "page=2 绝不记录");

        // ③ 无 q / 空 q / 纯空白 q 不记
        long countBeforeBlank = searchLogRepository.count();
        mvc.perform(get("/api/books").param("page", "1")).andExpect(status().isOk());
        mvc.perform(get("/api/books").param("page", "1").param("q", "")).andExpect(status().isOk());
        mvc.perform(get("/api/books").param("page", "1").param("q", " \t  ")).andExpect(status().isOk());
        assertEquals(countBeforeBlank, searchLogRepository.count(), "空 q/无 q/纯空白 q 都不记");

        // ④ suggest 绝不记（联想确实命中了书，但打字过程不算搜索）
        String suggestToken = token + "sg";
        MvcResult suggestRes = mvc.perform(get("/api/books/suggest").param("q", suggestToken))
                .andExpect(status().isOk()).andReturn();
        assertTrue(mapper.readTree(suggestRes.getResponse().getContentAsString())
                .path("data").size() >= 1, "联想确实命中书目，但仍不得记搜索日志");
        assertEquals(0, rowsForKeyword(suggestToken).size(), "suggest 绝不记录搜索日志");
    }

    @Test
    void normalizesKeywordTruncatesTo50AndDeduplicatesWithin60Seconds() throws Exception {
        // 规范化：trim + 合并连续空白 + Locale.ROOT 转小写
        mvc.perform(get("/api/books").param("q", "  SpRiNg\t\n  DeSiGn  ")).andExpect(status().isOk());
        mvc.perform(get("/api/books").param("q", "spring   design")).andExpect(status().isOk());
        mvc.perform(get("/api/books").param("q", " SPRING DESIGN ")).andExpect(status().isOk());
        List<SearchLogEntity> dedupRows = rowsForKeyword("spring design");
        assertEquals(1, dedupRows.size(), "规范化后同词 60 秒内重复搜只记一次");

        // 超过 60 秒后再次搜同词算一次新搜索：把落库时间回拨到 61 秒前（无需 sleep）
        SearchLogEntity first = dedupRows.get(0);
        first.setCreatedAt(LocalDateTime.now(clock).minusSeconds(61));
        searchLogRepository.saveAndFlush(first);
        mvc.perform(get("/api/books").param("q", "Spring Design")).andExpect(status().isOk());
        assertEquals(2, rowsForKeyword("spring design").size(), "超过 60 秒再搜同词记第二次");

        // 超过 50 字截断到 50 字再记，但搜索本身不报错（listBooks 允许长 q 返回 200）
        MvcResult longRes = mvc.perform(get("/api/books").param("q", "  " + "B".repeat(65)))
                .andExpect(status().isOk()).andReturn();
        long longTotal = mapper.readTree(longRes.getResponse().getContentAsString())
                .path("data").path("totalElements").asLong();
        List<SearchLogEntity> longRows = rowsForKeyword("b".repeat(50));
        assertEquals(1, longRows.size(), "65 字输入规范化小写后截断为 50 字落库");
        assertEquals(50, longRows.get(0).getKeyword().length());
        assertEquals((int) longTotal, longRows.get(0).getResultCount(), "result_count 仍是未截断词的真实搜索结果数");
    }

    @Test
    void aggregatesHotKeywordsWithin7DaysWithStableOrdering() throws Exception {
        LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
        List<SearchLogEntity> seed = new ArrayList<>();
        // beta 3 次（count 第一）
        addLog(seed, "beta", now.minusHours(3));
        addLog(seed, "beta", now.minusHours(4));
        addLog(seed, "beta", now.minusHours(5));
        // gamma 2 次，最近一次 now-30m（并列 count 时最近搜索时间最新，排最前）
        addLog(seed, "gamma", now.minusMinutes(30));
        addLog(seed, "gamma", now.minusMinutes(90));
        // alpha / omega 各 2 次且最近时间完全相同（now-2h）：再按 keyword 升序 → alpha 在 omega 前
        addLog(seed, "alpha", now.minusHours(2));
        addLog(seed, "alpha", now.minusHours(3));
        addLog(seed, "omega", now.minusHours(2));
        addLog(seed, "omega", now.minusHours(3));
        // 7 天窗口外（8 天前高频词 + 窗口边界外 1 分钟）绝不计入
        for (int i = 0; i < 20; i++) addLog(seed, "oldword", now.minusDays(8).plusSeconds(i));
        addLog(seed, "edgeold", now.minusDays(7).minusMinutes(1));
        searchLogRepository.saveAllAndFlush(seed);

        JsonNode data = hotKeywords(null, status().isOk());
        assertEquals(4, data.size(), "只聚合近 7 天窗口内 4 个词，窗口外高频词排除");
        assertEquals("beta", data.get(0).path("keyword").asText());
        assertEquals(3, data.get(0).path("count").asLong());
        assertEquals("gamma", data.get(1).path("keyword").asText());
        assertEquals(2, data.get(1).path("count").asLong());
        assertEquals("alpha", data.get(2).path("keyword").asText());
        assertEquals(2, data.get(2).path("count").asLong());
        assertEquals("omega", data.get(3).path("keyword").asText());
        assertEquals(2, data.get(3).path("count").asLong());
        data.forEach(node -> {
            assertEquals(2, node.size(), "HotKeywordDto 只含 keyword 与 count 两个字段");
            assertTrue(node.has("keyword") && node.has("count"));
        });

        assertEquals(2, hotKeywords("2", status().isOk()).size(), "数据库层 limit 截断生效");
    }

    @Test
    void returnsEmptyArrayWhenNoDataOrOnlyRowsOutsideWindow() throws Exception {
        MvcResult res = mvc.perform(get("/api/books/hot-keywords"))
                .andExpect(status().isOk()).andReturn();
        String body = res.getResponse().getContentAsString();
        JsonNode root = mapper.readTree(body);
        assertEquals(0, root.path("code").asInt());
        assertTrue(root.path("data").isArray() && root.path("data").isEmpty(), "无数据返回空数组 []");

        LocalDateTime now = LocalDateTime.now(clock);
        List<SearchLogEntity> oldRows = new ArrayList<>();
        addLog(oldRows, "ancient", now.minusDays(9));
        addLog(oldRows, "ancient", now.minusDays(8));
        searchLogRepository.saveAllAndFlush(oldRows);
        assertEquals(0, hotKeywords(null, status().isOk()).size(),
                "只有 7 天窗口外的日志时同样返回空数组，不塞默认词");
    }

    @Test
    void limitIsClampedTo1To20AndInvalidFallsBackToDefault8() throws Exception {
        LocalDateTime base = LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
        List<SearchLogEntity> seed = new ArrayList<>();
        for (int i = 0; i < 25; i++) {
            // 全部 count=1，靠最近搜索时间拉开稳定次序：kw-00 最新，kw-24 最旧
            addLog(seed, String.format("kw-%02d", i), base.minusSeconds(i * 30L + 10));
        }
        searchLogRepository.saveAllAndFlush(seed);

        assertEquals(8, hotKeywords(null, status().isOk()).size(), "不传 limit 默认 Top 8");
        assertEquals("kw-00", hotKeywords(null, status().isOk()).get(0).path("keyword").asText());
        assertEquals(3, hotKeywords("3", status().isOk()).size());
        assertEquals(1, hotKeywords("1", status().isOk()).size());
        assertEquals(20, hotKeywords("20", status().isOk()).size());
        // 选定「数值越界钳制到 1~20，非整数/空白回退默认 8（不 400）」口径
        assertEquals(1, hotKeywords("0", status().isOk()).size(), "limit=0 钳制到 1");
        assertEquals(1, hotKeywords("-5", status().isOk()).size(), "负数钳制到 1");
        assertEquals(20, hotKeywords("50", status().isOk()).size(), "超限钳制到 20");
        assertEquals(8, hotKeywords("abc", status().isOk()).size(), "非整数回退默认 8");
        assertEquals(8, hotKeywords("1.5", status().isOk()).size(), "小数回退默认 8");
        assertEquals(8, hotKeywords("", status().isOk()).size(), "空串回退默认 8");
    }

    @Test
    void hotKeywordsRouteIsPublicAndNotSwallowedByBookId() throws Exception {
        CategoryEntity cat = newCategory();
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 20);
        // 故意建一本 id 恰好叫 hot-keywords 的书：固定字面量路由仍必须优先于 /books/{id}
        newBookWithId("hot-keywords", "同名 id 干扰书" + token(), "作者", cat);
        BookEntity normal = newBook("正常详情路由书", "作者", cat);

        searchLogRepository.saveAndFlush(newLogRow("路由验证词", 1, LocalDateTime.now(clock)));
        MvcResult res = mvc.perform(get("/api/books/hot-keywords"))
                .andExpect(status().isOk()).andReturn();
        JsonNode root = mapper.readTree(res.getResponse().getContentAsString());
        assertEquals(0, root.path("code").asInt(), "未登录公开访问返回 code=0");
        assertTrue(root.path("data").isArray(), "data 是热门词数组而非图书详情对象（未被 /books/{id} 吞掉）");
        assertEquals("路由验证词", root.path("data").get(0).path("keyword").asText());

        // 原 /books/{id} 详情仍正常
        mvc.perform(get("/api/books/" + normal.getId()))
                .andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                        .jsonPath("$.data.id").value(normal.getId()));
    }

    @Test
    void searchLogServiceSwallowsRepositoryFailuresWithoutThrowing() {
        SearchLogRepository repo = mock(SearchLogRepository.class);
        PlatformTransactionManager tm = mock(PlatformTransactionManager.class);
        when(tm.getTransaction(any(TransactionDefinition.class))).thenReturn(new SimpleTransactionStatus());
        Clock fixedClock = Clock.fixed(Instant.parse("2026-12-28T12:00:00Z"), ZoneId.of("Asia/Shanghai"));
        SearchLogService service = new SearchLogService(repo, tm, fixedClock);

        when(repo.existsByKeywordAndCreatedAtAfter(anyString(), any()))
                .thenThrow(new RuntimeException("simulated missing search_log table on dedup query"));
        assertDoesNotThrow(() -> service.recordSearch("java", 3), "去重预查失败也绝不向外抛");

        doReturn(false).when(repo).existsByKeywordAndCreatedAtAfter(anyString(), any());
        doThrow(new RuntimeException("simulated insert failure")).when(repo).save(any(SearchLogEntity.class));
        assertDoesNotThrow(() -> service.recordSearch("java", 3), "落库 save 失败也绝不向外抛");

        // 规范化后为空的输入直接跳过，不触发任何库查询
        assertDoesNotThrow(() -> service.recordSearch(" \t\n ", 3));
        verify(repo, times(2)).existsByKeywordAndCreatedAtAfter(anyString(), any());
        verify(repo, times(1)).save(any(SearchLogEntity.class));
    }

    @Test
    void controllerStillReturnsSearchResultsWhenLogRecordingThrowsAndRespectsTiming() {
        CatalogService catalogService = mock(CatalogService.class);
        SearchLogService logService = mock(SearchLogService.class);
        PageResponse<BookDto> page1 = PageResponse.<BookDto>of(List.of(), 1, 9, 0L);
        PageResponse<BookDto> page2 = PageResponse.<BookDto>of(List.of(), 2, 9, 0L);
        when(catalogService.listBooks(eq(1), eq(9), any(BookQuery.class))).thenReturn(page1);
        when(catalogService.listBooks(eq(2), eq(9), any(BookQuery.class))).thenReturn(page2);

        // 连 service 层自己都意外抛异常时，controller 的 try/catch 兜底也保证搜索照常 200
        doThrow(new RuntimeException("unexpected SearchLogService outage"))
                .when(logService).recordSearch(anyString(), anyLong());
        CatalogController controller = new CatalogController(catalogService, logService);

        ApiResponse<PageResponse<BookDto>> ok = assertDoesNotThrow(() ->
                controller.listBooks(1, 9, null, "java", null, false, null, null));
        assertEquals(0, ok.code());
        assertEquals(page1, ok.data());

        // 记录时机：page=2 / 无 q / 纯空白 q 均不触发记录
        clearInvocations(logService);
        assertDoesNotThrow(() -> controller.listBooks(2, 9, null, "java", null, false, null, null));
        assertDoesNotThrow(() -> controller.listBooks(1, 9, null, null, null, false, null, null));
        assertDoesNotThrow(() -> controller.listBooks(1, 9, null, "   ", null, false, null, null));
        verify(logService, never()).recordSearch(anyString(), anyLong());
    }

    private List<SearchLogEntity> rowsForKeyword(String keyword) {
        return searchLogRepository.findAll().stream()
                .filter(r -> r.getKeyword().equals(keyword)).toList();
    }

    private JsonNode hotKeywords(String limit,
                                 org.springframework.test.web.servlet.ResultMatcher statusMatcher)
            throws Exception {
        MockHttpServletRequestBuilder builder = get("/api/books/hot-keywords");
        if (limit != null) builder = builder.param("limit", limit);
        MvcResult res = mvc.perform(builder).andExpect(statusMatcher).andReturn();
        return mapper.readTree(res.getResponse().getContentAsString()).path("data");
    }

    private void addLog(List<SearchLogEntity> batch, String keyword, LocalDateTime createdAt) {
        batch.add(newLogRow(keyword, 1, createdAt));
    }

    private SearchLogEntity newLogRow(String keyword, int resultCount, LocalDateTime createdAt) {
        SearchLogEntity e = new SearchLogEntity();
        e.setId(UUID.randomUUID().toString());
        e.setKeyword(keyword);
        e.setResultCount(resultCount);
        e.setCreatedAt(createdAt);
        return e;
    }

    private String token() {
        return "hk" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toLowerCase(java.util.Locale.ROOT);
    }

    private CategoryEntity newCategory() {
        String hex = UUID.randomUUID().toString().replace("-", "");
        CategoryEntity category = new CategoryEntity();
        category.setId("hk-c-" + hex.substring(0, 24));
        category.setName("热门词测试分类-" + hex.substring(0, 10));
        category.setDescription("测试隔离数据，用后清理");
        CategoryEntity saved = categoryRepository.saveAndFlush(category);
        createdCategoryIds.add(saved.getId());
        return saved;
    }

    private BookEntity newBook(String name, String author, CategoryEntity category) {
        String hex = UUID.randomUUID().toString().replace("-", "");
        return newBookWithId("hk-b-" + hex.substring(0, 24), name, author, category);
    }

    private BookEntity newBookWithId(String id, String name, String author, CategoryEntity category) {
        BookEntity book = new BookEntity();
        book.setId(id);
        book.setName(name);
        book.setAuthor(author);
        book.setPrice(39.0);
        book.setStock(5);
        book.setDescription("热门搜索测试数据");
        book.setCategory(category);
        BookEntity saved = bookRepository.saveAndFlush(book);
        createdBookIds.add(saved.getId());
        return saved;
    }
}
