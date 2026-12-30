package com.bookstore.repository;

import com.bookstore.domain.AuthSessionEntity;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AuthSessionRepository extends JpaRepository<AuthSessionEntity, String> {
    Optional<AuthSessionEntity> findByTokenHash(String tokenHash);

    /** Used for opportunistic cleanup of this user's expired sessions on login. */
    List<AuthSessionEntity> findByUserIdAndExpiresAtBefore(String userId, LocalDateTime now);

    /** All sessions of one user; used to keep only the current session after a password change. */
    List<AuthSessionEntity> findByUserId(String userId);

    /** 该用户全部会话按创建时间升序（同刻以最近活跃升序兜底）；用于超上限时淘汰最旧会话。 */
    List<AuthSessionEntity> findByUserIdOrderByCreatedAtAscLastSeenAtAsc(String userId);
}
