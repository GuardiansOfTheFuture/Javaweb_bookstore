package com.bookstore.config;

import com.bookstore.common.BusinessException;
import com.bookstore.security.AuthSession;

public final class AuthContext {
    private static final ThreadLocal<AuthSession> CURRENT = new ThreadLocal<>();

    private AuthContext() {}

    static void set(AuthSession session) { CURRENT.set(session); }
    static void clear() { CURRENT.remove(); }

    public static AuthSession current() { return CURRENT.get(); }

    public static AuthSession require() {
        AuthSession session = CURRENT.get();
        if (session == null) {
            throw BusinessException.unauthorized("请先登录后再操作");
        }
        return session;
    }
}
