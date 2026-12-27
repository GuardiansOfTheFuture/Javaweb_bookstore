package com.bookstore;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.bookstore.domain.UserEntity;
import com.bookstore.repository.AuthSessionRepository;
import com.bookstore.repository.UserRepository;
import com.bookstore.security.AuthService;
import com.bookstore.security.PasswordHasher;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

/** Real H2 + MockMvc checks for logged-in self-service profile editing and password change. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
@Transactional
class ProfileApiTest {
    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper mapper;
    @Autowired private UserRepository userRepository;
    @Autowired private AuthSessionRepository sessionRepository;

    private JsonNode data(MvcResult result) throws Exception {
        return mapper.readTree(result.getResponse().getContentAsString()).path("data");
    }

    private String login(String username, String password) throws Exception {
        MvcResult res = mvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("username", username, "password", password))))
                .andExpect(status().isOk())
                .andReturn();
        return "Bearer " + data(res).path("token").asText();
    }

    private String registerUser() throws Exception {
        String username = "profile-user-" + UUID.randomUUID().toString().substring(0, 8);
        MvcResult res = mvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "username", username, "password", "secret123",
                                "phone", "010-44444444", "cellphone", "13900000004",
                                "email", "profile-user@example.com", "address", "演示地址 5 号"))))
                .andExpect(status().isOk())
                .andReturn();
        return "Bearer " + data(res).path("token").asText();
    }

    private String profileBody() throws Exception {
        return mapper.writeValueAsString(Map.of(
                "phone", "010-99999999", "cellphone", "13900000009",
                "email", "mine@example.com", "address", "新地址 9 号"));
    }

    @Test
    void profileEndpointsRequireLogin() throws Exception {
        mvc.perform(get("/api/profile"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("请先登录后再操作"));
        mvc.perform(put("/api/profile")
                        .contentType(MediaType.APPLICATION_JSON).content(profileBody()))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/profile/password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"currentPassword\":\"demo123456\",\"newPassword\":\"newsecret\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void userCanOnlyUpdateOwnProfileEvenWithForgedUserIdInBody() throws Exception {
        MvcResult registered = mvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "username", "profile-owner-" + UUID.randomUUID().toString().substring(0, 8),
                                "password", "secret123", "phone", "010-55555555",
                                "cellphone", "13900000005", "email", "owner@example.com",
                                "address", "演示地址 6 号"))))
                .andExpect(status().isOk())
                .andReturn();
        String ownId = data(registered).path("user").path("id").asText();
        String ownUsername = data(registered).path("user").path("username").asText();
        String auth = "Bearer " + data(registered).path("token").asText();
        String demoEmailBefore = userRepository.findById("demo-user-01").orElseThrow().getEmail();

        // Forged fields must be ignored: no userId, no username, no admin escalation.
        String forged = mapper.writeValueAsString(Map.of(
                "phone", "010-99999999", "cellphone", "13900000009",
                "email", "mine@example.com", "address", "新地址 9 号",
                "userId", "demo-user-01", "username", "hacked", "admin", true));

        mvc.perform(put("/api/profile")
                        .header("Authorization", auth)
                        .contentType(MediaType.APPLICATION_JSON).content(forged))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(ownId))
                .andExpect(jsonPath("$.data.username").value(ownUsername))
                .andExpect(jsonPath("$.data.phone").value("010-99999999"))
                .andExpect(jsonPath("$.data.cellphone").value("13900000009"))
                .andExpect(jsonPath("$.data.email").value("mine@example.com"))
                .andExpect(jsonPath("$.data.address").value("新地址 9 号"))
                .andExpect(jsonPath("$.data.admin").value(false));

        mvc.perform(get("/api/profile").header("Authorization", auth))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(ownId))
                .andExpect(jsonPath("$.data.email").value("mine@example.com"));

        UserEntity owner = userRepository.findById(ownId).orElseThrow();
        assertEquals(ownUsername, owner.getUsername(), "username stays immutable");
        assertEquals("mine@example.com", owner.getEmail());
        UserEntity demo = userRepository.findById("demo-user-01").orElseThrow();
        assertEquals(demoEmailBefore, demo.getEmail(), "another user's row is untouched");
        assertEquals("demo", demo.getUsername());

        // Validation errors stay human-readable.
        mvc.perform(put("/api/profile").header("Authorization", auth)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "phone", "010-99999999", "cellphone", "13900000009",
                                "email", "not-an-email", "address", "新地址 9 号"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("邮箱格式不正确，请检查后重试"));
        mvc.perform(put("/api/profile").header("Authorization", auth)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "phone", "010-99999999", "cellphone", "13900000009",
                                "email", "mine@example.com", "address", "  "))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("请输入收货地址"));
        assertEquals("mine@example.com", userRepository.findById(ownId).orElseThrow().getEmail(),
                "rejected updates changed nothing");
    }

    @Test
    void wrongCurrentPasswordAndShortNewPasswordAreRejected() throws Exception {
        String auth = login("demo", "demo123456");
        String other = login("demo", "demo123456");

        mvc.perform(post("/api/profile/password").header("Authorization", auth)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"currentPassword\":\"wrong-pass\",\"newPassword\":\"newsecret\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("当前密码不正确，请重新输入"));
        mvc.perform(post("/api/profile/password").header("Authorization", auth)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"currentPassword\":\"demo123456\",\"newPassword\":\"123\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("新密码长度需为 6-100 个字符"));
        mvc.perform(post("/api/profile/password").header("Authorization", auth)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"currentPassword\":\"demo123456\",\"newPassword\":\"demo123456\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("新密码不能和当前密码相同，换一个试试"));

        UserEntity demo = userRepository.findById("demo-user-01").orElseThrow();
        assertTrue(PasswordHasher.verify("demo123456", demo.getPassword()), "password unchanged");
        assertNotNull(login("demo", "demo123456"), "demo account still logs in with the old password");
        mvc.perform(get("/api/auth/me").header("Authorization", auth)).andExpect(status().isOk());
        mvc.perform(get("/api/auth/me").header("Authorization", other)).andExpect(status().isOk());
    }

    @Test
    void changePasswordKeepsCurrentSessionInvalidatesOthersAndOldPasswordFails() throws Exception {
        String current = login("demo", "demo123456");
        String otherDevice = login("demo", "demo123456");
        String unrelatedUser = registerUser();
        String newPassword = "DemoNew#2026";

        MvcResult changed = mvc.perform(post("/api/profile/password")
                        .header("Authorization", current)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "currentPassword", "demo123456", "newPassword", newPassword))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("密码修改成功，其他设备的登录已失效，当前设备保持登录"))
                .andReturn();
        assertFalse(changed.getResponse().getContentAsString().contains(newPassword),
                "response never echoes the new password");
        assertFalse(changed.getResponse().getContentAsString().contains("token"),
                "response never returns a token");

        // Current session survives; every other session of the same user is gone.
        mvc.perform(get("/api/auth/me").header("Authorization", current))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.username").value("demo"));
        mvc.perform(get("/api/auth/me").header("Authorization", otherDevice))
                .andExpect(status().isUnauthorized());
        assertTrue(sessionRepository.findByTokenHash(
                AuthService.hashToken(otherDevice.substring(7))).isEmpty());
        assertTrue(sessionRepository.findByTokenHash(
                AuthService.hashToken(current.substring(7))).isPresent());
        // Sessions of other users are untouched.
        mvc.perform(get("/api/auth/me").header("Authorization", unrelatedUser))
                .andExpect(status().isOk());

        // Old password no longer works; the new one does (demo account included).
        mvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "username", "demo", "password", "demo123456"))))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("用户名或密码不正确"));
        assertNotNull(login("demo", newPassword), "demo logs in with the new password");

        UserEntity demo = userRepository.findById("demo-user-01").orElseThrow();
        assertFalse(PasswordHasher.isLegacy(demo.getPassword()), "still PBKDF2, never plaintext");
        assertTrue(PasswordHasher.verify(newPassword, demo.getPassword()));
        assertFalse(demo.getPassword().contains(newPassword));
        assertEquals("demo", demo.getUsername(), "profile edit / password change never alters username");
    }
}
