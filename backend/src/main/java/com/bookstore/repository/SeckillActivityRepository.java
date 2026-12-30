package com.bookstore.repository;

import com.bookstore.domain.SeckillActivityEntity;
import jakarta.persistence.LockModeType;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface SeckillActivityRepository extends JpaRepository<SeckillActivityEntity, String> {
    @EntityGraph(attributePaths = "book")
    List<SeckillActivityEntity> findAllByOrderByStartsAtDesc();

    @EntityGraph(attributePaths = "book")
    Optional<SeckillActivityEntity> findWithBookById(String id);

    /** 本地模式下单/关停前锁活动行，串行化同一活动的库存与限购校验。 */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from SeckillActivityEntity a where a.id = :id")
    Optional<SeckillActivityEntity> findByIdForUpdate(@Param("id") String id);

    @EntityGraph(attributePaths = "book")
    @Query("select a from SeckillActivityEntity a where a.status = 'ACTIVE' and a.endsAt > :now order by a.startsAt asc")
    List<SeckillActivityEntity> findActiveNotEnded(@Param("now") LocalDateTime now);

    @EntityGraph(attributePaths = "book")
    @Query("select a from SeckillActivityEntity a where a.status = 'ACTIVE' order by a.startsAt asc")
    List<SeckillActivityEntity> findActiveWithBook();

    /** 异步落单时原子扣减数据库活动库存；不足返回 0，整个订单事务回滚。 */
    @Modifying
    @Query("update SeckillActivityEntity a set a.availableStock = a.availableStock - :quantity, a.updatedAt = :now "
            + "where a.id = :id and a.status = 'ACTIVE' and a.availableStock >= :quantity")
    int decrementAvailableStock(@Param("id") String id, @Param("quantity") int quantity,
                                @Param("now") LocalDateTime now);

    /** 本地队列消费失败/关停结算时归还活动库存。 */
    @Modifying
    @Query("update SeckillActivityEntity a set a.availableStock = a.availableStock + :quantity, a.updatedAt = :now "
            + "where a.id = :id and a.availableStock + :quantity <= a.totalStock")
    int restoreAvailableStock(@Param("id") String id, @Param("quantity") int quantity,
                              @Param("now") LocalDateTime now);

    @Modifying
    @Query("update SeckillActivityEntity a set a.status = :status, a.updatedAt = :now where a.id = :id")
    int updateStatus(@Param("id") String id, @Param("status") String status, @Param("now") LocalDateTime now);
}
