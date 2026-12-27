package com.bookstore.security;

import java.time.Instant;

public record AuthSession(String token, String userId, String username, boolean admin, Instant expiresAt) {
    public boolean isExpired() {
        return Instant.now().isAfter(expiresAt);
    }
}
