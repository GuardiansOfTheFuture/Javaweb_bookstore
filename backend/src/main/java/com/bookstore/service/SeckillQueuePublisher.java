package com.bookstore.service;

import com.bookstore.common.BusinessException;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.AmqpException;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * 秒杀订单消息发布：启动时 RabbitMQ 可用则只走 RabbitMQ（运行中发送异常一律抛 503，
 * 由调用方回滚 Redis 预扣；不把不确定是否已被 Broker 接收的消息再投到本地队列，避免双投递）。
 * RabbitMQ 启动探测不可用/未启用时才使用本地单消费线程队列。返回实际通道供受理接口如实回显。
 */
@Service
public class SeckillQueuePublisher {
    private static final Logger log = LoggerFactory.getLogger(SeckillQueuePublisher.class);

    private final RabbitTemplate rabbitTemplate;
    private final SeckillOrderWorker localWorker;
    private final SeckillOrderProcessor processor;
    private final SeckillInfraMode infraMode;
    private final ObjectMapper objectMapper;
    private final String exchange;
    private final String routingKey;

    public SeckillQueuePublisher(RabbitTemplate rabbitTemplate,
                                 SeckillOrderWorker localWorker,
                                 SeckillOrderProcessor processor,
                                 SeckillInfraMode infraMode,
                                 ObjectMapper objectMapper,
                                 @Value("${bookstore.mq.exchange:bookstore.seckill.exchange}") String exchange,
                                 @Value("${bookstore.mq.routing-key:seckill.order}") String routingKey) {
        this.rabbitTemplate = rabbitTemplate;
        this.localWorker = localWorker;
        this.processor = processor;
        this.infraMode = infraMode;
        this.objectMapper = objectMapper;
        this.exchange = exchange;
        this.routingKey = routingKey;
    }

    /**
     * 发布消息并返回实际通道。Rabbit 发送失败时自动转本地队列；
     * 本地队列也拒绝（容量满）时抛 503，由调用方回滚库存预扣。
     */
    public PublishResult publish(SeckillMessage message) {
        String stockMode = message.stockMode();
        if (infraMode.useRabbit()) {
            try {
                SeckillMessage rabbitMessage = message.withChannel(stockMode + "+rabbitmq");
                rabbitTemplate.convertAndSend(exchange, routingKey, objectMapper.writeValueAsString(rabbitMessage));
                return new PublishResult(stockMode + "+rabbitmq", rabbitMessage);
            } catch (AmqpException | JsonProcessingException e) {
                log.warn("RabbitMQ 投递异常，受理接口将回滚本次预扣：requestId={}, error={}",
                        message.requestId(), e.getClass().getSimpleName());
                throw new BusinessException(503, "秒杀消息队列暂时不可用，请稍后重试");
            }
        }
        SeckillMessage localMessage = message.withChannel(stockMode + "+local");
        if (!localWorker.offer(localMessage)) {
            throw new BusinessException(503, "当前抢购人数过多，请稍后重试");
        }
        return new PublishResult(stockMode + "+local", localMessage);
    }

    public record PublishResult(String channel, SeckillMessage message) {}
}
