package com.bookstore;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.bookstore.repository.AuthSessionRepository;
import com.bookstore.repository.UserRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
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

/** JWT 登录、刷新令牌一次性轮换、退出/篡改撤销的端到端验证（真实 H2 + MockMvc）。 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
class JwtAuthFlowApiTest {
    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper mapper;
    @Autowired private UserRepository userRepository;
    @Autowired private AuthSessionRepository sessionRepository;

    private final List<String> createdUserIds = new ArrayList<>();

    @AfterEach
    void tearDown() {
        for (String userId : createdUserIds) {
            sessionRepository.deleteAll(sessionRepository.findByUserId(userId));
            userRepository.findById(userId).ifPresent(userRepository::delete);
        }
        createdUserIds.clear();
    }

    private JsonNode data(MvcResult result) throws Exception {
        return mapper.readTree(result.getResponse().getContentAsString()).path("data");
    }

    private JsonNode decodePayload(String jwt) throws Exception {
        String[] parts = jwt.split("\\.");
        byte[] decoded = Base64.getUrlDecoder().decode(parts[1]);
        return mapper.readTree(new String(decoded, StandardCharsets.UTF_8));
    }

    private String body(Object value) throws Exception {
        return mapper.writeValueAsString(value);
    }

    @Test
    void jwtLoginRefreshRotationTamperAndLogoutFlow() throws Exception {
        String username = "jwt-user-" + UUID.randomUUID().toString().substring(0, 8);
        MvcResult registered = mvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(Map.of(
                                "username", username, "password", "secret123",
                                "phone", "010-77777777", "cellphone", "13900000011",
                                "email", "jwt-user@example.com", "address", "测试地址 11 号"))))
                .andExpect(status().isOk()).andReturn();
        JsonNode reg = data(registered);
        String userId = reg.path("user").path("id").asText();
        createdUserIds.add(userId);
        String access = reg.path("token").asText();
        String refresh = reg.path("refreshToken").asText();

        assertEquals(3, access.split("\\.").length, "访问令牌必须是三段式 JWT");
        assertTrue(refresh.length() >= 32);
        assertEquals("Bearer", reg.path("tokenType").asText());
        assertTrue(reg.path("expiresIn").asLong() > 0);
        String[] header = access.split("\\.");
        JsonNode h = mapper.readTree(new String(Base64.getUrlDecoder().decode(header[0]), StandardCharsets.UTF_8));
        assertEquals("HS256", h.path("alg").asText());
        JsonNode payload = decodePayload(access);
        assertEquals(userId, payload.path("sub").asText());
        assertEquals(username, payload.path("username").asText());
        assertFalse(payload.path("jti").asText().isBlank());
        assertTrue(payload.path("exp").asLong() > payload.path("iat").asLong());

        mvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + access))
                .andExpect(status().isOk());
        // 签名被篡改的 JWT 必须 401
        String tampered = access.substring(0, access.length() - 1)
                + (access.endsWith("A") ? "B" : "A");
        mvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + tampered))
                .andExpect(status().isUnauthorized());

        MvcResult refreshed = mvc.perform(post("/api/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(Map.of("refreshToken", refresh))))
                .andExpect(status().isOk()).andReturn();
        JsonNode ref = data(refreshed);
        String nextAccess = ref.path("token").asText();
        String nextRefresh = ref.path("refreshToken").asText();
        assertNotEquals(access, nextAccess, "刷新必须轮换访问令牌");
        assertNotEquals(refresh, nextRefresh, "刷新令牌只能使用一次");
        assertEquals(userId, decodePayload(nextAccess).path("sub").asText());

        // 旧访问令牌因 token_hash 已轮换立即失效；旧刷新令牌也不可重放
        mvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + access))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/auth/refresh").contentType(MediaType.APPLICATION_JSON)
                        .content(body(Map.of("refreshToken", refresh))))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + nextAccess))
                .andExpect(status().isOk());

        mvc.perform(post("/api/auth/logout").header("Authorization", "Bearer " + nextAccess))
                .andExpect(status().isOk());
        mvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + nextAccess))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/auth/refresh").contentType(MediaType.APPLICATION_JSON)
                        .content(body(Map.of("refreshToken", nextRefresh))))
                .andExpect(status().isUnauthorized());
    }
}
