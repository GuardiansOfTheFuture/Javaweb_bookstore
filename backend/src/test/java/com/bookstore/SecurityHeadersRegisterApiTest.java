package com.bookstore;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.forwardedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.bookstore.config.SecurityHeadersFilter;
import com.bookstore.repository.UserRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * 全站安全响应头 + 注册限流 API 级验证：注册上限压到 3 次/窗口的独立上下文里，
 * 安全头存在于 API 与 SPA 响应、CSP 关键指令齐全、HSTS 默认不发、注册超限
 * 429 人话且不建用户、不同 IP 隔离、伪造 X-Forwarded-For 默认不绕过。
 * 各用例用互不相同的 remoteAddr 隔离计数。
 */
@SpringBootTest(properties = {
        "bookstore.auth.register-rate-limit-per-window=3",
        "bookstore.auth.register-rate-limit-window-minutes=10"
})
@AutoConfigureMockMvc
@ActiveProfiles("h2")
class SecurityHeadersRegisterApiTest {
    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper mapper;
    @Autowired private UserRepository userRepository;

    private MockHttpServletRequestBuilder register(String remoteAddr, String username)
            throws Exception {
        String body = mapper.writeValueAsString(Map.of(
                "username", username,
                "password", "secret123",
                "phone", "010-00000000",
                "cellphone", "13800000000",
                "email", username + "@example.com",
                "address", "测试地址"));
        return post("/api/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content(body)
                .with(request -> {
                    request.setRemoteAddr(remoteAddr);
                    return request;
                });
    }

    private String uniqueUser(String prefix) {
        return prefix + UUID.randomUUID().toString().substring(0, 8);
    }

    @Test
    void securityHeadersPresentOnApiResponse() throws Exception {
        MvcResult result = mvc.perform(get("/api/health"))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("X-Frame-Options", "DENY"))
                .andExpect(header().string("Referrer-Policy",
                        "strict-origin-when-cross-origin"))
                .andReturn();
        String csp = result.getResponse().getHeader("Content-Security-Policy");
        assertTrue(csp.contains("default-src 'self'"), csp);
        assertTrue(csp.contains("script-src 'self'"), csp);
        assertTrue(csp.contains("style-src 'self' 'unsafe-inline'"), csp);
        assertTrue(csp.contains("img-src 'self' data: blob:"), csp);
        assertTrue(csp.contains("connect-src 'self'"), csp);
        assertTrue(csp.contains("font-src 'self' data:"), csp);
        assertTrue(csp.contains("object-src 'none'"), csp);
        assertTrue(csp.contains("base-uri 'self'"), csp);
        assertTrue(csp.contains("form-action 'self'"), csp);
        assertTrue(csp.contains("frame-ancestors 'none'"), csp);
        String permissions = result.getResponse().getHeader("Permissions-Policy");
        assertTrue(permissions.contains("camera=()"), permissions);
        assertTrue(permissions.contains("microphone=()"), permissions);
        assertTrue(permissions.contains("geolocation=()"), permissions);
        assertTrue(permissions.contains("payment=()"), permissions);
        // HSTS 默认关：演示/本地 HTTP 不发，避免锁死浏览器
        assertNull(result.getResponse().getHeader("Strict-Transport-Security"));
    }

    @Test
    void securityHeadersPresentOnSpaResponse() throws Exception {
        mvc.perform(get("/").accept(MediaType.TEXT_HTML))
                .andExpect(forwardedUrl("/index.html"))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("X-Frame-Options", "DENY"))
                .andExpect(header().exists("Content-Security-Policy"));
    }

    @Test
    void hstsHeaderSentOnlyWhenEnabled() throws Exception {
        SecurityHeadersFilter filter = new SecurityHeadersFilter(true);
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(new MockHttpServletRequest(), response,
                (req, res) -> { });
        assertEquals("max-age=31536000; includeSubDomains",
                response.getHeader("Strict-Transport-Security"));
        assertEquals("nosniff", response.getHeader("X-Content-Type-Options"));
    }

    @Test
    void exceedingRegisterLimitReturns429AndCreatesNoUser() throws Exception {
        for (int i = 0; i < 3; i++) {
            mvc.perform(register("10.1.0.1", uniqueUser("reg-limit-")))
                    .andExpect(status().isOk());
        }
        String blockedUser = uniqueUser("reg-blocked-");
        MvcResult result = mvc.perform(register("10.1.0.1", blockedUser))
                .andExpect(status().isTooManyRequests())
                .andReturn();
        JsonNode body = mapper.readTree(result.getResponse().getContentAsString());
        assertEquals(429, body.path("code").asInt());
        assertTrue(body.path("message").asText().contains("注册太频繁了"),
                body.path("message").asText());
        assertTrue(userRepository.findByUsername(blockedUser).isEmpty(),
                "超限请求不得创建用户");
    }

    @Test
    void differentIpNotBlockedByAnotherIpRegisterLimit() throws Exception {
        for (int i = 0; i < 3; i++) {
            mvc.perform(register("10.1.0.2", uniqueUser("reg-iso-a-")))
                    .andExpect(status().isOk());
        }
        mvc.perform(register("10.1.0.2", uniqueUser("reg-iso-a-")))
                .andExpect(status().isTooManyRequests());
        mvc.perform(register("10.1.0.3", uniqueUser("reg-iso-b-")))
                .andExpect(status().isOk());
    }

    @Test
    void forgedForwardedForDoesNotBypassRegisterLimitByDefault() throws Exception {
        for (int i = 0; i < 3; i++) {
            mvc.perform(register("10.1.0.4", uniqueUser("reg-xff-")))
                    .andExpect(status().isOk());
        }
        mvc.perform(register("10.1.0.4", uniqueUser("reg-xff-"))
                        .header("X-Forwarded-For", "8.8.8.8"))
                .andExpect(status().isTooManyRequests());
    }
}
