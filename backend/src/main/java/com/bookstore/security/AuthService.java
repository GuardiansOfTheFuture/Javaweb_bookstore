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
import java.util.Optional;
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

    /**
     * 登录/注册/刷新统一响应：token 为 HS256 JWT 访问令牌，refreshToken 为独立随机刷新令牌
     * （服务端只存哈希，按会话可整体撤销）。user 永远不包含密码哈希。
     */
    public record AuthResult(String token, String refreshToken, long expiresIn, String tokenType, UserDto user) {
        /** 兼容旧代码/旧测试的两参构造（刷新令牌可为空）。 */
        public AuthResult(String token, UserDto user) {
            this(token, null, 0, JwtTokenService.TOKEN_TYPE, user);
        }
    }

    private final UserRepository userRepository;
    private final AuthSessionRepository sessionRepository;
    private final Set<String> adminUsernames;
    private final Duration ttl;
    private final int maxSessionsPerUser;
    private final Clock clock;
    /** 过期会话全局清理的独立事务（REQUIRES_NEW）；纯单元测试构造传 null 时跳过清理。 */
    private final TransactionTemplate cleanupTransactionTemplate;
    /** JWT 签发/验签服务；旧构造器（纯单测）使用固定测试密钥的本地实例。 */
    private JwtTokenService jwtTokenService;
    /** 刷新令牌存储（Redis 优先、进程内 TTL 兜底）；旧构造器使用本地存储。 */
    private RefreshTokenStore refreshTokenStore;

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
            PlatformTransactionManager transactionManager,
            JwtTokenService jwtTokenService,
            RefreshTokenStore refreshTokenStore) {
        this.userRepository = userRepository;
        this.sessionRepository = sessionRepository;
        this.clock = clock;
        this.adminUsernames = Arrays.stream(adminUsernames.split(","))
                .map(String::trim).filter(s -> !s.isEmpty()).collect(Collectors.toSet());
        this.ttl = Duration.ofHours(Math.max(1, ttlHours));
        this.maxSessionsPerUser = Math.max(1, maxSessionsPerUser);
        this.jwtTokenService = jwtTokenService != null ? jwtTokenService
                : new JwtTokenService("bookstore-local-test-jwt-secret", Math.max(1, ttlHours), clock);
        this.refreshTokenStore = refreshTokenStore != null ? refreshTokenStore : new RefreshTokenStore();
        if (transactionManager == null) {
            this.cleanupTransactionTemplate = null;
        } else {
            TransactionTemplate template = new TransactionTemplate(transactionManager);
            template.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
            this.cleanupTransactionTemplate = template;
        }
    }

    /** 不带 JWT/刷新存储的主构造（既有单测/旧代码调用）：内部创建本地 HMAC 测试密钥与本地刷新存储。 */
    public AuthService(
            UserRepository userRepository,
            AuthSessionRepository sessionRepository,
            String adminUsernames,
            long ttlHours,
            int maxSessionsPerUser,
            Clock clock,
            PlatformTransactionManager transactionManager) {
        this(userRepository, sessionRepository, adminUsernames, ttlHours,
                maxSessionsPerUser, clock, transactionManager,
                new JwtTokenService("bookstore-local-test-jwt-secret", Math.max(1, ttlHours), clock),
                new RefreshTokenStore());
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

    /**
     * 认证入口：新令牌为 HS256 JWT，旧版不透明随机令牌继续兼容读取（滚动升级/旧会话不立刻失效）。
     * JWT 先验签+校验 exp，再要求 jti 对应会话行存在且未过期；不透明令牌走哈希查表。
     * 返回 null 表示未认证；已过期的会话行在确认过期时删除并撤销刷新令牌。
     */
    @Transactional
    public AuthSession authenticate(String token) {
        if (token == null || token.isBlank()) {
            return null;
        }
        if (JwtTokenService.looksLikeJwt(token)) {
            return authenticateJwt(token);
        }
        AuthSessionEntity entity = sessionRepository.findByTokenHash(hashToken(token)).orElse(null);
        if (entity == null) {
            return null;
        }
        LocalDateTime now = LocalDateTime.now(clock);
        if (!entity.getExpiresAt().isAfter(now)) {
            sessionRepository.delete(entity);
            refreshTokenStore.revokeBySession(entity.getId());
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

    private AuthSession authenticateJwt(String token) {
        JwtTokenService.JwtClaims claims = jwtTokenService.parseOrNull(token);
        if (claims == null) {
            // 签名不合法 / 已过期：不删除会话行，保留给刷新令牌换发新访问令牌；
            // 真正过期的会话行由登录时机会式全局清理。
            return null;
        }
        AuthSessionEntity entity = sessionRepository.findByTokenHash(hashToken(token)).orElse(null);
        if (entity == null || !entity.getId().equals(claims.sessionId())
                || !entity.getUserId().equals(claims.userId())) {
            return null;
        }
        LocalDateTime now = LocalDateTime.now(clock);
        if (!entity.getExpiresAt().isAfter(now)) {
            sessionRepository.delete(entity);
            refreshTokenStore.revokeBySession(entity.getId());
            return null;
        }
        // 剩余寿命不足一半时滑动续期（与新 JWT 的 exp 对齐），避免每请求都写库。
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
        sessionRepository.findByTokenHash(hashToken(token)).ifPresent(entity -> {
            refreshTokenStore.revokeBySession(entity.getId());
            sessionRepository.delete(entity);
        });
    }

    /**
     * 刷新令牌轮换：消费旧刷新令牌 → 校验对应会话仍有效 → 签发新 JWT（同会话 id，
     * 写入新 token_hash，旧访问令牌随即失效）→ 保存新刷新令牌。旧刷新令牌只能使用一次，
     * 重复使用直接 401；刷新接口本身不加 @RequireAuth，因为访问令牌可能已过期。
     */
    @Transactional
    public AuthResult refresh(String refreshToken) {
        if (refreshToken == null || refreshToken.isBlank()) {
            throw BusinessException.unauthorized("登录已过期，请重新登录");
        }
        String sessionId = refreshTokenStore.consume(refreshToken)
                .orElseThrow(() -> BusinessException.unauthorized("登录已过期，请重新登录"));
        AuthSessionEntity entity = sessionRepository.findById(sessionId).orElse(null);
        LocalDateTime now = LocalDateTime.now(clock);
        if (entity == null || !entity.getExpiresAt().isAfter(now)) {
            if (entity != null) {
                sessionRepository.delete(entity);
            }
            refreshTokenStore.revokeBySession(sessionId);
            throw BusinessException.unauthorized("登录已过期，请重新登录");
        }
        String accessToken = jwtTokenService.issue(entity.getId(), entity.getUserId(),
                entity.getUsername(), entity.isAdmin());
        entity.setTokenHash(hashToken(accessToken));
        entity.setExpiresAt(now.plus(ttl));
        entity.setLastSeenAt(now);
        sessionRepository.save(entity);
        String nextRefresh = randomRefreshToken();
        refreshTokenStore.save(nextRefresh, entity.getId());
        return new AuthResult(accessToken, nextRefresh, ttl.toSeconds(),
                JwtTokenService.TOKEN_TYPE, UserDto.from(ownUser(entity.getUserId()), entity.isAdmin()));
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
            otherSessions.forEach(row -> refreshTokenStore.revokeBySession(row.getId()));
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
        LocalDateTime now = LocalDateTime.now(clock);

        AuthSessionEntity session = new AuthSessionEntity();
        session.setId(UUID.randomUUID().toString());
        // 先用会话 id 签发 JWT，再把 JWT 的 SHA-256 摘要落到 token_hash：
        // 浏览器只拿 JWT，数据库仍只保存摘要；退出/改密删除会话行即可让 JWT 立即失效。
        String token = jwtTokenService.issue(session.getId(), user.getId(), user.getUsername(), admin);
        session.setTokenHash(hashToken(token));
        session.setUserId(user.getId());
        session.setUsername(user.getUsername());
        session.setAdmin(admin);
        session.setCreatedAt(now);
        session.setLastSeenAt(now);
        session.setExpiresAt(now.plus(ttl));
        sessionRepository.save(session);
        evictExcessSessions(user.getId(), session.getId());

        String refreshToken = randomRefreshToken();
        refreshTokenStore.save(refreshToken, session.getId());
        return new AuthResult(token, refreshToken, ttl.toSeconds(),
                JwtTokenService.TOKEN_TYPE, UserDto.from(user, admin));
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
            evicted.forEach(row -> refreshTokenStore.revokeBySession(row.getId()));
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

    private static String randomRefreshToken() {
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
