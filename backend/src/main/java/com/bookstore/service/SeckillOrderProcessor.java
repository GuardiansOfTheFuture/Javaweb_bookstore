package com.bookstore.service;

import com.bookstore.common.BusinessException;
import com.bookstore.domain.SeckillActivityEntity;
import com.bookstore.domain.SeckillRequestEntity;
import com.bookstore.dto.OrderDto;
import com.bookstore.repository.SeckillActivityRepository;
import com.bookstore.repository.SeckillRequestRepository;
import java.time.Clock;
import java.time.LocalDateTime;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 秒杀消息消费者核心（传输层无关）：RabbitMQ 监听器与本地队列都调用 {@link #process(SeckillMessage)}。
 *
 * <p>事务边界：创建订单 + 扣减数据库活动库存 + 写 seckill_request=SUCCESS 在同一数据库事务内；
 * 事务提交后才更新 Redis 状态、发站内通知，避免“订单回滚但通知/状态已发出”。
 * requestId 主键 + orders.seckill_request_id 唯一约束保证 MQ 至少一次投递下幂等。</p>
 */
@Service
public class SeckillOrderProcessor {
    private static final Logger log = LoggerFactory.getLogger(SeckillOrderProcessor.class);

    private record Outcome(boolean completed, String orderId) {}

    private final SeckillActivityRepository activityRepository;
    private final SeckillRequestRepository requestRepository;
    private final OrderService orderService;
    private final SeckillRedisStockService redisStock;
    private final TransactionTemplate transactionTemplate;
    private final Clock clock;

    public SeckillOrderProcessor(SeckillActivityRepository activityRepository,
                                 SeckillRequestRepository requestRepository,
                                 OrderService orderService,
                                 SeckillRedisStockService redisStock,
                                 PlatformTransactionManager transactionManager,
                                 Clock clock) {
        this.activityRepository = activityRepository;
        this.requestRepository = requestRepository;
        this.orderService = orderService;
        this.redisStock = redisStock;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.clock = clock;
    }

    public void process(SeckillMessage message) {
        boolean redisMode = "redis".equals(message.stockMode());
        try {
            Outcome outcome = transactionTemplate.execute(status -> processInTransaction(message, redisMode));
            if (outcome != null && outcome.completed()) {
                if (redisMode) {
                    redisStock.markSuccess(message.activityId(), message.requestId(), outcome.orderId());
                }
                orderService.notifyOrderCreatedAfterCommit(message.userId(), outcome.orderId());
            }
        } catch (RuntimeException e) {
            String reason = e instanceof BusinessException && e.getMessage() != null
                    && !e.getMessage().isBlank()
                    ? e.getMessage() : "秒杀下单失败，请稍后重试";
            log.warn("秒杀订单处理失败：requestId={}, error={}", message.requestId(), e.toString());
            failAfterProcessing(message, redisMode, reason);
        }
    }

    /** 本地队列拒绝消息时由发布方调用：恢复本地模式预扣的数据库库存并写 FAILED。 */
    public void markLocalQueueRejected(SeckillMessage message, String reason) {
        if ("redis".equals(message.stockMode())) return;
        failAfterProcessing(message, false, reason);
    }

    private Outcome processInTransaction(SeckillMessage message, boolean redisMode) {
        LocalDateTime now = LocalDateTime.now(clock);
        SeckillRequestEntity request = requestRepository.findById(message.requestId()).orElse(null);
        boolean existingQueued = request != null && "QUEUED".equals(request.getStatus());
        if (request != null && !existingQueued) {
            if ("SUCCESS".equals(request.getStatus()) && request.getOrderId() != null) {
                if (redisMode) {
                    redisStock.markSuccess(message.activityId(), message.requestId(), request.getOrderId());
                }
                return new Outcome(false, request.getOrderId());
            }
            return new Outcome(false, null);
        }
        if (request == null) {
            request = new SeckillRequestEntity();
            request.setId(message.requestId());
            request.setActivityId(message.activityId());
            request.setUserId(message.userId());
            request.setBookId(message.bookId());
            request.setQuantity(message.quantity());
            request.setUnitPrice(message.unitPrice());
            request.setStatus("QUEUED");
            request.setCreatedAt(now);
            request.setUpdatedAt(now);
        }
        request.setChannel(message.channel());
        requestRepository.save(request);

        SeckillActivityEntity activity = activityRepository.findWithBookById(message.activityId())
                .orElseThrow(() -> BusinessException.notFound("秒杀活动不存在"));
        if (!activity.isActive()) {
            throw BusinessException.conflict("秒杀活动已停用");
        }
        // Redis 模式：预扣发生在 Lua，数据库活动库存尚未扣减，落单事务内必须补扣。
        // 本地模式：下单请求受理时已在锁内扣过数据库活动库存，这里不能重复扣。
        if (redisMode) {
            int deducted = activityRepository.decrementAvailableStock(activity.getId(),
                    message.quantity(), now);
            if (deducted == 0) {
                throw BusinessException.conflict("秒杀库存不足或活动已停用");
            }
        }
        OrderDto order = orderService.createSeckillOrder(message.userId(), message.requestId(),
                message.bookId(), message.quantity(), message.unitPrice());
        request.setStatus("SUCCESS");
        request.setOrderId(order.id());
        request.setMessage("下单成功，订单已创建");
        request.setChannel(message.channel());
        request.setUpdatedAt(now);
        requestRepository.save(request);
        return new Outcome(true, order.id());
    }

    private void failAfterProcessing(SeckillMessage message, boolean redisMode, String reason) {
        boolean transitioned = false;
        try {
            transitioned = Boolean.TRUE.equals(transactionTemplate.execute(status -> {
                LocalDateTime now = LocalDateTime.now(clock);
                SeckillRequestEntity request = requestRepository.findById(message.requestId()).orElse(null);
                boolean wasQueued = request != null && "QUEUED".equals(request.getStatus());
                if (request != null && !wasQueued) {
                    return false;
                }
                if (request == null) {
                    request = new SeckillRequestEntity();
                    request.setId(message.requestId());
                    request.setActivityId(message.activityId());
                    request.setUserId(message.userId());
                    request.setBookId(message.bookId());
                    request.setQuantity(message.quantity());
                    request.setUnitPrice(message.unitPrice());
                    request.setCreatedAt(now);
                }
                request.setStatus("FAILED");
                request.setMessage(truncate(reason, 240));
                request.setChannel(message.channel());
                request.setUpdatedAt(now);
                requestRepository.save(request);
                // 只有本地模式且请求在受理阶段真实扣过数据库库存时才归还（Redis 模式库存扣减随事务回滚）。
                if (!redisMode && wasQueued) {
                    activityRepository.restoreAvailableStock(message.activityId(), message.quantity(), now);
                }
                return true;
            }));
        } catch (RuntimeException e) {
            log.error("写入秒杀失败状态异常：requestId={}, error={}", message.requestId(), e.toString());
        }
        if (redisMode) {
            redisStock.releaseAndFail(message.activityId(), message.requestId(), message.userId(),
                    message.quantity(), reason);
        } else if (!transitioned) {
            log.warn("本地秒杀库存回滚未执行（请求已终态或状态写入失败）：requestId={}", message.requestId());
        }
    }

    private static String truncate(String value, int max) {
        if (value == null) return "";
        return value.length() <= max ? value : value.substring(0, max);
    }
}
