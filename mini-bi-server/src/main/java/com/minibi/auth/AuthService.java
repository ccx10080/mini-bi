package com.minibi.auth;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 无状态 HMAC-SHA256 Token 签发与实时状态验签服务：
 * 1. 未显式配置密钥时自动生成 32 字节随机密钥持久化到 ./data/.auth_secret；
 * 2. 验签后实时回查 AuthRepository 确认用户未被禁用/删除且角色为最新；
 * 3. 内置单用户名连续失败 5 次锁定 60 秒防暴力破解限流。
 */
@Service
public class AuthService {

    private static final long TOKEN_TTL_MS = 24L * 60 * 60 * 1000;
    private static final int MAX_LOGIN_FAILURES = 5;
    private static final long LOCK_WINDOW_MS = 60_000L;

    private final AuthRepository authRepository;
    private final ObjectMapper objectMapper;
    private final byte[] secretKey;
    private final Map<String, long[]> failureTracker = new ConcurrentHashMap<>();

    public AuthService(AuthRepository authRepository,
                       ObjectMapper objectMapper,
                       @Value("${mini-bi.auth.secret:}") String configuredSecret) {
        this.authRepository = authRepository;
        this.objectMapper = objectMapper;
        this.secretKey = resolveSecretKey(configuredSecret);
    }

    public Map<String, Object> login(String username, String password) {
        if (username == null || username.isBlank() || password == null || password.isBlank()) {
            throw new IllegalArgumentException("用户名和密码不能为空");
        }
        String uname = username.trim();
        checkNotLocked(uname);

        Map<String, Object> row = authRepository.findByUsername(uname);
        if (row == null) {
            recordFailure(uname);
            throw new IllegalArgumentException("用户名或密码错误");
        }
        if (Boolean.FALSE.equals(row.get("enabled"))) {
            throw new IllegalArgumentException("该账号已被禁用");
        }
        if (!AuthRepository.verifyPassword(password, String.valueOf(row.get("password_hash")))) {
            recordFailure(uname);
            throw new IllegalArgumentException("用户名或密码错误");
        }
        failureTracker.remove(uname);

        AuthUser user = new AuthUser(
                String.valueOf(row.get("user_id")),
                String.valueOf(row.get("username")),
                String.valueOf(row.get("display_name")),
                String.valueOf(row.get("role"))
        );
        String token = signToken(user);

        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("token", token);
        resp.put("user", Map.of(
                "userId", user.userId(),
                "username", user.username(),
                "displayName", user.displayName(),
                "role", user.role()
        ));
        return resp;
    }

    public String signToken(AuthUser user) {
        try {
            Map<String, Object> claims = new LinkedHashMap<>();
            claims.put("uid", user.userId());
            claims.put("u", user.username());
            claims.put("dn", user.displayName());
            claims.put("r", user.role());
            claims.put("exp", System.currentTimeMillis() + TOKEN_TTL_MS);

            String payload = Base64.getUrlEncoder().withoutPadding()
                    .encodeToString(objectMapper.writeValueAsBytes(claims));
            String sig = hmac(payload);
            return payload + "." + sig;
        } catch (Exception e) {
            throw new IllegalStateException("签发令牌失败", e);
        }
    }

    public AuthUser verifyToken(String token) {
        if (token == null || !token.contains(".")) return null;
        try {
            String[] parts = token.split("\\.", 2);
            String expectedSig = hmac(parts[0]);
            if (!MessageDigest.isEqual(
                    expectedSig.getBytes(StandardCharsets.UTF_8),
                    parts[1].getBytes(StandardCharsets.UTF_8))) {
                return null;
            }
            byte[] decoded = Base64.getUrlDecoder().decode(parts[0]);
            Map<String, Object> claims = objectMapper.readValue(decoded, new TypeReference<>() {});
            long exp = ((Number) claims.get("exp")).longValue();
            if (System.currentTimeMillis() > exp) return null;

            String uid = String.valueOf(claims.get("uid"));
            // 实时回查数据库活跃状态与最新角色，确保禁用/删除/降权立即生效
            return authRepository.findActiveUserById(uid);
        } catch (Exception e) {
            return null;
        }
    }

    private void checkNotLocked(String username) {
        long[] state = failureTracker.get(username);
        if (state == null) return;
        if (state[0] >= MAX_LOGIN_FAILURES && System.currentTimeMillis() - state[1] < LOCK_WINDOW_MS) {
            throw new IllegalArgumentException("登录失败次数过多，请 1 分钟后再试");
        }
        if (System.currentTimeMillis() - state[1] >= LOCK_WINDOW_MS) {
            failureTracker.remove(username);
        }
    }

    private void recordFailure(String username) {
        long now = System.currentTimeMillis();
        failureTracker.compute(username, (k, v) -> {
            if (v == null || now - v[1] >= LOCK_WINDOW_MS) {
                return new long[]{1L, now};
            }
            return new long[]{v[0] + 1L, now};
        });
    }

    private static byte[] resolveSecretKey(String configured) {
        if (configured != null && !configured.isBlank()) {
            return configured.trim().getBytes(StandardCharsets.UTF_8);
        }
        Path secretFile = Path.of("./data/.auth_secret");
        try {
            if (Files.exists(secretFile)) {
                String saved = Files.readString(secretFile, StandardCharsets.UTF_8).trim();
                if (!saved.isEmpty()) {
                    return saved.getBytes(StandardCharsets.UTF_8);
                }
            }
            if (secretFile.getParent() != null) {
                Files.createDirectories(secretFile.getParent());
            }
            byte[] rnd = new byte[32];
            new SecureRandom().nextBytes(rnd);
            String generated = Base64.getUrlEncoder().withoutPadding().encodeToString(rnd);
            Files.writeString(secretFile, generated, StandardCharsets.UTF_8);
            return generated.getBytes(StandardCharsets.UTF_8);
        } catch (Exception e) {
            byte[] fallback = new byte[32];
            new SecureRandom().nextBytes(fallback);
            return fallback;
        }
    }

    private String hmac(String data) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secretKey, "HmacSHA256"));
        byte[] raw = mac.doFinal(data.getBytes(StandardCharsets.UTF_8));
        return Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
    }
}
