package com.bookstore.repository;

import com.bookstore.domain.BookReviewEntity;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface BookReviewRepository extends JpaRepository<BookReviewEntity, String> {
    /**
     * 某本书的公开评价分页（数据库层筛选 + 分页，count 与数据共用同一 WHERE）：
     * hasRating=false 不按星级筛选（rating 传占位 0），true 只看该星级；
     * 布尔开关避免对 null 参数做 is null 类型推断，与订单分页同一口径。
     * updated_at 倒序、同一时刻 id 倒序兜底保证顺序稳定。
     */
    @Query(value = """
            SELECT r FROM BookReviewEntity r
            WHERE r.bookId = :bookId AND (:hasRating = false OR r.rating = :rating)
            ORDER BY r.updatedAt DESC, r.id DESC
            """,
            countQuery = """
            SELECT COUNT(r) FROM BookReviewEntity r
            WHERE r.bookId = :bookId AND (:hasRating = false OR r.rating = :rating)
            """)
    Page<BookReviewEntity> findPageByBookId(@Param("bookId") String bookId,
                                            @Param("hasRating") boolean hasRating,
                                            @Param("rating") int rating,
                                            Pageable pageable);

    /**
     * 某本书的全量汇总聚合（不受星级筛选与分页影响）：单行 Object[] = [COUNT(r)(Long), SUM(r.rating)(Long)]，
     * 无评价时 COUNT=0、SUM 为 null（调用方按真实空状态处理，不编造 0 分）。
     */
    @Query("""
            SELECT COUNT(r), SUM(r.rating)
            FROM BookReviewEntity r
            WHERE r.bookId = :bookId
            """)
    List<Object[]> aggregateByBookId(@Param("bookId") String bookId);

    /**
     * 某本书的星级分布（全量口径）：每条 Object[] = [rating(Integer), COUNT(r)(Long)]，
     * 无评价的星级不出现结果行，调用方补 0 保证 1~5 键齐全。
     */
    @Query("""
            SELECT r.rating, COUNT(r)
            FROM BookReviewEntity r
            WHERE r.bookId = :bookId
            GROUP BY r.rating
            """)
    List<Object[]> distributionByBookId(@Param("bookId") String bookId);

    /** 一人一书一条评价：发表时更新原行，删除时只定位本人行，公开列表 mine 也走它。 */
    Optional<BookReviewEntity> findByUserIdAndBookId(String userId, String bookId);

    /**
     * 列表徽标用的批量聚合：一次 GROUP BY 查完一整页（或一整份收藏列表）的全部真实汇总，
     * 每条 Object[] = [bookId(String), AVG(rating)(Double), COUNT(r)(Long)]。
     * 只在 :bookIds 非空时调用（调用方 CatalogService 已 guard），避免生成 IN () 非法 SQL。
     * 无评价的图书不会出现结果行，DTO 保持 averageRating=null / reviewCount=0 的真实空状态。
     */
    @Query("""
            SELECT r.bookId, AVG(r.rating), COUNT(r)
            FROM BookReviewEntity r
            WHERE r.bookId IN :bookIds
            GROUP BY r.bookId
            """)
    List<Object[]> aggregateByBookIds(@Param("bookIds") Collection<String> bookIds);
}
