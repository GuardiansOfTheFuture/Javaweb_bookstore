package com.bookstore.repository;

import com.bookstore.domain.BookReviewEntity;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface BookReviewRepository extends JpaRepository<BookReviewEntity, String> {
    /** 某本书的公开评价，按 updated_at 倒序（同一毫秒内用 id 兜底保证顺序稳定）。 */
    List<BookReviewEntity> findByBookIdOrderByUpdatedAtDescIdDesc(String bookId);

    /** 一人一书一条评价：发表时更新原行，删除时只定位本人行。 */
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
