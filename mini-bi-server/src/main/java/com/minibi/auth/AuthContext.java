package com.minibi.auth;

/**
 * 基于 ThreadLocal 的请求级登录用户上下文（兼容虚拟线程）。
 */
public final class AuthContext {

    private static final ThreadLocal<AuthUser> CURRENT = new ThreadLocal<>();

    private AuthContext() {}

    public static void set(AuthUser user) {
        CURRENT.set(user);
    }

    public static AuthUser get() {
        return CURRENT.get();
    }

    public static String currentUserId() {
        AuthUser u = CURRENT.get();
        return u == null ? "anonymous" : u.userId();
    }

    public static void clear() {
        CURRENT.remove();
    }
}
