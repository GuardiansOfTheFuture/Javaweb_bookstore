package com.bookstore;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.bookstore.domain.UserAddressEntity;
import com.bookstore.repository.AuthSessionRepository;
import com.bookstore.repository.UserAddressRepository;
import com.bookstore.repository.UserRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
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
 * 地址簿关键词搜索 + 服务端分页：真实 H2 + MockMvc 覆盖默认排第一/倒序分页/超页空页、
 * page/size 越界与非数字 400、q 多字段（收货人/电话/省/市/区/详细地址/标签）不区分大小写
 * 命中与 %_! 字面转义、q 过长 400、未登录 401、两用户隔离、DTO 字段集与默认地址不受 q 影响。
 * 分页用例直接经 repository 造 12 行（绕过新增接口 10 条上限，模拟历史数据/上限放宽后形态）。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
class AddressSearchPaginationApiTest {
    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper mapper;
    @Autowired private Clock clock;
    @Autowired private UserAddressRepository addressRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private AuthSessionRepository sessionRepository;

    private final List<String> createdUserIds = new ArrayList<>();
    private final List<String> seededIds = new ArrayList<>();

    @AfterEach
    void tearDown() {
        seededIds.forEach(id -> addressRepository.findById(id).ifPresent(addressRepository::delete));
        seededIds.clear();
        sessionRepository.findAll().stream()
                .filter(s -> createdUserIds.contains(s.getUserId()))
                .forEach(sessionRepository::delete);
        createdUserIds.forEach(id -> userRepository.findById(id).ifPresent(userRepository::delete));
        createdUserIds.clear();
    }

    private record TestUser(String auth, String userId) {}

    private JsonNode data(MvcResult result) throws Exception {
        return mapper.readTree(result.getResponse().getContentAsString()).path("data");
    }

    private TestUser registerUser(String prefix) throws Exception {
        String username = prefix + "-" + UUID.randomUUID().toString().substring(0, 8);
        MvcResult res = mvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "username", username, "password", "secret123",
                                "phone", "010-22223333", "cellphone", "13900000088",
                                "email", "addr-search@example.com", "address", "地址搜索测试注册址 1 号"))))
                .andExpect(status().isOk()).andReturn();
        String userId = data(res).path("user").path("id").asText();
        createdUserIds.add(userId);
        return new TestUser("Bearer " + data(res).path("token").asText(), userId);
    }

    private String seed(TestUser user, String receiver, String phone, String province, String city,
                        String district, String detail, String label, boolean isDefault,
                        LocalDateTime createdAt) {
        UserAddressEntity e = new UserAddressEntity();
        e.setId(UUID.randomUUID().toString());
        e.setUserId(user.userId());
        e.setReceiver(receiver);
        e.setPhone(phone);
        e.setProvince(province);
        e.setCity(city);
        e.setDistrict(district);
        e.setDetail(detail);
        e.setLabel(label);
        e.setIsDefault(isDefault);
        e.setCreatedAt(createdAt);
        e.setUpdatedAt(createdAt);
        addressRepository.save(e);
        seededIds.add(e.getId());
        return e.getId();
    }

    private String seed(TestUser user, String detail, boolean isDefault, LocalDateTime createdAt) {
        return seed(user, "张三", "13800000001", "北京市", "北京市", "海淀区", detail, null,
                isDefault, createdAt);
    }

    private JsonNode list(String auth, String... params) throws Exception {
        var req = get("/api/addresses").header("Authorization", auth);
        for (int i = 0; i + 1 < params.length; i += 2) req = req.param(params[i], params[i + 1]);
        return data(mvc.perform(req).andExpect(status().isOk()).andReturn());
    }

    private static List<String> idsOf(JsonNode page) {
        List<String> ids = new ArrayList<>();
        page.path("items").forEach(item -> ids.add(item.path("id").asText()));
        return ids;
    }

    @Test
    void pagingDefaultFirstThenCreatedAtDescAndOverPageReturnsEmptyWithTotal() throws Exception {
        TestUser user = registerUser("addr-page");
        LocalDateTime base = LocalDateTime.now(clock).minusHours(1);
        List<String> ids = new ArrayList<>();
        // 最旧一条设为默认：仍应排在第 1 页第一位；其余按创建时间倒序
        for (int i = 0; i < 12; i++) {
            ids.add(seed(user, "分页地址 " + i + " 号", i == 0, base.plusMinutes(i)));
        }
        JsonNode p1 = list(user.auth(), "page", "1", "size", "10");
        assertEquals(12, p1.path("totalElements").asLong());
        assertEquals(2, p1.path("totalPages").asInt());
        assertEquals(10, p1.path("items").size());
        assertEquals(ids.get(0), p1.path("items").get(0).path("id").asText());
        assertTrue(p1.path("items").get(0).path("isDefault").asBoolean());
        assertEquals(ids.get(11), p1.path("items").get(1).path("id").asText());
        assertEquals(ids.get(3), p1.path("items").get(9).path("id").asText());

        JsonNode p2 = list(user.auth(), "page", "2", "size", "10");
        assertEquals(List.of(ids.get(2), ids.get(1)), idsOf(p2));

        JsonNode over = list(user.auth(), "page", "3", "size", "10");
        assertEquals(0, over.path("items").size());
        assertEquals(12, over.path("totalElements").asLong());

        // 结算选地址口径：size=100 一次取全量、默认仍第一
        JsonNode all = list(user.auth(), "page", "1", "size", "100");
        assertEquals(12, all.path("items").size());
        assertEquals(ids.get(0), all.path("items").get(0).path("id").asText());
    }

    @Test
    void pageAndSizeOutOfRangeOrNonNumericReturn400() throws Exception {
        TestUser user = registerUser("addr-clamp");
        for (String bad : List.of("0", "-1", "abc")) {
            mvc.perform(get("/api/addresses").header("Authorization", user.auth()).param("page", bad))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.message").value("页码必须是大于等于 1 的整数，请检查后重试"));
        }
        for (String bad : List.of("0", "-1", "101", "abc")) {
            mvc.perform(get("/api/addresses").header("Authorization", user.auth()).param("size", bad))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.message").value("每页条数必须是 1 到 100 之间的整数，请检查后重试"));
        }
    }

    @Test
    void keywordMatchesAllFieldsCaseInsensitively() throws Exception {
        TestUser user = registerUser("addr-fields");
        LocalDateTime base = LocalDateTime.now(clock).minusHours(1);
        String byReceiver = seed(user, "Alice 王", "13800000002", "河北省", "石家庄市", "长安区",
                "普通路 1 号", null, true, base);
        String byPhone = seed(user, "李四", "13911112222", "河北省", "石家庄市", "长安区",
                "普通路 2 号", null, false, base.plusMinutes(1));
        String byProvince = seed(user, "王五", "13800000003", "广东省", "广州市", "天河区",
                "普通路 3 号", null, false, base.plusMinutes(2));
        String byCity = seed(user, "赵六", "13800000004", "江苏省", "南京市", "玄武区",
                "普通路 4 号", null, false, base.plusMinutes(3));
        String byDistrict = seed(user, "孙七", "13800000005", "浙江省", "杭州市", "西湖区",
                "普通路 5 号", null, false, base.plusMinutes(4));
        String byDetail = seed(user, "周八", "13800000006", "四川省", "成都市", "武侯区",
                "梧桐大道 Beta 座", null, false, base.plusMinutes(5));
        String byLabel = seed(user, "吴九", "13800000007", "湖北省", "武汉市", "江汉区",
                "普通路 7 号", "学校宿舍", false, base.plusMinutes(6));

        assertEquals(List.of(byReceiver), idsOf(list(user.auth(), "q", "alice")));
        assertEquals(List.of(byPhone), idsOf(list(user.auth(), "q", "11112222")));
        assertEquals(List.of(byProvince), idsOf(list(user.auth(), "q", "广东省")));
        assertEquals(List.of(byCity), idsOf(list(user.auth(), "q", "南京")));
        assertEquals(List.of(byDistrict), idsOf(list(user.auth(), "q", "西湖")));
        assertEquals(List.of(byDetail), idsOf(list(user.auth(), "q", "BETA")));
        assertEquals(List.of(byLabel), idsOf(list(user.auth(), "q", "宿舍")));
        // 前后空格 trim 后仍命中；空 q 不筛选
        assertEquals(List.of(byReceiver), idsOf(list(user.auth(), "q", "  Alice  ")));
        assertEquals(7, list(user.auth(), "q", "   ").path("totalElements").asLong());
    }

    @Test
    void keywordEscapesLikeWildcardsLiterally() throws Exception {
        TestUser user = registerUser("addr-escape");
        LocalDateTime base = LocalDateTime.now(clock).minusHours(1);
        String literal = seed(user, "标记 100%_! 路", true, base);
        seed(user, "标记 1000 路", false, base.plusMinutes(1));

        assertEquals(List.of(literal), idsOf(list(user.auth(), "q", "100%_!")));
        assertEquals(List.of(literal), idsOf(list(user.auth(), "q", "%")));
        assertEquals(List.of(literal), idsOf(list(user.auth(), "q", "_")));
        assertEquals(List.of(literal), idsOf(list(user.auth(), "q", "!")));
    }

    @Test
    void keywordTooLongReturns400() throws Exception {
        TestUser user = registerUser("addr-longq");
        mvc.perform(get("/api/addresses").header("Authorization", user.auth())
                        .param("q", "字".repeat(101)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("搜索关键词过长，请缩短后重试"));
    }

    @Test
    void unauthenticatedReturns401() throws Exception {
        mvc.perform(get("/api/addresses"))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/addresses").param("q", "张三"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void twoUsersAreIsolatedIncludingKeywordSearch() throws Exception {
        TestUser a = registerUser("addr-iso-a");
        TestUser b = registerUser("addr-iso-b");
        LocalDateTime base = LocalDateTime.now(clock).minusHours(1);
        String aRow = seed(a, "共同关键词甲路", true, base);
        seed(b, "共同关键词乙路", true, base.plusMinutes(1));

        assertEquals(List.of(aRow), idsOf(list(a.auth(), "q", "共同关键词")));
        assertEquals(1, list(a.auth()).path("totalElements").asLong());
        assertEquals(1, list(b.auth()).path("totalElements").asLong());
    }

    @Test
    void dtoFieldSetHasNoUserId() throws Exception {
        TestUser user = registerUser("addr-dto");
        seed(user, "字段集路 1 号", true, LocalDateTime.now(clock).minusHours(1));
        JsonNode item = list(user.auth()).path("items").get(0);
        Set<String> fields = new HashSet<>();
        item.fieldNames().forEachRemaining(fields::add);
        assertEquals(Set.of("id", "receiver", "phone", "province", "city", "district", "detail",
                "label", "isDefault", "createdAt", "updatedAt"), fields);
        assertFalse(item.has("userId"));
    }

    @Test
    void defaultAddressUnaffectedByKeywordFilter() throws Exception {
        TestUser user = registerUser("addr-default-q");
        LocalDateTime base = LocalDateTime.now(clock).minusHours(1);
        String def = seed(user, "默认专属路 1 号", true, base);
        String other = seed(user, "搜索命中路 2 号", false, base.plusMinutes(1));

        // q 不命中默认地址：只返回命中行，默认标记不被 q 改动
        assertEquals(List.of(other), idsOf(list(user.auth(), "q", "搜索命中")));
        JsonNode all = list(user.auth());
        assertEquals(def, all.path("items").get(0).path("id").asText());
        assertTrue(all.path("items").get(0).path("isDefault").asBoolean());
        assertFalse(all.path("items").get(1).path("isDefault").asBoolean());
    }
}
