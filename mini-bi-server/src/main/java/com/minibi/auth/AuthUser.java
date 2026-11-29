package com.minibi.auth;

/**
 * 当前登录用户上下文对象。
 */
public record AuthUser(String userId, String username, String displayName, String role) {
    public boolean isAdmin() {
        return "ADMIN".equalsIgnoreCase(role);
    }

    public boolean isViewer() {
        return "VIEWER".equalsIgnoreCase(role);
    }
}
