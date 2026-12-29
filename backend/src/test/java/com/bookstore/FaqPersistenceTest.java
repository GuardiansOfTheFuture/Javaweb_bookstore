package com.bookstore;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.bookstore.repository.AuthSessionRepository;
import com.bookstore.repository.FaqRepository;
import com.bookstore.repository.UserRepository;
import com.bookstore.service.AiChatService;
import com.bookstore.service.KnowledgeSearchService;
import java.util.ArrayList;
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

/** Real H2 + MockMvc checks for DB-backed FAQs and admin FAQ management. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
class FaqPersistenceTest {
    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper mapper;
    @Autowired private FaqRepository faqRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private AuthSessionRepository sessionRepository;
    @Autowired private KnowledgeSearchService knowledgeSearchService;
    @Autowired private AiChatService aiChatService;

    private final List<String> createdFaqIds = new ArrayList<>();
    private final List<String> createdUserIds = new ArrayList<>();

    @AfterEach
    void tearDown() {
        createdFaqIds.forEach(id -> faqRepository.findById(id).ifPresent(faqRepository::delete));
        createdFaqIds.clear();
        sessionRepository.findAll().stream()
                .filter(s -> createdUserIds.contains(s.getUserId()))
                .forEach(sessionRepository::delete);
        createdUserIds.forEach(id -> userRepository.findById(id).ifPresent(userRepository::delete));
        createdUserIds.clear();
    }

    private JsonNode data(MvcResult result) throws Exception {
        return mapper.readTree(result.getResponse().getContentAsString()).path("data");
    }

    private String login(String username, String password) throws Exception {
        MvcResult res = mvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "username", username, "password", password))))
                .andExpect(status().isOk())
                .andReturn();
        return "Bearer " + data(res).path("token").asText();
    }

    private String registerNonAdmin() throws Exception {
        String username = "faq-user-" + UUID.randomUUID().toString().substring(0, 8);
        MvcResult res = mvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "username", username, "password", "secret123",
                                "phone", "010-33333333", "cellphone", "13900000002",
                                "email", "faq-user@example.com", "address", "演示地址 4 号"))))
                .andExpect(status().isOk())
                .andReturn();
        createdUserIds.add(data(res).path("user").path("id").asText());
        return "Bearer " + data(res).path("token").asText();
    }

    @Test
    void eightSeedFaqsAreSearchableFromDbAndKeepShippingReturnWording() {
        assertEquals(8, faqRepository.count(), "H2 demo seed has exactly 8 FAQ rows");
        assertTrue(faqRepository.findById("demo-faq-02").orElseThrow().getAnswer()
                .contains("本店暂未在知识库里维护固定运费标准"));
        assertTrue(faqRepository.findById("demo-faq-03").orElseThrow().getAnswer()
                .contains("本店暂未在知识库里维护固定的退换期限"));

        var kb = knowledgeSearchService.search("运费", 5);
        assertFalse(kb.faqs().isEmpty());
        assertTrue(kb.faqs().get(0).answer().contains("暂未在知识库里维护固定运费标准"));
        assertEquals("可以试读吗？怎么试读？", faqRepository.findById("demo-faq-08").orElseThrow().getQuestion());
        assertTrue(faqRepository.findById("demo-faq-08").orElseThrow().isEnabled());

        var chat = aiChatService.chat("可以退货或换货吗");
        assertEquals("retrieval-fallback", chat.mode());
        assertTrue(chat.faqs().stream().anyMatch(f -> f.question().contains("退货")));
        assertTrue(chat.answer().contains("暂未在知识库里维护固定的退换期限"));
    }

    @Test
    void adminCanCreateEditToggleDeleteAndKbAiSeeChangesImmediately() throws Exception {
        String admin = login("demo", "demo123456");
        String unique = "打印发票" + UUID.randomUUID().toString().substring(0, 6);
        String body = mapper.writeValueAsString(Map.of(
                "question", unique + "怎么开具？",
                "answer", "发票事宜请联系店主确认，本店暂未维护固定开票流程。",
                "keywords", unique + ",发票",
                "sortOrder", 10,
                "enabled", true));

        MvcResult created = mvc.perform(post("/api/admin/faqs")
                        .header("Authorization", admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.question").value(unique + "怎么开具？"))
                .andReturn();
        String id = data(created).path("id").asText();
        createdFaqIds.add(id);

        mvc.perform(get("/api/kb/search").param("q", unique))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.faqs.length()").value(1))
                .andExpect(jsonPath("$.data.faqs[0].question").value(unique + "怎么开具？"));
        mvc.perform(post("/api/ai/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("message", unique))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.answer")
                        .value(org.hamcrest.Matchers.containsString(unique + "怎么开具？")));

        // Disable: KB/AI no longer hit it, and empty result stays a human response (no 500).
        mvc.perform(patch("/api/admin/faqs/" + id + "/enabled")
                        .header("Authorization", admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"enabled\":false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.enabled").value(false));
        mvc.perform(get("/api/kb/search").param("q", unique))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.faqs.length()").value(0))
                .andExpect(jsonPath("$.data.message")
                        .value(org.hamcrest.Matchers.containsString("没有找到")));
        mvc.perform(post("/api/ai/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("message", unique))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.answer")
                        .value(org.hamcrest.Matchers.containsString("暂时没找到")))
                .andExpect(jsonPath("$.data.recommendations").isArray());

        // Re-enable and edit: updated answer is immediately visible.
        mvc.perform(patch("/api/admin/faqs/" + id + "/enabled")
                        .header("Authorization", admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"enabled\":true}"))
                .andExpect(status().isOk());
        mvc.perform(put("/api/admin/faqs/" + id)
                        .header("Authorization", admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "question", unique + "怎么开具？",
                                "answer", "已更新的回答：请联系店主确认开票事宜。",
                                "keywords", unique + ",发票",
                                "sortOrder", 10,
                                "enabled", true))))
                .andExpect(status().isOk());
        mvc.perform(get("/api/kb/search").param("q", unique))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.faqs[0].answer")
                        .value("已更新的回答：请联系店主确认开票事宜。"));

        mvc.perform(delete("/api/admin/faqs/" + id).header("Authorization", admin))
                .andExpect(status().isOk());
        assertTrue(faqRepository.findById(id).isEmpty());
        mvc.perform(get("/api/kb/search").param("q", unique))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.faqs.length()").value(0));
    }

    @Test
    void nonAdminIsForbiddenAndValidationReturnsHumanMessages() throws Exception {
        String admin = login("demo", "demo123456");
        String user = registerNonAdmin();
        String payload = "{\"question\":\"测试问题\",\"answer\":\"测试回答\",\"keywords\":\"测试\"}";

        mvc.perform(get("/api/admin/faqs")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/admin/faqs").header("Authorization", user))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/admin/faqs").header("Authorization", user)
                        .contentType(MediaType.APPLICATION_JSON).content(payload))
                .andExpect(status().isForbidden());
        mvc.perform(put("/api/admin/faqs/demo-faq-01").header("Authorization", user)
                        .contentType(MediaType.APPLICATION_JSON).content(payload))
                .andExpect(status().isForbidden());
        mvc.perform(patch("/api/admin/faqs/demo-faq-01/enabled").header("Authorization", user)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"enabled\":false}"))
                .andExpect(status().isForbidden());
        mvc.perform(delete("/api/admin/faqs/demo-faq-01").header("Authorization", user))
                .andExpect(status().isForbidden());
        assertEquals(8, faqRepository.count(), "non-admin writes did not change any row");

        mvc.perform(post("/api/admin/faqs").header("Authorization", admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"question\":\"\",\"answer\":\"回答\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("请输入常见问题的问题"));
        mvc.perform(post("/api/admin/faqs").header("Authorization", admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "question", "问".repeat(201), "answer", "回答"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("问题不能超过 200 个字"));
        mvc.perform(post("/api/admin/faqs").header("Authorization", admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"question\":\"问题\",\"answer\":\"  \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("请输入常见问题的回答"));
        mvc.perform(post("/api/admin/faqs").header("Authorization", admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "question", "问题", "answer", "答".repeat(2001)))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("回答不能超过 2000 个字"));
    }
}
