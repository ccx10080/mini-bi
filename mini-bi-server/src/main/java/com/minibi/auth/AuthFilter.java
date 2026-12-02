package com.minibi.auth;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * 全局 API 鉴权与严格 RBAC 角色拦截器：
 * - ADMIN：全站管理（数据源/物理表预览/CSV 上传/语义模型维护/用户与行级权限管理）；
 * - ANALYST：多维探索、看板编排与报表保存（仅限已授权模型与自身行级数据权限）；
 * - VIEWER：全站只读（可查询探索、看看板与导出，禁止所有写操作）。
 */
@Component
@Order(1)
public class AuthFilter extends OncePerRequestFilter {

    private final AuthService authService;

    public AuthFilter(AuthService authService) {
        this.authService = authService;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse resp, FilterChain chain)
            throws ServletException, IOException {
        String path = req.getRequestURI();
        if (!path.startsWith("/api/")) {
            chain.doFilter(req, resp);
            return;
        }

        String token = extractToken(req);
        AuthUser user = token == null ? null : authService.verifyToken(token);
        if (user != null) {
            AuthContext.set(user);
        }

        try {
            if ("/api/v1/auth/login".equals(path) || "/api/v1/auth/me".equals(path)) {
                chain.doFilter(req, resp);
                return;
            }
            if (user == null) {
                writeJsonError(resp, HttpServletResponse.SC_UNAUTHORIZED, "UNAUTHORIZED", "登录已失效或账号已禁用，请重新登录");
                return;
            }

            String method = req.getMethod();
            boolean isWrite = "POST".equalsIgnoreCase(method) || "PUT".equalsIgnoreCase(method) || "DELETE".equalsIgnoreCase(method);

            // 1. 权限管理接口仅限 ADMIN
            if ((path.startsWith("/api/v1/auth/users")
                    || path.startsWith("/api/v1/auth/permissions")
                    || path.startsWith("/api/v1/auth/col-permissions")) && !user.isAdmin()) {
                writeJsonError(resp, HttpServletResponse.SC_FORBIDDEN, "FORBIDDEN", "仅系统管理员可访问权限管理");
                return;
            }

            // 2. 数据源管理与物理表样本预览/CSV 入库仅限 ADMIN（防止非管理员预览底层物理表绕过 RLS）
            if (path.startsWith("/api/v1/datasources") && !user.isAdmin()) {
                writeJsonError(resp, HttpServletResponse.SC_FORBIDDEN, "FORBIDDEN", "仅系统管理员可访问数据源与底层物理表");
                return;
            }

            // 3. 语义模型的增删改仅限 ADMIN（防止受控用户自建新模型绕过绑定在原模型上的 RLS）
            if (path.startsWith("/api/v1/models") && isWrite && !user.isAdmin()) {
                writeJsonError(resp, HttpServletResponse.SC_FORBIDDEN, "FORBIDDEN", "仅系统管理员可新建或修改语义模型");
                return;
            }

            // 4. VIEWER 角色禁止修改或删除看板、报表与分享设置
            if (user.isViewer() && isWrite && (path.startsWith("/api/v1/dashboards")
                    || path.startsWith("/api/v1/reports")
                    || path.startsWith("/api/v1/workbench"))) {
                writeJsonError(resp, HttpServletResponse.SC_FORBIDDEN, "FORBIDDEN", "只读查看员无权保存、分享或删除看板与报表");
                return;
            }

            chain.doFilter(req, resp);
        } finally {
            AuthContext.clear();
        }
    }

    private static String extractToken(HttpServletRequest req) {
        String auth = req.getHeader("Authorization");
        if (auth != null && auth.startsWith("Bearer ")) {
            return auth.substring(7).trim();
        }
        String alt = req.getHeader("X-MiniBi-Token");
        return (alt != null && !alt.isBlank()) ? alt.trim() : null;
    }

    private static void writeJsonError(HttpServletResponse resp, int status, String code, String msg) throws IOException {
        resp.setStatus(status);
        resp.setContentType("application/json; charset=UTF-8");
        String json = "{\"ok\":false,\"code\":\"" + code + "\",\"error\":\"" + msg + "\"}";
        resp.getOutputStream().write(json.getBytes(StandardCharsets.UTF_8));
    }
}
