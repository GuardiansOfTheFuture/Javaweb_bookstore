package com.bookstore;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.bookstore.common.ApiResponse;
import com.bookstore.common.GlobalExceptionHandler;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

/**
 * HTTP 异常语义：框架层客户端错误（未知路径 404 / 方法不允许 405 /
 * 上传超限 413 / 内容格式不支持 415 / 响应格式不支持 406）必须返回
 * 对应 4xx + 统一 ApiResponse 人话结构，不能落入 500 兜底误报服务故障。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
class HttpErrorSemanticsTest {
    @Autowired private MockMvc mvc;

    private final ObjectMapper mapper = new ObjectMapper();

    private JsonNode body(MvcResult result) throws Exception {
        return mapper.readTree(result.getResponse().getContentAsString());
    }

    @Test
    void unknownApiPathReturns404Envelope() throws Exception {
        MvcResult result = mvc.perform(get("/api/no-such-endpoint-xyz"))
                .andExpect(status().isNotFound())
                .andReturn();
        JsonNode json = body(result);
        assertEquals(404, json.get("code").asInt(), "code 应与 HTTP 状态一致");
        assertTrue(json.get("message").asText().contains("接口不存在"),
                "应为人话提示: " + json.get("message").asText());
    }

    @Test
    void wrongMethodReturns405WithAllowHeader() throws Exception {
        MvcResult result = mvc.perform(delete("/api/books"))
                .andExpect(status().isMethodNotAllowed())
                .andReturn();
        String allow = result.getResponse().getHeader("Allow");
        assertTrue(allow != null && allow.contains("GET"),
                "405 必须带 Allow 头列出支持的方法，实际: " + allow);
        JsonNode json = body(result);
        assertEquals(405, json.get("code").asInt());
        assertTrue(json.get("message").asText().contains("方法不允许"));
    }

    @Test
    void plainTextToJsonEndpointReturns415() throws Exception {
        MvcResult result = mvc.perform(post("/api/auth/login")
                        .contentType(MediaType.TEXT_PLAIN)
                        .content("username=demo"))
                .andExpect(status().isUnsupportedMediaType())
                .andReturn();
        JsonNode json = body(result);
        assertEquals(415, json.get("code").asInt());
        assertTrue(json.get("message").asText().contains("格式不支持"));
    }

    /**
     * MockMvc 不走 Tomcat 的 multipart 解析、无法真实触发超限，
     * 故 413 直调 handler 断言状态与文案（真实超限真跑在部署验收时
     * 用 curl 大文件验证，见维护日志）。
     */
    @Test
    void uploadTooLargeReturns413Envelope() {
        ResponseEntity<ApiResponse<Void>> response =
                new GlobalExceptionHandler().handleUploadTooLarge(
                        new MaxUploadSizeExceededException(5L * 1024 * 1024));
        assertEquals(413, response.getStatusCode().value());
        assertEquals(413, response.getBody().code());
        assertTrue(response.getBody().message().contains("5MB"),
                "文案应写明单文件上限: " + response.getBody().message());
    }

    @Test
    void notAcceptableReturns406Envelope() {
        ResponseEntity<ApiResponse<Void>> response =
                new GlobalExceptionHandler().handleNotAcceptable(
                        new HttpMediaTypeNotAcceptableException("no acceptable representation"));
        assertEquals(406, response.getStatusCode().value());
        assertEquals(406, response.getBody().code());
    }
}
