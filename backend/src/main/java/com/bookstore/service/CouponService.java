package com.bookstore.service;

import com.bookstore.common.BusinessException;
import com.bookstore.common.Money;
import com.bookstore.domain.CouponEntity;
import com.bookstore.domain.OrderEntity;
import com.bookstore.domain.UserCouponEntity;
import com.bookstore.dto.MarketingDtos.CouponView;
import com.bookstore.dto.MarketingDtos.UserCouponView;
import com.bookstore.dto.MarketingRequests.CouponCreateRequest;
import com.bookstore.repository.CouponRepository;
import com.bookstore.repository.UserCouponRepository;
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
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 优惠券：运营发券（模板）→ 用户领券（数据库悲观锁串行 + 条件递增防超发）→ 下单核销/取消回退。
 * 公共可领列表走 Redis 缓存（Caffeine 兜底），领券/核销/取消后立即驱逐缓存；
 * 任何“还剩多少张/能不能领/能不能用”的判断都以数据库事务内数据为准，绝不信缓存。
 */
@Service
public class CouponService {
    private static final Logger log = LoggerFactory.getLogger(CouponService.class);
    private static final String AVAILABLE_CACHE_KEY = "coupons:available";
    private static final TypeReference<List<CouponView>> COUPON_LIST_TYPE = new TypeReference<>() {};

    private final CouponRepository couponRepository;
    private final UserCouponRepository userCouponRepository;
    private final ContentCache cache;
    private final ObjectMapper objectMapper;
    private final Clock clock;
    private final Duration cacheTtl;

    public CouponService(CouponRepository couponRepository, UserCouponRepository userCouponRepository,
                         ContentCache cache, ObjectMapper objectMapper, Clock clock,
                         @org.springframework.beans.factory.annotation.Value(
                                 "${bookstore.cache.marketing-ttl-seconds:30}") long ttlSeconds) {
        this.couponRepository = couponRepository;
        this.userCouponRepository = userCouponRepository;
        this.cache = cache;
        this.objectMapper = objectMapper;
        this.clock = clock;
        this.cacheTtl = Duration.ofSeconds(Math.max(1, ttlSeconds));
    }

    /** 公共可领券列表（含已领完/未开始/已过期阶段，前端按 phase 展示）。 */
    @Transactional(readOnly = true)
    public List<CouponView> listAvailable() {
        Optional<String> cached = cache.get(AVAILABLE_CACHE_KEY);
        if (cached.isPresent()) {
            try {
                return objectMapper.readValue(cached.get(), COUPON_LIST_TYPE);
            } catch (JsonProcessingException e) {
                log.warn("优惠券缓存反序列化失败，回源数据库：{}", e.getOriginalMessage());
            }
        }
        LocalDateTime now = LocalDateTime.now(clock);
        List<CouponView> views = couponRepository.findAllByOrderByCreatedAtDesc().stream()
                .filter(c -> "ACTIVE".equals(c.getStatus()))
                .sorted((a, b) -> {
                    int pa = phaseRank(phaseOf(a, now));
                    int pb = phaseRank(phaseOf(b, now));
                    if (pa != pb) return Integer.compare(pa, pb);
                    return b.getCreatedAt().compareTo(a.getCreatedAt());
                })
                .map(c -> toView(c, now))
                .toList();
        try {
            cache.put(AVAILABLE_CACHE_KEY, objectMapper.writeValueAsString(views), cacheTtl);
        } catch (JsonProcessingException e) {
            log.warn("优惠券缓存序列化失败：{}", e.getOriginalMessage());
        }
        return views;
    }

    @Transactional(readOnly = true)
    public List<CouponView> listAdmin() {
        LocalDateTime now = LocalDateTime.now(clock);
        return couponRepository.findAllByOrderByCreatedAtDesc().stream()
                .map(c -> toView(c, now))
                .toList();
    }

    @Transactional
    public CouponView create(CouponCreateRequest request) {
        LocalDateTime now = LocalDateTime.now(clock);
        if (!request.validUntil().isAfter(request.validFrom())) {
            throw BusinessException.badRequest("失效时间必须晚于生效时间");
        }
        if (request.perUserLimit() > request.totalCount()) {
            throw BusinessException.badRequest("每人限领数量不能超过发放总量");
        }
        double value = request.value();
        String type = request.type();
        if ("PERCENT".equals(type)) {
            if (value <= 0 || value >= 1) {
                throw BusinessException.badRequest("折扣券的折扣比例需大于 0 且小于 1（如 0.85 表示 8.5 折）");
            }
        } else if ("FIXED".equals(type)) {
            if (request.thresholdAmount() > 0 && value >= request.thresholdAmount()) {
                throw BusinessException.badRequest("满减金额应小于使用门槛，避免出现负价订单");
            }
        } else {
            throw BusinessException.badRequest("券类型只能是 FIXED 或 PERCENT");
        }
        CouponEntity entity = new CouponEntity();
        entity.setId(UUID.randomUUID().toString());
        entity.setName(request.name().trim());
        entity.setDescription(request.description() == null ? null : request.description().trim());
        entity.setType(type);
        entity.setThresholdAmount(Money.round2(request.thresholdAmount()));
        entity.setValue(value);
        entity.setTotalCount(request.totalCount());
        entity.setIssuedCount(0);
        entity.setPerUserLimit(request.perUserLimit());
        entity.setValidFrom(request.validFrom());
        entity.setValidUntil(request.validUntil());
        entity.setStatus("ACTIVE");
        entity.setCreatedAt(now);
        entity.setUpdatedAt(now);
        couponRepository.save(entity);
        evictCouponCaches();
        return toView(entity, now);
    }

    /**
     * 领券：先对券模板加 PESSIMISTIC_WRITE 行锁，再统计用户已领张数、校验时间与库存，
     * 条件递增 issued_count 后插入用户券。行锁让同券并发领取串行化，多实例下也不会超发/超领。
     */
    @Transactional
    public UserCouponView claim(String userId, String couponId) {
        CouponEntity coupon = couponRepository.findByIdForUpdate(couponId)
                .orElseThrow(() -> BusinessException.notFound("优惠券不存在"));
        LocalDateTime now = LocalDateTime.now(clock);
        if (!"ACTIVE".equals(coupon.getStatus())) {
            throw BusinessException.badRequest("这张优惠券已停止发放");
        }
        if (now.isBefore(coupon.getValidFrom())) {
            throw BusinessException.badRequest("优惠券还没开始发放，请稍后再来");
        }
        if (!now.isBefore(coupon.getValidUntil())) {
            throw BusinessException.badRequest("优惠券已过期");
        }
        long owned = userCouponRepository.countByCouponIdAndUserIdAndStatusIn(
                couponId, userId, List.of("UNUSED", "USED"));
        if (owned >= coupon.getPerUserLimit()) {
            throw BusinessException.conflict("每人限领 " + coupon.getPerUserLimit() + " 张，你已经领过了");
        }
        int issued = couponRepository.incrementIssuedCount(couponId, now);
        if (issued == 0) {
            throw BusinessException.conflict("来晚了，优惠券已经领完");
        }
        coupon.setIssuedCount(coupon.getIssuedCount() + 1);
        UserCouponEntity userCoupon = new UserCouponEntity();
        userCoupon.setId(UUID.randomUUID().toString());
        userCoupon.setCouponId(couponId);
        userCoupon.setUserId(userId);
        userCoupon.setStatus("UNUSED");
        userCoupon.setReceivedAt(now);
        userCoupon.setExpiresAt(coupon.getValidUntil());
        userCouponRepository.save(userCoupon);
        evictCouponCaches();
        return toUserCouponView(userCoupon, coupon, now);
    }

    /** 我的券包，按状态筛选（空=全部）；读取前顺手把已过期未用券标为 EXPIRED。 */
    @Transactional
    public List<UserCouponView> listMine(String userId, String statusFilter) {
        LocalDateTime now = LocalDateTime.now(clock);
        userCouponRepository.expireOverdue(userId, now);
        List<UserCouponEntity> rows = userCouponRepository.findByUserIdOrderByReceivedAtDesc(userId);
        String filter = statusFilter == null ? "" : statusFilter.trim().toUpperCase();
        if (!filter.isEmpty() && !filter.equals("UNUSED") && !filter.equals("USED") && !filter.equals("EXPIRED")) {
            throw BusinessException.badRequest("券状态只能是 UNUSED、USED 或 EXPIRED");
        }
        Map<String, CouponEntity> templates = new LinkedHashMap<>();
        for (CouponEntity coupon : couponRepository.findAllById(
                rows.stream().map(UserCouponEntity::getCouponId).distinct().toList())) {
            templates.put(coupon.getId(), coupon);
        }
        List<UserCouponView> result = new ArrayList<>();
        for (UserCouponEntity row : rows) {
            if (!filter.isEmpty() && !filter.equals(row.getStatus())) continue;
            CouponEntity coupon = templates.get(row.getCouponId());
            if (coupon == null) continue;
            result.add(toUserCouponView(row, coupon, now));
        }
        return result;
    }

    @Transactional(readOnly = true)
    public List<UserCouponView> listUsable(String userId) {
        LocalDateTime now = LocalDateTime.now(clock);
        List<UserCouponEntity> rows = userCouponRepository.findUsable(userId, now);
        Map<String, CouponEntity> templates = new LinkedHashMap<>();
        for (CouponEntity coupon : couponRepository.findAllById(
                rows.stream().map(UserCouponEntity::getCouponId).distinct().toList())) {
            templates.put(coupon.getId(), coupon);
        }
        List<UserCouponView> result = new ArrayList<>();
        for (UserCouponEntity row : rows) {
            CouponEntity coupon = templates.get(row.getCouponId());
            if (coupon != null && "ACTIVE".equals(coupon.getStatus())) {
                result.add(toUserCouponView(row, coupon, now));
            }
        }
        return result;
    }

    /**
     * 下单核销（在 OrderService 的数据库事务内调用）：校验归属/状态/时间/门槛，计算优惠金额，
     * 条件 UPDATE 把该用户券从 UNUSED 改为 USED；命中 0 行说明并发订单已占用，抛 409 让整单回滚。
     */
    @Transactional
    public double applyToOrder(String userId, String userCouponId, OrderEntity order, double orderTotal) {
        LocalDateTime now = LocalDateTime.now(clock);
        UserCouponEntity userCoupon = userCouponRepository.findByIdAndUserId(userCouponId, userId)
                .orElseThrow(() -> BusinessException.badRequest("优惠券不存在或不属于当前账号，请重新选择"));
        if (!"UNUSED".equals(userCoupon.getStatus())) {
            throw BusinessException.conflict("这张优惠券已使用或已失效，请重新选择");
        }
        if (!userCoupon.getExpiresAt().isAfter(now)) {
            userCouponRepository.expireOverdue(userId, now);
            throw BusinessException.badRequest("这张优惠券已过期，请重新选择");
        }
        CouponEntity coupon = couponRepository.findById(userCoupon.getCouponId())
                .orElseThrow(() -> BusinessException.badRequest("优惠券模板不存在"));
        if (!"ACTIVE".equals(coupon.getStatus()) || now.isBefore(coupon.getValidFrom())
                || !now.isBefore(coupon.getValidUntil())) {
            throw BusinessException.badRequest("这张优惠券当前不可用，请重新选择");
        }
        if (orderTotal + 1e-9 < coupon.getThresholdAmount()) {
            throw BusinessException.badRequest("本单金额未达到该券使用门槛 ¥"
                    + String.format(java.util.Locale.ROOT, "%.2f", coupon.getThresholdAmount()));
        }
        double discount = computeDiscount(coupon, orderTotal);
        if (discount <= 0) {
            throw BusinessException.badRequest("这张优惠券不适用于当前订单");
        }
        int updated = userCouponRepository.markUsed(userCoupon.getId(), userId, order.getId(), now);
        if (updated == 0) {
            throw BusinessException.conflict("这张优惠券刚刚已被另一笔订单使用，请重新选择");
        }
        order.setCouponId(coupon.getId());
        order.setCouponName(coupon.getName());
        order.setDiscountAmount(discount);
        evictUserCoupons(userId);
        return discount;
    }

    /**
     * 下单幂等重放的优惠券一致性校验（在 OrderService 重放事务内调用，只读无副作用）：
     * 请求 couponId 是用户券 id、order.couponId 存的是模板 id，两者不可直接比对。
     * 首单未用券而本次带券、或首单用了券而本次未带券，都是异体请求抛 409；
     * 两边都带券时以 user_coupon 中绑定本单的那张券 id 精确比对；
     * 首单已取消、券已回退解绑时绑定行不存在，退化为模板比对（本次券须属于本人且模板一致才放行，
     * 放行也只返回首单、绝不二次核销）。不一致统一 409 人话，提示换新幂等键。
     */
    @Transactional(readOnly = true)
    public void verifyIdempotentReplayCoupon(String userId, String requestedUserCouponId, OrderEntity order) {
        boolean orderUsedCoupon = order.getCouponId() != null && !order.getCouponId().isBlank();
        if (!orderUsedCoupon && requestedUserCouponId == null) {
            return;
        }
        if (orderUsedCoupon != (requestedUserCouponId != null)) {
            throw replayCouponConflict();
        }
        Optional<UserCouponEntity> bound = userCouponRepository.findFirstByOrderId(order.getId());
        if (bound.isPresent()) {
            if (!bound.get().getId().equals(requestedUserCouponId)) {
                throw replayCouponConflict();
            }
            return;
        }
        // 绑定行不存在：首单已取消回退（或历史数据），按模板比对
        UserCouponEntity requested = userCouponRepository.findByIdAndUserId(requestedUserCouponId, userId)
                .orElseThrow(CouponService::replayCouponConflict);
        if (!order.getCouponId().equals(requested.getCouponId())) {
            throw replayCouponConflict();
        }
    }

    private static BusinessException replayCouponConflict() {
        return BusinessException.conflict(
                "该幂等键已用于另一笔下单请求（优惠券与首次不一致），请查看原订单或使用新幂等键重新下单");
    }

    /** 取消订单回退优惠券：仅回退仍 USED 且绑定该订单的那张券；已过期则直接置 EXPIRED。 */
    @Transactional
    public void restoreForCancelledOrder(String couponId, String orderId) {
        Optional<UserCouponEntity> found = userCouponRepository
                .findFirstByCouponIdAndOrderIdAndStatus(couponId, orderId, "USED");
        if (found.isEmpty()) return;
        UserCouponEntity userCoupon = found.get();
        LocalDateTime now = LocalDateTime.now(clock);
        String target = userCoupon.getExpiresAt().isAfter(now) ? "UNUSED" : "EXPIRED";
        int restored = userCouponRepository.restore(userCoupon.getId(), orderId, target);
        if (restored > 0) {
            evictUserCoupons(userCoupon.getUserId());
        }
    }

    /** 折扣计算：满减券封顶不超过订单金额；折扣券按折后比例计价并四舍五入到分。 */
    public double computeDiscount(CouponEntity coupon, double orderTotal) {
        double discount;
        if ("PERCENT".equals(coupon.getType())) {
            discount = orderTotal - Money.round2(orderTotal * coupon.getValue());
        } else {
            discount = coupon.getValue();
        }
        return Money.round2(Math.max(0.0, Math.min(orderTotal, discount)));
    }

    public String cacheBackend() {
        return cache.backendMode();
    }

    private CouponView toView(CouponEntity c, LocalDateTime now) {
        String phase = phaseOf(c, now);
        return new CouponView(c.getId(), c.getName(), c.getDescription(), c.getType(),
                c.getThresholdAmount(), c.getValue(), c.getTotalCount(), c.getIssuedCount(),
                Math.max(0, c.getTotalCount() - c.getIssuedCount()), c.getPerUserLimit(),
                c.getValidFrom(), c.getValidUntil(), c.getStatus(), phase, phaseLabel(phase), c.getCreatedAt());
    }

    private UserCouponView toUserCouponView(UserCouponEntity uc, CouponEntity c, LocalDateTime now) {
        boolean usable = "UNUSED".equals(uc.getStatus()) && uc.getExpiresAt().isAfter(now)
                && "ACTIVE".equals(c.getStatus());
        String statusLabel = switch (uc.getStatus()) {
            case "USED" -> "已使用";
            case "EXPIRED" -> "已过期";
            default -> usable ? "可使用" : "已过期";
        };
        return new UserCouponView(uc.getId(), c.getId(), c.getName(), c.getDescription(), c.getType(),
                c.getThresholdAmount(), c.getValue(), uc.getStatus(), statusLabel,
                uc.getReceivedAt(), uc.getUsedAt(), uc.getOrderId(), uc.getExpiresAt(), usable);
    }

    private String phaseOf(CouponEntity c, LocalDateTime now) {
        if (!"ACTIVE".equals(c.getStatus())) return "INACTIVE";
        if (now.isBefore(c.getValidFrom())) return "UPCOMING";
        if (!now.isBefore(c.getValidUntil())) return "ENDED";
        if (c.getIssuedCount() >= c.getTotalCount()) return "SOLD_OUT";
        return "CLAIMABLE";
    }

    private String phaseLabel(String phase) {
        return switch (phase) {
            case "CLAIMABLE" -> "可领取";
            case "UPCOMING" -> "即将开抢";
            case "SOLD_OUT" -> "已领完";
            case "ENDED" -> "已过期";
            default -> "已停用";
        };
    }

    private int phaseRank(String phase) {
        return switch (phase) {
            case "CLAIMABLE" -> 0;
            case "UPCOMING" -> 1;
            case "SOLD_OUT" -> 2;
            case "ENDED" -> 3;
            default -> 4;
        };
    }

    private void evictCouponCaches() {
        cache.evict(AVAILABLE_CACHE_KEY);
    }

    private void evictUserCoupons(String userId) {
        evictCouponCaches();
        cache.evict("coupons:mine:" + userId);
    }
}
