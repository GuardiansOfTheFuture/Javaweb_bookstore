package com.bookstore;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/** 演示封面打包在 classpath:/covers/，/api/images 不依赖启动目录即可返回真实 JPEG。 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
class ImageApiTest {
    @Autowired private MockMvc mvc;

    @Test
    void bundledDemoCoversServedAsJpeg() throws Exception {
        for (int i = 1; i <= 12; i++) {
            String name = String.format("demo-book-%02d.jpg", i);
            MvcResult res = mvc.perform(get("/api/images/" + name))
                    .andExpect(status().isOk())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.IMAGE_JPEG))
                    .andReturn();
            byte[] body = res.getResponse().getContentAsByteArray();
            assertTrue(body.length > 10_000, name + " 应为真实封面图而非占位");
            assertEquals((byte) 0xFF, body[0], name + " JPEG magic");
            assertEquals((byte) 0xD8, body[1], name + " JPEG magic");
        }
    }

    @Test
    void missingOrTraversalImage404() throws Exception {
        mvc.perform(get("/api/images/no-such-cover-xyz.jpg")).andExpect(status().isNotFound());
        mvc.perform(get("/api/images/..%2Fapplication.yml")).andExpect(status().isNotFound());
    }
}
