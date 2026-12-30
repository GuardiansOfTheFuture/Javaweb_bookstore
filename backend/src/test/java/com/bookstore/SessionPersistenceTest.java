package com.bookstore;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.bookstore.domain.AuthSessionEntity;
import com.bookstore.dto.AuthRequests.LoginRequest;
import com.bookstore.dto.AuthRequests.RegisterRequest;
import com.bookstore.repository.AuthSessionRepository;
import com.bookstore.repository.UserRepository;
import com.bookstore.security.AuthService;
import com.bookstore.security.AuthSession;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;

/** Real H2 persistence checks for Bearer sessions: restart/new-instance safe, hash-only storage. */
@SpringBootTest
@ActiveProfiles("h2")
class SessionPersistenceTest {
    @Autowired private UserRepository userRepository;
    @Autowired private AuthSessionRepository sessionRepository;
    @Autowired private Clock clock;
    @Autowired private PlatformTransactionManager transactionManager;

    private Set<String> initialSessionIds;
    private final List<String> createdUserIds = new ArrayList<>();

    @BeforeEach
    void setUp() {
        initialSessionIds = new HashSet<>();
        sessionRepository.findAll().forEach(s -> initialSessionIds.add(s.getId()));
    }

    @AfterEach
    void tearDown() {
        for (AuthSessionEntity row : sessionRepository.findAll()) {
            if (!initialSessionIds.contains(row.getId())) {
                sessionRepository.delete(row);
            }
        }
        for (String userId : createdUserIds) {
            userRepository.findById(userId).ifPresent(userRepository::delete);
        }
        createdUserIds.clear();
    }

    private AuthService newService() {
        return new AuthService(userRepository, sessionRepository, "demo", 12, 10, clock, transactionManager);
    }

    private LoginRequest demoLogin() {
        return new LoginRequest("demo", "demo123456");
    }

    @Test
    void sessionSurvivesNewServiceInstanceLogoutInvalidatesAndStoresNoPlaintextToken() {
        String token = newService().login(demoLogin()).token();
        assertNotNull(token);
        String expectedHash = AuthService.hashToken(token);

        List<AuthSessionEntity> rows = sessionRepository.findAll();
        List<AuthSessionEntity> matching = rows.stream()
                .filter(r -> expectedHash.equals(r.getTokenHash())).toList();
        assertEquals(1, matching.size(), "exactly one persisted row for the issued token");
        AuthSessionEntity row = matching.get(0);
        assertEquals(expectedHash, row.getTokenHash(), "only SHA-256 hash is persisted");
        assertNotEquals(token, row.getTokenHash());
        assertTrue(rows.stream().noneMatch(r -> r.getTokenHash().contains(token)));
        assertEquals("demo-user-01", row.getUserId());
        assertEquals("demo", row.getUsername());
        assertTrue(row.isAdmin(), "admin flag captured at login time");
        assertNotNull(row.getCreatedAt());
        assertNotNull(row.getLastSeenAt());
        assertNotNull(row.getExpiresAt());

        // Brand-new AuthService instance (as after a restart or on another instance).
        AuthSession session = newService().authenticate(token);
        assertNotNull(session);
        assertEquals("demo-user-01", session.userId());
        assertEquals("demo", session.username());
        assertTrue(session.admin());

        newService().logout(token);
        assertNull(newService().authenticate(token));
        assertTrue(sessionRepository.findByTokenHash(expectedHash).isEmpty(), "logout deletes the row");
    }

    @Test
    void expiredTokenIsRejectedAndItsRowIsDeleted() {
        String token = newService().login(demoLogin()).token();
        String hash = AuthService.hashToken(token);
        AuthSessionEntity row = sessionRepository.findByTokenHash(hash).orElseThrow();
        row.setExpiresAt(LocalDateTime.now(clock).minusMinutes(1));
        sessionRepository.save(row);

        assertNull(newService().authenticate(token), "expired token fails authentication");
        assertTrue(sessionRepository.findByTokenHash(hash).isEmpty(), "expired row removed on sight");
    }

    @Test
    void multipleDevicesAndUsersAreIndependent() {
        String deviceA = newService().login(demoLogin()).token();
        String deviceB = newService().login(demoLogin()).token();
        assertNotEquals(deviceA, deviceB);
        assertTrue(sessionRepository.findByTokenHash(AuthService.hashToken(deviceA)).isPresent());
        assertTrue(sessionRepository.findByTokenHash(AuthService.hashToken(deviceB)).isPresent());

        String username = "session-user-" + UUID.randomUUID().toString().substring(0, 8);
        var registered = newService().register(new RegisterRequest(username, "secret123",
                "010-22222222", "13900000001", "session@example.com", "演示地址 3 号"));
        createdUserIds.add(registered.user().id());
        String userToken = registered.token();

        assertFalse(registered.user().admin());
        assertNotNull(newService().authenticate(deviceA));
        assertNotNull(newService().authenticate(deviceB));
        assertNotNull(newService().authenticate(userToken));

        newService().logout(deviceA);
        assertNull(newService().authenticate(deviceA), "logged-out device fails");
        AuthSession stillValid = newService().authenticate(deviceB);
        assertNotNull(stillValid, "other device of same user unaffected");
        assertTrue(stillValid.admin());
        AuthSession normalUser = newService().authenticate(userToken);
        assertNotNull(normalUser, "other user unaffected");
        assertFalse(normalUser.admin());
    }

    @Test
    void renewalIsThrottledAndLoginCleansExpiredRows() {
        String token = newService().login(demoLogin()).token();
        String hash = AuthService.hashToken(token);
        AuthSessionEntity row = sessionRepository.findByTokenHash(hash).orElseThrow();
        LocalDateTime initialExpiry = row.getExpiresAt();
        LocalDateTime initialSeen = row.getLastSeenAt();

        // Early request: no renewal write, expires_at / last_seen_at remain unchanged.
        assertNotNull(newService().authenticate(token));
        row = sessionRepository.findByTokenHash(hash).orElseThrow();
        assertEquals(0, Duration.between(initialExpiry, row.getExpiresAt()).toMillis());
        assertEquals(0, Duration.between(initialSeen, row.getLastSeenAt()).toMillis());

        // Less than half of the 12h TTL left: next authentication renews once.
        row.setExpiresAt(LocalDateTime.now(clock).plusHours(2));
        sessionRepository.save(row);
        assertNotNull(newService().authenticate(token));
        row = sessionRepository.findByTokenHash(hash).orElseThrow();
        assertTrue(row.getExpiresAt().isAfter(LocalDateTime.now(clock).plusHours(10)),
                "sliding renewal extends expires_at by a full TTL");
        assertTrue(row.getLastSeenAt().isAfter(initialSeen));

        // Login opportunistically purges ALL expired sessions globally (no scheduler needed).
        String staleHash = AuthService.hashToken("stale-token-for-cleanup");
        AuthSessionEntity stale = new AuthSessionEntity();
        stale.setId(UUID.randomUUID().toString());
        stale.setTokenHash(staleHash);
        stale.setUserId("demo-user-01");
        stale.setUsername("demo");
        stale.setAdmin(true);
        stale.setCreatedAt(LocalDateTime.now(clock).minusDays(2));
        stale.setLastSeenAt(LocalDateTime.now(clock).minusDays(1));
        stale.setExpiresAt(LocalDateTime.now(clock).minusHours(1));
        sessionRepository.save(stale);

        newService().login(demoLogin());
        assertTrue(sessionRepository.findByTokenHash(staleHash).isEmpty(),
                "expired row cleaned up opportunistically on login");
        assertTrue(sessionRepository.findByTokenHash(hash).isPresent(),
                "active session untouched by cleanup");
    }
}
