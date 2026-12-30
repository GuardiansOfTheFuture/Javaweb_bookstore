package com.bookstore.repository;

import com.bookstore.domain.CartItemEntity;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

public interface CartItemRepository extends JpaRepository<CartItemEntity, String> {
    List<CartItemEntity> findByCartTokenOrderByCreatedAtAscIdAsc(String cartToken);

    Optional<CartItemEntity> findByCartTokenAndBookId(String cartToken, String bookId);

    @Transactional
    void deleteByCartToken(String cartToken);

    /** 后台删书同事务清理：删除所有购物车中该书的行（软引用无外键，不清会留孤儿行）。 */
    @Transactional
    long deleteByBookId(String bookId);

    /**
     * 废弃购物车全局清理：删除「整车最近 updatedAt 严格早于 cutoff」的全部行。
     * 按 cartToken 分组取 max(updatedAt) 判定整车过期，与 CartService.isExpired
     * 整车口径一致——活跃车里的旧行不逐条删；整车 updatedAt 全为 null 时
     * max 为 null、having 不成立，不误删。excludeToken 为当前正在加购的车，
     * 无条件排除。返回删除行数。
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from CartItemEntity c where c.cartToken <> :excludeToken "
            + "and c.cartToken in (select c2.cartToken from CartItemEntity c2 "
            + "group by c2.cartToken having max(c2.updatedAt) < :cutoff)")
    int deleteAbandonedCarts(@Param("excludeToken") String excludeToken,
                             @Param("cutoff") LocalDateTime cutoff);
}
