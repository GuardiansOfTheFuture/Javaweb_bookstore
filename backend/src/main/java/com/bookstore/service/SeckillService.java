package com.bookstore.service;

import com.bookstore.common.BusinessException;
import com.bookstore.common.Money;
import com.bookstore.domain.BookEntity;
import com.bookstore.domain.SeckillActivityEntity;
import com.bookstore.domain.SeckillRequestEntity;
import com.bookstore.dto.MarketingDtos.SeckillActivityView;
import com.bookstore.dto.MarketingDtos.SeckillList;
import com.bookstore.dto.MarketingDtos.SeckillPurchaseView;
import com.bookstore.dto.MarketingRequests.SeckillCreateRequest;
import com.bookstore.repository.BookRepository;
import com.bookstore.repository.SeckillActivityRepository;
import com.bookstore.repository.SeckillRequestRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 秒杀业务编排：
 * <ul>
 *   <li>Redis 可用：Lua 原子校验（时间/限购/库存/requestId 去重）并预扣库存，发布 MQ 异步落单；</li>
 *   <li>Redis 不可用（本地演示）：数据库事务锁活动行 + 条件更新扣库存 + 保存 QUEUED 请求，再发布本地/Rabbit 队列；</li>
 *   <li>公开活动列表缓存元数据（Redis 或 Caffeine 兜底），每次响应叠加实时库存与状态。</li>
 * </ul>
 * 任何渠道都先返回“排队中”，前端轮询请求状态；订单最终由 {@link SeckillOrderProcessor} 创建。
 */
@Service
public class SeckillService {
    private static final Logger log = LoggerFactory.getLogger(SeckillService.class);
    private static final String ACTIVITIES_CACHE_KEY = "seckill:activities";
    private static final TypeReference<List<SeckillActivityView>> ACTIVITY_LIST_TYPE = new TypeReference<>() {};
    private static final List<String> ACTIVE_STATUSES = List.of("QUEUED", "SUCCESS");

    private final SeckillActivityRepository activityRepository;
    private final SeckillRequestRepository requestRepository;
    private final BookRepository bookRepository;
    private final ContentCache cache;
    private final SeckillRedisStockService redisStock;
    private final SeckillInfraMode infraMode;
    private final SeckillQueuePublisher queuePublisher;
    private final SeckillOrderProcessor orderProcessor;
    private final ObjectMapper objectMapper;
    private final Clock clock;
    private final Duration cacheTtl;
    private final TransactionTemplate transactionTemplate;

    public SeckillService(SeckillActivityRepository activityRepository,
                          SeckillRequestRepository requestRepository,
                          BookRepository bookRepository,
                          ContentCache cache,
                          SeckillRedisStockService redisStock,
                          SeckillInfraMode infraMode,
                          SeckillQueuePublisher queuePublisher,
                          SeckillOrderProcessor orderProcessor,
                          ObjectMapper objectMapper,
                          Clock clock,
                          PlatformTransactionManager transactionManager,
                          @Value("${bookstore.cache.marketing-ttl-seconds:30}") long cacheTtlSeconds) {
        this.activityRepository = activityRepository;
        this.requestRepository = requestRepository;
        this.bookRepository = bookRepository;
        this.cache = cache;
        this.redisStock = redisStock;
        this.infraMode = infraMode;
        this.queuePublisher = queuePublisher;
        this.orderProcessor = orderProcessor;
        this.objectMapper = objectMapper;
        this.clock = clock;
        this.cacheTtl = Duration.ofSeconds(Math.max(1, cacheTtlSeconds));
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    // ------------------------------------------------------------------ 查询

    public SeckillList listPublic() {
        LocalDateTime now = LocalDateTime.now(clock);
        List<SeckillActivityView> metadata = readCachedActivities();
        if (metadata == null) {
            metadata = activityRepository.findActiveWithBook().stream()
                    .map(a -> toView(a, a.getAvailableStock(), now))
                    .toList();
            try {
                cache.put(ACTIVITIES_CACHE_KEY, objectMapper.writeValueAsString(metadata), cacheTtl);
            } catch (JsonProcessingException e) {
                log.warn("秒杀活动缓存序列化失败：{}", e.getOriginalMessage());
            }
        }
        // 缓存只保存活动元数据，库存/状态每次实时叠加，绝不拿缓存库存做展示或扣减依据。
        Map<String, Integer> dbStocks = new LinkedHashMap<>();
        List<String> ids = metadata.stream().map(SeckillActivityView::id).toList();
        if (!ids.isEmpty()) {
            for (SeckillActivityEntity row : activityRepository.findAllById(ids)) {
                dbStocks.put(row.getId(), row.getAvailableStock());
            }
        }
        List<SeckillActivityView> live = new ArrayList<>();
        for (SeckillActivityView item : metadata) {
            Integer stock = infraMode.useRedis() ? redisStock.stockLeft(item.id()) : null;
            if (stock == null) stock = dbStocks.getOrDefault(item.id(), item.stockLeft());
            SeckillActivityView current = withLiveStock(item, stock, now);
            if (!"ENDED".equals(current.status())) {
                live.add(current);
            }
        }
        return new SeckillList(live, now, infraMode.channel(), cache.backendMode());
    }

    public List<SeckillActivityView> listAdmin() {
        LocalDateTime now = LocalDateTime.now(clock);
        return activityRepository.findAllByOrderByStartsAtDesc().stream()
                .map(a -> toView(a, a.getAvailableStock(), now))
                .toList();
    }

    public SeckillPurchaseView requestStatus(String userId, String requestId) {
        if (requestId == null || requestId.isBlank()) {
            throw BusinessException.notFound("秒杀请求不存在");
        }
        if (infraMode.useRedis()) {
            Map<String, String> status = redisStock.readStatus(requestId);
            if (!status.isEmpty()) {
                if (!userId.equals(status.get("userId"))) {
                    throw BusinessException.notFound("秒杀请求不存在");
                }
                return fromRedisStatus(requestId, status);
            }
        }
        SeckillRequestEntity request = requestRepository.findById(requestId)
                .orElseThrow(() -> BusinessException.notFound("秒杀请求不存在"));
        if (!userId.equals(request.getUserId())) {
            throw BusinessException.notFound("秒杀请求不存在");
        }
        return toPurchaseView(request);
    }

    // ------------------------------------------------------------------ 抢购

    public SeckillPurchaseView purchase(String userId, String activityId, String requestId, Integer quantity) {
        int qty = quantity == null ? 1 : quantity;
        if (qty < 1) throw BusinessException.badRequest("至少抢购 1 本");
        if (infraMode.useRedis()) {
            return purchaseWithRedis(userId, activityId, requestId, qty);
        }
        return purchaseWithDatabase(userId, activityId, requestId, qty);
    }

    private SeckillPurchaseView purchaseWithRedis(String userId, String activityId, String requestId, int quantity) {
        SeckillActivityEntity activity = activityRepository.findWithBookById(activityId)
                .orElseThrow(() -> BusinessException.notFound("秒杀活动不存在"));
        LocalDateTime now = LocalDateTime.now(clock);
        validateActivityUsable(activity, now, quantity);
        ensureRedisInitialized(activity);
        long code = redisStock.reserve(activity, userId, requestId, quantity);
        if (code == 6) {
            ensureRedisInitialized(activity);
            code = redisStock.reserve(activity, userId, requestId, quantity);
        }
        switch ((int) code) {
            case 0 -> {
                SeckillMessage message = new SeckillMessage(requestId, activityId, userId,
                        activity.getBook().getId(), quantity, activity.getSeckillPrice(), "redis",
                        infraMode.channel());
                SeckillQueuePublisher.PublishResult published;
                try {
                    published = queuePublisher.publish(message);
                } catch (RuntimeException e) {
                    long rolledBack = redisStock.rollbackAfterPublishFailure(
                            activityId, requestId, userId, quantity);
                    if (rolledBack <= 0) {
                        // 投递异常也可能发生在 Broker 已接收之后：若消费者已推进状态，以真实状态返回，
                        // 绝不再把已成功的请求当作失败回滚，避免超卖。
                        Map<String, String> status = redisStock.readStatus(requestId);
                        if (!status.isEmpty() && userId.equals(status.get("userId"))) {
                            return fromRedisStatus(requestId, status);
                        }
                        SeckillRequestEntity existing = requestRepository.findById(requestId).orElse(null);
                        if (existing != null && userId.equals(existing.getUserId())) {
                            return toPurchaseView(existing);
                        }
                    }
                    throw e instanceof BusinessException be ? be
                            : new BusinessException(503, "秒杀消息投递失败，请稍后重试");
                }
                return new SeckillPurchaseView(requestId, activityId, "QUEUED", "排队中", null,
                        "抢购成功，正在为你创建订单", published.channel());
            }
            case 1 -> throw BusinessException.conflict("手慢了，秒杀库存已被抢完");
            case 2 -> {
                Map<String, String> status = redisStock.readStatus(requestId);
                if (!status.isEmpty() && userId.equals(status.get("userId"))) {
                    return fromRedisStatus(requestId, status);
                }
                SeckillRequestEntity existing = requestRepository.findById(requestId).orElse(null);
                if (existing != null && userId.equals(existing.getUserId())) {
                    return toPurchaseView(existing);
                }
                throw BusinessException.conflict("请求编号已被使用，请刷新后重新抢购");
            }
            case 3 -> throw BusinessException.conflict("每人限购 " + activity.getPerUserLimit() + " 件，你已达到上限");
            case 4 -> throw BusinessException.badRequest("秒杀尚未开始，请稍后再来");
            case 5 -> throw BusinessException.badRequest("秒杀已结束");
            default -> throw new BusinessException(503, "秒杀通道暂时繁忙，请稍后重试");
        }
    }

    /** 数据库扣减路径：事务内锁活动行 → 校验/限购 → 条件 UPDATE 扣库存 → 保存 QUEUED 请求，提交后再入队。 */
    private SeckillPurchaseView purchaseWithDatabase(String userId, String activityId, String requestId, int quantity) {
        record DbPurchase(SeckillRequestEntity request, SeckillMessage message, boolean duplicate) {}
        DbPurchase purchase = transactionTemplate.execute(status -> {
            SeckillActivityEntity activity = activityRepository.findByIdForUpdate(activityId)
                    .orElseThrow(() -> BusinessException.notFound("秒杀活动不存在"));
            LocalDateTime now = LocalDateTime.now(clock);
            SeckillRequestEntity existing = requestRepository.findById(requestId).orElse(null);
            if (existing != null) {
                if (!userId.equals(existing.getUserId())) {
                    throw BusinessException.conflict("请求编号已被使用，请刷新后重新抢购");
                }
                return new DbPurchase(existing, null, true);
            }
            validateActivityUsable(activity, now, quantity);
            long bought = requestRepository.sumQuantityByActivityAndUser(
                    activityId, userId, ACTIVE_STATUSES);
            if (bought + quantity > activity.getPerUserLimit()) {
                throw BusinessException.conflict("每人限购 " + activity.getPerUserLimit() + " 件，你已达到上限");
            }
            int deducted = activityRepository.decrementAvailableStock(activityId, quantity, now);
            if (deducted == 0) {
                throw BusinessException.conflict("手慢了，秒杀库存已被抢完");
            }
            SeckillRequestEntity request = new SeckillRequestEntity();
            request.setId(requestId);
            request.setActivityId(activityId);
            request.setUserId(userId);
            request.setBookId(activity.getBook().getId());
            request.setQuantity(quantity);
            request.setUnitPrice(activity.getSeckillPrice());
            request.setStatus("QUEUED");
            request.setMessage("排队中，正在创建订单");
            request.setChannel(infraMode.channel());
            request.setCreatedAt(now);
            request.setUpdatedAt(now);
            requestRepository.save(request);
            SeckillMessage message = new SeckillMessage(requestId, activityId, userId,
                    activity.getBook().getId(), quantity, activity.getSeckillPrice(), "db", infraMode.channel());
            return new DbPurchase(request, message, false);
        });
        if (purchase == null) {
            throw new BusinessException(503, "秒杀通道暂时繁忙，请稍后重试");
        }
        if (purchase.duplicate()) {
            return toPurchaseView(purchase.request());
        }
        SeckillQueuePublisher.PublishResult published;
        try {
            published = queuePublisher.publish(purchase.message());
        } catch (RuntimeException e) {
            orderProcessor.markLocalQueueRejected(purchase.message(), "系统繁忙，秒杀请求排队失败");
            throw e instanceof BusinessException be ? be
                    : new BusinessException(503, "秒杀请求排队失败，请稍后重试");
        }
        // 更新请求通道（若 Rabbit 失败转本地队列，以实际通道为准）；失败不影响主流程。
        try {
            transactionTemplate.executeWithoutResult(status -> requestRepository.findById(requestId)
                    .ifPresent(row -> {
                        row.setChannel(published.channel());
                        row.setUpdatedAt(LocalDateTime.now(clock));
                        requestRepository.save(row);
                    }));
        } catch (RuntimeException e) {
            log.debug("更新秒杀请求通道失败：{}", e.getClass().getSimpleName());
        }
        return new SeckillPurchaseView(requestId, activityId, "QUEUED", "排队中", null,
                "抢购成功，正在为你创建订单", published.channel());
    }

    private void validateActivityUsable(SeckillActivityEntity activity, LocalDateTime now, int quantity) {
        if (!activity.isActive()) {
            throw BusinessException.badRequest("秒杀活动已停用");
        }
        if (now.isBefore(activity.getStartsAt())) {
            throw BusinessException.badRequest("秒杀尚未开始，请稍后再来");
        }
        if (!now.isBefore(activity.getEndsAt())) {
            throw BusinessException.badRequest("秒杀已结束");
        }
        if (quantity > activity.getPerUserLimit()) {
            throw BusinessException.badRequest("每人限购 " + activity.getPerUserLimit() + " 件，请减少数量");
        }
    }

    // ------------------------------------------------------------------ 后台管理

    public SeckillActivityView createActivity(SeckillCreateRequest request) {
        LocalDateTime now = LocalDateTime.now(clock);
        record CreatedActivity(SeckillActivityEntity entity, SeckillActivityView view) {}
        CreatedActivity created = transactionTemplate.execute(status -> {
            SeckillActivityEntity entity = createActivityInTx(request, now);
            return new CreatedActivity(entity, toView(entity, entity.getAvailableStock(), now));
        });
        if (created == null) {
            throw BusinessException.badRequest("创建秒杀活动失败，请稍后重试");
        }
        cache.evict(ACTIVITIES_CACHE_KEY);
        if (infraMode.useRedis()) {
            try {
                ensureRedisInitialized(created.entity());
            } catch (RuntimeException e) {
                log.warn("新建秒杀活动后预热 Redis 失败（首次抢购时会重试）：activityId={}, error={}",
                        created.entity().getId(), e.getClass().getSimpleName());
            }
        }
        return created.view();
    }

    private SeckillActivityEntity createActivityInTx(SeckillCreateRequest request, LocalDateTime now) {
        if (!request.endsAt().isAfter(now)) {
            throw BusinessException.badRequest("结束时间必须晚于当前时间");
        }
        if (!request.endsAt().isAfter(request.startsAt())) {
            throw BusinessException.badRequest("结束时间必须晚于开始时间");
        }
        if (request.perUserLimit() > request.totalStock()) {
            throw BusinessException.badRequest("每人限购数量不能超过秒杀总库存");
        }
        BookEntity book = bookRepository.findById(request.bookId())
                .orElseThrow(() -> BusinessException.notFound("图书不存在"));
        if (book.getStock() == null || book.getStock() <= 0) {
            throw BusinessException.badRequest("这本书库存未知或已缺货，不能创建秒杀活动");
        }
        if (request.seckillPrice() >= book.getPrice()) {
            throw BusinessException.badRequest("秒杀价必须低于图书当前售价 ¥"
                    + String.format(java.util.Locale.ROOT, "%.2f", book.getPrice()));
        }
        // 在事务内一次性把活动库存从可售库存中预扣，之后普通下单不会再卖掉这部分书。
        int reserved = bookRepository.deductStockIfSufficient(book.getId(), request.totalStock());
        if (reserved == 0) {
            throw BusinessException.badRequest("图书可售库存不足，无法预占 " + request.totalStock() + " 本作为秒杀库存");
        }
        SeckillActivityEntity entity = new SeckillActivityEntity();
        entity.setId(UUID.randomUUID().toString());
        entity.setTitle(request.title().trim());
        entity.setDescription(request.description() == null ? null : request.description().trim());
        entity.setBook(book);
        entity.setOriginalPrice(book.getPrice());
        entity.setSeckillPrice(Money.round2(request.seckillPrice()));
        entity.setTotalStock(request.totalStock());
        entity.setAvailableStock(request.totalStock());
        entity.setPerUserLimit(request.perUserLimit());
        entity.setStartsAt(request.startsAt());
        entity.setEndsAt(request.endsAt());
        entity.setStatus("ACTIVE");
        entity.setCreatedAt(now);
        entity.setUpdatedAt(now);
        return activityRepository.save(entity);
    }

    /**
     * 关停秒杀活动并归还未售预占库存（创建活动时 totalStock 已从图书可售库存预扣）：
     * 未开始的活动归还全部 availableStock；已结束的活动归还未售 availableStock 结算，
     * 否则未售库存永久 stranded、图书可售库存被永久扣减；进行中的活动不中途关停。
     * 已结束结算前必须确认无排队未落单请求：DB 有 QUEUED 请求、或 Redis 模式下 Redis 库存
     * 与 DB availableStock 不一致（有 Lua 预扣未落单补扣 DB）时 409 拒绝，等落单完成再结算，
     * 避免关停后落单事务因活动停用失败、已抢到用户被打回。归还以 DB availableStock 为准：
     * Redis 模式落单时已补扣 DB；已取消秒杀订单回补的是图书库存、不回活动库存，不会重复归还。
     * 已 INACTIVE 幂等返回，绝不重复归还。availableStock 保留未售数作结算记录，
     * 后台 stockLeft/soldCount 据此显示真实未售/已售。
     */
    public SeckillActivityView closeActivity(String activityId) {
        LocalDateTime now = LocalDateTime.now(clock);
        record ClosedActivity(SeckillActivityEntity entity, SeckillActivityView view) {}
        ClosedActivity closed = transactionTemplate.execute(status -> {
            SeckillActivityEntity activity = activityRepository.findByIdForUpdate(activityId)
                    .orElseThrow(() -> BusinessException.notFound("秒杀活动不存在"));
            if (!activity.isActive()) {
                return new ClosedActivity(activity, toView(activity, activity.getAvailableStock(), now));
            }
            boolean notStarted = now.isBefore(activity.getStartsAt());
            boolean ended = !now.isBefore(activity.getEndsAt());
            if (!notStarted && !ended) {
                throw BusinessException.conflict("活动进行中，不支持中途关停；活动结束后可关停结算归还未售库存");
            }
            if (ended) {
                long queued = requestRepository.countByActivityIdAndStatus(activityId, "QUEUED");
                if (queued > 0) {
                    throw BusinessException.conflict(
                            "还有排队中的秒杀请求，落单完成后再关停结算归还未售库存");
                }
                if (infraMode.useRedis()) {
                    Integer redisLeft = redisStock.stockLeft(activityId);
                    // redisLeft=null 表示 Redis 无该活动状态（已过期/未预热），以 DB QUEUED 校验为准；
                    // 与 DB 不一致说明有预扣未落单，拒绝结算防竞态。
                    if (redisLeft != null && redisLeft != activity.getAvailableStock()) {
                        throw BusinessException.conflict(
                                "还有排队中的秒杀请求，落单完成后再关停结算归还未售库存");
                    }
                }
            }
            bookRepository.restoreStock(activity.getBook().getId(), activity.getAvailableStock());
            activity.setStatus("INACTIVE");
            activity.setUpdatedAt(now);
            SeckillActivityEntity saved = activityRepository.save(activity);
            return new ClosedActivity(saved, toView(saved, saved.getAvailableStock(), now));
        });
        if (closed == null) {
            throw BusinessException.badRequest("关停秒杀活动失败，请稍后重试");
        }
        cache.evict(ACTIVITIES_CACHE_KEY);
        if (infraMode.useRedis()) {
            redisStock.deleteActivityState(activityId);
        }
        return closed.view();
    }

    // ------------------------------------------------------------------ 预热与恢复

    @EventListener(ApplicationReadyEvent.class)
    public void warmupOnStartup() {
        if (!infraMode.useRedis()) return;
        LocalDateTime now = LocalDateTime.now(clock);
        for (SeckillActivityEntity activity : activityRepository.findActiveNotEnded(now)) {
            try {
                ensureRedisInitialized(activity);
            } catch (RuntimeException e) {
                log.warn("启动预热秒杀活动失败：activityId={}, error={}", activity.getId(), e.getClass().getSimpleName());
            }
        }
    }

    /** Redis 重启/首次抢购时按数据库真实记录重建库存与限购计数；Lua 初始化脚本保证并发下只写一次。 */
    public void ensureRedisInitialized(SeckillActivityEntity activity) {
        Integer current = redisStock.stockLeft(activity.getId());
        if (current != null) return;
        Map<String, Integer> userQuantities = new LinkedHashMap<>();
        for (Object[] row : requestRepository.aggregateQuantitiesByUser(activity.getId(), ACTIVE_STATUSES)) {
            if (row[0] == null || row[1] == null) continue;
            userQuantities.put(row[0].toString(),
                    Math.max(0, ((Number) row[1]).intValue()));
        }
        redisStock.warmup(activity, userQuantities);
    }

    // ------------------------------------------------------------------ 映射

    private List<SeckillActivityView> readCachedActivities() {
        Optional<String> raw = cache.get(ACTIVITIES_CACHE_KEY);
        if (raw.isEmpty()) return null;
        try {
            return objectMapper.readValue(raw.get(), ACTIVITY_LIST_TYPE);
        } catch (JsonProcessingException e) {
            log.warn("秒杀活动缓存反序列化失败，回源数据库：{}", e.getOriginalMessage());
            return null;
        }
    }

    private SeckillActivityView toView(SeckillActivityEntity a, int stockLeft, LocalDateTime now) {
        BookEntity book = a.getBook();
        // INACTIVE（已关停结算）也显示真实未售数，soldCount=total-未售 才不把未售算成已售；
        // 公开列表只含 ACTIVE 活动，不会把已关停活动暴露给买家。
        int effectiveStock = Math.max(0, stockLeft);
        String status = deriveStatus(a.getStatus(), a.getStartsAt(), a.getEndsAt(), effectiveStock, now);
        return new SeckillActivityView(a.getId(), a.getTitle(), a.getDescription(),
                book == null ? null : book.getId(), book == null ? "（图书已删除）" : book.getName(),
                book == null ? "" : book.getAuthor(), book == null ? null : book.getImage(),
                a.getOriginalPrice(), a.getSeckillPrice(), a.getTotalStock(), effectiveStock,
                Math.max(0, a.getTotalStock() - effectiveStock), a.getPerUserLimit(),
                a.getStartsAt(), a.getEndsAt(), status, statusLabel(status), a.getCreatedAt());
    }

    private SeckillActivityView withLiveStock(SeckillActivityView v, int stockLeft, LocalDateTime now) {
        int effectiveStock = Math.max(0, Math.min(v.totalStock(), stockLeft));
        String status = deriveStatus("ACTIVE", v.startsAt(), v.endsAt(), effectiveStock, now);
        return new SeckillActivityView(v.id(), v.title(), v.description(), v.bookId(), v.bookName(),
                v.author(), v.image(), v.originalPrice(), v.seckillPrice(), v.totalStock(),
                effectiveStock, v.totalStock() - effectiveStock, v.perUserLimit(),
                v.startsAt(), v.endsAt(), status, statusLabel(status), v.createdAt());
    }

    private String deriveStatus(String storedStatus, LocalDateTime startsAt, LocalDateTime endsAt,
                                int stockLeft, LocalDateTime now) {
        if (!"ACTIVE".equals(storedStatus)) return "INACTIVE";
        if (now.isBefore(startsAt)) return "UPCOMING";
        if (!now.isBefore(endsAt)) return "ENDED";
        if (stockLeft <= 0) return "SOLD_OUT";
        return "ONGOING";
    }

    private String statusLabel(String status) {
        return switch (status) {
            case "UPCOMING" -> "即将开始";
            case "ONGOING" -> "抢购中";
            case "SOLD_OUT" -> "已售罄";
            case "ENDED" -> "已结束";
            default -> "已停用";
        };
    }

    private SeckillPurchaseView fromRedisStatus(String requestId, Map<String, String> status) {
        String state = status.getOrDefault("status", "QUEUED");
        String message = status.getOrDefault("message", "");
        if (message.isBlank()) message = "QUEUED".equals(state) ? "排队中，正在创建订单" : "";
        return new SeckillPurchaseView(requestId, status.get("activityId"), state,
                purchaseStatusLabel(state), status.get("orderId"), message, infraMode.channel());
    }

    private SeckillPurchaseView toPurchaseView(SeckillRequestEntity r) {
        return new SeckillPurchaseView(r.getId(), r.getActivityId(), r.getStatus(),
                purchaseStatusLabel(r.getStatus()), r.getOrderId(), r.getMessage(), r.getChannel());
    }

    private String purchaseStatusLabel(String status) {
        return switch (status) {
            case "SUCCESS" -> "下单成功";
            case "FAILED" -> "抢购失败";
            case "CANCELLED" -> "已取消订单";
            default -> "排队中";
        };
    }
}
