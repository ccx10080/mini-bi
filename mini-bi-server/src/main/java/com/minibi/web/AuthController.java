package com.minibi.web;

import com.minibi.auth.AuthContext;
import com.minibi.auth.AuthRepository;
import com.minibi.auth.AuthService;
import com.minibi.auth.AuthUser;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 登录认证、当前用户信息与管理员用户/行级权限管理接口。
 */
@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {

    private final AuthService authService;
    private final AuthRepository authRepository;

    public AuthController(AuthService authService, AuthRepository authRepository) {
        this.authService = authService;
        this.authRepository = authRepository;
    }

    @PostMapping("/login")
    public Map<String, Object> login(@RequestBody Map<String, Object> req) {
        try {
            String u = req.get("username") == null ? "" : req.get("username").toString();
            String p = req.get("password") == null ? "" : req.get("password").toString();
            Map<String, Object> res = authService.login(u, p);
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("ok", true);
            out.putAll(res);
            return out;
        } catch (Exception e) {
            return fail(e.getMessage());
        }
    }

    @GetMapping("/me")
    public Map<String, Object> me() {
        AuthUser u = AuthContext.get();
        if (u == null) {
            return Map.of("ok", true, "authenticated", false);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        out.put("authenticated", true);
        out.put("user", Map.of(
                "userId", u.userId(),
                "username", u.username(),
                "displayName", u.displayName(),
                "role", u.role()
        ));
        return out;
    }

    @GetMapping("/users")
    public Map<String, Object> listUsers() {
        return ok("users", authRepository.listUsers());
    }

    @PostMapping("/users")
    public Map<String, Object> saveUser(@RequestBody Map<String, Object> req) {
        try {
            return ok("user", authRepository.saveUser(req));
        } catch (Exception e) {
            return fail(e.getMessage());
        }
    }

    @DeleteMapping("/users/{userId}")
    public Map<String, Object> deleteUser(@PathVariable("userId") String userId) {
        try {
            authRepository.deleteUser(userId);
            return ok("deleted", userId);
        } catch (Exception e) {
            return fail(e.getMessage());
        }
    }

    @GetMapping("/permissions")
    public Map<String, Object> listPermissions() {
        return ok("permissions", authRepository.listPermissions());
    }

    @PostMapping("/permissions")
    public Map<String, Object> savePermission(@RequestBody Map<String, Object> req) {
        try {
            return ok("permission", authRepository.savePermission(req));
        } catch (Exception e) {
            return fail(e.getMessage());
        }
    }

    @DeleteMapping("/permissions/{permId}")
    public Map<String, Object> deletePermission(@PathVariable("permId") String permId) {
        try {
            authRepository.deletePermission(permId);
            return ok("deleted", permId);
        } catch (Exception e) {
            return fail(e.getMessage());
        }
    }

    @GetMapping("/col-permissions")
    public Map<String, Object> listColPermissions() {
        return ok("colPermissions", authRepository.listColPermissions());
    }

    @PostMapping("/col-permissions")
    public Map<String, Object> saveColPermission(@RequestBody Map<String, Object> req) {
        try {
            return ok("colPermission", authRepository.saveColPermission(req));
        } catch (Exception e) {
            return fail(e.getMessage());
        }
    }

    @DeleteMapping("/col-permissions/{colPermId}")
    public Map<String, Object> deleteColPermission(@PathVariable("colPermId") String colPermId) {
        try {
            authRepository.deleteColPermission(colPermId);
            return ok("deleted", colPermId);
        } catch (Exception e) {
            return fail(e.getMessage());
        }
    }

    private static Map<String, Object> ok(String key, Object value) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("ok", true);
        m.put(key, value);
        return m;
    }

    private static Map<String, Object> fail(String msg) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("ok", false);
        m.put("error", msg == null ? "操作失败" : msg);
        return m;
    }
}
