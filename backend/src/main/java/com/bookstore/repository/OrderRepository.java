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
    Optional<OrderEntity> findBySeckillRequestId(String seckillRequestId);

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
     * 运营台订单服务端分页 + 状态筛选 + 关键词搜索（JPQL，H2 与 MySQL 8 通用），与「我的订单」同一口径：
     * - 有效状态筛选由服务层先归一成 statusNames 集合：status 参数优先（单态集合），旧 state=false→{PENDING}、
     *   state=true→{SHIPPED, COMPLETED}，均未给时 hasFilter=false 不筛选；
     * - 历史行 status 为 null 或非四态时按旧 state 推导归类（state=true→SHIPPED，其余→PENDING，与
     *   OrderStatus.fromStored / resolvedStatus 同口径）：includeDerivedPending/includeDerivedShipped
     *   由服务层按 statusNames 是否含对应态给出，COMPLETED/CANCELLED 筛选不含任何推导行；
     * - q 已由服务层 trim + 小写 + escapeLike 转义并拼好 %pattern%：匹配订单号子串、下单用户名子串，
     *   或经 EXISTS 子查询匹配订单内任一图书书名子串（大小写不敏感）；用 EXISTS 而非 JOIN，
     *   一单多行同词命中也只出现一次，countQuery 与数据查询共用同一 WHERE，total 与 items 口径一致；
     *   书已删除的行在子查询内连接不到 book，自然不参与书名匹配（订单号/用户名仍可搜到），不报错；
     *   用户名同样走 EXISTS 子查询，下单用户行缺失时不报错、其余分支仍可命中；
     * - ordertime 倒序 + id 倒序稳定兜底，分页由 Pageable 交数据库 LIMIT/OFFSET。
     * hasFilter/hasPattern 布尔开关避免对 null 参数做 is null 类型推断；statusNames 无筛选时传占位单元素集合避免空 IN。
     */
    @Query(value = "select o from OrderEntity o left join fetch o.user where"
            + " (:hasFilter = false or o.status in :statusNames"
            + "   or ((o.status is null or o.status not in ('PENDING', 'SHIPPED', 'COMPLETED', 'CANCELLED'))"
            + "     and ((:includeDerivedPending = true and (o.state is null or o.state = false))"
            + "       or (:includeDerivedShipped = true and o.state = true))))"
            + " and (:hasPattern = false or lower(o.id) like :pattern escape '!'"
            + "   or exists (select u.id from UserEntity u where u = o.user"
            + "     and lower(u.username) like :pattern escape '!')"
            + "   or exists (select oi.id from OrderItemEntity oi join oi.book b"
            + "     where oi.order.id = o.id and lower(b.name) like :pattern escape '!'))"
            + " order by o.ordertime desc, o.id desc",
            countQuery = "select count(o) from OrderEntity o where"
                    + " (:hasFilter = false or o.status in :statusNames"
                    + "   or ((o.status is null or o.status not in ('PENDING', 'SHIPPED', 'COMPLETED', 'CANCELLED'))"
                    + "     and ((:includeDerivedPending = true and (o.state is null or o.state = false))"
                    + "       or (:includeDerivedShipped = true and o.state = true))))"
                    + " and (:hasPattern = false or lower(o.id) like :pattern escape '!'"
                    + "   or exists (select u.id from UserEntity u where u = o.user"
                    + "     and lower(u.username) like :pattern escape '!')"
                    + "   or exists (select oi.id from OrderItemEntity oi join oi.book b"
                    + "     where oi.order.id = o.id and lower(b.name) like :pattern escape '!'))")
    Page<OrderEntity> findAdminOrders(@Param("hasFilter") boolean hasFilter,
                                      @Param("statusNames") List<String> statusNames,
                                      @Param("includeDerivedPending") boolean includeDerivedPending,
                                      @Param("includeDerivedShipped") boolean includeDerivedShipped,
                                      @Param("hasPattern") boolean hasPattern,
                                      @Param("pattern") String pattern,
                                      Pageable pageable);

    /**
     * 运营台订单 CSV 导出数据源：与 findAdminOrders 完全同一 WHERE（状态推导 + q 三路匹配），
     * 不分页语义由服务层传 PageRequest(0, EXPORT_MAX_ROWS + 1) 实现「最多取上限+1 判断截断」，
     * 排序同为 ordertime 倒序 + id 倒序。
     */
    @Query("select o from OrderEntity o left join fetch o.user where"
            + " (:hasFilter = false or o.status in :statusNames"
            + "   or ((o.status is null or o.status not in ('PENDING', 'SHIPPED', 'COMPLETED', 'CANCELLED'))"
            + "     and ((:includeDerivedPending = true and (o.state is null or o.state = false))"
            + "       or (:includeDerivedShipped = true and o.state = true))))"
            + " and (:hasPattern = false or lower(o.id) like :pattern escape '!'"
            + "   or exists (select u.id from UserEntity u where u = o.user"
            + "     and lower(u.username) like :pattern escape '!')"
            + "   or exists (select oi.id from OrderItemEntity oi join oi.book b"
            + "     where oi.order.id = o.id and lower(b.name) like :pattern escape '!'))"
            + " order by o.ordertime desc, o.id desc")
    List<OrderEntity> findAdminOrdersForExport(@Param("hasFilter") boolean hasFilter,
                                               @Param("statusNames") List<String> statusNames,
                                               @Param("includeDerivedPending") boolean includeDerivedPending,
                                               @Param("includeDerivedShipped") boolean includeDerivedShipped,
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

    /**
     * 后台数据概览累计聚合（数据库层一次算完，不再 findAll 全表拉进内存）：
     * 返回单行 [累计订单数, PENDING, SHIPPED, COMPLETED, CANCELLED, 累计未取消营收]。
     * 状态口径与 OrderStatus.fromStored 一致：status 为四态之一按落库值，status 为 null
     * 或非四态的历史行按旧 state 推导（true→SHIPPED，其余→PENDING），不漏行；
     * 营收只排除 status='CANCELLED'（老行推导永不为已取消）；空表各列 coalesce 为 0。
     */
    @Query("select count(o), "
            + "coalesce(sum(case when o.status = 'PENDING' or ((o.status is null "
            + "or o.status not in ('PENDING', 'SHIPPED', 'COMPLETED', 'CANCELLED')) "
            + "and (o.state is null or o.state = false)) then 1 else 0 end), 0), "
            + "coalesce(sum(case when o.status = 'SHIPPED' or ((o.status is null "
            + "or o.status not in ('PENDING', 'SHIPPED', 'COMPLETED', 'CANCELLED')) "
            + "and o.state = true) then 1 else 0 end), 0), "
            + "coalesce(sum(case when o.status = 'COMPLETED' then 1 else 0 end), 0), "
            + "coalesce(sum(case when o.status = 'CANCELLED' then 1 else 0 end), 0), "
            + "coalesce(sum(case when o.status = 'CANCELLED' then 0.0 else o.price end), 0.0) "
            + "from OrderEntity o")
    List<Object[]> aggregateOverviewTotals();

    /**
     * 后台数据概览近 7 日逐日聚合（数据库层）：d0..d7 为服务层按 Asia/Shanghai 墙钟算好的
     * 8 个日界 [当日 00:00, 次日 00:00)，不在 JPQL 里写日期函数（H2/MySQL 通用）。
     * 返回单行 14 列：第 i 天 [订单数（全部状态）, 未取消营收]，无订单日为 0；
     * WHERE 先收窄到 7 日窗口，窗口外订单不参与扫描聚合。
     */
    @Query("select "
            + "coalesce(sum(case when o.ordertime >= :d0 and o.ordertime < :d1 then 1 else 0 end), 0), "
            + "coalesce(sum(case when o.ordertime >= :d0 and o.ordertime < :d1 and (o.status is null or o.status <> 'CANCELLED') then o.price else 0.0 end), 0.0), "
            + "coalesce(sum(case when o.ordertime >= :d1 and o.ordertime < :d2 then 1 else 0 end), 0), "
            + "coalesce(sum(case when o.ordertime >= :d1 and o.ordertime < :d2 and (o.status is null or o.status <> 'CANCELLED') then o.price else 0.0 end), 0.0), "
            + "coalesce(sum(case when o.ordertime >= :d2 and o.ordertime < :d3 then 1 else 0 end), 0), "
            + "coalesce(sum(case when o.ordertime >= :d2 and o.ordertime < :d3 and (o.status is null or o.status <> 'CANCELLED') then o.price else 0.0 end), 0.0), "
            + "coalesce(sum(case when o.ordertime >= :d3 and o.ordertime < :d4 then 1 else 0 end), 0), "
            + "coalesce(sum(case when o.ordertime >= :d3 and o.ordertime < :d4 and (o.status is null or o.status <> 'CANCELLED') then o.price else 0.0 end), 0.0), "
            + "coalesce(sum(case when o.ordertime >= :d4 and o.ordertime < :d5 then 1 else 0 end), 0), "
            + "coalesce(sum(case when o.ordertime >= :d4 and o.ordertime < :d5 and (o.status is null or o.status <> 'CANCELLED') then o.price else 0.0 end), 0.0), "
            + "coalesce(sum(case when o.ordertime >= :d5 and o.ordertime < :d6 then 1 else 0 end), 0), "
            + "coalesce(sum(case when o.ordertime >= :d5 and o.ordertime < :d6 and (o.status is null or o.status <> 'CANCELLED') then o.price else 0.0 end), 0.0), "
            + "coalesce(sum(case when o.ordertime >= :d6 and o.ordertime < :d7 then 1 else 0 end), 0), "
            + "coalesce(sum(case when o.ordertime >= :d6 and o.ordertime < :d7 and (o.status is null or o.status <> 'CANCELLED') then o.price else 0.0 end), 0.0) "
            + "from OrderEntity o where o.ordertime >= :d0 and o.ordertime < :d7")
    List<Object[]> aggregateOverviewDaily(@Param("d0") LocalDateTime d0,
                                   @Param("d1") LocalDateTime d1,
                                   @Param("d2") LocalDateTime d2,
                                   @Param("d3") LocalDateTime d3,
                                   @Param("d4") LocalDateTime d4,
                                   @Param("d5") LocalDateTime d5,
                                   @Param("d6") LocalDateTime d6,
                                   @Param("d7") LocalDateTime d7);
}
