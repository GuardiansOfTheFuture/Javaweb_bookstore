package com.bookstore;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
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
 * AI 对话限流 API 级验证：单 IP 上限压到 3 次/分钟的独立上下文里，
 * 未超限正常 200、超限 429 人话提示、不同 IP 隔离、伪造
 * X-Forwarded-For 默认不信任不能绕过同一 remoteAddr 的限流。
 * 各用例用互不相同的 remoteAddr 隔离计数。
 */
@SpringBootTest(properties = {
        "bookstore.ai.rate-limit-per-minute=3",
        "bookstore.ai.rate-limit-global-per-minute=1000"
})
@AutoConfigureMockMvc
@ActiveProfiles("h2")
class AiChatRateLimitApiTest {
    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper mapper;

    private MockHttpServletRequestBuilder chat(String remoteAddr) {
        return post("/api/ai/chat")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"message\":\"推荐一本书\"}")
                .with(request -> {
                    request.setRemoteAddr(remoteAddr);
                    return request;
                });
    }

    @Test
    void exceedingPerIpLimitReturns429HumanMessage() throws Exception {
        for (int i = 0; i < 3; i++) {
            mvc.perform(chat("10.0.0.1")).andExpect(status().isOk());
        }
        MvcResult result = mvc.perform(chat("10.0.0.1"))
                .andExpect(status().isTooManyRequests())
                .andReturn();
        JsonNode body = mapper.readTree(result.getResponse().getContentAsString());
        assertEquals(429, body.path("code").asInt());
        assertTrue(body.path("message").asText().contains("提问太频繁了"),
                body.path("message").asText());
    }

    @Test
    void differentIpNotBlockedByAnotherIpLimit() throws Exception {
        for (int i = 0; i < 3; i++) {
            mvc.perform(chat("10.0.0.2")).andExpect(status().isOk());
        }
        mvc.perform(chat("10.0.0.2")).andExpect(status().isTooManyRequests());
        mvc.perform(chat("10.0.0.3")).andExpect(status().isOk());
    }

    @Test
    void forgedForwardedForDoesNotBypassLimitByDefault() throws Exception {
        for (int i = 0; i < 3; i++) {
            mvc.perform(chat("10.0.0.4")).andExpect(status().isOk());
        }
        mvc.perform(chat("10.0.0.4").header("X-Forwarded-For", "8.8.8.8"))
                .andExpect(status().isTooManyRequests());
    }
}
