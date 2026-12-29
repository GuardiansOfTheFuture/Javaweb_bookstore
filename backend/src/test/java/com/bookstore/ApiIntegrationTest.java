package com.bookstore;

import static org.hamcrest.Matchers.greaterThan;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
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
import org.springframework.transaction.annotation.Transactional;

/** End-to-end API flow against H2 loaded with the exact demo-seed dataset. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
@Transactional
class ApiIntegrationTest {
    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper mapper;

    private JsonNode data(MvcResult result) throws Exception {
        return mapper.readTree(result.getResponse().getContentAsString()).path("data");
    }

    private String login(String username, String password) throws Exception {
        MvcResult res = mvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(java.util.Map.of(
                                "username", username, "password", password))))
                .andExpect(status().isOk())
                .andReturn();
        return "Bearer " + data(res).path("token").asText();
    }

    @Test
    void browseDetailCartLoginOrderAndAiChat() throws Exception {
        mvc.perform(get("/api/categories"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(4));

        mvc.perform(get("/api/books").param("page", "1").param("size", "9"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items.length()").value(9))
                .andExpect(jsonPath("$.data.totalElements").value(12));

        mvc.perform(get("/api/books").param("q", "算法导论"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items.length()").value(1));

        mvc.perform(get("/api/books/demo-book-01"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.price").value(89.0))
                .andExpect(jsonPath("$.data.stock").value(12));
        mvc.perform(get("/api/books/demo-book-06"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.stock").value(0));
        mvc.perform(get("/api/books/demo-book-10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.stock").value(org.hamcrest.Matchers.nullValue()));

        MvcResult cartRes = mvc.perform(post("/api/cart/items")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"bookId\":\"demo-book-01\",\"quantity\":2}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalPrice").value(178.0))
                .andReturn();
        String cartToken = data(cartRes).path("cartToken").asText();

        mvc.perform(get("/api/cart").header("X-Cart-Token", cartToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalQuantity").value(2));

        String auth = login("demo", "demo123456");
        MvcResult orderRes = mvc.perform(post("/api/orders")
                        .header("Authorization", auth)
                        .header("X-Cart-Token", cartToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.state").value(false))
                .andExpect(jsonPath("$.data.stateLabel").value("待发货"))
                .andExpect(jsonPath("$.data.price").value(178.0))
                .andReturn();
        String orderId = data(orderRes).path("id").asText();

        mvc.perform(get("/api/orders").header("Authorization", auth))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(3))
                .andExpect(jsonPath("$.data.items.length()").value(3));

        mvc.perform(get("/api/orders/" + orderId).header("Authorization", auth))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items.length()").value(1))
                .andExpect(jsonPath("$.data.items[0].subtotal").value(178.0));

        mvc.perform(get("/api/kb/search").param("q", "运费"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.faqs.length()", greaterThan(0)));

        mvc.perform(get("/api/kb/search").param("q", "不存在的书xyz"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.books.length()").value(0))
                .andExpect(jsonPath("$.data.faqs.length()").value(0))
                .andExpect(jsonPath("$.data.message").value(org.hamcrest.Matchers.containsString("没有找到")));

        mvc.perform(post("/api/ai/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\":\"计算机 推荐\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.mode").value("retrieval-fallback"))
                .andExpect(jsonPath("$.data.books.length()", greaterThan(0)))
                .andExpect(jsonPath("$.data.answer").value(org.hamcrest.Matchers.containsString("库存 12")));

        // AI 兜底回答必须区分三种真实库存状态：有库存报数字、0 报缺货、null 报未知。
        mvc.perform(post("/api/ai/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\":\"三体\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.books[0].stock").value(0))
                .andExpect(jsonPath("$.data.answer").value(org.hamcrest.Matchers.containsString("缺货")));
        mvc.perform(post("/api/ai/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\":\"穷查理宝典\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.books[0].stock").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.data.answer").value(org.hamcrest.Matchers.containsString("库存未知")));

        mvc.perform(get("/api/kb/search").param("q", "库存"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.faqs[0].answer").value(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("还没有维护库存"))));
    }

    @Test
    void enforcesAuthAndAdminBoundaries() throws Exception {
        mvc.perform(post("/api/orders").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/orders")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/admin/orders")).andExpect(status().isUnauthorized());

        String adminAuth = login("demo", "demo123456");
        mvc.perform(get("/api/admin/orders").header("Authorization", adminAuth))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items.length()").value(2))
                .andExpect(jsonPath("$.data.totalElements").value(2))
                .andExpect(jsonPath("$.data.page").value(1))
                .andExpect(jsonPath("$.data.size").value(10));

        mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"newbie\",\"password\":\"secret123\","
                                + "\"phone\":\"010-11111111\",\"cellphone\":\"13900000000\","
                                + "\"email\":\"newbie@example.com\",\"address\":\"演示地址 2 号\"}"))
                .andExpect(status().isOk());
        String userAuth = login("newbie", "secret123");

        mvc.perform(get("/api/admin/orders").header("Authorization", userAuth))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/orders/demo-order-01").header("Authorization", userAuth))
                .andExpect(status().isForbidden());

        mvc.perform(get("/api/kb/search").param("q", "   "))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400));
    }
}
