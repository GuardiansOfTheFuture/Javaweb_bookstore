package com.bookstore.repository;

import com.bookstore.domain.OrderEntity;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface OrderRepository extends JpaRepository<OrderEntity, String> {
    List<OrderEntity> findByStateOrderByOrdertimeDesc(Boolean state);
    List<OrderEntity> findAllByOrderByOrdertimeDesc();
    List<OrderEntity> findByStatusOrderByOrdertimeDesc(String status);
    List<OrderEntity> findByStatusInOrderByOrdertimeDesc(List<String> statuses);
    Optional<OrderEntity> findByUser_IdAndIdempotencyKey(String userId, String idempotencyKey);

    /**
     * 「我的订单」服务端分页 + 状态筛选 + 关键词搜索（JPQL，H2 与 MySQL 8 通用）：
     * - 只查本人订单（userId 由服务层取登录态）；
     * - status 筛选与 OrderStatus.fromStored / OrderEntity.resolvedStatus 同口径：status 为四态之一时按落库值，
     *   status 为 null 或非四态的历史行按旧 state 推导（state=true→SHIPPED，其余→PENDING）；
     * - q 已由服务层 trim + 小写 + escapeLike 转义并拼好 %pattern%：匹配订单号子串，或经 EXISTS 子查询
     *   匹配订单内任一图书书名子串（大小写不敏感）；用 EXISTS 而非 JOIN，一单多行同词命中也只出现一次，
     *   countQuery 与数据查询共用同一 WHERE，total 与 items 口径一致；书已删除的行在子查询内连接不到 book，
     *   自然不参与书名匹配（订单号仍可搜到），不报错；
     * - ordertime 倒序 + id 倒序稳定兜底，避免同时间翻页重复/漏单；分页由 Pageable 交数据库 LIMIT/OFFSET。
     * hasStatus/hasPattern 布尔开关避免对 null 参数做 is null 类型推断；statusName/pattern 仅在对应开关为 true 时参与比较。
     */
    @Query(value = "select o from OrderEntity o left join fetch o.user where o.user.id = :userId"
            + " and (:hasStatus = false or o.status = :statusName"
            + "   or ((o.status is null or o.status not in ('PENDING', 'SHIPPED', 'COMPLETED', 'CANCELLED'))"
            + "     and ((:statusName = 'PENDING' and (o.state is null or o.state = false))"
            + "       or (:statusName = 'SHIPPED' and o.state = true))))"
            + " and (:hasPattern = false or lower(o.id) like :pattern escape '!'"
            + "   or exists (select oi.id from OrderItemEntity oi join oi.book b"
            + "     where oi.order.id = o.id and lower(b.name) like :pattern escape '!'))"
            + " order by o.ordertime desc, o.id desc",
            countQuery = "select count(o) from OrderEntity o where o.user.id = :userId"
                    + " and (:hasStatus = false or o.status = :statusName"
                    + "   or ((o.status is null or o.status not in ('PENDING', 'SHIPPED', 'COMPLETED', 'CANCELLED'))"
                    + "     and ((:statusName = 'PENDING' and (o.state is null or o.state = false))"
                    + "       or (:statusName = 'SHIPPED' and o.state = true))))"
                    + " and (:hasPattern = false or lower(o.id) like :pattern escape '!'"
                    + "   or exists (select oi.id from OrderItemEntity oi join oi.book b"
                    + "     where oi.order.id = o.id and lower(b.name) like :pattern escape '!'))")
    Page<OrderEntity> findMyOrders(@Param("userId") String userId,
                                   @Param("hasStatus") boolean hasStatus,
                                   @Param("statusName") String statusName,
                                   @Param("hasPattern") boolean hasPattern,
                                   @Param("pattern") String pattern,
                                   Pageable pageable);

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
