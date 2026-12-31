package com.bookstore.service;

import com.bookstore.domain.OrderEntity;
import com.bookstore.domain.SeckillActivityEntity;
import com.bookstore.domain.SeckillRequestEntity;
import com.bookstore.repository.SeckillActivityRepository;
import com.bookstore.repository.SeckillRequestRepository;
import java.time.LocalDateTime;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * 秒杀订单取消后的库存与限购额度归还（由 OrderService.cancelOrder 在同一事务内调用）。
 *
 * <p>库存模型：活动创建时 totalStock 已从图书可售库存一次性预扣，抢购扣活动
 * availableStock（Redis 模式 Lua 预扣、落单补扣 DB），落单不扣 book.stock。
 * 因此取消秒杀单不能无条件回补 book.stock，否则活动进行中该件只能按原价卖、
 * 不能再被秒杀，且 seckill_request 仍为 SUCCESS 继续占每人限购额度。</p>
 *
 * <ul>
 *   <li>活动仍 ACTIVE 且未结束：quantity 归还活动 availableStock（totalStock
 *       上限守卫），请求 SUCCESS→CANCELLED 释放限购额度，调用方不得再回补
 *       book.stock，避免同一件库存双份；Redis 模式事务提交后同步 Redis
 *       库存/限购计数/请求状态（失败只 warn，DB 为准）。</li>
 *   <li>活动已结束/已停用/不存在，或请求已非 SUCCESS（旧数据）：返回 false，
 *       调用方按旧行为回补 book.stock 保库存守恒；请求仍置 CANCELLED 如实反映。</li>
 * </ul>
 *
 * <p>独立组件而非塞进 SeckillService：避免 OrderService 与
 * SeckillService/SeckillOrderProcessor 循环依赖。</p>
 */
@Service
public class SeckillOrderCancelService {
    private static final Logger log = LoggerFactory.getLogger(SeckillOrderCancelService.class);

    private final SeckillRequestRepository requestRepository;
    private final SeckillActivityRepository activityRepository;
    private final SeckillRedisStockService redisStock;
    private final SeckillInfraMode infraMode;

    public SeckillOrderCancelService(SeckillRequestRepository requestRepository,
                                     SeckillActivityRepository activityRepository,
                                     SeckillRedisStockService redisStock,
                                     SeckillInfraMode infraMode) {
        this.requestRepository = requestRepository;
        this.activityRepository = activityRepository;
        this.redisStock = redisStock;
        this.infraMode = infraMode;
    }

    /**
     * 处理一笔刚真正流转为 CANCELLED 的秒杀订单。
     *
     * @return true 表示库存已归还活动池，调用方跳过 book.stock 回补；
     *         false 表示未归还活动池，调用方按旧行为回补 book.stock
     */
    public boolean restoreAfterOrderCancel(OrderEntity order, LocalDateTime now) {
        String requestId = order.getSeckillRequestId();
        if (requestId == null || requestId.isBlank()) {
            return false;
        }
        SeckillRequestEntity request = requestRepository.findById(requestId).orElse(null);
        if (request == null) {
            return false;
        }
        // 条件 UPDATE 抢占 SUCCESS→CANCELLED：抢不到说明已处理过，绝不重复归还。
        int transitioned = requestRepository.cancelIfSuccess(requestId,
                "订单已取消，库存已归还", now);
        if (transitioned == 0) {
            return false;
        }
        SeckillActivityEntity activity = activityRepository.findById(request.getActivityId()).orElse(null);
        boolean activityRunning = activity != null && activity.isActive() && now.isBefore(activity.getEndsAt());
        boolean returnedToPool = false;
        if (activityRunning) {
            int restored = activityRepository.restoreAvailableStock(
                    activity.getId(), request.getQuantity(), now);
            returnedToPool = restored == 1;
            if (!returnedToPool) {
                log.warn("秒杀取消归还活动库存未命中（活动 {} 请求 {}），回退回补图书库存",
                        activity.getId(), requestId);
            }
        }
        if (infraMode.useRedis()) {
            // Redis 同步必须等 DB 事务提交后，事务回滚时绝不能先把库存加回去造成超卖。
            boolean restoreRedisStock = returnedToPool;
            Runnable syncRedis = () -> redisStock.releaseAfterOrderCancel(
                    request.getActivityId(), requestId, request.getUserId(),
                    request.getQuantity(), restoreRedisStock);
            if (TransactionSynchronizationManager.isSynchronizationActive()) {
                TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                    @Override
                    public void afterCommit() {
                        syncRedis.run();
                    }
                });
            } else {
                syncRedis.run();
            }
        }
        return returnedToPool;
    }
}
