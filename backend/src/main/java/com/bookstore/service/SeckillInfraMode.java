package com.bookstore.service;

import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.stereotype.Component;

/**
 * 启动时探测秒杀基础设施并固定通道，避免运行中 Redis/数据库两条扣减链路混用造成超卖：
 * <ul>
 *   <li>Redis 可用：Lua 原子校验并预扣库存，MQ 只负责异步落单；Redis 运行中故障时返回 503，不静默切换到 DB 扣减。</li>
 *   <li>Redis 不可用或关闭：数据库条件更新扣减活动库存（本地演示/自动化测试路径）。</li>
 *   <li>RabbitMQ 启用且连接成功：异步订单走 RabbitMQ；否则走进程内队列（秒杀仍异步落单，便于单机演示）。</li>
 * </ul>
 * Redis/缓存的展示层缓存与这里独立：ContentCache 可随时降级到 Caffeine，不影响库存一致性。
 */
@Component
public class SeckillInfraMode {
    private static final Logger log = LoggerFactory.getLogger(SeckillInfraMode.class);

    private final boolean redisEnabled;
    private final boolean mqEnabled;
    private final RedisConnectionFactory redisConnectionFactory;
    private final org.springframework.amqp.rabbit.connection.ConnectionFactory rabbitConnectionFactory;
    private boolean redisUp;
    private boolean rabbitUp;

    @Autowired
    public SeckillInfraMode(
            @Value("${bookstore.seckill.redis-enabled:true}") boolean redisEnabled,
            @Value("${bookstore.mq.enabled:false}") boolean mqEnabled,
            RedisConnectionFactory redisConnectionFactory,
            org.springframework.amqp.rabbit.connection.ConnectionFactory rabbitConnectionFactory) {
        this.redisEnabled = redisEnabled;
        this.mqEnabled = mqEnabled;
        this.redisConnectionFactory = redisConnectionFactory;
        this.rabbitConnectionFactory = rabbitConnectionFactory;
    }

    @PostConstruct
    void probe() {
        if (redisEnabled) {
            try (RedisConnection connection = redisConnectionFactory.getConnection()) {
                connection.ping();
                redisUp = true;
                log.info("秒杀 Redis 预扣通道已启用");
            } catch (RuntimeException e) {
                redisUp = false;
                log.warn("启动探测 Redis 失败，秒杀降级为数据库条件扣减：{}", e.getClass().getSimpleName());
            }
        } else {
            log.info("秒杀 Redis 通道按配置关闭，使用数据库条件扣减");
        }
        if (mqEnabled) {
            try {
                org.springframework.amqp.rabbit.connection.Connection connection =
                        rabbitConnectionFactory.createConnection();
                connection.close();
                rabbitUp = true;
                log.info("秒杀 RabbitMQ 异步下单通道已启用");
            } catch (RuntimeException e) {
                rabbitUp = false;
                log.warn("启动探测 RabbitMQ 失败，秒杀订单改用进程内队列：{}", e.getClass().getSimpleName());
            }
        } else {
            log.info("RabbitMQ 未启用，秒杀订单使用进程内队列（异步落单）");
        }
    }

    public boolean useRedis() { return redisUp; }
    public boolean useRabbit() { return rabbitUp; }
    public boolean redisConfigured() { return redisEnabled; }
    public boolean mqEnabled() { return mqEnabled; }

    /** 实际通道：redis/db + rabbitmq/local。 */
    public String channel() {
        return (redisUp ? "redis" : "db") + "+" + (rabbitUp ? "rabbitmq" : "local");
    }
}
