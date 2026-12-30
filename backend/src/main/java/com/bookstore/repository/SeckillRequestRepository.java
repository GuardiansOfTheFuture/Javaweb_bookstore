package com.bookstore.repository;

import com.bookstore.domain.SeckillRequestEntity;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface SeckillRequestRepository extends JpaRepository<SeckillRequestEntity, String> {
    @Query("select coalesce(sum(r.quantity), 0) from SeckillRequestEntity r "
            + "where r.activityId = :activityId and r.userId = :userId and r.status in :statuses")
    long sumQuantityByActivityAndUser(@Param("activityId") String activityId,
                                      @Param("userId") String userId,
                                      @Param("statuses") Collection<String> statuses);

    List<SeckillRequestEntity> findByActivityIdAndUserId(String activityId, String userId);

    List<SeckillRequestEntity> findByActivityIdAndStatusIn(String activityId, Collection<String> statuses);

    @Query("select r.userId, sum(r.quantity) from SeckillRequestEntity r "
            + "where r.activityId = :activityId and r.status in :statuses group by r.userId")
    List<Object[]> aggregateQuantitiesByUser(@Param("activityId") String activityId,
                                             @Param("statuses") Collection<String> statuses);

    List<SeckillRequestEntity> findByUserIdOrderByCreatedAtDesc(String userId);

    /** 关停结算前查排队未落单请求数：>0 时拒绝结算，避免与异步落单竞态。 */
    long countByActivityIdAndStatus(String activityId, String status);
}
