package com.bookstore;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.bookstore.config.StaticCacheHeadersFilter;
import jakarta.servlet.FilterChain;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/**
 * HTTP 缓存分档 + 封面 ETag 条件请求：
 * /assets/** 哈希产物长缓存 immutable，index/SPA 路由/无哈希静态文件
 * no-cache，/api/** 与写请求不设头，已有 Cache-Control 不覆盖；
 * 封面 If-None-Match 命中 304 无 body（弱前缀/多值/* 都认），
 * 未命中 200 带 ETag，不同封面 ETag 不同（同名覆盖即刷新）。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
class HttpCacheCompressionTest {
    @Autowired private MockMvc mvc;

    private String cacheHeader(String method, String uri, String preset) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest(method, uri);
        MockHttpServletResponse response = new MockHttpServletResponse();
        if (preset != null) {
            response.setHeader("Cache-Control", preset);
        }
        AtomicBoolean chained = new AtomicBoolean();
        FilterChain chain = (req, res) -> chained.set(true);
        new StaticCacheHeadersFilter().doFilter(request, response, chain);
        assertTrue(chained.get(), "过滤器只设头、必须放行");
        return response.getHeader("Cache-Control");
    }

    @Test
    void hashedAssetsGetImmutableLongCache() throws Exception {
        assertEquals("public, max-age=31536000, immutable",
                cacheHeader("GET", "/assets/index-AbC123.js", null));
        assertEquals("public, max-age=31536000, immutable",
                cacheHeader("HEAD", "/assets/HomeView-XyZ.css", null));
    }

    @Test
    void indexSpaRoutesAndUnhashedFilesGetNoCache() throws Exception {
        for (String uri : new String[] {"/", "/index.html", "/cart", "/books/3",
                "/theme-init.js", "/favicon.svg"}) {
            assertEquals("no-cache", cacheHeader("GET", uri, null), uri);
        }
    }

    @Test
    void apiAndWriteRequestsGetNoCacheHeader() throws Exception {
        assertNull(cacheHeader("GET", "/api/books", null));
        assertNull(cacheHeader("GET", "/api/images/demo-book-01.jpg", null));
        assertNull(cacheHeader("POST", "/assets/index-AbC123.js", null));
        assertNull(cacheHeader("POST", "/index.html", null));
    }

    @Test
    void existingCacheControlNotOverwritten() throws Exception {
        assertEquals("private, max-age=60",
                cacheHeader("GET", "/assets/index-AbC123.js", "private, max-age=60"));
    }

    @Test
    void coverEtagConditionalRequest() throws Exception {
        MvcResult first = mvc.perform(get("/api/images/demo-book-01.jpg"))
                .andExpect(status().isOk())
                .andExpect(header().exists("ETag"))
                .andReturn();
        String etag = first.getResponse().getHeader("ETag");
        assertTrue(etag != null && etag.startsWith("\"") && etag.endsWith("\""),
                "强 ETag 应带引号: " + etag);
        assertTrue(first.getResponse().getHeader("Cache-Control").contains("max-age=3600"));

        // 命中：304 且无 body，仍带 ETag
        MvcResult notModified = mvc.perform(get("/api/images/demo-book-01.jpg")
                        .header("If-None-Match", etag))
                .andExpect(status().isNotModified())
                .andExpect(header().string("ETag", etag))
                .andReturn();
        assertEquals(0, notModified.getResponse().getContentAsByteArray().length);

        // 弱前缀、多值、* 都应命中
        mvc.perform(get("/api/images/demo-book-01.jpg").header("If-None-Match", "W/" + etag))
                .andExpect(status().isNotModified());
        mvc.perform(get("/api/images/demo-book-01.jpg")
                        .header("If-None-Match", "\"deadbeef\", " + etag))
                .andExpect(status().isNotModified());
        mvc.perform(get("/api/images/demo-book-01.jpg").header("If-None-Match", "*"))
                .andExpect(status().isNotModified());

        // 未命中：200 带完整图
        mvc.perform(get("/api/images/demo-book-01.jpg").header("If-None-Match", "\"deadbeef\""))
                .andExpect(status().isOk());

        // 不同封面 ETag 不同（同名覆盖内容变化后 ETag 随之变化的同一机制）
        MvcResult other = mvc.perform(get("/api/images/demo-book-02.jpg"))
                .andExpect(status().isOk()).andReturn();
        assertNotEquals(etag, other.getResponse().getHeader("ETag"));
    }
}
