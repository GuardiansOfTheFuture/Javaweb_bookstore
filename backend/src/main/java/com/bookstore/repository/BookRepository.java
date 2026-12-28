package com.bookstore.repository;

import com.bookstore.domain.BookEntity;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface BookRepository extends JpaRepository<BookEntity, String>,
        JpaSpecificationExecutor<BookEntity>, BookSearchCustom {
    Optional<BookEntity> findByName(String name);

    /**
     * 原子条件扣减（并发防超卖）：仅当 stock >= qty 时扣减并返回 1，否则返回 0。
     * 由调用方保证 stock 非 null（null 表示库存未知，不拦截也不扣减）；
     * 单条 UPDATE ... WHERE stock >= qty 依赖数据库行锁串行化，无需悲观锁。
     */
    @Modifying(flushAutomatically = true)
    @Query("update BookEntity b set b.stock = b.stock - :qty "
            + "where b.id = :bookId and b.stock >= :qty")
    int deductStockIfSufficient(@Param("bookId") String bookId, @Param("qty") int qty);

    /**
     * 原子回补库存（取消订单同事务内调用）：book 存在且 stock 非 null 才累加；
     * stock IS NULL（库存未知）或图书行不存在时匹配 0 行、原样不动，不报错。
     */
    @Modifying(flushAutomatically = true)
    @Query("update BookEntity b set b.stock = b.stock + :qty "
            + "where b.id = :bookId and b.stock is not null")
    int restoreStock(@Param("bookId") String bookId, @Param("qty") int qty);
}
