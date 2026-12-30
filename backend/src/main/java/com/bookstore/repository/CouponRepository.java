package com.bookstore.repository;

import com.bookstore.domain.CouponEntity;
import jakarta.persistence.LockModeType;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface CouponRepository extends JpaRepository<CouponEntity, String> {
    List<CouponEntity> findAllByOrderByCreatedAtDesc();

    /** 领券事务先锁模板行，保证同一用户的并发领取也串行化（多实例下依然生效）。 */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from CouponEntity c where c.id = :id")
    Optional<CouponEntity> findByIdForUpdate(@Param("id") String id);

    @Modifying
    @Query("update CouponEntity c set c.issuedCount = c.issuedCount + 1, c.updatedAt = :now "
            + "where c.id = :id and c.status = 'ACTIVE' and c.issuedCount < c.totalCount")
    int incrementIssuedCount(@Param("id") String id, @Param("now") LocalDateTime now);

    @Modifying
    @Query("update CouponEntity c set c.issuedCount = case when c.issuedCount > 0 then c.issuedCount - 1 else 0 end, "
            + "c.updatedAt = :now where c.id = :id")
    int decrementIssuedCount(@Param("id") String id, @Param("now") LocalDateTime now);
}
