package com.bookstore;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.bookstore.domain.BookEntity;
import com.bookstore.repository.AdminAuditLogRepository;
import com.bookstore.repository.AuthSessionRepository;
import com.bookstore.repository.BookRepository;
import com.bookstore.repository.CategoryRepository;
import com.bookstore.repository.UserRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/**
 * 后台图书封面健康检查：真实 H2 + MockMvc 验证演示 12 本全正常基准、三类问题分类与计数守恒、
 * issues 按 bookName/bookId 排序、不泄露 imagesDir 绝对路径、只读不改 image/不写审计，以及 401/403 鉴权。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
class CoverCheckApiTest {
    private static final String URL = "/api/admin/books/cover-check";
    private static final String CATEGORY = "demo-cat-tech";

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper mapper;
    @Autowired private BookRepository bookRepository;
    @Autowired private CategoryRepository categoryRepository;
    @Autowired private AdminAuditLogRepository auditRepository;
    @Autowired private AuthSessionRepository sessionRepository;
    @Autowired private UserRepository userRepository;

    @Value("${bookstore.images-dir:../BookStore/WebRoot/images}")
    private String imagesDirRaw;

    private final List<String> createdBookIds = new ArrayList<>();
    private final List<String> createdUserIds = new ArrayList<>();

    @AfterEach
    void tearDown() {
        // 只删除本用例新增的图书（不改动演示种子图书），清理测试注册用户与其会话。
        for (String id : createdBookIds) {
            bookRepository.findById(id).ifPresent(bookRepository::delete);
        }
        createdBookIds.clear();
        sessionRepository.findAll().stream()
                .filter(s -> createdUserIds.contains(s.getUserId()))
                .forEach(sessionRepository::delete);
        createdUserIds.forEach(id -> userRepository.findById(id).ifPresent(userRepository::delete));
        createdUserIds.clear();
    }

    private JsonNode data(MvcResult result) throws Exception {
        return mapper.readTree(result.getResponse().getContentAsString()).path("data");
    }

    private String adminAuth() throws Exception {
        MvcResult res = mvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "username", "demo", "password", "demo123456"))))
                .andExpect(status().isOk()).andReturn();
        return "Bearer " + data(res).path("token").asText();
    }

    private String registerNonAdmin() throws Exception {
        String username = "cover-user-" + UUID.randomUUID().toString().substring(0, 8);
        MvcResult res = mvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "username", username, "password", "secret123",
                                "phone", "010-55557777", "cellphone", "13900000077",
                                "email", "cover-user@example.com", "address", "封面测试地址 7 号"))))
                .andExpect(status().isOk()).andReturn();
        createdUserIds.add(data(res).path("user").path("id").asText());
        return "Bearer " + data(res).path("token").asText();
    }

    /** 直接落库构造指定 image 的图书（可落 null / 含路径分隔符等非法名，绕过表单校验只测检查口径）。 */
    private String createBookWithImage(String name, String image) {
        BookEntity book = new BookEntity();
        book.setId("cover-test-" + UUID.randomUUID().toString().substring(0, 12));
        book.setName(name);
        book.setAuthor("封面测试作者");
        book.setPrice(29.9);
        book.setImage(image);
        book.setCategory(categoryRepository.findById(CATEGORY).orElseThrow());
        bookRepository.save(book);
        createdBookIds.add(book.getId());
        return book.getId();
    }

    @Test
    void demoSeedAllCoversHealthy() throws Exception {
        String admin = adminAuth();
        long auditsBefore = auditRepository.count();

        MvcResult res = mvc.perform(get(URL).header("Authorization", admin))
                .andExpect(status().isOk()).andReturn();
        JsonNode d = data(res);

        // H2 种子固定 12 本演示书，image 均为 demo-book-XX.jpg 且真实文件存在于 BookStore/WebRoot/images。
        assertEquals(12, d.path("totalBooks").asInt());
        assertEquals(12, d.path("okCount").asInt());
        assertEquals(0, d.path("missingCount").asInt());
        assertEquals(0, d.path("fileMissingCount").asInt());
        assertEquals(0, d.path("invalidCount").asInt());
        assertTrue(d.path("issues").isArray());
        assertEquals(0, d.path("issues").size());
        assertEquals(auditsBefore, auditRepository.count(), "只读封面检查不应写审计");
    }

    @Test
    void classifiesIssuesCountsSortsAndLeaksNoAbsolutePath() throws Exception {
        String admin = adminAuth();
        String idA = createBookWithImage("封面检查A-未设置", null);
        String idB = createBookWithImage("封面检查B-不支持格式", "cover.bmp");
        String idC = createBookWithImage("封面检查C-路径穿越名", "../evil.jpg");
        String idD = createBookWithImage("封面检查D-文件缺失", "no-such-cover-xyz.jpg");

        long auditsBefore = auditRepository.count();
        MvcResult res = mvc.perform(get(URL).header("Authorization", admin))
                .andExpect(status().isOk()).andReturn();
        String rawBody = res.getResponse().getContentAsString();
        JsonNode d = data(res);

        assertEquals(16, d.path("totalBooks").asInt());
        assertEquals(12, d.path("okCount").asInt());
        assertEquals(1, d.path("missingCount").asInt());
        assertEquals(1, d.path("fileMissingCount").asInt());
        assertEquals(2, d.path("invalidCount").asInt());
        int total = d.path("totalBooks").asInt();
        assertEquals(total, d.path("okCount").asInt() + d.path("missingCount").asInt()
                + d.path("fileMissingCount").asInt() + d.path("invalidCount").asInt());
        assertEquals(4, d.path("issues").size());

        // issues 按 bookName、bookId 升序：A(未设置) → B(cover.bmp) → C(../evil.jpg) → D(文件缺失)。
        JsonNode first = d.path("issues").get(0);
        assertEquals(idA, first.path("bookId").asText());
        assertEquals("封面检查A-未设置", first.path("bookName").asText());
        assertTrue(first.path("image").isNull());
        assertEquals("MISSING_IMAGE", first.path("issue").asText());
        assertFalse(first.path("message").asText().isBlank());

        JsonNode second = d.path("issues").get(1);
        assertEquals(idB, second.path("bookId").asText());
        assertEquals("cover.bmp", second.path("image").asText());
        assertEquals("INVALID_FILENAME", second.path("issue").asText());
        assertFalse(second.path("message").asText().isBlank());

        JsonNode third = d.path("issues").get(2);
        assertEquals(idC, third.path("bookId").asText());
        assertEquals("../evil.jpg", third.path("image").asText());
        assertEquals("INVALID_FILENAME", third.path("issue").asText());
        assertFalse(third.path("message").asText().isBlank());

        JsonNode fourth = d.path("issues").get(3);
        assertEquals(idD, fourth.path("bookId").asText());
        assertEquals("no-such-cover-xyz.jpg", fourth.path("image").asText());
        assertEquals("FILE_NOT_FOUND", fourth.path("issue").asText());
        assertTrue(fourth.path("message").asText().contains("no-such-cover-xyz.jpg"));

        // 不暴露服务器绝对路径：完整响应（含 message）均不含 imagesDir 绝对路径。
        String imagesDirAbs = Paths.get(imagesDirRaw).toAbsolutePath().normalize().toString();
        assertFalse(rawBody.contains(imagesDirAbs), "响应不应泄露 imagesDir 绝对路径");
        assertFalse(rawBody.contains(imagesDirAbs.replace('\\', '/')), "响应不应泄露正斜杠绝对路径");
        for (JsonNode item : d.path("issues")) {
            assertFalse(item.path("message").asText().contains(imagesDirAbs));
        }

        // 只读验证：数据库中各问题书 image 原值未被改动，且未写审计。
        assertNull(bookRepository.findById(idA).orElseThrow().getImage());
        assertEquals("cover.bmp", bookRepository.findById(idB).orElseThrow().getImage());
        assertEquals("../evil.jpg", bookRepository.findById(idC).orElseThrow().getImage());
        assertEquals("no-such-cover-xyz.jpg", bookRepository.findById(idD).orElseThrow().getImage());
        assertEquals(auditsBefore, auditRepository.count(), "封面检查不应产生审计记录");
    }

    @Test
    void coverCheckRequiresAdmin() throws Exception {
        mvc.perform(get(URL)).andExpect(status().isUnauthorized());

        String user = registerNonAdmin();
        mvc.perform(get(URL).header("Authorization", user)).andExpect(status().isForbidden());

        String admin = adminAuth();
        mvc.perform(get(URL).header("Authorization", admin)).andExpect(status().isOk());
    }
}
