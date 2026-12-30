package com.bookstore.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * RabbitMQ 秒杀订单监听器。仅在 bookstore.mq.enabled=true 时注册；
 * 监听容器 auto-startup 与同一配置开关联动（application.yml），避免未启用时反复重连。
 */
@Component
@ConditionalOnProperty(name = "bookstore.mq.enabled", havingValue = "true")
public class SeckillRabbitListener {
    private static final Logger log = LoggerFactory.getLogger(SeckillRabbitListener.class);
    private final SeckillOrderProcessor processor;
    private final ObjectMapper objectMapper;

    public SeckillRabbitListener(SeckillOrderProcessor processor, ObjectMapper objectMapper) {
        this.processor = processor;
        this.objectMapper = objectMapper;
    }

    @RabbitListener(queues = "${bookstore.mq.queue:bookstore.seckill.orders}")
    public void onMessage(String body) {
        try {
            SeckillMessage message = objectMapper.readValue(body, SeckillMessage.class);
            processor.process(message);
        } catch (Exception e) {
            // 解析失败/处理异常只记录（处理后失败已落库 FAILED 并回滚库存）；不重新入队造成毒消息循环。
            log.error("RabbitMQ 秒杀消息处理异常：{}", e.toString());
        }
    }
}
