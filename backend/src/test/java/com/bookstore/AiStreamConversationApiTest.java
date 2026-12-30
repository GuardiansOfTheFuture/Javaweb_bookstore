package com.bookstore;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.bookstore.domain.AiConversationEntity;
import com.bookstore.repository.AiConversationRepository;
import com.bookstore.repository.AiMessageRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/** 大对话 SSE 流式输出、会话持久化与匿名访客归属隔离（真实 H2 + MockMvc）。 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
class AiStreamConversationApiTest {
    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper mapper;
    @Autowired private AiConversationRepository conversationRepository;
    @Autowired private AiMessageRepository messageRepository;

    private String guestId;
    private String otherGuestId;

    @AfterEach
    void tearDown() {
        for (String guest : new String[]{guestId, otherGuestId}) {
            if (guest == null) continue;
            for (AiConversationEntity c : conversationRepository
                    .findByOwnerKeyOrderByUpdatedAtDesc("guest:" + guest, PageRequest.of(0, 50))) {
                messageRepository.deleteByConversationId(c.getId());
                conversationRepository.delete(c);
            }
        }
    }

    private String body(Object value) throws Exception {
        return mapper.writeValueAsString(value);
    }

    private JsonNode data(MvcResult result) throws Exception {
        return mapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8)).path("data");
    }

    @Test
    void streamEmitsSseEventsPersistsConversationAndIsolatesOwners() throws Exception {
        guestId = "ai-guest-test-" + UUID.randomUUID().toString().substring(0, 8);
        otherGuestId = "ai-guest-other-" + UUID.randomUUID().toString().substring(0, 8);
        String message = "人工智能 推荐";

        MvcResult streaming = mvc.perform(post("/api/ai/chat/stream")
                        .contentType(MediaType.APPLICATION_JSON)
                        .characterEncoding(StandardCharsets.UTF_8)
                        .accept(MediaType.TEXT_EVENT_STREAM)
                        .content(body(Map.of("message", message, "guestId", guestId))))
                .andExpect(request().asyncStarted())
                .andReturn();
        streaming.getAsyncResult(20_000);
        MvcResult completed = mvc.perform(asyncDispatch(streaming))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("event:meta")))
                .andExpect(content().string(containsString("event:delta")))
                .andExpect(content().string(containsString("event:done")))
                .andExpect(content().string(containsString("\"mode\":\"retrieval-fallback\"")))
                .andExpect(content().string(containsString("\"answer\"")))
                .andReturn();
        String sse = completed.getResponse().getContentAsString(StandardCharsets.UTF_8);
        long deltaCount = sse.lines().filter(line -> line.equals("event:delta")).count();
        assertTrue(deltaCount > 3, "回答应被切成多个 delta 分块流式输出");

        MvcResult list = mvc.perform(get("/api/ai/conversations").param("guestId", guestId))
                .andExpect(status().isOk()).andReturn();
        JsonNode conversations = data(list);
        assertEquals(1, conversations.size());
        String conversationId = conversations.get(0).path("id").asText();
        assertEquals(message, conversations.get(0).path("title").asText());

        MvcResult detail = mvc.perform(get("/api/ai/conversations/" + conversationId)
                        .param("guestId", guestId))
                .andExpect(status().isOk()).andReturn();
        JsonNode messages = data(detail).path("messages");
        assertEquals(2, messages.size());
        assertEquals("user", messages.get(0).path("role").asText());
        assertEquals(message, messages.get(0).path("content").asText());
        assertEquals("assistant", messages.get(1).path("role").asText());
        assertTrue(messages.get(1).path("content").asText().length() > 20);
        assertTrue(messages.get(1).path("meta").path("books").size() >= 1,
                "助手消息应持久化来源书目元数据");

        // 另一个访客不能读取/删除
        mvc.perform(get("/api/ai/conversations/" + conversationId).param("guestId", otherGuestId))
                .andExpect(status().isNotFound());
        mvc.perform(delete("/api/ai/conversations/" + conversationId).param("guestId", otherGuestId))
                .andExpect(status().isNotFound());

        mvc.perform(delete("/api/ai/conversations/" + conversationId).param("guestId", guestId))
                .andExpect(status().isOk());
        mvc.perform(get("/api/ai/conversations/" + conversationId).param("guestId", guestId))
                .andExpect(status().isNotFound());
        // 删除后列表为空
        mvc.perform(get("/api/ai/conversations").param("guestId", guestId))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("\"data\":[]")));
    }
}
