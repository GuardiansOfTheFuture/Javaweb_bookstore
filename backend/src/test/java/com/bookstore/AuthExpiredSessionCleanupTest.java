package com.bookstore;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.bookstore.domain.AuthSessionEntity;
import com.bookstore.domain.UserEntity;
import com.bookstore.dto.AuthRequests.LoginRequest;
import com.bookstore.repository.AuthSessionRepository;
import com.bookstore.repository.UserRepository;
import com.bookstore.security.AuthService;
import com.bookstore.security.PasswordHasher;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 过期会话全局机会式清理的真实 H2 集成测试：有人登录/注册发新会话时，
 * 全部已过期行（含永不回来用户的）被批量删，未过期行保留；边界与
 * authenticate 的过期口径一致（expiresAt == now 也算过期）；清理失败
 * 不拖垮登录。本类不加 @Transactional——种子行必须真提交，REQUIRES_NEW
 * 的清理事务才看得见。
 */
@SpringBootTest
@ActiveProfiles("h2")
class AuthExpiredSessionCleanupTest {
    @Autowired private UserRepository userRepository;
    @Autowired private AuthSessionRepository sessionRepository;
    @Autowired private Clock clock;
    @Autowired private PlatformTransactionManager transactionManager;

    private Set<String> initialSessionIds;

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
    }

    private AuthService newService() {
        return new AuthService(userRepository, sessionRepository, "demo", 12, 10, clock, transactionManager);
    }

    private String seedSession(String userId, LocalDateTime expiresAt) {
        AuthSessionEntity row = new AuthSessionEntity();
        row.setId(UUID.randomUUID().toString());
        row.setTokenHash(AuthService.hashToken("seed-" + row.getId()));
        row.setUserId(userId);
        row.setUsername("seed-" + userId);
        row.setAdmin(false);
        row.setCreatedAt(expiresAt.minusHours(12));
        row.setLastSeenAt(expiresAt.minusHours(12));
        row.setExpiresAt(expiresAt);
        sessionRepository.save(row);
        return row.getId();
    }

    private boolean exists(String sessionId) {
        return sessionRepository.findById(sessionId).isPresent();
    }

    @Test
    void loginPurgesExpiredSessionsOfAllUsersAndKeepsLiveOnes() {
        LocalDateTime now = LocalDateTime.now(clock);
        // 永不回来用户的过期行 + 登录者自己的过期行，都应在有人登录时被全局清掉
        String strangerExpired = seedSession("stranger-never-returns", now.minusHours(1));
        String strangerLive = seedSession("stranger-never-returns", now.plusHours(1));
        String demoExpired = seedSession("demo-user", now.minusHours(2));

        AuthService service = newService();
        String token = service.login(new LoginRequest("demo", "demo123456")).token();

        assertNotNull(token);
        assertFalse(exists(strangerExpired), "他人过期会话应被全局清理");
        assertFalse(exists(demoExpired), "本人过期会话应被清理");
        assertTrue(exists(strangerLive), "未过期会话必须保留");
        assertNotNull(service.authenticate(token), "刚登录的新会话应可正常认证");
    }

    @Test
    void deleteExpiredSessionsBoundaryMatchesAuthenticate() {
        LocalDateTime fixedNow = LocalDateTime.now(clock).withNano(0);
        String atNow = seedSession("boundary-user", fixedNow);
        String afterNow = seedSession("boundary-user", fixedNow.plusSeconds(1));

        Integer purged = new TransactionTemplate(transactionManager)
                .execute(status -> sessionRepository.deleteExpiredSessions(fixedNow));

        assertNotNull(purged);
        assertTrue(purged >= 1);
        assertFalse(exists(atNow), "expiresAt == now 与 authenticate 口径一致，算过期应删");
        assertTrue(exists(afterNow), "expiresAt 在 now 之后 1 秒未过期，必须保留");
    }

    @Test
    void cleanupFailureDoesNotBreakLogin() {
        UserRepository users = mock(UserRepository.class);
        AuthSessionRepository sessions = mock(AuthSessionRepository.class);
        PlatformTransactionManager txManager = mock(PlatformTransactionManager.class);
        when(txManager.getTransaction(any())).thenReturn(mock(TransactionStatus.class));

        UserEntity user = new UserEntity();
        user.setId("u-cleanup-fail");
        user.setUsername("cleanup-fail-user");
        user.setPassword(PasswordHasher.hash("demo123456"));
        when(users.findByUsername("cleanup-fail-user")).thenReturn(Optional.of(user));
        when(sessions.deleteExpiredSessions(any()))
                .thenThrow(new RuntimeException("simulated cleanup failure"));
        when(sessions.save(any(AuthSessionEntity.class)))
                .thenAnswer(inv -> inv.getArgument(0));
        when(sessions.findByUserIdOrderByCreatedAtAscLastSeenAtAsc(anyString()))
                .thenReturn(List.of());

        AuthService service = new AuthService(users, sessions, "", 12, 10, clock, txManager);
        String token = service.login(new LoginRequest("cleanup-fail-user", "demo123456")).token();

        assertNotNull(token, "清理失败只 warn，登录必须照常成功");
        verify(sessions).deleteExpiredSessions(any());
    }
}
