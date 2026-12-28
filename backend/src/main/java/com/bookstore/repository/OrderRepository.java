package com.bookstore.repository;

import com.bookstore.domain.OrderEntity;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface OrderRepository extends JpaRepository<OrderEntity, String> {
    List<OrderEntity> findByUser_IdOrderByOrdertimeDesc(String userId);
    List<OrderEntity> findByStateOrderByOrdertimeDesc(Boolean state);
    List<OrderEntity> findAllByOrderByOrdertimeDesc();
    List<OrderEntity> findByStatusOrderByOrdertimeDesc(String status);
    List<OrderEntity> findByStatusInOrderByOrdertimeDesc(List<String> statuses);
    Optional<OrderEntity> findByUser_IdAndIdempotencyKey(String userId, String idempotencyKey);

    /**
     * 原子条件流转（并发抢占）：只有当前是 PENDING 才改为 CANCELLED 并写 cancelled_at / state=false，
     * 返回 1 才允许在同一事务内回补库存；返回 0 表示被并发请求抢先流转，由服务层重读后按状态幂等或 409。
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update OrderEntity o set o.status = 'CANCELLED', o.state = false, o.cancelledAt = :now "
            + "where o.id = :id and (o.status = 'PENDING' "
            + "or (o.status is null and (o.state is null or o.state = false)))")
    int cancelIfPending(@Param("id") String id, @Param("now") LocalDateTime now);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update OrderEntity o set o.status = 'COMPLETED', o.state = true, o.completedAt = :now "
            + "where o.id = :id and (o.status = 'SHIPPED' "
            + "or (o.status is null and o.state = true))")
    int completeIfShipped(@Param("id") String id, @Param("now") LocalDateTime now);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update OrderEntity o set o.status = 'SHIPPED', o.state = true, o.shippedAt = :now "
            + "where o.id = :id and (o.status = 'PENDING' "
            + "or (o.status is null and (o.state is null or o.state = false)))")
    int shipIfPending(@Param("id") String id, @Param("now") LocalDateTime now);
}
