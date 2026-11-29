package com.minibi.meta;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.minibi.auth.AuthContext;
import com.minibi.auth.AuthUser;
import jakarta.annotation.PostConstruct;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 基于 H2 bi_dashboard 表的自由编排仪表盘持久化仓储（支持归属隔离与分享可见性控制）。
 */
@Repository
public class DashboardRepository {

    public static final String DEFAULT_DASH_ID = "dash_overview";

    private final JdbcClient jdbcClient;
    private final ObjectMapper objectMapper;
    private final ShareRepository shareRepository;

    public DashboardRepository(JdbcClient jdbcClient, ObjectMapper objectMapper, ShareRepository shareRepository) {
        this.jdbcClient = jdbcClient;
        this.objectMapper = objectMapper;
        this.shareRepository = shareRepository;
    }

    @PostConstruct
    public void initDefaultDashboard() throws Exception {
        Integer cnt = jdbcClient.sql("SELECT COUNT(*) FROM bi_dashboard WHERE dash_id = :id")
                .param("id", DEFAULT_DASH_ID)
                .query(Integer.class)
                .single();
        if (cnt != null && cnt > 0) {
            return;
        }

        Map<String, Object> k1 = card("card_kpi_sales", "累计销售额", "kpi", 0, 0, 4, 4, MetaRepository.DEFAULT_DSET_ID,
                Map.of("kpi", "amount", "trendDim", "ym", "unit", "万元"));
        Map<String, Object> k2 = card("card_kpi_qty", "累计销量", "kpi", 4, 0, 4, 4, MetaRepository.DEFAULT_DSET_ID,
                Map.of("kpi", "qty", "trendDim", "ym", "unit", "件"));
        Map<String, Object> k3 = card("card_kpi_east", "重点品类销售额（电子产品）", "kpi", 8, 0, 4, 4, MetaRepository.DEFAULT_DSET_ID,
                Map.of("kpi", "amount", "trendDim", "ym", "unit", "万元", "dimFilters", Map.of("cat_id", List.of("C1"))));

        Map<String, Object> c1 = card("card_trend", "月度区域销售趋势", "chart", 0, 4, 8, 8, MetaRepository.DEFAULT_DSET_ID,
                Map.of("chartType", "line", "xDim", "ym", "seriesDim", "region_id", "kpi", "amount"));
        Map<String, Object> c2 = card("card_pie", "品类销售占比", "chart", 8, 4, 4, 8, MetaRepository.DEFAULT_DSET_ID,
                Map.of("chartType", "pie", "xDim", "cat_id", "seriesDim", "none", "kpi", "amount"));
        Map<String, Object> c3 = card("card_city", "城市销售额排名", "chart", 0, 12, 6, 8, MetaRepository.DEFAULT_DSET_ID,
                Map.of("chartType", "column", "xDim", "city", "seriesDim", "none", "kpi", "amount"));
        Map<String, Object> c4 = card("card_pivot", "大区×品类多维透视汇总", "table", 6, 12, 6, 8, MetaRepository.DEFAULT_DSET_ID,
                Map.of(
                        "rows", Arrays.asList("region_id", "cat_id"),
                        "cols", Collections.emptyList(),
                        "kpis", Arrays.asList("amount", "qty"),
                        "computes", Arrays.asList("zb", "jxpm"),
                        "subtotal", true,
                        "rowSubtotals", true
                ));

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("dash_id", DEFAULT_DASH_ID);
        payload.put("dash_name", "综合经营监测看板（默认）");
        payload.put("share_scope", "ALL");
        payload.put("layout", Map.of(
                "startMonth", "202501",
                "endMonth", "202506",
                "cards", Arrays.asList(k1, k2, k3, c1, c2, c3, c4)
        ));
        saveDashboard(payload);
    }

    public List<Map<String, Object>> listDashboards() {
        AuthUser cur = AuthContext.get();
        String uid = cur == null ? "u_admin" : cur.userId();
        boolean isAdmin = cur != null && cur.isAdmin();

        String sql = isAdmin
                ? "SELECT d.dash_id, d.dash_name, d.owner_id, u.display_name AS owner_name, d.share_scope, d.updated_at " +
                  "FROM bi_dashboard d LEFT JOIN bi_user u ON d.owner_id = u.user_id ORDER BY d.updated_at DESC"
                : "SELECT d.dash_id, d.dash_name, d.owner_id, u.display_name AS owner_name, d.share_scope, d.updated_at " +
                  "FROM bi_dashboard d LEFT JOIN bi_user u ON d.owner_id = u.user_id " +
                  "WHERE d.owner_id = :uid OR d.share_scope = 'ALL' " +
                  "OR EXISTS (SELECT 1 FROM bi_asset_share s WHERE s.asset_type = 'DASHBOARD' AND s.asset_id = d.dash_id AND s.target_user = :uid) " +
                  "ORDER BY d.updated_at DESC";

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

    public Map<String, Object> getDashboard(String dashId) {
        Map<String, Object> row = jdbcClient.sql(
                "SELECT d.dash_id, d.dash_name, d.layout_json, d.owner_id, u.display_name AS owner_name, d.share_scope, d.updated_at " +
                "FROM bi_dashboard d LEFT JOIN bi_user u ON d.owner_id = u.user_id WHERE d.dash_id = :id")
                .param("id", dashId)
                .query()
                .listOfRows()
                .stream()
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("看板不存在: " + dashId));

        AuthUser cur = AuthContext.get();
        String ownerId = String.valueOf(row.get("owner_id"));
        String scope = String.valueOf(row.get("share_scope"));
        if (cur != null && !cur.isAdmin() && !ownerId.equals(cur.userId()) && !"ALL".equals(scope)
                && !shareRepository.isSharedToUser("DASHBOARD", dashId, cur.userId())) {
            throw new IllegalArgumentException("无权访问该数据看板");
        }

        try {
            Map<String, Object> layout = objectMapper.readValue(
                    String.valueOf(row.get("layout_json")), new TypeReference<Map<String, Object>>() {});
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("dash_id", row.get("dash_id"));
            out.put("dash_name", row.get("dash_name"));
            out.put("owner_id", ownerId);
            out.put("owner_name", row.get("owner_name"));
            out.put("share_scope", scope);
            out.put("is_owner", cur == null || ownerId.equals(cur.userId()));
            out.put("can_edit", cur == null || cur.isAdmin() || ownerId.equals(cur.userId()));
            out.put("layout", layout);
            out.put("updated_at", row.get("updated_at"));
            return out;
        } catch (Exception e) {
            throw new IllegalStateException("解析看板配置失败: " + dashId, e);
        }
    }

    public Map<String, Object> saveDashboard(Map<String, Object> req) throws Exception {
        AuthUser cur = AuthContext.get();
        String curUid = cur == null ? "u_admin" : cur.userId();

        String dashId = str(req.get("dash_id"));
        if (dashId == null || dashId.isEmpty()) {
            dashId = "dash_" + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        }
        String dashName = str(req.get("dash_name"));
        if (dashName == null || dashName.isEmpty()) {
            throw new IllegalArgumentException("看板名称不能为空");
        }
        Object layoutObj = req.get("layout");
        String layoutJson = objectMapper.writeValueAsString(layoutObj == null ? Map.of() : layoutObj);

        Map<String, Object> existing = jdbcClient.sql("SELECT owner_id FROM bi_dashboard WHERE dash_id = :id")
                .param("id", dashId)
                .query()
                .listOfRows()
                .stream()
                .findFirst()
                .orElse(null);

        if (existing != null) {
            String ownerId = String.valueOf(existing.get("owner_id"));
            if (cur != null && !cur.isAdmin() && !ownerId.equals(curUid)) {
                throw new IllegalArgumentException("仅创建者或管理员可修改该看板");
            }
            jdbcClient.sql("UPDATE bi_dashboard SET dash_name = :name, layout_json = :ljson, " +
                    "updated_at = CURRENT_TIMESTAMP WHERE dash_id = :id")
                    .param("id", dashId)
                    .param("name", dashName)
                    .param("ljson", layoutJson)
                    .update();
        } else {
            String scope = str(req.get("share_scope"));
            if (scope == null || scope.isEmpty()) scope = "PRIVATE";
            jdbcClient.sql("INSERT INTO bi_dashboard(dash_id, dash_name, layout_json, owner_id, share_scope) " +
                    "VALUES (:id, :name, :ljson, :owner, :scope)")
                    .param("id", dashId)
                    .param("name", dashName)
                    .param("ljson", layoutJson)
                    .param("owner", curUid)
                    .param("scope", scope)
                    .update();
        }
        return getDashboard(dashId);
    }

    public void deleteDashboard(String dashId) {
        AuthUser cur = AuthContext.get();
        Map<String, Object> existing = jdbcClient.sql("SELECT owner_id FROM bi_dashboard WHERE dash_id = :id")
                .param("id", dashId)
                .query()
                .listOfRows()
                .stream()
                .findFirst()
                .orElse(null);
        if (existing == null) return;
        String ownerId = String.valueOf(existing.get("owner_id"));
        if (cur != null && !cur.isAdmin() && !ownerId.equals(cur.userId())) {
            throw new IllegalArgumentException("仅创建者或管理员可删除该看板");
        }
        shareRepository.deleteAssetShares("DASHBOARD", dashId);
        jdbcClient.sql("DELETE FROM bi_dashboard WHERE dash_id = :id")
                .param("id", dashId)
                .update();
    }

    private static Map<String, Object> card(String id, String title, String viewType,
                                            int x, int y, int w, int h,
                                            String modelId, Map<String, Object> query) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("cardId", id);
        m.put("title", title);
        m.put("viewType", viewType);
        m.put("span", w);
        m.put("x", x);
        m.put("y", y);
        m.put("w", w);
        m.put("h", h);
        m.put("modelId", modelId);
        m.put("query", query);
        return m;
    }

    private static String str(Object o) {
        return o == null ? null : o.toString().trim();
    }
}
