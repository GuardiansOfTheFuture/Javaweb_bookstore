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
 * 登录失败 IP 限流 API 级验证：上限压到 3 次失败/10 分钟的独立上下文里，
 * 换着用户名喷洒（每个用户名都碰不到单账号锁定）同样被 IP 维度拦下，
 * 超限后连正确口令也 429、换 IP 正常；成功登录不清零 IP 失败计数；
 * 用户名不存在与口令错误返回同一状态码与同一文案（时序对齐的文案侧）。
 * 各用例用互不相同的 remoteAddr 隔离计数。
 */
@SpringBootTest(properties = {
        "bookstore.auth.login-ip-failure-limit=3",
        "bookstore.auth.login-ip-failure-window-minutes=10"
})
@AutoConfigureMockMvc
@ActiveProfiles("h2")
class LoginIpFailureRateLimitApiTest {
    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper mapper;

    private MockHttpServletRequestBuilder login(String remoteAddr, String username, String password) {
        return post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"" + username + "\",\"password\":\"" + password + "\"}")
                .with(request -> {
                    request.setRemoteAddr(remoteAddr);
                    return request;
                });
    }

    @Test
    void sprayingDifferentUsernamesBlockedByIpLimit() throws Exception {
        for (int i = 0; i < 3; i++) {
            mvc.perform(login("10.2.0.1", "spray-user-" + i, "wrong-password"))
                    .andExpect(status().isUnauthorized());
        }
        // 第 4 次哪怕是正确口令也先被 IP 限流拦下（429），且不给 demo 账号计数
        MvcResult result = mvc.perform(login("10.2.0.1", "demo", "demo123456"))
                .andExpect(status().isTooManyRequests())
                .andReturn();
        JsonNode body = mapper.readTree(result.getResponse().getContentAsString());
        assertEquals(429, body.path("code").asInt());
        assertTrue(body.path("message").asText().contains("登录失败次数过多"),
                body.path("message").asText());
        // 换 IP 正常登录，demo 账号本身没被借 IP 限流锁住
        mvc.perform(login("10.2.0.2", "demo", "demo123456"))
                .andExpect(status().isOk());
    }

    @Test
    void successfulLoginDoesNotClearIpFailureCount() throws Exception {
        mvc.perform(login("10.2.0.3", "nobody-a", "wrong-password"))
                .andExpect(status().isUnauthorized());
        mvc.perform(login("10.2.0.3", "nobody-b", "wrong-password"))
                .andExpect(status().isUnauthorized());
        mvc.perform(login("10.2.0.3", "demo", "demo123456"))
                .andExpect(status().isOk());
        mvc.perform(login("10.2.0.3", "nobody-c", "wrong-password"))
                .andExpect(status().isUnauthorized());
        // 成功没清零：累计 3 次失败后下一次被拦
        mvc.perform(login("10.2.0.3", "demo", "demo123456"))
                .andExpect(status().isTooManyRequests());
    }

    @Test
    void unknownUserAndWrongPasswordSameStatusAndMessage() throws Exception {
        MvcResult unknown = mvc.perform(login("10.2.0.4", "no-such-user-xyz", "whatever1"))
                .andExpect(status().isUnauthorized())
                .andReturn();
        MvcResult wrong = mvc.perform(login("10.2.0.5", "demo", "wrong-password"))
                .andExpect(status().isUnauthorized())
                .andReturn();
        JsonNode unknownBody = mapper.readTree(unknown.getResponse().getContentAsString());
        JsonNode wrongBody = mapper.readTree(wrong.getResponse().getContentAsString());
        assertEquals(wrongBody.path("code").asInt(), unknownBody.path("code").asInt());
        assertEquals(wrongBody.path("message").asText(), unknownBody.path("message").asText());
    }
}
