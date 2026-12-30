package com.bookstore;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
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
 * 知识库搜索限流 API 级验证：单 IP 上限压到 3 次/分钟的独立上下文里，
 * 未超限正常 200、超限 429 人话提示、不同 IP 隔离，且 KB 搜索耗尽
 * 不影响同一 IP 的 /api/ai/chat（独立计数桶，不互吃额度）。
 * 各用例用互不相同的 remoteAddr 隔离计数。
 */
@SpringBootTest(properties = {
        "bookstore.kb.rate-limit-per-minute=3",
        "bookstore.kb.rate-limit-global-per-minute=1000"
})
@AutoConfigureMockMvc
@ActiveProfiles("h2")
class KnowledgeSearchRateLimitApiTest {
    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper mapper;

    private MockHttpServletRequestBuilder search(String remoteAddr) {
        return get("/api/kb/search").param("q", "三体").param("limit", "5")
                .with(request -> {
                    request.setRemoteAddr(remoteAddr);
                    return request;
                });
    }

    @Test
    void exceedingPerIpLimitReturns429HumanMessage() throws Exception {
        for (int i = 0; i < 3; i++) {
            mvc.perform(search("10.1.0.1")).andExpect(status().isOk());
        }
        MvcResult result = mvc.perform(search("10.1.0.1"))
                .andExpect(status().isTooManyRequests())
                .andReturn();
        JsonNode body = mapper.readTree(result.getResponse().getContentAsString());
        assertEquals(429, body.path("code").asInt());
        assertTrue(body.path("message").asText().contains("搜索太频繁了"),
                body.path("message").asText());
    }

    @Test
    void differentIpNotBlockedByAnotherIpLimit() throws Exception {
        for (int i = 0; i < 3; i++) {
            mvc.perform(search("10.1.0.2")).andExpect(status().isOk());
        }
        mvc.perform(search("10.1.0.2")).andExpect(status().isTooManyRequests());
        mvc.perform(search("10.1.0.3")).andExpect(status().isOk());
    }

    @Test
    void kbExhaustionDoesNotBlockAiChatSameIp() throws Exception {
        for (int i = 0; i < 3; i++) {
            mvc.perform(search("10.1.0.4")).andExpect(status().isOk());
        }
        mvc.perform(search("10.1.0.4")).andExpect(status().isTooManyRequests());
        mvc.perform(post("/api/ai/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\":\"推荐一本书\"}")
                        .with(request -> {
                            request.setRemoteAddr("10.1.0.4");
                            return request;
                        }))
                .andExpect(status().isOk());
    }
}
