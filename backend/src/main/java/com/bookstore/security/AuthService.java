package com.bookstore.security;

import com.bookstore.common.BusinessException;
import com.bookstore.domain.AuthSessionEntity;
import com.bookstore.domain.UserEntity;
import com.bookstore.dto.AuthRequests.LoginRequest;
import com.bookstore.dto.AuthRequests.RegisterRequest;
import com.bookstore.dto.ProfileRequests.ChangePasswordRequest;
import com.bookstore.dto.ProfileRequests.ProfileUpdateRequest;
import com.bookstore.dto.UserDto;
import com.bookstore.repository.AuthSessionRepository;
import com.bookstore.repository.UserRepository;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Bearer-token authentication backed by the auth_session table (shared across restarts
 * and instances). The browser receives a 256-bit random token; only its SHA-256 hex hash
 * is persisted. Authentication hashes the presented token and looks up the row.
 *
 * Sliding renewal is throttled: a session is only extended when its remaining lifetime
 * falls to half of the configured TTL (or less), so steady traffic does one write per
 * half-TTL instead of one write per request.
 *
 * 每用户并发会话有上限（默认 10，BOOKSTORE_AUTH_MAX_SESSIONS_PER_USER 可调、≤0 钳制
 * 为 1，没有「无限」档）：发新会话后若该用户会话总数超限，按创建时间淘汰最旧的超额
 * 行，刚发出的新会话永不被淘汰。否则多次登录/多设备会无限累积有效令牌，旧令牌
 * 泄露的有效窗口也被拉满。
 *
 * 过期会话全局机会式清理：登录/注册发新会话时顺带批量删全部 expiresAt <= now
 * 的行（与 authenticate 的过期拒绝口径一致），不再只清登录者自己的——用户登录
 * 一次后永不回来，过期行也不会永远留表。清理走独立 REQUIRES_NEW 事务且失败
 * 只 warn，绝不拖垮登录/注册主流程；authenticate 热路径不触发全局删。
 */
@Service
public class AuthService {
    private static final Logger log = LoggerFactory.getLogger(AuthService.class);

    /** Returned on successful login/register; user never contains a password hash. */
    public record AuthResult(String token, UserDto user) {}

    private final UserRepository userRepository;
    private final AuthSessionRepository sessionRepository;
    private final Set<String> adminUsernames;
    private final Duration ttl;
    private final int maxSessionsPerUser;
    private final Clock clock;
    /** 过期会话全局清理的独立事务（REQUIRES_NEW）；纯单元测试构造传 null 时跳过清理。 */
    private final TransactionTemplate cleanupTransactionTemplate;

    /** 兼容既有纯 Mockito 单测；Spring 注入走下方带 Clock 的构造器。 */
    public AuthService(
            UserRepository userRepository,
            AuthSessionRepository sessionRepository,
            @Value("${bookstore.admin-usernames:}") String adminUsernames,
            @Value("${bookstore.auth.token-ttl-hours:12}") long ttlHours) {
        this(userRepository, sessionRepository, adminUsernames, ttlHours,
                Clock.system(ZoneId.of("Asia/Shanghai")));
    }

    /** 兼容既有带 Clock 的构造器调用；会话上限取默认 10。 */
    public AuthService(
            UserRepository userRepository,
            AuthSessionRepository sessionRepository,
            String adminUsernames,
            long ttlHours,
            Clock clock) {
        this(userRepository, sessionRepository, adminUsernames, ttlHours, 10, clock);
    }

    /** 带会话上限的构造器；无事务管理器时跳过过期会话全局清理（纯单元测试）。 */
    public AuthService(
            UserRepository userRepository,
            AuthSessionRepository sessionRepository,
            String adminUsernames,
            long ttlHours,
            int maxSessionsPerUser,
            Clock clock) {
        this(userRepository, sessionRepository, adminUsernames, ttlHours, maxSessionsPerUser, clock, null);
    }

    @Autowired
    public AuthService(
            UserRepository userRepository,
            AuthSessionRepository sessionRepository,
            @Value("${bookstore.admin-usernames:}") String adminUsernames,
            @Value("${bookstore.auth.token-ttl-hours:12}") long ttlHours,
            @Value("${bookstore.auth.max-sessions-per-user:10}") int maxSessionsPerUser,
            Clock clock,
            PlatformTransactionManager transactionManager) {
        this.userRepository = userRepository;
        this.sessionRepository = sessionRepository;
        this.clock = clock;
        this.adminUsernames = Arrays.stream(adminUsernames.split(","))
                .map(String::trim).filter(s -> !s.isEmpty()).collect(Collectors.toSet());
        this.ttl = Duration.ofHours(Math.max(1, ttlHours));
        this.maxSessionsPerUser = Math.max(1, maxSessionsPerUser);
        if (transactionManager == null) {
            this.cleanupTransactionTemplate = null;
        } else {
            TransactionTemplate template = new TransactionTemplate(transactionManager);
            template.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
            this.cleanupTransactionTemplate = template;
        }
    }

    @Transactional
    public AuthResult login(LoginRequest request) {
        UserEntity user = userRepository.findByUsername(request.username().trim())
                .orElse(null);
        if (user == null) {
            // 时序对齐：查无此人也跑一次同成本 PBKDF2 校验再抛同样的 401，
            // 防用响应耗时差枚举用户名是否存在（文案一致还不够）。
            // legacy 明文行仍是快速校验路径，升级为哈希后自然对齐。
            PasswordHasher.verifyAgainstDummy(request.password());
            throw BusinessException.unauthorized("用户名或密码不正确");
        }
        if (!PasswordHasher.verify(request.password(), user.getPassword())) {
            throw BusinessException.unauthorized("用户名或密码不正确");
        }
        if (PasswordHasher.isLegacy(user.getPassword())) {
            try {
                user.setPassword(PasswordHasher.hash(request.password()));
                userRepository.save(user);
            } catch (RuntimeException e) {
                // Upgrade is best-effort; never fail a valid login because of an old narrow column.
            }
        }
        return issueSession(user);
    }

    @Transactional
    public AuthResult register(RegisterRequest request) {
        String username = request.username().trim();
        if (userRepository.findByUsername(username).isPresent()) {
            throw BusinessException.conflict("用户名已被注册，换一个试试");
        }
        UserEntity user = new UserEntity();
        user.setId(UUID.randomUUID().toString());
        user.setUsername(username);
        user.setPassword(PasswordHasher.hash(request.password()));
        user.setPhone(request.phone().trim());
        user.setCellphone(request.cellphone().trim());
        user.setEmail(request.email().trim());
        user.setAddress(request.address().trim());
        userRepository.save(user);
        return issueSession(user);
    }

    /** Returns null when the token is unknown or expired; expired rows are deleted on sight. */
    @Transactional
    public AuthSession authenticate(String token) {
        if (token == null || token.isBlank()) {
            return null;
        }
        AuthSessionEntity entity = sessionRepository.findByTokenHash(hashToken(token)).orElse(null);
        if (entity == null) {
            return null;
        }
        LocalDateTime now = LocalDateTime.now(clock);
        if (!entity.getExpiresAt().isAfter(now)) {
            sessionRepository.delete(entity);
            return null;
        }
        // Only renew once the remaining lifetime is at most half of the full TTL,
        // avoiding a database write on every single authenticated request.
        if (Duration.between(now, entity.getExpiresAt()).compareTo(ttl.dividedBy(2)) <= 0) {
            entity.setExpiresAt(now.plus(ttl));
            entity.setLastSeenAt(now);
            sessionRepository.save(entity);
        }
        return new AuthSession(token, entity.getUserId(), entity.getUsername(),
                entity.isAdmin(), entity.getExpiresAt().atZone(clock.getZone()).toInstant());
    }

    @Transactional
    public void logout(String token) {
        if (token == null || token.isBlank()) {
            return;
        }
        sessionRepository.findByTokenHash(hashToken(token)).ifPresent(sessionRepository::delete);
    }

    /**
     * Self-service profile edit. The target row is resolved from the authenticated session
     * (no userId is accepted from the request). Username stays immutable: it is snapshotted
     * into auth_session and orders, and changing it would break order ownership / session audit.
     */
    @Transactional
    public UserDto updateProfile(String userId, boolean admin, ProfileUpdateRequest request) {
        UserEntity user = ownUser(userId);
        user.setPhone(request.phone().trim());
        user.setCellphone(request.cellphone().trim());
        user.setEmail(request.email().trim());
        user.setAddress(request.address().trim());
        userRepository.save(user);
        return UserDto.from(user, admin);
    }

    /**
     * Self-service password change: verify the current password, store the new one with the
     * same PBKDF2 hasher used by register/login, then invalidate every OTHER persisted
     * session of this user while keeping the session that performed the change.
     * Only token hashes are compared; no password or token is ever logged.
     */
    @Transactional
    public void changePassword(String userId, String currentTokenHash, ChangePasswordRequest request) {
        UserEntity user = ownUser(userId);
        if (!PasswordHasher.verify(request.currentPassword(), user.getPassword())) {
            throw BusinessException.badRequest("当前密码不正确，请重新输入");
        }
        if (PasswordHasher.verify(request.newPassword(), user.getPassword())) {
            throw BusinessException.badRequest("新密码不能和当前密码相同，换一个试试");
        }
        user.setPassword(PasswordHasher.hash(request.newPassword()));
        userRepository.save(user);

        List<AuthSessionEntity> otherSessions = sessionRepository.findByUserId(userId).stream()
                .filter(row -> !currentTokenHash.equals(row.getTokenHash()))
                .toList();
        if (!otherSessions.isEmpty()) {
            sessionRepository.deleteAll(otherSessions);
        }
    }

    private UserEntity ownUser(String userId) {
        return userRepository.findById(userId)
                .orElseThrow(() -> BusinessException.unauthorized("请先登录后再操作"));
    }

    private AuthResult issueSession(UserEntity user) {
        purgeExpiredSessionsGlobally();
        boolean admin = adminUsernames.contains(user.getUsername());
        String token = randomToken();
        LocalDateTime now = LocalDateTime.now(clock);

        AuthSessionEntity session = new AuthSessionEntity();
        session.setId(UUID.randomUUID().toString());
        session.setTokenHash(hashToken(token));
        session.setUserId(user.getId());
        session.setUsername(user.getUsername());
        session.setAdmin(admin);
        session.setCreatedAt(now);
        session.setLastSeenAt(now);
        session.setExpiresAt(now.plus(ttl));
        sessionRepository.save(session);
        evictExcessSessions(user.getId(), session.getId());

        return new AuthResult(token, UserDto.from(user, admin));
    }

    /**
     * 每用户会话上限淘汰：总数超限时按 createdAt 升序（同刻 lastSeenAt 升序兜底，
     * 排序在数据库层）删最旧的超额行。刚发出的新会话按 id 排除在淘汰候选外——
     * 同刻时间戳或时钟偏差都不会把新会话排到前面误删，用户刚登录不会立刻被踢。
     * 只删该用户自己的行，不影响其他用户。
     */
    private void evictExcessSessions(String userId, String newSessionId) {
        List<AuthSessionEntity> sessions =
                sessionRepository.findByUserIdOrderByCreatedAtAscLastSeenAtAsc(userId);
        int excess = sessions.size() - maxSessionsPerUser;
        if (excess <= 0) {
            return;
        }
        List<AuthSessionEntity> evicted = sessions.stream()
                .filter(row -> !newSessionId.equals(row.getId()))
                .limit(excess)
                .toList();
        if (!evicted.isEmpty()) {
            sessionRepository.deleteAll(evicted);
        }
    }

    /**
     * 过期会话机会式全局清理：发新会话（登录/注册公共路径）时顺带批量删全部
     * expiresAt <= now 的行——含永不回来用户的过期行，不再只清登录者自己的。
     * 单独 REQUIRES_NEW 事务 + 单独 try/catch：清理失败只 warn，绝不回滚
     * 登录/注册。只记删除行数，不记 token/用户名。authenticate 热路径不触发，
     * 它已有「过期行见一行删一行」的行为。无事务管理器（纯单元测试）时跳过。
     */
    private void purgeExpiredSessionsGlobally() {
        if (cleanupTransactionTemplate == null) {
            return;
        }
        try {
            LocalDateTime now = LocalDateTime.now(clock);
            Integer purged = cleanupTransactionTemplate.execute(
                    status -> sessionRepository.deleteExpiredSessions(now));
            if (purged != null && purged > 0) {
                log.info("过期会话清理：删除 {} 行已过期登录会话", purged);
            }
        } catch (Exception e) {
            log.warn("过期会话清理失败（不影响本次登录）：error={}", e.toString());
        }
    }

    private static String randomToken() {
        byte[] bytes = new byte[32];
        new SecureRandom().nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    /** SHA-256 hex of a 256-bit random token; high entropy makes salting unnecessary. */
    public static String hashToken(String token) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
