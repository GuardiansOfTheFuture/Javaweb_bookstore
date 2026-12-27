package com.bookstore.security;

import com.bookstore.common.BusinessException;
import com.bookstore.domain.AuthSessionEntity;
import com.bookstore.domain.UserEntity;
import com.bookstore.dto.AuthRequests.LoginRequest;
import com.bookstore.dto.AuthRequests.RegisterRequest;
import com.bookstore.dto.UserDto;
import com.bookstore.repository.AuthSessionRepository;
import com.bookstore.repository.UserRepository;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Bearer-token authentication backed by the auth_session table (shared across restarts
 * and instances). The browser receives a 256-bit random token; only its SHA-256 hex hash
 * is persisted. Authentication hashes the presented token and looks up the row.
 *
 * Sliding renewal is throttled: a session is only extended when its remaining lifetime
 * falls to half of the configured TTL (or less), so steady traffic does one write per
 * half-TTL instead of one write per request.
 */
@Service
public class AuthService {
    /** Returned on successful login/register; user never contains a password hash. */
    public record AuthResult(String token, UserDto user) {}

    private final UserRepository userRepository;
    private final AuthSessionRepository sessionRepository;
    private final Set<String> adminUsernames;
    private final Duration ttl;

    public AuthService(
            UserRepository userRepository,
            AuthSessionRepository sessionRepository,
            @Value("${bookstore.admin-usernames:}") String adminUsernames,
            @Value("${bookstore.auth.token-ttl-hours:12}") long ttlHours) {
        this.userRepository = userRepository;
        this.sessionRepository = sessionRepository;
        this.adminUsernames = Arrays.stream(adminUsernames.split(","))
                .map(String::trim).filter(s -> !s.isEmpty()).collect(Collectors.toSet());
        this.ttl = Duration.ofHours(Math.max(1, ttlHours));
    }

    @Transactional
    public AuthResult login(LoginRequest request) {
        UserEntity user = userRepository.findByUsername(request.username().trim())
                .orElseThrow(() -> BusinessException.unauthorized("用户名或密码不正确"));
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
        cleanupExpiredSessions(user.getId());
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
        LocalDateTime now = LocalDateTime.now();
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
                entity.isAdmin(), entity.getExpiresAt().atZone(ZoneId.systemDefault()).toInstant());
    }

    @Transactional
    public void logout(String token) {
        if (token == null || token.isBlank()) {
            return;
        }
        sessionRepository.findByTokenHash(hashToken(token)).ifPresent(sessionRepository::delete);
    }

    private AuthResult issueSession(UserEntity user) {
        boolean admin = adminUsernames.contains(user.getUsername());
        String token = randomToken();
        LocalDateTime now = LocalDateTime.now();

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

        return new AuthResult(token, UserDto.from(user, admin));
    }

    /** 顺带清理：登录时删除该用户已过期的会话行，无需定时任务框架。 */
    private void cleanupExpiredSessions(String userId) {
        var expired = sessionRepository.findByUserIdAndExpiresAtBefore(userId, LocalDateTime.now());
        if (!expired.isEmpty()) {
            sessionRepository.deleteAll(expired);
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
