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

    /** 热销聚合一次性取出明细并 fetch join 关联图书/订单，避免逐单查明细 N+1；内连接自动跳过图书为空的行。 */
    @Query("select oi from OrderItemEntity oi join fetch oi.order join fetch oi.book")
    List<OrderItemEntity> findAllWithOrderAndBook();
}
