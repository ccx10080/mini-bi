package com.minibi.meta;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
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
 * 基于 H2 bi_saved_report 表的分析报表持久化仓储（支持归属隔离与分享可见性控制）。
 */
@Repository
public class ReportRepository {

    private final JdbcClient jdbcClient;
    private final ObjectMapper objectMapper;
    private final ShareRepository shareRepository;

    public ReportRepository(JdbcClient jdbcClient, ObjectMapper objectMapper, ShareRepository shareRepository) {
        this.jdbcClient = jdbcClient;
        this.objectMapper = objectMapper;
        this.shareRepository = shareRepository;
    }

    public List<Map<String, Object>> listReports() {
        AuthUser cur = AuthContext.get();
        String uid = cur == null ? "u_admin" : cur.userId();
        boolean isAdmin = cur != null && cur.isAdmin();

        String sql = isAdmin
                ? "SELECT r.report_id, r.report_name, r.dset_id, r.owner_id, u.display_name AS owner_name, r.share_scope, r.updated_at " +
                  "FROM bi_saved_report r LEFT JOIN bi_user u ON r.owner_id = u.user_id ORDER BY r.updated_at DESC"
                : "SELECT r.report_id, r.report_name, r.dset_id, r.owner_id, u.display_name AS owner_name, r.share_scope, r.updated_at " +
                  "FROM bi_saved_report r LEFT JOIN bi_user u ON r.owner_id = u.user_id " +
                  "WHERE r.owner_id = :uid OR r.share_scope = 'ALL' " +
                  "OR EXISTS (SELECT 1 FROM bi_asset_share s WHERE s.asset_type = 'REPORT' AND s.asset_id = r.report_id AND s.target_user = :uid) " +
                  "ORDER BY r.updated_at DESC";

        List<Map<String, Object>> rows = isAdmin
                ? jdbcClient.sql(sql).query().listOfRows()
                : jdbcClient.sql(sql).param("uid", uid).query().listOfRows();

        List<Map<String, Object>> out = new ArrayList<>(rows.size());
        for (Map<String, Object> r : rows) {
            Map<String, Object> m = new LinkedHashMap<>(r);
            String ownerId = String.valueOf(r.get("owner_id"));
            m.put("is_owner", uid.equals(ownerId));
            m.put("can_edit", isAdmin || uid.equals(ownerId));
            out.add(m);
        }
        return out;
    }

    public Map<String, Object> getReport(String reportId) {
        Map<String, Object> row = jdbcClient.sql(
                "SELECT r.report_id, r.report_name, r.dset_id, r.query_json, r.owner_id, u.display_name AS owner_name, r.share_scope, r.updated_at " +
                "FROM bi_saved_report r LEFT JOIN bi_user u ON r.owner_id = u.user_id WHERE r.report_id = :id")
                .param("id", reportId)
                .query()
                .listOfRows()
                .stream()
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("报表不存在: " + reportId));

        AuthUser cur = AuthContext.get();
        String ownerId = String.valueOf(row.get("owner_id"));
        String scope = String.valueOf(row.get("share_scope"));
        if (cur != null && !cur.isAdmin() && !ownerId.equals(cur.userId()) && !"ALL".equals(scope)
                && !shareRepository.isSharedToUser("REPORT", reportId, cur.userId())) {
            throw new IllegalArgumentException("无权访问该分析报表");
        }

        try {
            Map<String, Object> query = objectMapper.readValue(
                    String.valueOf(row.get("query_json")), new TypeReference<Map<String, Object>>() {});
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("report_id", row.get("report_id"));
            out.put("report_name", row.get("report_name"));
            out.put("dset_id", row.get("dset_id"));
            out.put("owner_id", ownerId);
            out.put("owner_name", row.get("owner_name"));
            out.put("share_scope", scope);
            out.put("is_owner", cur == null || ownerId.equals(cur.userId()));
            out.put("can_edit", cur == null || cur.isAdmin() || ownerId.equals(cur.userId()));
            out.put("query", query);
            out.put("updated_at", row.get("updated_at"));
            return out;
        } catch (Exception e) {
            throw new IllegalStateException("解析报表配置失败: " + reportId, e);
        }
    }

    public Map<String, Object> saveReport(Map<String, Object> req) throws Exception {
        AuthUser cur = AuthContext.get();
        String curUid = cur == null ? "u_admin" : cur.userId();

        String reportId = str(req.get("report_id"));
        if (reportId == null || reportId.isEmpty()) {
            reportId = "rpt_" + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        }
        String reportName = str(req.get("report_name"));
        if (reportName == null || reportName.isEmpty()) {
            throw new IllegalArgumentException("报表名称不能为空");
        }
        String dsetId = str(req.get("dset_id"));
        if (dsetId == null || dsetId.isEmpty()) {
            dsetId = MetaRepository.DEFAULT_DSET_ID;
        }
        Object queryObj = req.get("query");
        String queryJson = objectMapper.writeValueAsString(queryObj == null ? Map.of() : queryObj);

        Map<String, Object> existing = jdbcClient.sql("SELECT owner_id FROM bi_saved_report WHERE report_id = :id")
                .param("id", reportId)
                .query()
                .listOfRows()
                .stream()
                .findFirst()
                .orElse(null);

        if (existing != null) {
            String ownerId = String.valueOf(existing.get("owner_id"));
            if (cur != null && !cur.isAdmin() && !ownerId.equals(curUid)) {
                throw new IllegalArgumentException("仅创建者或管理员可覆盖更新该报表，你可以另存为新报表");
            }
            jdbcClient.sql("UPDATE bi_saved_report SET report_name = :name, dset_id = :dsetId, " +
                    "query_json = :qjson, updated_at = CURRENT_TIMESTAMP WHERE report_id = :id")
                    .param("id", reportId)
                    .param("name", reportName)
                    .param("dsetId", dsetId)
                    .param("qjson", queryJson)
                    .update();
        } else {
            String scope = str(req.get("share_scope"));
            if (scope == null || scope.isEmpty()) scope = "PRIVATE";
            jdbcClient.sql("INSERT INTO bi_saved_report(report_id, report_name, dset_id, query_json, owner_id, share_scope) " +
                    "VALUES (:id, :name, :dsetId, :qjson, :owner, :scope)")
                    .param("id", reportId)
                    .param("name", reportName)
                    .param("dsetId", dsetId)
                    .param("qjson", queryJson)
                    .param("owner", curUid)
                    .param("scope", scope)
                    .update();
        }
        return getReport(reportId);
    }

    public void deleteReport(String reportId) {
        AuthUser cur = AuthContext.get();
        Map<String, Object> existing = jdbcClient.sql("SELECT owner_id FROM bi_saved_report WHERE report_id = :id")
                .param("id", reportId)
                .query()
                .listOfRows()
                .stream()
                .findFirst()
                .orElse(null);
        if (existing == null) return;
        String ownerId = String.valueOf(existing.get("owner_id"));
        if (cur != null && !cur.isAdmin() && !ownerId.equals(cur.userId())) {
            throw new IllegalArgumentException("仅创建者或管理员可删除该报表");
        }
        shareRepository.deleteAssetShares("REPORT", reportId);
        jdbcClient.sql("DELETE FROM bi_saved_report WHERE report_id = :id")
                .param("id", reportId)
                .update();
    }

    private static String str(Object o) {
        return o == null ? null : o.toString().trim();
    }
}
