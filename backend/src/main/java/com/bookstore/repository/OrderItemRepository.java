package com.bookstore.repository;

import com.bookstore.domain.OrderItemEntity;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface OrderItemRepository extends JpaRepository<OrderItemEntity, String> {
    List<OrderItemEntity> findByOrderIdOrderById(String orderId);

    /** 热销聚合一次性取出明细并 fetch join 关联图书/订单，避免逐单查明细 N+1；内连接自动跳过图书为空的行。 */
    @Query("select oi from OrderItemEntity oi join fetch oi.order join fetch oi.book")
    List<OrderItemEntity> findAllWithOrderAndBook();
}
