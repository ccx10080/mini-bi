package com.minibi.meta;

import com.minibi.auth.AuthContext;
import com.minibi.auth.AuthUser;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 资产分享协作仓储：管理多维探索报表与数据看板的分享范围（PRIVATE / USERS / ALL）与目标用户关系。
 */
@Repository
public class ShareRepository {

    private final JdbcClient jdbcClient;

    public ShareRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    /**
     * 列出可供分享选择的活跃用户（仅返回安全展示字段，不含密码）。
     */
    public List<Map<String, Object>> listShareableUsers() {
        return jdbcClient.sql("SELECT user_id, username, display_name, role " +
                "FROM bi_user WHERE enabled = TRUE ORDER BY user_id ASC")
                .query()
                .listOfRows();
    }

    public Map<String, Object> getShareSettings(String assetType, String assetId) {
        String type = normalizeType(assetType);
        Map<String, Object> meta = loadAssetOwnerAndScope(type, assetId);
        List<String> targetUsers = jdbcClient.sql(
                "SELECT target_user FROM bi_asset_share WHERE asset_type = :t AND asset_id = :id ORDER BY shared_at ASC")
                .param("t", type)
                .param("id", assetId)
                .query(String.class)
                .list();

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("assetType", type);
        out.put("assetId", assetId);
        out.put("ownerId", meta.get("owner_id"));
        out.put("shareScope", meta.get("share_scope"));
        out.put("targetUsers", targetUsers);
        return out;
    }

    public Map<String, Object> saveShareSettings(String assetType, String assetId, String shareScope, List<String> targetUsers) {
        String type = normalizeType(assetType);
        String scope = normalizeScope(shareScope);
        Map<String, Object> meta = loadAssetOwnerAndScope(type, assetId);

        AuthUser cur = AuthContext.get();
        String ownerId = String.valueOf(meta.get("owner_id"));
        if (cur == null || (!cur.isAdmin() && !ownerId.equals(cur.userId()))) {
            throw new IllegalArgumentException("仅创建者或管理员可修改分享设置");
        }

        if ("REPORT".equals(type)) {
            jdbcClient.sql("UPDATE bi_saved_report SET share_scope = :s WHERE report_id = :id")
                    .param("s", scope)
                    .param("id", assetId)
                    .update();
        } else {
            jdbcClient.sql("UPDATE bi_dashboard SET share_scope = :s WHERE dash_id = :id")
                    .param("s", scope)
                    .param("id", assetId)
                    .update();
        }

        jdbcClient.sql("DELETE FROM bi_asset_share WHERE asset_type = :t AND asset_id = :id")
                .param("t", type)
                .param("id", assetId)
                .update();

        List<String> cleanTargets = new ArrayList<>();
        if ("USERS".equals(scope) && targetUsers != null) {
            for (String uid : targetUsers) {
                if (uid == null || uid.isBlank() || uid.equals(ownerId) || cleanTargets.contains(uid)) continue;
                cleanTargets.add(uid);
                jdbcClient.sql("INSERT INTO bi_asset_share(share_id, asset_type, asset_id, target_user, shared_by) " +
                        "VALUES (:sid, :t, :aid, :tu, :sb)")
                        .param("sid", "sh_" + UUID.randomUUID().toString().replace("-", "").substring(0, 10))
                        .param("t", type)
                        .param("aid", assetId)
                        .param("tu", uid)
                        .param("sb", cur.userId())
                        .update();
            }
        }
        return getShareSettings(type, assetId);
    }

    public void deleteAssetShares(String assetType, String assetId) {
        jdbcClient.sql("DELETE FROM bi_asset_share WHERE asset_type = :t AND asset_id = :id")
                .param("t", normalizeType(assetType))
                .param("id", assetId)
                .update();
    }

    public boolean isSharedToUser(String assetType, String assetId, String userId) {
        Integer cnt = jdbcClient.sql(
                "SELECT COUNT(*) FROM bi_asset_share WHERE asset_type = :t AND asset_id = :id AND target_user = :uid")
                .param("t", normalizeType(assetType))
                .param("id", assetId)
                .param("uid", userId)
                .query(Integer.class)
                .single();
        return cnt != null && cnt > 0;
    }

    private Map<String, Object> loadAssetOwnerAndScope(String type, String assetId) {
        String sql = "REPORT".equals(type)
                ? "SELECT owner_id, share_scope FROM bi_saved_report WHERE report_id = :id"
                : "SELECT owner_id, share_scope FROM bi_dashboard WHERE dash_id = :id";
        return jdbcClient.sql(sql)
                .param("id", assetId)
                .query()
                .listOfRows()
                .stream()
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException(("REPORT".equals(type) ? "报表不存在: " : "看板不存在: ") + assetId));
    }

    private static String normalizeType(String type) {
        if (type == null) throw new IllegalArgumentException("资产类型不能为空");
        String t = type.trim().toUpperCase();
        if (!"REPORT".equals(t) && !"DASHBOARD".equals(t)) {
            throw new IllegalArgumentException("无效资产类型，仅支持 REPORT / DASHBOARD");
        }
        return t;
    }

    private static String normalizeScope(String scope) {
        if (scope == null || scope.isBlank()) return "PRIVATE";
        String s = scope.trim().toUpperCase();
        if (!"PRIVATE".equals(s) && !"USERS".equals(s) && !"ALL".equals(s)) {
            throw new IllegalArgumentException("无效分享范围，仅支持 PRIVATE / USERS / ALL");
        }
        return s;
    }
}
