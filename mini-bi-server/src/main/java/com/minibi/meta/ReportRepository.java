package com.minibi.meta;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 基于 H2 bi_saved_report 表的分析报表/卡片持久化仓储。
 */
@Repository
public class ReportRepository {

    private final JdbcClient jdbcClient;
    private final ObjectMapper objectMapper;

    public ReportRepository(JdbcClient jdbcClient, ObjectMapper objectMapper) {
        this.jdbcClient = jdbcClient;
        this.objectMapper = objectMapper;
    }

    public List<Map<String, Object>> listReports() {
        return jdbcClient.sql("SELECT report_id, report_name, dset_id, updated_at " +
                "FROM bi_saved_report ORDER BY updated_at DESC")
                .query()
                .listOfRows();
    }

    public Map<String, Object> getReport(String reportId) {
        Map<String, Object> row = jdbcClient.sql(
                "SELECT report_id, report_name, dset_id, query_json, updated_at FROM bi_saved_report WHERE report_id = :id")
                .param("id", reportId)
                .query()
                .listOfRows()
                .stream()
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("报表不存在: " + reportId));
        try {
            Map<String, Object> query = objectMapper.readValue(
                    String.valueOf(row.get("query_json")), new TypeReference<Map<String, Object>>() {});
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("report_id", row.get("report_id"));
            out.put("report_name", row.get("report_name"));
            out.put("dset_id", row.get("dset_id"));
            out.put("query", query);
            out.put("updated_at", row.get("updated_at"));
            return out;
        } catch (Exception e) {
            throw new IllegalStateException("解析报表配置失败: " + reportId, e);
        }
    }

    public Map<String, Object> saveReport(Map<String, Object> req) throws Exception {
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

        Integer exists = jdbcClient.sql("SELECT COUNT(*) FROM bi_saved_report WHERE report_id = :id")
                .param("id", reportId)
                .query(Integer.class)
                .single();
        if (exists != null && exists > 0) {
            jdbcClient.sql("UPDATE bi_saved_report SET report_name = :name, dset_id = :dsetId, " +
                    "query_json = :qjson, updated_at = CURRENT_TIMESTAMP WHERE report_id = :id")
                    .param("id", reportId)
                    .param("name", reportName)
                    .param("dsetId", dsetId)
                    .param("qjson", queryJson)
                    .update();
        } else {
            jdbcClient.sql("INSERT INTO bi_saved_report(report_id, report_name, dset_id, query_json) " +
                    "VALUES (:id, :name, :dsetId, :qjson)")
                    .param("id", reportId)
                    .param("name", reportName)
                    .param("dsetId", dsetId)
                    .param("qjson", queryJson)
                    .update();
        }
        return getReport(reportId);
    }

    public void deleteReport(String reportId) {
        jdbcClient.sql("DELETE FROM bi_saved_report WHERE report_id = :id")
                .param("id", reportId)
                .update();
    }

    private static String str(Object o) {
        return o == null ? null : o.toString().trim();
    }
}
