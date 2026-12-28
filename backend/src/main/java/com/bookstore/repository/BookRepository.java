package com.bookstore.repository;

import com.bookstore.domain.BookEntity;
import java.util.List;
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

    /**
     * 后台一键补货：原子累加库存（stock 非 null 才累加，库存未知不编造成 0 再加）。
     * 与 restoreStock 语义一致，但 clearAutomatically 清一级缓存，确保紧随其后的重读拿到最新库存。
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update BookEntity b set b.stock = b.stock + :qty "
            + "where b.id = :bookId and b.stock is not null")
    int increaseStockIfKnown(@Param("bookId") String bookId, @Param("qty") int qty);

    /** 低库存预警明细：仅 stock 非 null 且 <= threshold，按库存升序、书名升序、id 升序稳定排序。 */
    List<BookEntity> findByStockIsNotNullAndStockLessThanEqualOrderByStockAscNameAscIdAsc(int threshold);

    /** 库存未知（stock = null）的图书数量：单独统计提示，不计入预警。 */
    long countByStockIsNull();
}
