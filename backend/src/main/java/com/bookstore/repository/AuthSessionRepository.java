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
}
