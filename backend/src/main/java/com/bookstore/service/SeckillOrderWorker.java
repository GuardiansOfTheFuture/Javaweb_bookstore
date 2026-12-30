package com.bookstore.service;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * 进程内秒杀队列（RabbitMQ 未启用/不可用时的无外部依赖通道）：
 * 单消费线程 + 有界队列，调用方受理请求后才入队，仍保持“先返回排队、后台异步落单”的交互语义。
 */
@Component
public class SeckillOrderWorker {
    private static final Logger log = LoggerFactory.getLogger(SeckillOrderWorker.class);
    private final BlockingQueue<SeckillMessage> queue = new LinkedBlockingQueue<>(10_000);
    private final SeckillOrderProcessor processor;
    private volatile boolean running;
    private Thread worker;

    public SeckillOrderWorker(SeckillOrderProcessor processor) {
        this.processor = processor;
    }

    @PostConstruct
    void start() {
        running = true;
        worker = new Thread(this::loop, "seckill-local-worker");
        worker.setDaemon(true);
        worker.start();
    }

    @PreDestroy
    void stop() {
        running = false;
        if (worker != null) worker.interrupt();
    }

    public boolean offer(SeckillMessage message) {
        return queue.offer(message);
    }

    private void loop() {
        while (running) {
            try {
                SeckillMessage message = queue.take();
                processor.process(message);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            } catch (RuntimeException e) {
                log.error("本地秒杀队列消费异常：{}", e.toString());
            }
        }
    }
}
