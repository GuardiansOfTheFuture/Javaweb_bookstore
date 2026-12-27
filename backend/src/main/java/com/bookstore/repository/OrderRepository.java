package com.bookstore.repository;

import com.bookstore.domain.OrderEntity;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface OrderRepository extends JpaRepository<OrderEntity, String> {
    List<OrderEntity> findByUser_IdOrderByOrdertimeDesc(String userId);
    List<OrderEntity> findByStateOrderByOrdertimeDesc(Boolean state);
    List<OrderEntity> findAllByOrderByOrdertimeDesc();
}
