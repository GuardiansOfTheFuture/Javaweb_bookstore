package com.bookstore;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.bookstore.common.ApiResponse;
import com.bookstore.config.RequestIdFilter;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/**
 * 请求链路可观测性：无入站头生成 UUID、合法入站头沿用、非法（超长/
 * 含空格换行/特殊字符）重新生成防日志注入；MDC 链内可见、链后清理
 * 防线程池串话；响应头 X-Request-Id 与响应体 requestId 同值，异常
 * 响应同样带（用户报障报 requestId 即可对服务端日志）。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
class RequestIdTest {
    @Autowired private MockMvc mvc;

    private static final String UUID_REGEX =
            "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}";

    @AfterEach
    void clearMdc() {
        MDC.clear();
    }

    /** 直调过滤器，返回响应头，并把链内 MDC 值写入 mdcInChain。 */
    private String runFilter(String incoming, AtomicReference<String> mdcInChain) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/books");
        if (incoming != null) {
            request.addHeader(RequestIdFilter.HEADER, incoming);
        }
        MockHttpServletResponse response = new MockHttpServletResponse();
        FilterChain chain = (req, res) -> {
            mdcInChain.set(MDC.get(RequestIdFilter.MDC_KEY));
            assertEquals(mdcInChain.get(), req.getAttribute(RequestIdFilter.ATTRIBUTE),
                    "请求属性应与 MDC 同值");
        };
        new RequestIdFilter().doFilter(request, response, chain);
        return response.getHeader(RequestIdFilter.HEADER);
    }

    @Test
    void generatesUuidWhenNoIncomingHeader() throws Exception {
        AtomicReference<String> mdcInChain = new AtomicReference<>();
        String header = runFilter(null, mdcInChain);
        assertTrue(header != null && header.matches(UUID_REGEX), "应生成 UUID: " + header);
        assertEquals(header, mdcInChain.get(), "MDC 链内应可见且与响应头同值");
        assertNull(MDC.get(RequestIdFilter.MDC_KEY), "链后 MDC 必须清理，防线程池串话");
    }

    @Test
    void legalIncomingHeaderReused() throws Exception {
        AtomicReference<String> mdcInChain = new AtomicReference<>();
        String header = runFilter("trace-2026.12_30-abcXYZ", mdcInChain);
        assertEquals("trace-2026.12_30-abcXYZ", header);
        assertEquals("trace-2026.12_30-abcXYZ", mdcInChain.get());
        assertNull(MDC.get(RequestIdFilter.MDC_KEY));
    }

    @Test
    void illegalIncomingHeaderRegenerated() throws Exception {
        String[] illegal = {
                "a".repeat(65),          // 超长
                "has space",             // 空格
                "line1\nline2",          // 换行（日志注入）
                "abc/def;rm",            // 特殊字符
                "",                      // 空
        };
        for (String bad : illegal) {
            AtomicReference<String> mdcInChain = new AtomicReference<>();
            String header = runFilter(bad, mdcInChain);
            assertNotEquals(bad, header, "非法入站头不得沿用: [" + bad + "]");
            assertTrue(header.matches(UUID_REGEX), "非法时应重新生成 UUID: " + header);
            assertEquals(header, mdcInChain.get());
            assertNull(MDC.get(RequestIdFilter.MDC_KEY));
        }
    }

    @Test
    void apiResponseCarriesMdcRequestId() {
        MDC.put(RequestIdFilter.MDC_KEY, "req-from-mdc");
        assertEquals("req-from-mdc", ApiResponse.ok("data").requestId());
        assertEquals("req-from-mdc", ApiResponse.fail(500, "出错").requestId());
    }

    @Test
    void apiResponseWithoutMdcIsNullNotError() {
        MDC.clear();
        assertNull(ApiResponse.ok("data").requestId());
        assertNull(ApiResponse.fail(400, "参数不对").requestId());
    }

    @Test
    void responseHeaderAndBodyRequestIdConsistent() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        // 无入站头：生成 UUID，头与体一致
        MvcResult generated = mvc.perform(get("/api/books"))
                .andExpect(status().isOk()).andReturn();
        String header = generated.getResponse().getHeader(RequestIdFilter.HEADER);
        JsonNode body = mapper.readTree(generated.getResponse().getContentAsString());
        assertTrue(header != null && header.matches(UUID_REGEX), "响应头应为 UUID: " + header);
        assertEquals(header, body.get("requestId").asText(), "响应体 requestId 应与响应头一致");

        // 合法入站头沿用，头与体一致
        MvcResult reused = mvc.perform(get("/api/books")
                        .header(RequestIdFilter.HEADER, "caller-trace-001"))
                .andExpect(status().isOk()).andReturn();
        assertEquals("caller-trace-001", reused.getResponse().getHeader(RequestIdFilter.HEADER));
        assertEquals("caller-trace-001",
                mapper.readTree(reused.getResponse().getContentAsString()).get("requestId").asText());

        // 非法入站头被替换
        MvcResult replaced = mvc.perform(get("/api/books")
                        .header(RequestIdFilter.HEADER, "bad header!"))
                .andExpect(status().isOk()).andReturn();
        String replacedHeader = replaced.getResponse().getHeader(RequestIdFilter.HEADER);
        assertNotEquals("bad header!", replacedHeader);
        assertTrue(replacedHeader.matches(UUID_REGEX));
    }

    @Test
    void exceptionResponseCarriesRequestIdMatchingHeader() throws Exception {
        MvcResult result = mvc.perform(get("/api/books/no-such-book-xyz"))
                .andExpect(status().isNotFound()).andReturn();
        String header = result.getResponse().getHeader(RequestIdFilter.HEADER);
        JsonNode body = new ObjectMapper().readTree(result.getResponse().getContentAsString());
        assertTrue(header != null && header.matches(UUID_REGEX), "异常响应也应带响应头: " + header);
        assertEquals(header, body.get("requestId").asText(),
                "异常响应体 requestId 应与响应头一致，便于报障对日志");
    }
}
