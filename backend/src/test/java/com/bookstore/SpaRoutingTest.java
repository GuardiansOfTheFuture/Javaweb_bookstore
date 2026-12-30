package com.bookstore;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.forwardedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

/** 单端口部署 SPA 回退：嵌套前端路由刷新/直达必须转发 index.html，不能 500；/api 不受影响。 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
class SpaRoutingTest {
    @Autowired private MockMvc mvc;

    @Test
    void nestedSpaRoutesForwardToIndex() throws Exception {
        for (String path : new String[] {
                "/books/demo-book-01", "/category/demo-cat-01", "/orders/demo-order-01",
                "/favorites", "/cart", "/notifications", "/admin", "/admin/marketing"}) {
            mvc.perform(get(path).accept(MediaType.TEXT_HTML))
                    .andExpect(status().isOk())
                    .andExpect(forwardedUrl("/index.html"));
        }
    }

    @Test
    void apiPathsAreNotSwallowedBySpaFallback() throws Exception {
        mvc.perform(get("/api/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("UP"));
    }
}
