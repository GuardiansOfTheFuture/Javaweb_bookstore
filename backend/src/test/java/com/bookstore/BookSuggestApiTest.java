package com.bookstore;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.bookstore.domain.BookEntity;
import com.bookstore.domain.CategoryEntity;
import com.bookstore.repository.BookRepository;
import com.bookstore.repository.CategoryRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * 搜索联想接口：真实 H2 + MockMvc，公开访问（无 Authorization 头）。
 * 每条测试用独立 UUID token 作为关键词或书名唯一后缀，断言只针对自建数据，
 * 结束后按 id 清理自建图书与分类，不碰 demo 种子与其它测试数据。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
class BookSuggestApiTest {
    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper mapper;
    @Autowired private BookRepository bookRepository;
    @Autowired private CategoryRepository categoryRepository;

    private final List<String> createdBookIds = new ArrayList<>();
    private final List<String> createdCategoryIds = new ArrayList<>();

    @AfterEach
    void tearDown() {
        bookRepository.deleteAllById(createdBookIds);
        bookRepository.flush();
        categoryRepository.deleteAllById(createdCategoryIds);
        categoryRepository.flush();
        createdBookIds.clear();
        createdCategoryIds.clear();
    }

    @Test
    void titleSubstringAndAuthorOnlyMatchesReturnExpectedFieldsAndMatchType() throws Exception {
        CategoryEntity cat = newCategory();
        String token = token();
        BookEntity titleHit = newBook("深入浅出" + token, "普通作者甲", cat, "cover-sg.jpg");
        // 书名不含 token，只让作者命中；分类名也不含 token，避免干扰口径。
        BookEntity authorHit = newBook("无关键词书名甲", "资深作者" + token, cat, null);
        // 书名与作者同时命中必须归 TITLE。
        BookEntity bothHit = newBook(token + "-双命中", "作者" + token, cat, null);

        List<JsonNode> rows = suggest(token, null, status().isOk());
        assertEquals(List.of(bothHit.getId(), titleHit.getId(), authorHit.getId()), ids(rows));
        assertEquals("TITLE", rows.get(0).path("matchType").asText(), "书名与作者同时命中归 TITLE");
        assertEquals("TITLE", rows.get(1).path("matchType").asText());
        assertEquals("AUTHOR", rows.get(2).path("matchType").asText());
        JsonNode titleRow = rows.get(1);
        assertEquals(titleHit.getName(), titleRow.path("name").asText());
        assertEquals(cat.getName(), titleRow.path("categoryName").asText());
        assertEquals("cover-sg.jpg", titleRow.path("imageUrl").asText());
        assertEquals(42.5, titleRow.path("price").asDouble(), 0.0001);
        assertFalse(titleRow.has("stock"));
        assertFalse(titleRow.has("averageRating"));
    }

    @Test
    void authorOnlyMatchIsReturnedWithAuthorMatchType() throws Exception {
        CategoryEntity cat = newCategory();
        String token = token();
        BookEntity authorHit = newBook("纯作者命中书", "译者" + token, cat, null);

        List<JsonNode> rows = suggest(token, null, status().isOk());
        assertEquals(List.of(authorHit.getId()), ids(rows));
        JsonNode row = rows.get(0);
        assertEquals("AUTHOR", row.path("matchType").asText());
        assertEquals(cat.getName(), row.path("categoryName").asText());
        assertEquals(42.5, row.path("price").asDouble(), 0.0001);
        assertTrue(row.path("imageUrl").isNull());
        assertFalse(row.has("stock"), "联想精简项不返回库存");
        assertFalse(row.has("averageRating"), "联想精简项不编造评分");
        assertFalse(row.has("reviewCount"));
    }

    @Test
    void prefixRanksBeforeTitleSubstringAndAuthorOnlyAndSameTierStable() throws Exception {
        CategoryEntity cat = newCategory();
        String token = token();
        BookEntity authorB = newBook("作者专场B", token + "工作室", cat, null);
        BookEntity contains = newBook("图解" + token + "原理", "普通作者", cat, null);
        BookEntity prefixB = newBook(token + "-B册", "普通作者", cat, null);
        BookEntity prefixA = newBook(token + "-A册", "普通作者", cat, "cover-a.jpg");
        BookEntity authorA = newBook("作者专场A", token + "工作室", cat, null);

        List<JsonNode> rows = suggest(token.toLowerCase(), "10", status().isOk());
        assertEquals(List.of(prefixA.getId(), prefixB.getId(), contains.getId(),
                        authorA.getId(), authorB.getId()), ids(rows),
                "书名前缀 > 书名子串 > 仅作者；同档按书名/id 升序（title 排序稳定）");
        for (int i = 0; i < 3; i++) assertEquals("TITLE", rows.get(i).path("matchType").asText());
        for (int i = 3; i < 5; i++) assertEquals("AUTHOR", rows.get(i).path("matchType").asText());
        JsonNode first = rows.get(0);
        assertEquals("普通作者", first.path("author").asText());
        assertEquals("cover-a.jpg", first.path("imageUrl").asText());
    }

    @Test
    void blankOrMissingQueryReturnsEmptyArrayWithoutMatchingWholeTable() throws Exception {
        CategoryEntity cat = newCategory();
        newBook("联想空查询保护书", "联想空查询作者", cat, null);

        assertEquals(0, suggest(null, null, status().isOk()).size(), "缺失 q 返回空数组");
        assertEquals(0, suggest("", null, status().isOk()).size(), "空串 q 返回空数组");
        assertEquals(0, suggest("   ", null, status().isOk()).size(), "纯空格 q trim 后为空");
    }

    @Test
    void limitDefaultsToEightAndExplicitLimitAppliesAndInvalidLimitIs400() throws Exception {
        CategoryEntity cat = newCategory();
        String token = token();
        for (int i = 0; i < 10; i++) {
            newBook(String.format("%s-%02d册", token, i), "limit作者", cat, null);
        }

        assertEquals(8, suggest(token, null, status().isOk()).size(), "不传 limit 默认 8");
        assertEquals(3, suggest(token, "3", status().isOk()).size());
        assertEquals(1, suggest(token, "1", status().isOk()).size());
        assertEquals(10, suggest(token, "10", status().isOk()).size());

        for (String bad : List.of("0", "-1", "11", "abc", "1.5", "", "99999999999999999999")) {
            MvcResult res = mvc.perform(get("/api/books/suggest").param("q", token).param("limit", bad))
                    .andExpect(status().isBadRequest()).andReturn();
            String message = mapper.readTree(res.getResponse().getContentAsString())
                    .path("message").asText();
            assertTrue(message.contains("limit") && message.length() > 5,
                    "非法 limit=" + bad + " 应 400 人话，实际：" + message);
        }
    }

    @Test
    void likeWildcardsPercentUnderscoreAndBackslashAreMatchedLiterally() throws Exception {
        CategoryEntity cat = newCategory();
        String token = token();
        BookEntity percentBook = newBook(token + "-100%进度", "通配符作者", cat, null);
        BookEntity plainBook = newBook(token + "-100X进度", "通配符作者", cat, null);
        BookEntity underscoreBook = newBook(token + "-A_B指南", "通配符作者", cat, null);
        newBook(token + "-ACB指南", "通配符作者", cat, null);
        BookEntity slashBook = newBook(token + "-C\\D手册", "通配符作者", cat, null);
        newBook(token + "-CXD手册", "通配符作者", cat, null);

        assertEquals(List.of(percentBook.getId()), ids(suggest(token + "-100%", null, status().isOk())),
                "% 不能当任意长度通配符");
        assertEquals(List.of(underscoreBook.getId()), ids(suggest(token + "-A_B", null, status().isOk())),
                "_ 不能当单字符通配符");
        assertEquals(List.of(slashBook.getId()), ids(suggest(token + "-C\\D", null, status().isOk())),
                "反斜杠 \\ 按普通字符匹配");
        assertEquals(Set.of(percentBook.getId(), plainBook.getId()),
                Set.copyOf(ids(suggest(token + "-100", null, status().isOk()))),
                "普通子串仍正常命中两条，且字面 % 不会把其它行吸进来");

        // 单独输入 %：只可能命中书名里真实含 % 的行，绝不能拉回全表。
        List<JsonNode> percentOnly = suggest("%", "10", status().isOk());
        assertTrue(percentOnly.stream().allMatch(r -> r.path("name").asText().contains("%")),
                "查询 % 时返回的每条书名都必须真实含 %");
        assertTrue(ids(percentOnly).contains(percentBook.getId()));
    }

    @Test
    void englishTitleAndAuthorMatchCaseInsensitively() throws Exception {
        CategoryEntity cat = newCategory();
        String token = token().toLowerCase();
        BookEntity englishTitle = newBook(token + " SpringBoot In Action", "Josh Long", cat, null);
        BookEntity englishAuthor = newBook("领域驱动设计随笔", "Eric " + token.toUpperCase() + " Evans", cat, null);

        List<JsonNode> rows = suggest(token.toUpperCase(), "10", status().isOk());
        assertEquals(List.of(englishTitle.getId(), englishAuthor.getId()), ids(rows),
                "前缀英文书名优先于仅英文作者命中，大小写不敏感");
        assertEquals("TITLE", rows.get(0).path("matchType").asText());
        assertEquals("AUTHOR", rows.get(1).path("matchType").asText());
    }

    @Test
    void overlongQueryReturnsHuman400AndExactSuggestRouteDoesNotBreakBookDetail() throws Exception {
        MvcResult res = mvc.perform(get("/api/books/suggest").param("q", "长".repeat(51)))
                .andExpect(status().isBadRequest()).andReturn();
        assertTrue(mapper.readTree(res.getResponse().getContentAsString())
                .path("message").asText().contains("50"));

        // /books/{id} 原样可用；/books/suggest 没被当成 id="suggest" 去查详情。
        CategoryEntity cat = newCategory();
        BookEntity book = newBook("详情路由不受影响书", "普通作者", cat, null);
        mvc.perform(get("/api/books/" + book.getId())).andExpect(status().isOk());
        mvc.perform(get("/api/books/suggest").param("q", "不存在的关键词xyz")).andExpect(status().isOk());
    }

    private List<JsonNode> suggest(String q, String limit,
                                   org.springframework.test.web.servlet.ResultMatcher statusMatcher)
            throws Exception {
        MockHttpServletRequestBuilder builder = get("/api/books/suggest");
        if (q != null) builder = builder.param("q", q);
        if (limit != null) builder = builder.param("limit", limit);
        MvcResult res = mvc.perform(builder).andExpect(statusMatcher).andReturn();
        List<JsonNode> rows = new ArrayList<>();
        mapper.readTree(res.getResponse().getContentAsString()).path("data").forEach(rows::add);
        return rows;
    }

    private List<String> ids(List<JsonNode> rows) {
        return rows.stream().map(r -> r.path("id").asText()).toList();
    }

    private String token() {
        return "sgk" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
    }

    private CategoryEntity newCategory() {
        String hex = UUID.randomUUID().toString().replace("-", "");
        CategoryEntity category = new CategoryEntity();
        category.setId("sg-c-" + hex.substring(0, 24));
        category.setName("联想测试分类-" + hex.substring(0, 10));
        category.setDescription("测试隔离数据，用后清理");
        CategoryEntity saved = categoryRepository.saveAndFlush(category);
        createdCategoryIds.add(saved.getId());
        return saved;
    }

    private BookEntity newBook(String name, String author, CategoryEntity category, String image) {
        String hex = UUID.randomUUID().toString().replace("-", "");
        BookEntity book = new BookEntity();
        book.setId("sg-b-" + hex.substring(0, 24));
        book.setName(name);
        book.setAuthor(author);
        book.setPrice(42.5);
        book.setStock(7);
        book.setImage(image);
        book.setDescription("搜索联想测试数据");
        book.setCategory(category);
        BookEntity saved = bookRepository.saveAndFlush(book);
        createdBookIds.add(saved.getId());
        return saved;
    }
}
