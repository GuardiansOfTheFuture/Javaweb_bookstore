package com.bookstore.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.LocalDateTime;

/**
 * Persisted Bearer session. Only the SHA-256 hash of the random token is stored;
 * the plaintext token is returned to the browser once and never written to the DB.
 * user_id is a soft reference (no FK), consistent with cart_item, so session rows
 * can be cleaned up independently of user rows and old libraries migrate cleanly.
 */
@Entity
@Table(name = "auth_session",
        uniqueConstraints = @UniqueConstraint(name = "auth_session_token_hash_UQ",
                columnNames = {"token_hash"}),
        indexes = {
                @Index(name = "auth_session_user_id_idx", columnList = "user_id"),
                @Index(name = "auth_session_expires_at_idx", columnList = "expires_at")
        })
public class AuthSessionEntity {
    @Id
    @Column(name = "id", length = 64, nullable = false)
    private String id;

    @Column(name = "token_hash", length = 64, nullable = false, unique = true)
    private String tokenHash;

    @Column(name = "user_id", length = 40, nullable = false)
    private String userId;

    @Column(name = "username", length = 40, nullable = false)
    private String username;

    @Column(name = "is_admin", nullable = false)
    private boolean admin;

    @Column(name = "expires_at", nullable = false)
    private LocalDateTime expiresAt;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Column(name = "last_seen_at", nullable = false)
    private LocalDateTime lastSeenAt;

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }
    public String getTokenHash() { return tokenHash; }
    public void setTokenHash(String tokenHash) { this.tokenHash = tokenHash; }
    public String getUserId() { return userId; }
    public void setUserId(String userId) { this.userId = userId; }
    public String getUsername() { return username; }
    public void setUsername(String username) { this.username = username; }
    public boolean isAdmin() { return admin; }
    public void setAdmin(boolean admin) { this.admin = admin; }
    public LocalDateTime getExpiresAt() { return expiresAt; }
    public void setExpiresAt(LocalDateTime expiresAt) { this.expiresAt = expiresAt; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public LocalDateTime getLastSeenAt() { return lastSeenAt; }
    public void setLastSeenAt(LocalDateTime lastSeenAt) { this.lastSeenAt = lastSeenAt; }
}
