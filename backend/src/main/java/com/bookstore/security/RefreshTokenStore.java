package com.bookstore.security;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

/**
 * 刷新令牌存储：Redis 优先（多实例共享、自动过期），Redis 不可用时退回进程内
 * TTL 映射，保证本地演示/单测可用。Redis 中只保存 SHA-256 摘要，不保存明文令牌；
 * 按会话 id 额外维护集合，退出登录或改密踢设备时可一次撤销该会话的所有刷新令牌。
 */
@Service
public class RefreshTokenStore {
    private static final Logger log = LoggerFactory.getLogger(RefreshTokenStore.class);
    private static final String TOKEN_PREFIX = "bookstore:auth:refresh:";
    private static final String SESSION_PREFIX = "bookstore:auth:refresh-session:";

    private final StringRedisTemplate redis;
    private final Duration ttl;
    private final Map<String, LocalToken> local = new ConcurrentHashMap<>();
    private volatile boolean redisUsable;
    private volatile long nextRedisProbeAt;

    private record LocalToken(String sessionId, long expiresAtMillis) {}

    @Autowired
    public RefreshTokenStore(StringRedisTemplate redis,
                             @Value("${bookstore.auth.refresh-token-days:7}") long refreshDays) {
        this.redis = redis;
        this.redisUsable = redis != null;
        this.ttl = Duration.ofDays(Math.max(1, Math.min(90, refreshDays)));
    }

    /** 单测/无 Redis 环境直接使用本地存储的便捷构造器。 */
    public RefreshTokenStore() {
        this.redis = null;
        this.redisUsable = false;
        this.ttl = Duration.ofDays(7);
    }

    public void save(String rawToken, String sessionId) {
        String hash = hash(rawToken);
        if (canUseRedis()) {
            try {
                redis.opsForValue().set(TOKEN_PREFIX + hash, sessionId, ttl);
                redis.opsForSet().add(SESSION_PREFIX + sessionId, hash);
                redis.expire(SESSION_PREFIX + sessionId, ttl);
                local.remove(hash);
                return;
            } catch (RuntimeException e) {
                markRedisDown(e);
            }
        }
        local.put(hash, new LocalToken(sessionId, System.currentTimeMillis() + ttl.toMillis()));
    }

    /** 原子取出并删除（轮换/撤销后旧刷新令牌立即失效）。 */
    public Optional<String> consume(String rawToken) {
        if (rawToken == null || rawToken.isBlank()) return Optional.empty();
        String hash = hash(rawToken);
        LocalToken localToken = local.remove(hash);
        if (canUseRedis()) {
            try {
                String sessionId = redis.opsForValue().getAndDelete(TOKEN_PREFIX + hash);
                if (sessionId != null) {
                    redis.opsForSet().remove(SESSION_PREFIX + sessionId, hash);
                    return Optional.of(sessionId);
                }
            } catch (RuntimeException e) {
                markRedisDown(e);
            }
        }
        if (localToken != null && localToken.expiresAtMillis() > System.currentTimeMillis()) {
            return Optional.of(localToken.sessionId());
        }
        return Optional.empty();
    }

    public void revokeBySession(String sessionId) {
        if (sessionId == null || sessionId.isBlank()) return;
        if (canUseRedis()) {
            try {
                Set<String> hashes = redis.opsForSet().members(SESSION_PREFIX + sessionId);
                if (hashes != null && !hashes.isEmpty()) {
                    redis.delete(hashes.stream().map(h -> TOKEN_PREFIX + h).toList());
                }
                redis.delete(SESSION_PREFIX + sessionId);
            } catch (RuntimeException e) {
                markRedisDown(e);
            }
        }
        local.entrySet().removeIf(entry -> sessionId.equals(entry.getValue().sessionId()));
    }

    public void revoke(String rawToken) {
        if (rawToken == null || rawToken.isBlank()) return;
        String hash = hash(rawToken);
        local.remove(hash);
        if (canUseRedis()) {
            try {
                String sessionId = redis.opsForValue().getAndDelete(TOKEN_PREFIX + hash);
                if (sessionId != null) {
                    redis.opsForSet().remove(SESSION_PREFIX + sessionId, hash);
                }
            } catch (RuntimeException e) {
                markRedisDown(e);
            }
        }
    }

    public boolean usingRedis() {
        return canUseRedis();
    }

    private boolean canUseRedis() {
        if (redis == null) return false;
        if (redisUsable) return true;
        long now = System.currentTimeMillis();
        if (now < nextRedisProbeAt) return false;
        // 失败后退避 15 秒再试，避免 Redis 宕机时每个登录请求都等待连接超时。
        nextRedisProbeAt = now + 15_000;
        redisUsable = true;
        return true;
    }

    private void markRedisDown(RuntimeException e) {
        redisUsable = false;
        nextRedisProbeAt = System.currentTimeMillis() + 15_000;
        log.warn("Redis 刷新令牌存储不可用，改为进程内 TTL 兜底：{}", e.getClass().getSimpleName());
    }

    public static String hash(String rawToken) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(rawToken.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
