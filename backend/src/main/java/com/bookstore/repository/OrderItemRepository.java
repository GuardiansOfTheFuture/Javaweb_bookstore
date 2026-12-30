package com.bookstore.repository;

import com.bookstore.domain.OrderItemEntity;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface OrderItemRepository extends JpaRepository<OrderItemEntity, String> {
    List<OrderItemEntity> findByOrderIdOrderById(String orderId);

    /**
     * 一键复购用标量查询：直接取 quantity 与 book_id 外键原值（不 join book 表实体、不触发懒加载代理初始化），
     * 即使 book 行已被删除（book_id 成为悬空外键）也能拿到原 bookId 判跳过，不会抛 EntityNotFoundException。
     * 返回 [quantity(Number), bookId(String)]，按订单项 id 升序稳定排序。
     */
    @Query(value = "select quantity, book_id from orderitem where order_id = :orderId order by id", nativeQuery = true)
    List<Object[]> findBuyAgainLines(@Param("orderId") String orderId);

    /**
     * 「我的订单」分页组装用：本页全部订单的明细一次批量取出（left join fetch 图书），禁止逐单 N+1。
     * left join 使图书行已删除的明细 book 为 null（DTO 显示「（图书已删除）」），不抛懒加载异常；
     * 按 order id、明细 id 升序，服务层分组后每单明细顺序与单笔查询一致。
     */
    @Query("select oi from OrderItemEntity oi left join fetch oi.book "
            + "where oi.order.id in :orderIds order by oi.order.id asc, oi.id asc")
    List<OrderItemEntity> findByOrderIdsWithBook(@Param("orderIds") Collection<String> orderIds);

    /**
     * 后台删书前置检查：该书是否已有订单明细。orderitem.book_id 是真实外键（无级联），
     * 有订单的书删不掉，服务层据此提前抛 409 人话，而不是等 FK 违规抛通用冲突。
     */
    boolean existsByBook_Id(String bookId);

    /**
     * 后台数据概览热销 Top 聚合（数据库层 group by + LIMIT，不再全量拉明细进内存）：
     * 只算未取消订单（status='CANCELLED' 排除，status=null 老行计入）、quantity>0 的行；
     * price 为 null 的行只计件数不计金额（sum 忽略 null、coalesce 兜 0）；
     * 内连接图书，图书已删/关联为空的行自然跳过。按件数合计降序、bookId 升序兜底，
     * 取前几名由调用方 Pageable 决定。返回行 [bookId, bookName, 件数合计, 金额合计]。
     */
    @Query("select b.id, b.name, sum(oi.quantity), coalesce(sum(oi.price), 0.0) "
            + "from OrderItemEntity oi join oi.book b join oi.order o "
            + "where oi.quantity > 0 and (o.status is null or o.status <> 'CANCELLED') "
            + "group by b.id, b.name order by sum(oi.quantity) desc, b.id asc")
    List<Object[]> findTopBooksByQuantity(org.springframework.data.domain.Pageable pageable);

    /**
     * 「已购评价」批量判定：给定图书与一批评价作者 userId，返回其中在本店买过该书的
     * userId（distinct，一人多单只回一行）。口径与热销聚合一致：订单
     * status='CANCELLED' 排除、status=null 老行计入。只按本页作者批量查一次，
     * 禁止逐条 N+1；userIds 为空时调用方短路（IN 空集合在部分数据库报错）。
     */
    @Query("select distinct o.user.id from OrderItemEntity oi join oi.order o "
            + "where oi.book.id = :bookId and o.user.id in :userIds "
            + "and (o.status is null or o.status <> 'CANCELLED')")
    List<String> findVerifiedBuyerIds(@Param("bookId") String bookId,
                                      @Param("userIds") Collection<String> userIds);
}
