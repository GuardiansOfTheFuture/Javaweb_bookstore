package com.bookstore.repository;

import com.bookstore.domain.UserCouponEntity;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface UserCouponRepository extends JpaRepository<UserCouponEntity, String> {
    List<UserCouponEntity> findByUserIdOrderByReceivedAtDesc(String userId);

    @Query("select uc from UserCouponEntity uc where uc.userId = :userId and uc.status = 'UNUSED' "
            + "and uc.expiresAt > :now order by uc.expiresAt asc")
    List<UserCouponEntity> findUsable(@Param("userId") String userId, @Param("now") LocalDateTime now);

    long countByCouponIdAndUserId(String couponId, String userId);

    long countByCouponIdAndUserIdAndStatusIn(String couponId, String userId, List<String> statuses);

    Optional<UserCouponEntity> findByIdAndUserId(String id, String userId);

    Optional<UserCouponEntity> findFirstByCouponIdAndOrderIdAndStatus(String couponId, String orderId, String status);

    /** 按绑定订单查用户券（下单幂等重放时核对首单实际核销的是哪一张券）。 */
    Optional<UserCouponEntity> findFirstByOrderId(String orderId);

    @Modifying
    @Query("update UserCouponEntity uc set uc.status = 'USED', uc.usedAt = :now, uc.orderId = :orderId "
            + "where uc.id = :id and uc.userId = :userId and uc.status = 'UNUSED' and uc.expiresAt > :now")
    int markUsed(@Param("id") String id, @Param("userId") String userId,
                 @Param("orderId") String orderId, @Param("now") LocalDateTime now);

    @Modifying
    @Query("update UserCouponEntity uc set uc.status = :targetStatus, uc.usedAt = null, uc.orderId = null "
            + "where uc.id = :id and uc.status = 'USED' and uc.orderId = :orderId")
    int restore(@Param("id") String id, @Param("orderId") String orderId,
                @Param("targetStatus") String targetStatus);

    @Modifying
    @Query("update UserCouponEntity uc set uc.status = 'EXPIRED' "
            + "where uc.userId = :userId and uc.status = 'UNUSED' and uc.expiresAt <= :now")
    int expireOverdue(@Param("userId") String userId, @Param("now") LocalDateTime now);

    @Modifying
    @Query("update UserCouponEntity uc set uc.status = 'EXPIRED' "
            + "where uc.status = 'UNUSED' and uc.expiresAt <= :now")
    int expireAllOverdue(@Param("now") LocalDateTime now);
}
