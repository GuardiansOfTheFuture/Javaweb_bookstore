package com.bookstore.service;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import jakarta.annotation.PostConstruct;
import java.time.Duration;
import java.util.Collection;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

/**
 * 内容缓存：Redis 为主（多实例共享、TTL 自动过期），Caffeine 为本地兜底。
 * Redis 连接失败时自动降级为本地缓存并短退避重试，缓存旁路绝不拖垮正常请求；
 * 写操作（创建活动、领券、核销、取消订单）都会同时驱逐 Redis 与本地 key。
 *
 * <p>只缓存可容忍短暂不一致的展示数据（营销列表、用户券包等），库存扣减、
 * 优惠券抢占、订单创建永远走数据库条件更新或 Redis 原子脚本，不从缓存做写决策。</p>
 */
@Service
public class ContentCache {
    private static final Logger log = LoggerFactory.getLogger(ContentCache.class);
    private static final String KEY_PREFIX = "bookstore:cache:";

    private final StringRedisTemplate redis;
    private final boolean redisEnabled;
    private final Cache<String, String> local;
    private volatile boolean redisUsable;
    private volatile long nextProbeAt;

    @Autowired
    public ContentCache(StringRedisTemplate redis,
                        @Value("${bookstore.cache.redis-enabled:true}") boolean redisEnabled,
                        @Value("${bookstore.cache.marketing-ttl-seconds:30}") long ttlSeconds) {
        this.redis = redis;
        this.redisEnabled = redisEnabled && redis != null;
        this.redisUsable = this.redisEnabled;
        this.local = Caffeine.newBuilder()
                .maximumSize(2_000)
                .expireAfterWrite(Duration.ofSeconds(Math.max(1, ttlSeconds)))
                .build();
    }

    @PostConstruct
    void probe() {
        if (!redisEnabled) return;
        try {
            if (redis.getConnectionFactory() != null) {
                try (var connection = redis.getConnectionFactory().getConnection()) {
                    connection.ping();
                }
            }
        } catch (RuntimeException e) {
            redisUsable = false;
            nextProbeAt = System.currentTimeMillis() + 30_000;
            log.info("Redis 缓存不可用，营销数据使用 Caffeine 本地缓存：{}", e.getClass().getSimpleName());
        }
    }

    public Optional<String> get(String key) {
        if (canUseRedis()) {
            try {
                String value = redis.opsForValue().get(KEY_PREFIX + key);
                if (value != null) {
                    local.put(key, value);
                    return Optional.of(value);
                }
            } catch (RuntimeException e) {
                markDown(e);
            }
        }
        return Optional.ofNullable(local.getIfPresent(key));
    }

    public void put(String key, String value, Duration ttl) {
        if (value == null) return;
        local.put(key, value);
        if (canUseRedis()) {
            try {
                redis.opsForValue().set(KEY_PREFIX + key, value, ttl);
            } catch (RuntimeException e) {
                markDown(e);
            }
        }
    }

    public void evict(String key) {
        local.invalidate(key);
        if (canUseRedis()) {
            try {
                redis.delete(KEY_PREFIX + key);
            } catch (RuntimeException e) {
                markDown(e);
            }
        }
    }

    public void evictAll(Collection<String> keys) {
        keys.forEach(local::invalidate);
        if (keys.isEmpty() || !canUseRedis()) return;
        try {
            redis.delete(keys.stream().map(key -> KEY_PREFIX + key).toList());
        } catch (RuntimeException e) {
            markDown(e);
        }
    }

    public String backendMode() {
        return canUseRedis() ? "redis" : "caffeine-fallback";
    }

    private boolean canUseRedis() {
        if (!redisEnabled) return false;
        if (redisUsable) return true;
        long now = System.currentTimeMillis();
        if (now < nextProbeAt) return false;
        nextProbeAt = now + 30_000;
        redisUsable = true;
        return true;
    }

    private void markDown(RuntimeException e) {
        redisUsable = false;
        nextProbeAt = System.currentTimeMillis() + 30_000;
        log.warn("Redis 缓存操作失败，降级为 Caffeine 本地缓存：{}", e.getClass().getSimpleName());
    }
}
