package com.bookstore.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;
import javax.crypto.SecretKey;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * HS256 JWT 访问令牌服务。
 *
 * <p>令牌是无状态签名凭证（sub=用户 id、jti=服务端会话 id、username/admin 自定义声明），
 * 但本系统同时保留 auth_session 表：验签通过后仍要求 jti 对应的会话行存在，
 * 这样退出登录、改密踢掉其它设备、会话数上限淘汰都能立即生效，而不是等 JWT 自然过期。
 * 刷新令牌是独立的高熵随机串（不放进 JWT），由 RefreshTokenStore 保存哈希并轮换。</p>
 */
@Service
public class JwtTokenService {
    private static final Logger log = LoggerFactory.getLogger(JwtTokenService.class);
    public static final String TOKEN_TYPE = "Bearer";

    public record JwtClaims(
            String sessionId,
            String userId,
            String username,
            boolean admin,
            Instant issuedAt,
            Instant expiresAt) {}

    private final SecretKey key;
    private final Duration ttl;
    private final Clock clock;

    @Autowired
    public JwtTokenService(
            @Value("${bookstore.auth.jwt-secret:}") String secret,
            @Value("${bookstore.auth.token-ttl-hours:12}") long ttlHours,
            Clock clock) {
        if (secret == null || secret.isBlank()) {
            // 未配置时使用进程级随机密钥：重启后旧访问令牌自然失效，不会出现“默认弱密钥”上线。
            byte[] random = new byte[32];
            new java.security.SecureRandom().nextBytes(random);
            this.key = Keys.hmacShaKeyFor(random);
            log.warn("BOOKSTORE_JWT_SECRET 未配置，已生成进程级随机 JWT 密钥；重启后需要重新登录");
        } else {
            this.key = Keys.hmacShaKeyFor(sha256(secret.trim()));
        }
        this.ttl = Duration.ofHours(Math.max(1, ttlHours));
        this.clock = clock;
    }

    public String issue(String sessionId, String userId, String username, boolean admin) {
        return issue(sessionId, userId, username, admin, Instant.now(clock), ttl);
    }

    public String issue(String sessionId, String userId, String username, boolean admin,
                        Instant now, Duration validity) {
        Instant expiresAt = now.plus(validity);
        return Jwts.builder()
                .id(sessionId)
                .subject(userId)
                .claim("username", username)
                .claim("admin", admin)
                // jti 关联服务端会话；nonce 保证同一秒内刷新/重登录签出的 JWT 也不相同。
                .claim("nonce", UUID.randomUUID().toString())
                .issuedAt(Date.from(now))
                .expiration(Date.from(expiresAt))
                .signWith(key, Jwts.SIG.HS256)
                .compact();
    }

    /**
     * 验签并校验过期时间；任何签名错误、结构错误或过期都返回 null（不抛异常，
     * 避免把 JWT 库内部信息带进响应）。调用方据此回退 legacy 不透明令牌路径。
     */
    public JwtClaims parseOrNull(String token) {
        if (token == null || token.isBlank()) {
            return null;
        }
        try {
            Claims claims = Jwts.parser().verifyWith(key)
                    .clock(() -> Date.from(Instant.now(clock)))
                    .build()
                    .parseSignedClaims(token).getPayload();
            if (claims.getId() == null || claims.getSubject() == null
                    || claims.getExpiration() == null) {
                return null;
            }
            boolean admin = Boolean.TRUE.equals(claims.get("admin", Boolean.class));
            String username = claims.get("username", String.class);
            return new JwtClaims(claims.getId(), claims.getSubject(),
                    username == null ? "" : username, admin,
                    claims.getIssuedAt() == null ? null : claims.getIssuedAt().toInstant(),
                    claims.getExpiration().toInstant());
        } catch (JwtException | IllegalArgumentException e) {
            return null;
        }
    }

    /** 仅判断是否像三段式 JWT；是否有效必须再走 parseOrNull。 */
    public static boolean looksLikeJwt(String token) {
        if (token == null) return false;
        String[] parts = token.split("\\.", -1);
        return parts.length == 3 && parts[0].startsWith("eyJ") && !parts[0].isEmpty();
    }

    public Duration ttl() {
        return ttl;
    }

    private static byte[] sha256(String value) {
        try {
            return MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
