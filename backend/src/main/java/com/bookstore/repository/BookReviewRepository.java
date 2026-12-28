package com.bookstore.repository;

import com.bookstore.domain.BookReviewEntity;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface BookReviewRepository extends JpaRepository<BookReviewEntity, String> {
    /** 某本书的公开评价，按 updated_at 倒序（同一毫秒内用 id 兜底保证顺序稳定）。 */
    List<BookReviewEntity> findByBookIdOrderByUpdatedAtDescIdDesc(String bookId);

    /** 一人一书一条评价：发表时更新原行，删除时只定位本人行。 */
    Optional<BookReviewEntity> findByUserIdAndBookId(String userId, String bookId);
}
