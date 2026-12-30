package com.bookstore.repository;

import com.bookstore.domain.AuthSessionEntity;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AuthSessionRepository extends JpaRepository<AuthSessionEntity, String> {
    Optional<AuthSessionEntity> findByTokenHash(String tokenHash);

    /**
     * 全局清理全部已过期会话行，返回删除行数。边界与 AuthService.authenticate
     * 的拒绝口径一致：expiresAt 等于 now 也算过期（!isAfter），故用 <=。
     * expires_at 有索引，批量删代价低；H2 与 MySQL 8 通用。
     */
    @Modifying
    @Query("delete from AuthSessionEntity s where s.expiresAt <= :now")
    int deleteExpiredSessions(@Param("now") LocalDateTime now);

    /** All sessions of one user; used to keep only the current session after a password change. */
    List<AuthSessionEntity> findByUserId(String userId);

    /** 该用户全部会话按创建时间升序（同刻以最近活跃升序兜底）；用于超上限时淘汰最旧会话。 */
    List<AuthSessionEntity> findByUserIdOrderByCreatedAtAscLastSeenAtAsc(String userId);
}
