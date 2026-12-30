package com.bookstore;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.bookstore.common.BusinessException;
import com.bookstore.domain.AuthSessionEntity;
import com.bookstore.dto.AuthRequests.LoginRequest;
import com.bookstore.dto.AuthRequests.RegisterRequest;
import com.bookstore.repository.AuthSessionRepository;
import com.bookstore.repository.UserRepository;
import com.bookstore.security.AuthService;
import com.bookstore.security.PasswordHasher;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {
    @Mock private UserRepository userRepository;
    @Mock private AuthSessionRepository sessionRepository;
    private AuthService authService;
    private final Map<String, AuthSessionEntity> storedSessions = new HashMap<>();

    @BeforeEach
    void setUp() {
        storedSessions.clear();
        authService = new AuthService(userRepository, sessionRepository, "admin-user", 12);
        lenient().when(sessionRepository.findByTokenHash(anyString()))
                .thenAnswer(inv -> Optional.ofNullable(storedSessions.get(inv.getArgument(0))));
        lenient().when(sessionRepository.findByUserIdAndExpiresAtBefore(anyString(), any()))
                .thenReturn(List.of());
        lenient().doAnswer(inv -> {
            AuthSessionEntity entity = inv.getArgument(0);
            storedSessions.put(entity.getTokenHash(), entity);
            return entity;
        }).when(sessionRepository).save(any(AuthSessionEntity.class));
        lenient().doAnswer(inv -> {
            AuthSessionEntity entity = inv.getArgument(0);
            storedSessions.remove(entity.getTokenHash());
            return null;
        }).when(sessionRepository).delete(any(AuthSessionEntity.class));
        // 有序查询与批量删除走真实语义：按 userId 过滤、createdAt/lastSeenAt 升序、真删行
        lenient().when(sessionRepository.findByUserIdOrderByCreatedAtAscLastSeenAtAsc(anyString()))
                .thenAnswer(inv -> storedSessions.values().stream()
                        .filter(row -> inv.getArgument(0).equals(row.getUserId()))
                        .sorted(java.util.Comparator
                                .comparing(AuthSessionEntity::getCreatedAt)
                                .thenComparing(AuthSessionEntity::getLastSeenAt))
                        .toList());
        lenient().doAnswer(inv -> {
            Iterable<AuthSessionEntity> rows = inv.getArgument(0);
            rows.forEach(row -> storedSessions.remove(row.getTokenHash()));
            return null;
        }).when(sessionRepository).deleteAll(any(Iterable.class));
    }

    private com.bookstore.domain.UserEntity user(String password) {
        var u = new com.bookstore.domain.UserEntity();
        u.setId("u1");
        u.setUsername("demo");
        u.setPassword(password);
        u.setPhone("010-00000000");
        u.setCellphone("13800000000");
        u.setEmail("demo@example.com");
        u.setAddress("演示地址");
        return u;
    }

    @Test
    void loginVerifiesPbKdf2AndIssuesTokenWithoutPassword() {
        String hash = PasswordHasher.hash("demo123456");
        when(userRepository.findByUsername("demo")).thenReturn(Optional.of(user(hash)));

        var result = authService.login(new LoginRequest("demo", "demo123456"));
        assertNotNull(result.token());
        assertEquals("demo", result.user().username());
        assertFalse(result.user().admin());
        assertNotNull(authService.authenticate(result.token()));

        assertEquals(401, assertThrows(BusinessException.class,
                () -> authService.login(new LoginRequest("demo", "wrong"))).getStatus());
        authService.logout(result.token());
        assertNull(authService.authenticate(result.token()));
    }

    @Test
    void storesOnlyTokenHashNeverPlaintext() {
        when(userRepository.findByUsername("demo"))
                .thenReturn(Optional.of(user(PasswordHasher.hash("demo123456"))));
        var result = authService.login(new LoginRequest("demo", "demo123456"));

        ArgumentCaptor<AuthSessionEntity> captor = ArgumentCaptor.forClass(AuthSessionEntity.class);
        verify(sessionRepository).save(captor.capture());
        AuthSessionEntity saved = captor.getValue();
        assertFalse(saved.getTokenHash().contains(result.token()));
        assertEquals(64, saved.getTokenHash().length(), "SHA-256 hex digest");
        assertEquals("u1", saved.getUserId());
        assertFalse(saved.isAdmin());
        assertNotNull(saved.getExpiresAt());
        assertNotNull(saved.getCreatedAt());
        assertNotNull(saved.getLastSeenAt());
    }

    @Test
    void legacyPlaintextLoginAutoUpgradesToHash() {
        var legacy = user("plain-old-password");
        when(userRepository.findByUsername("demo")).thenReturn(Optional.of(legacy));
        when(userRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        var result = authService.login(new LoginRequest("demo", "plain-old-password"));
        assertNotNull(result.token());
        ArgumentCaptor<com.bookstore.domain.UserEntity> captor =
                ArgumentCaptor.forClass(com.bookstore.domain.UserEntity.class);
        verify(userRepository).save(captor.capture());
        String upgraded = captor.getValue().getPassword();
        assertTrue(PasswordHasher.verify("plain-old-password", upgraded));
        assertFalse(PasswordHasher.isLegacy(upgraded));
    }

    @Test
    void registerHashesPasswordAndRejectsDuplicate() {
        RegisterRequest req = new RegisterRequest("newbie", "secret123",
                "010-11111111", "13900000000", "new@example.com", "演示地址 2 号");
        when(userRepository.findByUsername("newbie")).thenReturn(Optional.empty());
        when(userRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        var result = authService.register(req);
        assertNotNull(result.token());
        ArgumentCaptor<com.bookstore.domain.UserEntity> captor =
                ArgumentCaptor.forClass(com.bookstore.domain.UserEntity.class);
        verify(userRepository).save(captor.capture());
        assertTrue(PasswordHasher.verify("secret123", captor.getValue().getPassword()));

        when(userRepository.findByUsername("newbie")).thenReturn(Optional.of(user("hash")));
        assertEquals(409, assertThrows(BusinessException.class,
                () -> authService.register(req)).getStatus());
        verify(userRepository, times(1)).save(any()); // only the first registration
    }

    @Test
    void adminFlagOnlyForConfiguredUsernames() {
        var admin = user(PasswordHasher.hash("admin123"));
        admin.setUsername("admin-user");
        when(userRepository.findByUsername("admin-user"))
                .thenReturn(Optional.of(admin));
        var result = authService.login(new LoginRequest("admin-user", "admin123"));
        assertTrue(result.user().admin());

        ArgumentCaptor<AuthSessionEntity> captor = ArgumentCaptor.forClass(AuthSessionEntity.class);
        verify(sessionRepository).save(captor.capture());
        assertTrue(captor.getValue().isAdmin());
    }

    // ---- 每用户并发会话上限（默认 10、超限淘汰最旧、新会话永不被淘汰） ----

    private static final java.time.ZoneId ZONE = java.time.ZoneId.of("Asia/Shanghai");
    private static final java.time.LocalDateTime NOW =
            java.time.LocalDateTime.of(2026, 12, 30, 12, 0);

    private AuthService serviceWithLimit(int limit) {
        java.time.Clock fixed = java.time.Clock.fixed(NOW.atZone(ZONE).toInstant(), ZONE);
        return new AuthService(userRepository, sessionRepository, "admin-user", 12, limit, fixed);
    }

    /** 预置一个旧会话行，明文令牌为 plainToken，createdAt/lastSeenAt 为 createdAt，未过期。 */
    private void presetSession(String plainToken, java.time.LocalDateTime createdAt) {
        AuthSessionEntity row = new AuthSessionEntity();
        row.setId("preset-" + plainToken);
        row.setTokenHash(AuthService.hashToken(plainToken));
        row.setUserId("u1");
        row.setUsername("demo");
        row.setAdmin(false);
        row.setCreatedAt(createdAt);
        row.setLastSeenAt(createdAt);
        row.setExpiresAt(NOW.plusDays(1));
        storedSessions.put(row.getTokenHash(), row);
    }

    private void stubDemoLogin() {
        when(userRepository.findByUsername("demo"))
                .thenReturn(Optional.of(user(PasswordHasher.hash("demo123456"))));
    }

    @Test
    void sessionsWithinLimitAreNotEvicted() {
        AuthService svc = serviceWithLimit(3);
        presetSession("old-1", NOW.minusHours(2));
        presetSession("old-2", NOW.minusHours(1));
        stubDemoLogin();

        var result = svc.login(new LoginRequest("demo", "demo123456"));

        assertEquals(3, storedSessions.size());
        assertNotNull(svc.authenticate("old-1"));
        assertNotNull(svc.authenticate("old-2"));
        assertNotNull(svc.authenticate(result.token()));
    }

    @Test
    void exceedingLimitEvictsOldestSessionOnly() {
        AuthService svc = serviceWithLimit(3);
        presetSession("old-1", NOW.minusHours(3));
        presetSession("old-2", NOW.minusHours(2));
        presetSession("old-3", NOW.minusHours(1));
        stubDemoLogin();

        var result = svc.login(new LoginRequest("demo", "demo123456"));

        assertEquals(3, storedSessions.size());
        assertNull(svc.authenticate("old-1"), "最旧会话应被淘汰");
        assertNotNull(svc.authenticate("old-2"));
        assertNotNull(svc.authenticate("old-3"));
        assertNotNull(svc.authenticate(result.token()));
    }

    @Test
    void newlyIssuedSessionIsNeverEvictedEvenIfOldSessionsLookNewer() {
        // 旧会话 createdAt 全部晚于新会话（同刻/时钟偏差）：排序上新会话最靠前，
        // 仍须按 id 排除新会话、淘汰最旧的旧会话，刚登录不能立刻被踢。
        AuthService svc = serviceWithLimit(3);
        presetSession("old-1", NOW.plusHours(1));
        presetSession("old-2", NOW.plusHours(2));
        presetSession("old-3", NOW.plusHours(3));
        stubDemoLogin();

        var result = svc.login(new LoginRequest("demo", "demo123456"));

        assertEquals(3, storedSessions.size());
        assertNotNull(svc.authenticate(result.token()), "刚发出的新会话永不被淘汰");
        assertNull(svc.authenticate("old-1"));
        assertNotNull(svc.authenticate("old-2"));
        assertNotNull(svc.authenticate("old-3"));
    }

    @Test
    void nonPositiveLimitClampsToOne() {
        AuthService svc = serviceWithLimit(0);
        presetSession("old-1", NOW.minusHours(1));
        stubDemoLogin();

        var result = svc.login(new LoginRequest("demo", "demo123456"));

        assertEquals(1, storedSessions.size());
        assertNull(svc.authenticate("old-1"));
        assertNotNull(svc.authenticate(result.token()));
    }
}
