package com.bookstore.repository;

import com.bookstore.domain.UserNotificationEntity;
import java.time.LocalDateTime;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface UserNotificationRepository extends JpaRepository<UserNotificationEntity, String> {
    Page<UserNotificationEntity> findByUserId(String userId, Pageable pageable);

    Page<UserNotificationEntity> findByUserIdAndIsRead(String userId, Boolean isRead, Pageable pageable);

    long countByUserIdAndIsRead(String userId, Boolean isRead);

    /** 本人通知定位：他人与不存在的 id 都得到 Optional.empty()，由服务层统一 404。 */
    Optional<UserNotificationEntity> findByIdAndUserId(String id, String userId);

    /** 原子批量把本人未读行置为已读，返回本次真正更新的条数（不含此前已读行）。 */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update UserNotificationEntity n set n.isRead = true, n.readAt = :now "
            + "where n.userId = :userId and (n.isRead is null or n.isRead = false)")
    int markAllUnreadAsRead(@Param("userId") String userId, @Param("now") LocalDateTime now);
}
