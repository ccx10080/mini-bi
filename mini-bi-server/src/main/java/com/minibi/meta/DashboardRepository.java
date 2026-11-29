package com.minibi.meta;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 基于 H2 bi_dashboard 表的自由编排仪表盘持久化仓储。
 */
@Repository
public class DashboardRepository {

    public static final String DEFAULT_DASH_ID = "dash_overview";

    private final JdbcClient jdbcClient;
    private final ObjectMapper objectMapper;

    public DashboardRepository(JdbcClient jdbcClient, ObjectMapper objectMapper) {
        this.jdbcClient = jdbcClient;
        this.objectMapper = objectMapper;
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

        // 预置一个真实查询 DuckDB 的默认综合看板（含折线图、饼图、柱状图与多维交叉表卡片）
        Map<String, Object> c1 = card("card_trend", "月度区域销售趋势", "chart", 8, MetaRepository.DEFAULT_DSET_ID,
                Map.of("chartType", "line", "xDim", "ym", "seriesDim", "region_id", "kpi", "amount"));
        Map<String, Object> c2 = card("card_pie", "品类销售占比", "chart", 4, MetaRepository.DEFAULT_DSET_ID,
                Map.of("chartType", "pie", "xDim", "cat_id", "seriesDim", "none", "kpi", "amount"));
        Map<String, Object> c3 = card("card_city", "城市销售额排名", "chart", 6, MetaRepository.DEFAULT_DSET_ID,
                Map.of("chartType", "column", "xDim", "city", "seriesDim", "none", "kpi", "amount"));
        Map<String, Object> c4 = card("card_pivot", "大区×品类多维透视汇总", "table", 6, MetaRepository.DEFAULT_DSET_ID,
                Map.of(
                        "rows", Arrays.asList("region_id", "cat_id"),
                        "cols", Collections.emptyList(),
                        "kpis", Arrays.asList("amount", "qty"),
                        "computes", Arrays.asList("zb", "jxpm"),
                        "subtotal", true
                ));

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("dash_id", DEFAULT_DASH_ID);
        payload.put("dash_name", "综合经营监测看板（默认）");
        payload.put("layout", Map.of(
                "startMonth", "202501",
                "endMonth", "202506",
                "cards", Arrays.asList(c1, c2, c3, c4)
        ));
        saveDashboard(payload);
    }

    public List<Map<String, Object>> listDashboards() {
        return jdbcClient.sql("SELECT dash_id, dash_name, updated_at FROM bi_dashboard ORDER BY updated_at DESC")
                .query()
                .listOfRows();
    }

    public Map<String, Object> getDashboard(String dashId) {
        Map<String, Object> row = jdbcClient.sql(
                "SELECT dash_id, dash_name, layout_json, updated_at FROM bi_dashboard WHERE dash_id = :id")
                .param("id", dashId)
                .query()
                .listOfRows()
                .stream()
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("看板不存在: " + dashId));
        try {
            Map<String, Object> layout = objectMapper.readValue(
                    String.valueOf(row.get("layout_json")), new TypeReference<Map<String, Object>>() {});
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("dash_id", row.get("dash_id"));
            out.put("dash_name", row.get("dash_name"));
            out.put("layout", layout);
            out.put("updated_at", row.get("updated_at"));
            return out;
        } catch (Exception e) {
            throw new IllegalStateException("解析看板配置失败: " + dashId, e);
        }
    }

    public Map<String, Object> saveDashboard(Map<String, Object> req) throws Exception {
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

        Integer exists = jdbcClient.sql("SELECT COUNT(*) FROM bi_dashboard WHERE dash_id = :id")
                .param("id", dashId)
                .query(Integer.class)
                .single();
        if (exists != null && exists > 0) {
            jdbcClient.sql("UPDATE bi_dashboard SET dash_name = :name, layout_json = :ljson, " +
                    "updated_at = CURRENT_TIMESTAMP WHERE dash_id = :id")
                    .param("id", dashId)
                    .param("name", dashName)
                    .param("ljson", layoutJson)
                    .update();
        } else {
            jdbcClient.sql("INSERT INTO bi_dashboard(dash_id, dash_name, layout_json) VALUES (:id, :name, :ljson)")
                    .param("id", dashId)
                    .param("name", dashName)
                    .param("ljson", layoutJson)
                    .update();
        }
        return getDashboard(dashId);
    }

    public void deleteDashboard(String dashId) {
        jdbcClient.sql("DELETE FROM bi_dashboard WHERE dash_id = :id")
                .param("id", dashId)
                .update();
    }

    private static Map<String, Object> card(String id, String title, String viewType, int span,
                                            String modelId, Map<String, Object> query) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("cardId", id);
        m.put("title", title);
        m.put("viewType", viewType);
        m.put("span", span);
        m.put("modelId", modelId);
        m.put("query", query);
        return m;
    }

    private static String str(Object o) {
        return o == null ? null : o.toString().trim();
    }
}
