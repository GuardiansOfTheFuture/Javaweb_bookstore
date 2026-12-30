package com.bookstore;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.bookstore.domain.LoginAttemptEntity;
import com.bookstore.repository.LoginAttemptRepository;
import com.bookstore.repository.UserRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Map;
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

/** 真实 H2 + MockMvc：登录限流落库、成功清零、锁定到期、防枚举口径与公开健康检查。 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
class LoginThrottleIntegrationTest {
    private static final String PASSWORD = "secret123";

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper mapper;
    @Autowired private Clock clock;
    @Autowired private LoginAttemptRepository attempts;
    @Autowired private UserRepository users;

    private String username;
    private String ghostUsername;

    @BeforeEach
    void registerDedicatedUser() throws Exception {
        username = "throttle-" + UUID.randomUUID().toString().substring(0, 8);
        mvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "username", username, "password", PASSWORD,
                                "phone", "010-11111111", "cellphone", "13900000000",
                                "email", "throttle@example.com", "address", "演示地址"))))
                .andExpect(status().isOk());
    }

    @AfterEach
    void cleanup() {
        attempts.deleteById(username);
        if (ghostUsername != null) {
            attempts.deleteById(ghostUsername);
        }
        users.findByUsername(username).ifPresent(users::delete);
    }

    private MvcResult login(String user, String password) throws Exception {
        return mvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("username", user, "password", password))))
                .andReturn();
    }

    private String message(MvcResult result) throws Exception {
        return mapper.readTree(result.getResponse().getContentAsString()).path("message").asText();
    }

    /** 连续失败 n 次，每次都必须是同一句人话。 */
    private void fail(int times) throws Exception {
        for (int i = 0; i < times; i++) {
            MvcResult result = login(username, "wrong-password");
            assertEquals(401, result.getResponse().getStatus());
            assertEquals("用户名或密码不正确", message(result));
        }
    }

    @Test
    void locksAfterThresholdAndRejectsCorrectPasswordWithWaitMinutes() throws Exception {
        fail(5);
        LoginAttemptEntity row = attempts.findById(username).orElseThrow();
        assertEquals(5, row.getFailureCount());
        assertNotNull(row.getLockedUntil());
        assertTrue(row.getLockedUntil().isAfter(LocalDateTime.now(clock)));
        assertNotNull(row.getLastFailedAt());

        MvcResult correct = login(username, PASSWORD);
        assertEquals(401, correct.getResponse().getStatus(), "锁定期内正确口令也拒绝");
        String msg = message(correct);
        assertTrue(msg.contains("锁定"), msg);
        assertTrue(msg.matches(".*约 \\d+ 分钟后再试.*"), msg);
        assertFalse(msg.contains("jdbc"));
    }

    @Test
    void successfulLoginClearsFailureCount() throws Exception {
        fail(4);
        assertEquals(4, attempts.findById(username).orElseThrow().getFailureCount());

        MvcResult ok = login(username, PASSWORD);
        assertEquals(200, ok.getResponse().getStatus());
        assertTrue(attempts.findById(username).isEmpty(), "成功登录清零失败计数");

        fail(4);
        LoginAttemptEntity row = attempts.findById(username).orElseThrow();
        assertEquals(4, row.getFailureCount(), "清零后重新从 1 计数，4 次仍未锁定");
        assertNull(row.getLockedUntil());
    }

    @Test
    void expiredLockAllowsNormalLoginWithoutWaiting() throws Exception {
        fail(5);
        LoginAttemptEntity row = attempts.findById(username).orElseThrow();
        row.setLockedUntil(LocalDateTime.now(clock).minusMinutes(1)); // 直接改库中锁定时间模拟到期
        attempts.save(row);

        MvcResult ok = login(username, PASSWORD);
        assertEquals(200, ok.getResponse().getStatus());
        assertTrue(attempts.findById(username).isEmpty());
    }

    @Test
    void nonExistentUsernameAndWrongPasswordShareTheSameMessage() throws Exception {
        ghostUsername = "ghost-" + UUID.randomUUID().toString().substring(0, 8);
        MvcResult missing = login(ghostUsername, "whatever");
        MvcResult wrong = login(username, "wrong-password");
        assertEquals(401, missing.getResponse().getStatus());
        assertEquals(401, wrong.getResponse().getStatus());
        assertEquals("用户名或密码不正确", message(missing));
        assertEquals(message(wrong), message(missing), "防用户名枚举：两种失败同一句人话");
        assertFalse(message(missing).contains("锁定"), "未被锁的用户名不出现锁定提示");
        assertTrue(attempts.findById(ghostUsername).isPresent(), "不存在的用户名也按用户名计数，口径一致");
    }

    @Test
    void staleAttemptRowsArePurgedOnNextFailureButLockedRowsSurvive() throws Exception {
        String stale = "stale-" + UUID.randomUUID().toString().substring(0, 8);
        String lockedStale = "locked-stale-" + UUID.randomUUID().toString().substring(0, 8);
        LocalDateTime now = LocalDateTime.now(clock);
        try {
            // 随机用户名试错留下的陈年行：上次失败 2 小时前、未锁定
            LoginAttemptEntity staleRow = new LoginAttemptEntity();
            staleRow.setUsername(stale);
            staleRow.setFailureCount(3);
            staleRow.setLastFailedAt(now.minusHours(2));
            staleRow.setCreatedAt(now.minusHours(2));
            staleRow.setUpdatedAt(now.minusHours(2));
            attempts.save(staleRow);
            // 上次失败同样陈年、但仍在锁定期内：绝不被清理误删
            LoginAttemptEntity lockedRow = new LoginAttemptEntity();
            lockedRow.setUsername(lockedStale);
            lockedRow.setFailureCount(5);
            lockedRow.setLockedUntil(now.plusMinutes(10));
            lockedRow.setLastFailedAt(now.minusHours(2));
            lockedRow.setCreatedAt(now.minusHours(2));
            lockedRow.setUpdatedAt(now.minusHours(2));
            attempts.save(lockedRow);

            fail(1); // 触发一次真实登录失败，机会式清理随之执行
            assertTrue(attempts.findById(stale).isEmpty(),
                    "出窗口且未锁定的陈年行被清理，随机用户名行不无限累积");
            assertTrue(attempts.findById(lockedStale).isPresent(),
                    "仍在锁定期内的行不被清理误删");
        } finally {
            attempts.deleteById(stale);
            attempts.deleteById(lockedStale);
        }
    }

    @Test
    void healthReturnsUpWithIsoTimeAndApplicationName() throws Exception {
        MvcResult result = mvc.perform(get("/api/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.status").value("UP"))
                .andExpect(jsonPath("$.data.application").value("bookstore-backend"))
                .andExpect(jsonPath("$.data.database").value("UP"))
                .andReturn();
        String time = mapper.readTree(result.getResponse().getContentAsString())
                .path("data").path("time").asText();
        assertDoesNotThrow(() -> Instant.parse(time), "当前时间为 ISO-8601 格式");
        assertFalse(message(result).contains("jdbc"), "不泄露连接串/账号");
    }
}
