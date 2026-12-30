package com.bookstore.config;

import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 秒杀异步下单 RabbitMQ 拓扑：持久化直连交换机 + 持久化队列 + 路由绑定。
 * 只有配置 bookstore.mq.enabled=true 且监听器开启时才会真正连接 Broker；
 * 未启用时这些 Bean 由 RabbitAdmin 在首次连接时声明，不影响 H2 本地演示启动。
 */
@Configuration
public class SeckillRabbitConfig {
    @Bean
    public DirectExchange seckillExchange(
            @Value("${bookstore.mq.exchange:bookstore.seckill.exchange}") String exchange) {
        return new DirectExchange(exchange, true, false);
    }

    @Bean
    public Queue seckillQueue(@Value("${bookstore.mq.queue:bookstore.seckill.orders}") String queue) {
        return new Queue(queue, true, false, false);
    }

    @Bean
    public Binding seckillBinding(
            Queue seckillQueue,
            DirectExchange seckillExchange,
            @Value("${bookstore.mq.routing-key:seckill.order}") String routingKey) {
        return BindingBuilder.bind(seckillQueue).to(seckillExchange).with(routingKey);
    }
}
