package com.bookstore;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.bookstore.domain.BookEntity;
import com.bookstore.domain.SeckillActivityEntity;
import com.bookstore.domain.SeckillRequestEntity;
import com.bookstore.repository.AuthSessionRepository;
import com.bookstore.repository.BookRepository;
import com.bookstore.repository.CategoryRepository;
import com.bookstore.repository.OrderItemRepository;
import com.bookstore.repository.OrderRepository;
import com.bookstore.repository.SeckillActivityRepository;
import com.bookstore.repository.SeckillRequestRepository;
import com.bookstore.repository.UserNotificationRepository;
import com.bookstore.repository.UserRepository;
import com.bookstore.service.ContentCache;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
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

/**
 * 秒杀端到端（H2 本地模式：数据库行锁 + 条件扣减 + 进程内队列异步落单）。
 * 覆盖：创建活动预占图书库存、公开列表实时库存、排队→成功、requestId 幂等重放、
 * 每人限购、库存售罄、异步订单为秒杀价且来源为 SECKILL。
 * Redis Lua 预扣与 RabbitMQ 通道由配置/基础设施测试/联调覆盖，此测试保证同一套业务编排契约。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
class SeckillApiTest {
    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper mapper;
    @Autowired private BookRepository bookRepository;
    @Autowired private CategoryRepository categoryRepository;
    @Autowired private SeckillActivityRepository activityRepository;
    @Autowired private SeckillRequestRepository requestRepository;
    @Autowired private OrderRepository orderRepository;
    @Autowired private OrderItemRepository orderItemRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private AuthSessionRepository sessionRepository;
    @Autowired private UserNotificationRepository notificationRepository;
    @Autowired private ContentCache contentCache;

    private final List<String> createdUserIds = new ArrayList<>();
    private final List<String> createdActivityIds = new ArrayList<>();
    private final List<String> createdBookIds = new ArrayList<>();

    @AfterEach
    void tearDown() {
        contentCache.evict("seckill:activities");
        for (String userId : createdUserIds) {
            notificationRepository.findAll().stream()
                    .filter(n -> userId.equals(n.getUserId())).forEach(notificationRepository::delete);
            orderRepository.findAll().stream()
                    .filter(o -> userId.equals(o.getUserId()))
                    .forEach(o -> {
                        orderItemRepository.findByOrderIdOrderById(o.getId()).forEach(orderItemRepository::delete);
                        orderRepository.delete(o);
                    });
        }
        List<SeckillRequestEntity> requests = new ArrayList<>();
        for (SeckillRequestEntity request : requestRepository.findAll()) {
            if (createdActivityIds.contains(request.getActivityId())
                    && !requests.contains(request)) {
                requests.add(request);
            }
        }
        requestRepository.deleteAll(requests);
        for (String activityId : createdActivityIds) {
            activityRepository.findById(activityId).ifPresent(activityRepository::delete);
        }
        createdActivityIds.clear();
        for (String bookId : createdBookIds) {
            bookRepository.findById(bookId).ifPresent(bookRepository::delete);
        }
        createdBookIds.clear();
        for (String userId : createdUserIds) {
            sessionRepository.deleteAll(sessionRepository.findByUserId(userId));
            userRepository.findById(userId).ifPresent(userRepository::delete);
        }
        createdUserIds.clear();
    }

    private String body(Object value) throws Exception {
        return mapper.writeValueAsString(value);
    }

    private JsonNode data(MvcResult result) throws Exception {
        return mapper.readTree(result.getResponse().getContentAsString()).path("data");
    }

    private String adminLogin() throws Exception {
        MvcResult res = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(body(Map.of("username", "demo", "password", "demo123456"))))
                .andExpect(status().isOk()).andReturn();
        return "Bearer " + data(res).path("token").asText();
    }

    private String registerUser() throws Exception {
        String username = "seckill-user-" + UUID.randomUUID().toString().substring(0, 8);
        MvcResult res = mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content(body(Map.of(
                                "username", username, "password", "secret123",
                                "phone", "010-88888888", "cellphone", "13900000012",
                                "email", "seckill-user@example.com", "address", "测试地址 12 号"))))
                .andExpect(status().isOk()).andReturn();
        String userId = data(res).path("user").path("id").asText();
        createdUserIds.add(userId);
        return "Bearer " + data(res).path("token").asText();
    }

    private BookEntity createBook() {
        BookEntity book = new BookEntity();
        book.setId("seckill-book-" + UUID.randomUUID().toString().substring(0, 8));
        book.setName("秒杀测试书" + UUID.randomUUID().toString().substring(0, 6));
        book.setAuthor("测试作者");
        book.setPrice(50.0);
        book.setStock(5);
        book.setCategory(categoryRepository.findById("demo-cat-tech").orElseThrow());
        bookRepository.save(book);
        createdBookIds.add(book.getId());
        return book;
    }

    private JsonNode purchase(String auth, String activityId, String requestId) throws Exception {
        MvcResult res = mvc.perform(post("/api/seckill/activities/" + activityId + "/purchase")
                        .header("Authorization", auth).contentType(MediaType.APPLICATION_JSON)
                        .content(body(Map.of("requestId", requestId, "quantity", 1))))
                .andReturn();
        if (res.getResponse().getStatus() == 200) {
            return data(res);
        }
        return mapper.readTree(res.getResponse().getContentAsString());
    }

    private JsonNode awaitStatus(String auth, String requestId) throws Exception {
        // CI run 146/147 实证：慢 runner 上单消费线程落单超过 8 秒，状态停在 QUEUED 被误判失败。
        // 异步落单契约只保证最终一致、不保证 8 秒内完成，等待窗放宽到 30 秒；
        // 轮询间隔 60ms→150ms，减少 MockMvc 轮询与 worker 同 JVM 抢 CPU。
        long deadline = System.currentTimeMillis() + 30_000;
        JsonNode last = null;
        while (System.currentTimeMillis() < deadline) {
            MvcResult res = mvc.perform(get("/api/seckill/requests/" + requestId)
                            .header("Authorization", auth))
                    .andExpect(status().isOk()).andReturn();
            last = data(res);
            if (!"QUEUED".equals(last.path("status").asText())) {
                return last;
            }
            Thread.sleep(150);
        }
        return last;
    }

    @Test
    void seckillReservesStockAsyncOrderIdempotencyLimitAndSellout() throws Exception {
        BookEntity book = createBook();
        String admin = adminLogin();
        String userA = registerUser();
        String userB = registerUser();
        String userC = registerUser();
        LocalDateTime now = LocalDateTime.now(ZoneId.of("Asia/Shanghai")).withNano(0);

        MvcResult created = mvc.perform(post("/api/admin/seckill/activities")
                        .header("Authorization", admin).contentType(MediaType.APPLICATION_JSON)
                        .content(body(Map.of(
                                "bookId", book.getId(), "title", "测试限时秒杀", "description", "少量库存",
                                "seckillPrice", 19.9, "totalStock", 2, "perUserLimit", 1,
                                "startsAt", now.minusMinutes(1).toString(),
                                "endsAt", now.plusHours(2).toString()))))
                .andExpect(status().isOk()).andReturn();
        JsonNode activity = data(created);
        String activityId = activity.path("id").asText();
        createdActivityIds.add(activityId);
        assertEquals("ONGOING", activity.path("status").asText());
        assertEquals(2, activity.path("stockLeft").asInt());
        assertEquals(3, bookRepository.findById(book.getId()).orElseThrow().getStock(),
                "创建活动时应从图书可售库存一次性预占 2 本");

        MvcResult publicList = mvc.perform(get("/api/seckill/activities"))
                .andExpect(status().isOk()).andReturn();
        JsonNode listData = data(publicList);
        assertTrue(listData.path("channel").asText().startsWith("db+"), "H2 演示配置应走数据库 + 本地队列通道");
        boolean listed = false;
        for (JsonNode item : listData.path("items")) {
            if (activityId.equals(item.path("id").asText())) {
                listed = true;
                assertEquals(2, item.path("stockLeft").asInt());
                assertEquals("ONGOING", item.path("status").asText());
            }
        }
        assertTrue(listed);

        String requestA = UUID.randomUUID().toString();
        JsonNode accepted = purchase(userA, activityId, requestA);
        assertEquals("QUEUED", accepted.path("status").asText());
        JsonNode statusA = awaitStatus(userA, requestA);
        assertEquals("SUCCESS", statusA.path("status").asText(), () -> "秒杀请求未成功：" + statusA);
        String orderId = statusA.path("orderId").asText();
        assertNotNull(orderId);
        assertTrue(!orderId.isBlank());

        MvcResult orderDetail = mvc.perform(get("/api/orders/" + orderId).header("Authorization", userA))
                .andExpect(status().isOk()).andReturn();
        JsonNode order = data(orderDetail);
        assertEquals(19.9, order.path("price").asDouble(), 0.0001);
        assertEquals("SECKILL", order.path("source").asText());
        assertEquals(requestA, order.path("seckillRequestId").asText());
        assertEquals(1, order.path("items").size());
        assertEquals(1, order.path("items").get(0).path("quantity").asInt());

        // 同 requestId 重放：返回同一订单，不会生成第二单
        JsonNode replay = purchase(userA, activityId, requestA);
        assertEquals("SUCCESS", replay.path("status").asText());
        assertEquals(orderId, replay.path("orderId").asText());

        // 另一个 requestId：触发每人限购 1 本
        JsonNode overLimit = purchase(userA, activityId, UUID.randomUUID().toString());
        assertTrue(overLimit.path("code").asInt() != 0);
        assertTrue(overLimit.path("message").asText().contains("限购"));

        JsonNode acceptedB = purchase(userB, activityId, UUID.randomUUID().toString());
        assertEquals("QUEUED", acceptedB.path("status").asText());
        JsonNode statusB = awaitStatus(userB, acceptedB.path("requestId").asText());
        assertEquals("SUCCESS", statusB.path("status").asText(), () -> "秒杀请求未成功：" + statusB);

        JsonNode soldOut = purchase(userC, activityId, UUID.randomUUID().toString());
        assertTrue(soldOut.path("message").asText().contains("抢完"));

        MvcResult afterSellout = mvc.perform(get("/api/seckill/activities"))
                .andExpect(status().isOk()).andReturn();
        for (JsonNode item : data(afterSellout).path("items")) {
            if (activityId.equals(item.path("id").asText())) {
                assertEquals(0, item.path("stockLeft").asInt());
                assertEquals("SOLD_OUT", item.path("status").asText());
            }
        }
        SeckillActivityEntity stored = activityRepository.findById(activityId).orElseThrow();
        assertEquals(0, stored.getAvailableStock());
        assertEquals(2, stored.getTotalStock());
    }

    @Test
    void closeEndedActivityReturnsUnsoldStockOnceAndQueuedBlocksSettlement() throws Exception {
        BookEntity book = createBook(); // 库存 5
        String admin = adminLogin();
        LocalDateTime now = LocalDateTime.now(ZoneId.of("Asia/Shanghai")).withNano(0);
        MvcResult created = mvc.perform(post("/api/admin/seckill/activities")
                        .header("Authorization", admin).contentType(MediaType.APPLICATION_JSON)
                        .content(body(Map.of(
                                "bookId", book.getId(), "title", "结算测试秒杀", "description", "未售归还",
                                "seckillPrice", 19.9, "totalStock", 3, "perUserLimit", 1,
                                "startsAt", now.minusMinutes(1).toString(),
                                "endsAt", now.plusHours(2).toString()))))
                .andExpect(status().isOk()).andReturn();
        String activityId = data(created).path("id").asText();
        createdActivityIds.add(activityId);
        assertEquals(2, bookRepository.findById(book.getId()).orElseThrow().getStock(),
                "创建活动预占 3 本后图书可售库存应为 2");

        // 进行中关停仍 409，库存/状态不变
        MvcResult ongoing = mvc.perform(post("/api/admin/seckill/activities/" + activityId + "/close")
                        .header("Authorization", admin))
                .andExpect(status().isConflict()).andReturn();
        assertTrue(mapper.readTree(ongoing.getResponse().getContentAsString())
                .path("message").asText().contains("进行中"));
        assertEquals(2, bookRepository.findById(book.getId()).orElseThrow().getStock());

        // 模拟活动已结束、已售 1 本（未售 2 本），且有一笔排队未落单请求
        SeckillActivityEntity stored = activityRepository.findById(activityId).orElseThrow();
        stored.setEndsAt(now.minusMinutes(1));
        stored.setAvailableStock(2);
        activityRepository.save(stored);
        SeckillRequestEntity queued = new SeckillRequestEntity();
        queued.setId("queued-" + UUID.randomUUID().toString().substring(0, 8));
        queued.setActivityId(activityId);
        queued.setUserId("queued-user");
        queued.setBookId(book.getId());
        queued.setQuantity(1);
        queued.setUnitPrice(19.9);
        queued.setStatus("QUEUED");
        queued.setMessage("排队中");
        queued.setChannel("db+local");
        queued.setCreatedAt(now);
        queued.setUpdatedAt(now);
        requestRepository.save(queued);

        MvcResult blocked = mvc.perform(post("/api/admin/seckill/activities/" + activityId + "/close")
                        .header("Authorization", admin))
                .andExpect(status().isConflict()).andReturn();
        assertTrue(mapper.readTree(blocked.getResponse().getContentAsString())
                .path("message").asText().contains("排队中"));
        assertEquals(2, bookRepository.findById(book.getId()).orElseThrow().getStock(),
                "有排队请求时不得归还库存");
        assertEquals("ACTIVE", activityRepository.findById(activityId).orElseThrow().getStatus());

        // 排队请求落单/终态后关停结算：未售 2 本归还，stockLeft/soldCount 口径真实
        requestRepository.delete(queued);
        MvcResult closed = mvc.perform(post("/api/admin/seckill/activities/" + activityId + "/close")
                        .header("Authorization", admin))
                .andExpect(status().isOk()).andReturn();
        JsonNode view = data(closed);
        assertEquals("INACTIVE", view.path("status").asText());
        assertEquals(2, view.path("stockLeft").asInt(), "已关停应显示未售归还数");
        assertEquals(1, view.path("soldCount").asInt(), "已售应为 total-未售，不能把未售算成已售");
        assertEquals(4, bookRepository.findById(book.getId()).orElseThrow().getStock(),
                "未售 2 本应归还图书可售库存（2+2=4）");

        // 重复关停幂等，不重复归还
        mvc.perform(post("/api/admin/seckill/activities/" + activityId + "/close")
                        .header("Authorization", admin))
                .andExpect(status().isOk());
        assertEquals(4, bookRepository.findById(book.getId()).orElseThrow().getStock(),
                "重复关停不得重复归还库存");
    }

    @Test
    void cancelSeckillOrderReturnsStockAndLimitToRunningActivity() throws Exception {
        BookEntity book = createBook(); // 库存 5
        String admin = adminLogin();
        String userA = registerUser();
        LocalDateTime now = LocalDateTime.now(ZoneId.of("Asia/Shanghai")).withNano(0);
        MvcResult created = mvc.perform(post("/api/admin/seckill/activities")
                        .header("Authorization", admin).contentType(MediaType.APPLICATION_JSON)
                        .content(body(Map.of(
                                "bookId", book.getId(), "title", "取消归还测试秒杀", "description", "取消归还",
                                "seckillPrice", 19.9, "totalStock", 2, "perUserLimit", 1,
                                "startsAt", now.minusMinutes(1).toString(),
                                "endsAt", now.plusHours(2).toString()))))
                .andExpect(status().isOk()).andReturn();
        String activityId = data(created).path("id").asText();
        createdActivityIds.add(activityId);
        assertEquals(3, bookRepository.findById(book.getId()).orElseThrow().getStock(),
                "创建活动预占 2 本后图书可售库存应为 3");

        String requestA = UUID.randomUUID().toString();
        assertEquals("QUEUED", purchase(userA, activityId, requestA).path("status").asText());
        JsonNode successA = awaitStatus(userA, requestA);
        assertEquals("SUCCESS", successA.path("status").asText(), () -> "秒杀请求未成功：" + successA);
        String orderId = successA.path("orderId").asText();
        assertEquals(1, activityRepository.findById(activityId).orElseThrow().getAvailableStock());

        // 活动进行中取消：库存与限购额度归还活动池，book.stock 不动，请求置 CANCELLED
        MvcResult cancelled = mvc.perform(post("/api/orders/" + orderId + "/cancel")
                        .header("Authorization", userA))
                .andExpect(status().isOk()).andReturn();
        assertEquals("CANCELLED", data(cancelled).path("status").asText());
        assertEquals(2, activityRepository.findById(activityId).orElseThrow().getAvailableStock(),
                "取消后活动库存应归还到抢购前");
        assertEquals(3, bookRepository.findById(book.getId()).orElseThrow().getStock(),
                "归还活动池时不得再回补图书库存，避免同一件库存双份");
        assertEquals("CANCELLED", requestRepository.findById(requestA).orElseThrow().getStatus());
        MvcResult requestStatus = mvc.perform(get("/api/seckill/requests/" + requestA)
                        .header("Authorization", userA))
                .andExpect(status().isOk()).andReturn();
        assertEquals("CANCELLED", data(requestStatus).path("status").asText());
        assertEquals("已取消订单", data(requestStatus).path("statusLabel").asText());

        // 重复取消幂等，不重复归还
        mvc.perform(post("/api/orders/" + orderId + "/cancel").header("Authorization", userA))
                .andExpect(status().isOk());
        assertEquals(2, activityRepository.findById(activityId).orElseThrow().getAvailableStock(),
                "重复取消不得重复归还活动库存");
        assertEquals(3, bookRepository.findById(book.getId()).orElseThrow().getStock());

        // 限购额度已释放：同一用户可再次抢购成功
        String requestB = UUID.randomUUID().toString();
        assertEquals("QUEUED", purchase(userA, activityId, requestB).path("status").asText(),
                "取消后限购额度应释放，可再次抢购");
        JsonNode successB = awaitStatus(userA, requestB);
        assertEquals("SUCCESS", successB.path("status").asText(), () -> "秒杀请求未成功：" + successB);
        String orderIdB = successB.path("orderId").asText();
        assertEquals(1, activityRepository.findById(activityId).orElseThrow().getAvailableStock());

        // 活动已结束后取消：回补图书库存，活动库存不变，请求仍置 CANCELLED
        SeckillActivityEntity stored = activityRepository.findById(activityId).orElseThrow();
        stored.setEndsAt(now.minusMinutes(1));
        activityRepository.save(stored);
        mvc.perform(post("/api/orders/" + orderIdB + "/cancel").header("Authorization", userA))
                .andExpect(status().isOk());
        assertEquals(4, bookRepository.findById(book.getId()).orElseThrow().getStock(),
                "活动结束后取消应回补图书可售库存");
        assertEquals(1, activityRepository.findById(activityId).orElseThrow().getAvailableStock(),
                "活动结束后取消不得再改活动库存");
        assertEquals("CANCELLED", requestRepository.findById(requestB).orElseThrow().getStatus());
    }
}
