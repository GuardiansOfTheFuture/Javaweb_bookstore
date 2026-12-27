package com.bookstore.repository;

import com.bookstore.domain.CartItemEntity;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.transaction.annotation.Transactional;

public interface CartItemRepository extends JpaRepository<CartItemEntity, String> {
    List<CartItemEntity> findByCartTokenOrderByCreatedAtAscIdAsc(String cartToken);

    Optional<CartItemEntity> findByCartTokenAndBookId(String cartToken, String bookId);

    @Transactional
    void deleteByCartToken(String cartToken);
}
