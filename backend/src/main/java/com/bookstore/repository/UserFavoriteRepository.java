package com.bookstore.repository;

import com.bookstore.domain.UserFavoriteEntity;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface UserFavoriteRepository extends JpaRepository<UserFavoriteEntity, String> {
    /** 本人收藏行，按收藏时间倒序（同一毫秒内用 id 兜底保证顺序稳定）。 */
    List<UserFavoriteEntity> findByUserIdOrderByCreatedAtDescIdDesc(String userId);

    /** 幂等收藏/取消收藏的定位查询，目标用户只从登录会话取。 */
    Optional<UserFavoriteEntity> findByUserIdAndBookId(String userId, String bookId);
}
