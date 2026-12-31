package com.bookstore.service;

import com.bookstore.common.BusinessException;
import com.bookstore.domain.SeckillActivityEntity;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

/**
 * Redis 秒杀库存核心：全部 key 使用同一个 hash tag（{seckill}）以便 Redis Cluster
 * 下多 key Lua 脚本落在同一 slot。库存预扣、一人限购、requestId 幂等与状态写入在一个
 * Lua 脚本中原子完成，任何并发请求都不会超卖；消息投递失败/消费失败通过补偿脚本
 * 归还库存与限购额度，状态保留为 FAILED 供前端轮询。
 */
@Service
public class SeckillRedisStockService {
    private static final Logger log = LoggerFactory.getLogger(SeckillRedisStockService.class);
    private static final String PREFIX = "bookstore:{seckill}:";
    private static final String STOCK_PREFIX = PREFIX + "stock:";
    private static final String USER_PREFIX = PREFIX + "user:";
    private static final String REQUEST_PREFIX = PREFIX + "req:";
    private static final String STATUS_PREFIX = PREFIX + "status:";

    /** 返回码：0 成功；1 售罄；2 重复 requestId；3 超限购；4 未开始；5 已结束；6 未预热。 */
    private static final DefaultRedisScript<Long> RESERVE_SCRIPT = new DefaultRedisScript<>("""
            local stockKey = KEYS[1]
            local userKey = KEYS[2]
            local requestKey = KEYS[3]
            local statusKey = KEYS[4]
            local userId = ARGV[1]
            local quantity = tonumber(ARGV[2])
            local limit = tonumber(ARGV[3])
            local startsAt = tonumber(ARGV[4])
            local endsAt = tonumber(ARGV[5])
            local ttl = tonumber(ARGV[6])
            local activityId = ARGV[7]
            local requestId = ARGV[8]
            if redis.call('EXISTS', requestKey) == 1 then
                return 2
            end
            local now = tonumber(redis.call('TIME')[1])
            if now < startsAt then
                return 4
            end
            if now >= endsAt then
                return 5
            end
            local stock = tonumber(redis.call('HGET', stockKey, 'stock'))
            if stock == nil then
                return 6
            end
            if stock < quantity then
                return 1
            end
            local bought = tonumber(redis.call('HGET', userKey, userId) or '0')
            if bought + quantity > limit then
                return 3
            end
            redis.call('HINCRBY', stockKey, 'stock', -quantity)
            redis.call('HINCRBY', userKey, userId, quantity)
            redis.call('SET', requestKey, userId, 'EX', ttl)
            redis.call('HSET', statusKey, 'status', 'QUEUED', 'activityId', activityId,
                'userId', userId, 'requestId', requestId, 'message', '排队中，正在创建订单')
            redis.call('EXPIRE', statusKey, ttl)
            redis.call('EXPIRE', stockKey, ttl)
            redis.call('EXPIRE', userKey, ttl)
            return 0
            """, Long.class);

    /** 初始化（仅当库存 key 不存在时写入）：支持 Redis 重启后根据数据库已处理请求重建限购计数。 */
    private static final DefaultRedisScript<Long> WARMUP_SCRIPT = new DefaultRedisScript<>("""
            if redis.call('EXISTS', KEYS[1]) == 1 then
                return 0
            end
            redis.call('HSET', KEYS[1], 'stock', ARGV[1], 'status', 'ACTIVE')
            local i = 3
            while i <= #ARGV do
                redis.call('HSET', KEYS[2], ARGV[i - 1], ARGV[i])
                i = i + 2
            end
            redis.call('EXPIRE', KEYS[1], ARGV[2])
            redis.call('EXPIRE', KEYS[2], ARGV[2])
            return 1
            """, Long.class);

    /** MQ 投递失败补偿：删除请求占位，恢复库存与限购额度，客户端可安全用同一 requestId 重试。 */
    private static final DefaultRedisScript<Long> ROLLBACK_PUBLISH_SCRIPT = new DefaultRedisScript<>("""
            local current = redis.call('HGET', KEYS[4], 'status')
            if current ~= 'QUEUED' then
                return -1
            end
            if redis.call('GET', KEYS[3]) ~= ARGV[1] then
                return -1
            end
            redis.call('HINCRBY', KEYS[1], 'stock', tonumber(ARGV[2]))
            local left = redis.call('HINCRBY', KEYS[2], ARGV[1], -tonumber(ARGV[2]))
            if left <= 0 then
                redis.call('HDEL', KEYS[2], ARGV[1])
            end
            redis.call('DEL', KEYS[3], KEYS[4])
            return 1
            """, Long.class);

    /** 消费失败补偿：库存与限购额度归还，但保留请求占位并把状态写为 FAILED 供前端查询。 */
    private static final DefaultRedisScript<Long> RELEASE_AND_FAIL_SCRIPT = new DefaultRedisScript<>("""
            local current = redis.call('HGET', KEYS[4], 'status')
            if current == 'FAILED' or current == 'SUCCESS' then
                return 0
            end
            if redis.call('GET', KEYS[3]) ~= ARGV[1] then
                return 0
            end
            redis.call('HINCRBY', KEYS[1], 'stock', tonumber(ARGV[2]))
            local left = redis.call('HINCRBY', KEYS[2], ARGV[1], -tonumber(ARGV[2]))
            if left <= 0 then
                redis.call('HDEL', KEYS[2], ARGV[1])
            end
            redis.call('HSET', KEYS[4], 'status', 'FAILED', 'message', ARGV[3])
            return 1
            """, Long.class);

    /**
     * 取消秒杀订单补偿：仅当前状态 SUCCESS 时执行（重复执行不重复加库存）。
     * ARGV[3]=1 时库存与限购额度归还活动池（活动进行中）；=0 时只同步状态为
     * CANCELLED（活动已结束/已停用，库存已回补图书库存）。
     */
    private static final DefaultRedisScript<Long> RELEASE_AFTER_CANCEL_SCRIPT = new DefaultRedisScript<>("""
            local current = redis.call('HGET', KEYS[4], 'status')
            if current ~= 'SUCCESS' then
                return 0
            end
            if redis.call('GET', KEYS[3]) ~= ARGV[1] then
                return 0
            end
            if ARGV[3] == '1' then
                redis.call('HINCRBY', KEYS[1], 'stock', tonumber(ARGV[2]))
                local left = redis.call('HINCRBY', KEYS[2], ARGV[1], -tonumber(ARGV[2]))
                if left <= 0 then
                    redis.call('HDEL', KEYS[2], ARGV[1])
                end
            end
            redis.call('HSET', KEYS[4], 'status', 'CANCELLED', 'message', '订单已取消，库存已归还')
            return 1
            """, Long.class);

    private static final DefaultRedisScript<Long> COMPLETE_SCRIPT = new DefaultRedisScript<>("""
            redis.call('HSET', KEYS[1], 'status', 'SUCCESS', 'orderId', ARGV[1], 'message', '下单成功')
            return 1
            """, Long.class);

    private final StringRedisTemplate redis;
    private final Clock clock;

    public SeckillRedisStockService(StringRedisTemplate redis, Clock clock) {
        this.redis = redis;
        this.clock = clock;
    }

    /** 预热活动库存；返回 1=本次写入，0=已存在未覆盖（多实例/重启安全）。 */
    public long warmup(SeckillActivityEntity activity, Map<String, Integer> userQuantities) {
        List<String> args = new ArrayList<>();
        args.add(String.valueOf(activity.getAvailableStock()));
        args.add(String.valueOf(ttlSeconds(activity)));
        userQuantities.forEach((userId, qty) -> {
            args.add(userId);
            args.add(String.valueOf(qty));
        });
        try {
            Long result = redis.execute(WARMUP_SCRIPT,
                    List.of(stockKey(activity.getId()), userKey(activity.getId())),
                    args.toArray());
            return result == null ? 0 : result;
        } catch (RuntimeException e) {
            throw redisUnavailable(e);
        }
    }

    public long reserve(SeckillActivityEntity activity, String userId, String requestId, int quantity) {
        long startsAt = activity.getStartsAt().atZone(clock.getZone()).toEpochSecond();
        long endsAt = activity.getEndsAt().atZone(clock.getZone()).toEpochSecond();
        long ttl = scheduledTtlSeconds(activity);
        try {
            Long result = redis.execute(RESERVE_SCRIPT, keys(activity.getId(), requestId),
                    userId, String.valueOf(quantity), String.valueOf(activity.getPerUserLimit()),
                    String.valueOf(startsAt), String.valueOf(endsAt), String.valueOf(ttl),
                    activity.getId(), requestId);
            return result == null ? -1 : result;
        } catch (RuntimeException e) {
            throw redisUnavailable(e);
        }
    }

    /**
     * MQ 投递异常后的补偿：仅当状态仍为 QUEUED 时恢复库存/限购并删除请求占位；
     * 返回 1=已回滚，-1=消费者已完成/失败（不能再回滚），0=无匹配占位。
     */
    public long rollbackAfterPublishFailure(String activityId, String requestId, String userId, int quantity) {
        try {
            Long result = redis.execute(ROLLBACK_PUBLISH_SCRIPT, keys(activityId, requestId),
                    userId, String.valueOf(quantity));
            return result == null ? 0 : result;
        } catch (RuntimeException e) {
            log.warn("回滚 Redis 秒杀预扣失败（请求 {}）：{}", requestId, e.getClass().getSimpleName());
            return 0;
        }
    }

    public void releaseAndFail(String activityId, String requestId, String userId,
                               int quantity, String message) {
        try {
            redis.execute(RELEASE_AND_FAIL_SCRIPT, keys(activityId, requestId),
                    userId, String.valueOf(quantity), truncate(message, 180));
        } catch (RuntimeException e) {
            log.warn("回滚 Redis 秒杀预扣并标记失败时异常（请求 {}）：{}", requestId, e.getClass().getSimpleName());
        }
    }

    /** 取消秒杀订单后同步 Redis（DB 事务提交后调用）：失败只 warn，DB 为准。 */
    public void releaseAfterOrderCancel(String activityId, String requestId, String userId,
                                        int quantity, boolean restoreStock) {
        try {
            redis.execute(RELEASE_AFTER_CANCEL_SCRIPT, keys(activityId, requestId),
                    userId, String.valueOf(quantity), restoreStock ? "1" : "0");
        } catch (RuntimeException e) {
            log.warn("取消秒杀订单同步 Redis 库存时异常（请求 {}）：{}",
                    requestId, e.getClass().getSimpleName());
        }
    }

    public void markSuccess(String activityId, String requestId, String orderId) {
        try {
            redis.execute(COMPLETE_SCRIPT, List.of(statusKey(requestId)), orderId);
        } catch (RuntimeException e) {
            // 状态更新失败不影响数据库订单；轮询会自动回源数据库 seckill_request。
            log.warn("更新 Redis 秒杀成功状态失败（请求 {}）：{}", requestId, e.getClass().getSimpleName());
        }
    }

    public Integer stockLeft(String activityId) {
        try {
            Object value = redis.opsForHash().get(stockKey(activityId), "stock");
            return value == null ? null : Integer.parseInt(value.toString());
        } catch (RuntimeException e) {
            log.warn("读取 Redis 秒杀库存失败：{}", e.getClass().getSimpleName());
            return null;
        }
    }

    public Map<String, String> readStatus(String requestId) {
        try {
            Map<Object, Object> entries = redis.opsForHash().entries(statusKey(requestId));
            if (entries.isEmpty()) return Map.of();
            Map<String, String> result = new LinkedHashMap<>();
            entries.forEach((k, v) -> result.put(String.valueOf(k), String.valueOf(v)));
            return result;
        } catch (RuntimeException e) {
            log.warn("读取 Redis 秒杀请求状态失败：{}", e.getClass().getSimpleName());
            return Map.of();
        }
    }

    public void deleteActivityState(String activityId) {
        try {
            redis.delete(List.of(stockKey(activityId), userKey(activityId)));
        } catch (RuntimeException e) {
            log.warn("清理活动 Redis 秒杀状态失败：{}", e.getClass().getSimpleName());
        }
    }

    private List<String> keys(String activityId, String requestId) {
        return List.of(stockKey(activityId), userKey(activityId),
                REQUEST_PREFIX + requestId, statusKey(requestId));
    }

    private String stockKey(String activityId) { return STOCK_PREFIX + activityId; }
    private String userKey(String activityId) { return USER_PREFIX + activityId; }
    private String statusKey(String requestId) { return STATUS_PREFIX + requestId; }

    /** 活动结束后仍保留 1 天供状态轮询/审计，最少保留 1 小时。 */
    private long ttlSeconds(SeckillActivityEntity activity) {
        long remaining = Duration.between(LocalDateTime.now(clock), activity.getEndsAt()).getSeconds();
        return Math.max(3600, remaining + 86_400);
    }

    /** 新请求占位 TTL：到活动结束+1 天，至少 1 小时，同时限制最长 90 天内。 */
    private long scheduledTtlSeconds(SeckillActivityEntity activity) {
        long remaining = Duration.between(LocalDateTime.now(clock), activity.getEndsAt()).getSeconds();
        return Math.max(3600, Math.min(90L * 86_400, remaining + 86_400));
    }

    private BusinessException redisUnavailable(RuntimeException e) {
        log.error("Redis 秒杀预扣失败：{}", e.getClass().getSimpleName());
        return new BusinessException(503, "秒杀通道暂时繁忙，请稍后重试");
    }

    private static String truncate(String value, int max) {
        if (value == null) return "";
        return value.length() <= max ? value : value.substring(0, max);
    }
}
