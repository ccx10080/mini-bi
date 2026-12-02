package com.minibi.auth;

import com.minibi.cache.OlapQueryCache;
import com.minibi.meta.MetaRepository;
import jakarta.annotation.PostConstruct;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 基于 H2 bi_user 与 bi_row_permission 表的用户与行级数据权限仓储。
 * 内置活跃用户状态缓存（变更时即时失效），保证禁用/删除/降权立即生效。
 */
@Repository
public class AuthRepository {

    private static final SecureRandom RANDOM = new SecureRandom();
    private final JdbcClient jdbcClient;
    private final OlapQueryCache queryCache;
    // userId -> Optional<AuthUser>（为空表示不存在或已禁用），变更用户时清空
    private final Map<String, Optional<AuthUser>> activeUserCache = new ConcurrentHashMap<>();

    public AuthRepository(JdbcClient jdbcClient, OlapQueryCache queryCache) {
        this.jdbcClient = jdbcClient;
        this.queryCache = queryCache;
    }

    @PostConstruct
    public void initDefaultUsersAndPermissions() {
        Integer cnt = jdbcClient.sql("SELECT COUNT(*) FROM bi_user")
                .query(Integer.class)
                .single();
        if (cnt != null && cnt > 0) {
            return;
        }
        insertSeedUser("u_admin", "admin", "系统管理员", "admin123", "ADMIN");
        insertSeedUser("u_east", "east_mgr", "华东区经理", "123456", "ANALYST");
        insertSeedUser("u_north", "north_mgr", "华东/华北查看员", "123456", "VIEWER");

        insertSeedPerm("p_east_region", "u_east", MetaRepository.DEFAULT_DSET_ID, "region_id", "R1");
        insertSeedPerm("p_north_region", "u_north", MetaRepository.DEFAULT_DSET_ID, "region_id", "R1,R2");
    }

    private void insertSeedUser(String uid, String username, String displayName, String rawPwd, String role) {
        jdbcClient.sql("INSERT INTO bi_user(user_id, username, display_name, password_hash, role, enabled) " +
                "VALUES (:id, :u, :dn, :ph, :r, TRUE)")
                .param("id", uid)
                .param("u", username)
                .param("dn", displayName)
                .param("ph", hashPassword(rawPwd))
                .param("r", role)
                .update();
    }

    private void insertSeedPerm(String pid, String uid, String dsetId, String colName, String vals) {
        jdbcClient.sql("INSERT INTO bi_row_permission(perm_id, user_id, dset_id, col_name, allowed_values) " +
                "VALUES (:pid, :uid, :did, :col, :vals)")
                .param("pid", pid)
                .param("uid", uid)
                .param("did", dsetId)
                .param("col", colName)
                .param("vals", vals)
                .update();
    }

    public Map<String, Object> findByUsername(String username) {
        return jdbcClient.sql("SELECT user_id, username, display_name, password_hash, role, enabled " +
                "FROM bi_user WHERE username = :u")
                .param("u", username)
                .query()
                .listOfRows()
                .stream()
                .findFirst()
                .orElse(null);
    }

    /**
     * 回查用户最新启用状态与角色（用于每次 Token 鉴权时实时生效禁用/删除/降权）。
     */
    public AuthUser findActiveUserById(String userId) {
        if (userId == null || userId.isBlank()) return null;
        return activeUserCache.computeIfAbsent(userId, id -> {
            Map<String, Object> row = jdbcClient.sql(
                    "SELECT user_id, username, display_name, role, enabled FROM bi_user WHERE user_id = :id")
                    .param("id", id)
                    .query()
                    .listOfRows()
                    .stream()
                    .findFirst()
                    .orElse(null);
            if (row == null || Boolean.FALSE.equals(row.get("enabled"))) {
                return Optional.empty();
            }
            return Optional.of(new AuthUser(
                    String.valueOf(row.get("user_id")),
                    String.valueOf(row.get("username")),
                    String.valueOf(row.get("display_name")),
                    String.valueOf(row.get("role"))
            ));
        }).orElse(null);
    }

    public List<Map<String, Object>> listUsers() {
        return jdbcClient.sql("SELECT user_id, username, display_name, role, enabled, updated_at " +
                "FROM bi_user ORDER BY user_id ASC")
                .query()
                .listOfRows();
    }

    public Map<String, Object> saveUser(Map<String, Object> req) {
        String userId = str(req.get("user_id"));
        String username = requireNonBlank(str(req.get("username")), "用户名不能为空");
        String displayName = requireNonBlank(str(req.get("display_name")), "显示名称不能为空");
        String role = str(req.get("role"));
        if (role == null || role.isEmpty()) role = "ANALYST";
        role = role.toUpperCase();
        if (!List.of("ADMIN", "ANALYST", "VIEWER").contains(role)) {
            throw new IllegalArgumentException("无效角色，仅允许 ADMIN / ANALYST / VIEWER");
        }
        boolean enabled = !Boolean.FALSE.equals(req.get("enabled"));
        String password = str(req.get("password"));

        if (userId == null || userId.isEmpty()) {
            if (findByUsername(username) != null) {
                throw new IllegalArgumentException("用户名已存在: " + username);
            }
            userId = "u_" + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
            requireNonBlank(password, "新建用户必须设置初始密码");
            jdbcClient.sql("INSERT INTO bi_user(user_id, username, display_name, password_hash, role, enabled) " +
                    "VALUES (:id, :u, :dn, :ph, :r, :en)")
                    .param("id", userId)
                    .param("u", username)
                    .param("dn", displayName)
                    .param("ph", hashPassword(password))
                    .param("r", role)
                    .param("en", enabled)
                    .update();
        } else {
            if ("u_admin".equals(userId) && (!enabled || !"ADMIN".equals(role))) {
                throw new IllegalArgumentException("默认系统管理员不允许降权或禁用");
            }
            if (password != null && !password.isEmpty()) {
                jdbcClient.sql("UPDATE bi_user SET display_name = :dn, role = :r, enabled = :en, " +
                        "password_hash = :ph, updated_at = CURRENT_TIMESTAMP WHERE user_id = :id")
                        .param("id", userId)
                        .param("dn", displayName)
                        .param("r", role)
                        .param("en", enabled)
                        .param("ph", hashPassword(password))
                        .update();
            } else {
                jdbcClient.sql("UPDATE bi_user SET display_name = :dn, role = :r, enabled = :en, " +
                        "updated_at = CURRENT_TIMESTAMP WHERE user_id = :id")
                        .param("id", userId)
                        .param("dn", displayName)
                        .param("r", role)
                        .param("en", enabled)
                        .update();
            }
        }
        activeUserCache.remove(userId);
        queryCache.invalidateAll();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("user_id", userId);
        out.put("username", username);
        out.put("display_name", displayName);
        out.put("role", role);
        out.put("enabled", enabled);
        return out;
    }

    public void deleteUser(String userId) {
        if ("u_admin".equals(userId)) {
            throw new IllegalArgumentException("默认系统管理员不允许删除");
        }
        jdbcClient.sql("DELETE FROM bi_row_permission WHERE user_id = :id").param("id", userId).update();
        jdbcClient.sql("DELETE FROM bi_col_permission WHERE user_id = :id").param("id", userId).update();
        jdbcClient.sql("DELETE FROM bi_user WHERE user_id = :id").param("id", userId).update();
        activeUserCache.remove(userId);
        queryCache.invalidateAll();
    }

    public List<Map<String, Object>> listPermissions() {
        return jdbcClient.sql("SELECT p.perm_id, p.user_id, u.username, u.display_name, p.dset_id, p.col_name, p.allowed_values, p.updated_at " +
                "FROM bi_row_permission p LEFT JOIN bi_user u ON p.user_id = u.user_id " +
                "ORDER BY p.updated_at DESC")
                .query()
                .listOfRows();
    }

    public Map<String, List<String>> getUserRowPermissions(String userId, String dsetId) {
        List<Map<String, Object>> rows = jdbcClient.sql(
                "SELECT col_name, allowed_values FROM bi_row_permission " +
                        "WHERE user_id = :uid AND (dset_id = :did OR dset_id = '*')")
                .param("uid", userId)
                .param("did", dsetId)
                .query()
                .listOfRows();
        Map<String, List<String>> map = new LinkedHashMap<>();
        for (Map<String, Object> row : rows) {
            String col = str(row.get("col_name"));
            String raw = str(row.get("allowed_values"));
            if (col == null || col.isEmpty() || raw == null) continue;
            List<String> vals = new ArrayList<>();
            for (String s : raw.split("[,，]")) {
                String t = s.trim();
                if (!t.isEmpty()) vals.add(t);
            }
            map.computeIfAbsent(col, k -> new ArrayList<>()).addAll(vals);
        }
        return map;
    }

    public Map<String, Object> savePermission(Map<String, Object> req) {
        String permId = str(req.get("perm_id"));
        String userId = requireNonBlank(str(req.get("user_id")), "请选择目标用户");
        String dsetId = requireNonBlank(str(req.get("dset_id")), "请选择目标语义模型");
        String colName = requireNonBlank(str(req.get("col_name")), "请填写受控维度物理字段名");
        String allowedValues = requireNonBlank(str(req.get("allowed_values")), "请填写允许访问的值（多个用逗号分隔）");

        List<String> parsed = new ArrayList<>();
        for (String s : allowedValues.split("[,，]")) {
            String t = s.trim();
            if (!t.isEmpty()) parsed.add(t);
        }
        if (parsed.isEmpty()) {
            throw new IllegalArgumentException("允许访问的值不能为空（请至少填写一个有效值）");
        }
        String normalizedVals = String.join(",", parsed);

        if (permId == null || permId.isEmpty()) {
            permId = "perm_" + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
            jdbcClient.sql("INSERT INTO bi_row_permission(perm_id, user_id, dset_id, col_name, allowed_values) " +
                    "VALUES (:pid, :uid, :did, :col, :vals)")
                    .param("pid", permId)
                    .param("uid", userId)
                    .param("did", dsetId)
                    .param("col", colName)
                    .param("vals", normalizedVals)
                    .update();
        } else {
            jdbcClient.sql("UPDATE bi_row_permission SET user_id = :uid, dset_id = :did, col_name = :col, " +
                    "allowed_values = :vals, updated_at = CURRENT_TIMESTAMP WHERE perm_id = :pid")
                    .param("pid", permId)
                    .param("uid", userId)
                    .param("did", dsetId)
                    .param("col", colName)
                    .param("vals", normalizedVals)
                    .update();
        }
        queryCache.invalidateAll();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("perm_id", permId);
        out.put("user_id", userId);
        out.put("dset_id", dsetId);
        out.put("col_name", colName);
        out.put("allowed_values", normalizedVals);
        return out;
    }

    public void deletePermission(String permId) {
        jdbcClient.sql("DELETE FROM bi_row_permission WHERE perm_id = :id")
                .param("id", permId)
                .update();
        queryCache.invalidateAll();
    }

    public List<Map<String, Object>> listColPermissions() {
        return jdbcClient.sql("SELECT c.col_perm_id, c.user_id, u.username, u.display_name, c.dset_id, c.col_names, c.policy, c.updated_at " +
                "FROM bi_col_permission c LEFT JOIN bi_user u ON c.user_id = u.user_id " +
                "ORDER BY c.updated_at DESC")
                .query()
                .listOfRows();
    }

    public Map<String, String> getUserColumnPolicies(String userId, String dsetId) {
        List<Map<String, Object>> rows = jdbcClient.sql(
                "SELECT col_names, policy FROM bi_col_permission " +
                        "WHERE user_id = :uid AND (dset_id = :did OR dset_id = '*')")
                .param("uid", userId)
                .param("did", dsetId)
                .query()
                .listOfRows();
        Map<String, String> policies = new LinkedHashMap<>();
        for (Map<String, Object> row : rows) {
            String rawCols = str(row.get("col_names"));
            String policy = str(row.get("policy"));
            if (rawCols == null || rawCols.isEmpty()) continue;
            String normPolicy = "MASK".equalsIgnoreCase(policy) ? "MASK" : "HIDE";
            for (String s : rawCols.split("[,，]")) {
                String col = s.trim();
                if (col.isEmpty()) continue;
                String existing = policies.get(col);
                if (!"HIDE".equals(existing)) {
                    policies.put(col, normPolicy);
                }
            }
        }
        return policies;
    }

    public Map<String, Object> saveColPermission(Map<String, Object> req) {
        String colPermId = str(req.get("col_perm_id"));
        String userId = requireNonBlank(str(req.get("user_id")), "请选择目标用户");
        String dsetId = requireNonBlank(str(req.get("dset_id")), "请选择目标语义模型");
        String rawCols = requireNonBlank(str(req.get("col_names")), "请至少选择一个受控字段");
        String policy = str(req.get("policy"));
        String normPolicy = "MASK".equalsIgnoreCase(policy) ? "MASK" : "HIDE";

        List<String> parsed = new ArrayList<>();
        for (String s : rawCols.split("[,，]")) {
            String t = s.trim();
            if (!t.isEmpty() && !parsed.contains(t)) parsed.add(t);
        }
        if (parsed.isEmpty()) {
            throw new IllegalArgumentException("受控字段列表不能为空");
        }
        String normalizedCols = String.join(",", parsed);

        if (colPermId == null || colPermId.isEmpty()) {
            colPermId = "cperm_" + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
            jdbcClient.sql("INSERT INTO bi_col_permission(col_perm_id, user_id, dset_id, col_names, policy) " +
                    "VALUES (:id, :uid, :did, :cols, :pol)")
                    .param("id", colPermId)
                    .param("uid", userId)
                    .param("did", dsetId)
                    .param("cols", normalizedCols)
                    .param("pol", normPolicy)
                    .update();
        } else {
            jdbcClient.sql("UPDATE bi_col_permission SET user_id = :uid, dset_id = :did, col_names = :cols, " +
                    "policy = :pol, updated_at = CURRENT_TIMESTAMP WHERE col_perm_id = :id")
                    .param("id", colPermId)
                    .param("uid", userId)
                    .param("did", dsetId)
                    .param("cols", normalizedCols)
                    .param("pol", normPolicy)
                    .update();
        }
        queryCache.invalidateAll();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("col_perm_id", colPermId);
        out.put("user_id", userId);
        out.put("dset_id", dsetId);
        out.put("col_names", normalizedCols);
        out.put("policy", normPolicy);
        return out;
    }

    public void deleteColPermission(String colPermId) {
        jdbcClient.sql("DELETE FROM bi_col_permission WHERE col_perm_id = :id")
                .param("id", colPermId)
                .update();
        queryCache.invalidateAll();
    }

    public static String hashPassword(String rawPassword) {
        byte[] salt = new byte[16];
        RANDOM.nextBytes(salt);
        byte[] hash = pbkdf2(rawPassword, salt);
        return Base64.getEncoder().encodeToString(salt) + ":" + Base64.getEncoder().encodeToString(hash);
    }

    public static boolean verifyPassword(String rawPassword, String storedHash) {
        if (rawPassword == null || storedHash == null || !storedHash.contains(":")) return false;
        String[] parts = storedHash.split(":", 2);
        byte[] salt = Base64.getDecoder().decode(parts[0]);
        byte[] expected = Base64.getDecoder().decode(parts[1]);
        byte[] actual = pbkdf2(rawPassword, salt);
        return MessageDigest.isEqual(expected, actual);
    }

    private static byte[] pbkdf2(String password, byte[] salt) {
        try {
            PBEKeySpec spec = new PBEKeySpec(password.toCharArray(), salt, 31000, 256);
            SecretKeyFactory skf = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
            return skf.generateSecret(spec).getEncoded();
        } catch (Exception e) {
            throw new IllegalStateException("密码哈希计算失败", e);
        }
    }

    private static String str(Object o) {
        return o == null ? null : o.toString().trim();
    }

    private static String requireNonBlank(String v, String msg) {
        if (v == null || v.isEmpty()) throw new IllegalArgumentException(msg);
        return v;
    }
}
