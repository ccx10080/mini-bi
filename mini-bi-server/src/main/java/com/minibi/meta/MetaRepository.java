package com.minibi.meta;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.minibi.cache.OlapQueryCache;
import com.miniolap.adapter.RsbiProtocolAdapter;
import com.miniolap.model.DatasetMeta;
import jakarta.annotation.PostConstruct;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 基于嵌入式 H2 文件库的语义模型持久化仓储，提供完整 CRUD 并在变更时联动失效 Caffeine 缓存。
 */
@Repository
public class MetaRepository {

    public static final String DEFAULT_DSET_ID = "dset_sales_demo";

    private final JdbcClient jdbcClient;
    private final ObjectMapper objectMapper;
    private final OlapQueryCache queryCache;

    public MetaRepository(JdbcClient jdbcClient, ObjectMapper objectMapper, OlapQueryCache queryCache) {
        this.jdbcClient = jdbcClient;
        this.objectMapper = objectMapper;
        this.queryCache = queryCache;
    }

    @PostConstruct
    public void initDefaultDataset() throws Exception {
        Integer count = jdbcClient.sql("SELECT COUNT(*) FROM bi_dataset WHERE dset_id = :id")
                .param("id", DEFAULT_DSET_ID)
                .query(Integer.class)
                .single();
        if (count != null && count > 0) {
            // 若旧版数据缺少 fields 语义配置，则自动补全
            Map<String, Object> existing = getModel(DEFAULT_DSET_ID);
            if (existing.get("fields") instanceof List && !((List<?>) existing.get("fields")).isEmpty()) {
                return;
            }
            saveModel(buildDefaultModelPayload());
            return;
        }
        saveModel(buildDefaultModelPayload());
    }

    private Map<String, Object> buildDefaultModelPayload() {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("dset_id", DEFAULT_DSET_ID);
        payload.put("dset_name", "销售分析星型模型（DuckDB）");
        payload.put("ds_id", DataSourceRegistry.BUILTIN_DUCKDB_ID);
        payload.put("ds_type", "duckdb");
        payload.put("master_table", "fact_sales");
        payload.put("joins", Arrays.asList(
                joinMap("region_id", "dim_region", "region_id", "left"),
                joinMap("cat_id", "dim_category", "cat_id", "left")
        ));
        payload.put("fields", Arrays.asList(
                fieldMap("fact_sales", "ym", "月份", "dimension", "month", "yyyyMM", "", "", 1, "", "", "", "", true),
                fieldMap("fact_sales", "region_id", "大区", "dimension", "frd", "", "", "", 1, "", "dim_region", "region_id", "region_name", true),
                fieldMap("fact_sales", "city", "城市", "dimension", "frd", "", "", "", 1, "", "", "", "", true),
                fieldMap("fact_sales", "cat_id", "品类", "dimension", "frd", "", "", "", 1, "", "dim_category", "cat_id", "cat_name", true),
                fieldMap("fact_sales", "amount", "销售额", "metric", "frd", "", "sum", "#,##0.00", 10000, "元", "", "", "", true),
                fieldMap("fact_sales", "qty", "销量", "metric", "frd", "", "sum", "#,##0", 1, "件", "", "", "", true)
        ));
        return payload;
    }

    public List<Map<String, Object>> listDatasets() {
        return jdbcClient.sql("SELECT dset_id, dset_name, ds_id, ds_type, master_table, updated_at " +
                "FROM bi_dataset ORDER BY updated_at DESC, dset_id ASC")
                .query()
                .listOfRows();
    }

    public Map<String, Object> getModel(String dsetId) {
        Map<String, Object> row = jdbcClient.sql(
                "SELECT dset_id, dset_name, ds_id, ds_type, master_table, cfg_json, updated_at FROM bi_dataset WHERE dset_id = :id")
                .param("id", dsetId)
                .query()
                .listOfRows()
                .stream()
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("语义模型不存在: " + dsetId));
        try {
            Map<String, Object> cfg = objectMapper.readValue(String.valueOf(row.get("cfg_json")),
                    new TypeReference<Map<String, Object>>() {});
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("dset_id", row.get("dset_id"));
            out.put("dset_name", row.get("dset_name"));
            out.put("ds_id", row.get("ds_id"));
            out.put("ds_type", row.get("ds_type"));
            out.put("master_table", row.get("master_table"));
            out.put("joins", cfg.getOrDefault("joininfo", new ArrayList<>()));
            out.put("fields", cfg.getOrDefault("fields", new ArrayList<>()));
            out.put("updated_at", row.get("updated_at"));
            return out;
        } catch (Exception e) {
            throw new IllegalStateException("解析模型配置失败: " + dsetId, e);
        }
    }

    @SuppressWarnings("unchecked")
    @CacheEvict(cacheNames = "datasetMeta", allEntries = true)
    public Map<String, Object> saveModel(Map<String, Object> req) throws Exception {
        String dsetId = str(req.get("dset_id"));
        if (dsetId == null || dsetId.isEmpty()) {
            dsetId = "model_" + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        }
        String dsetName = requireNonBlank(str(req.get("dset_name")), "模型名称不能为空");
        String dsId = str(req.get("ds_id"));
        if (dsId == null || dsId.isEmpty()) dsId = DataSourceRegistry.BUILTIN_DUCKDB_ID;
        String dsType = str(req.get("ds_type"));
        if (dsType == null || dsType.isEmpty()) dsType = "duckdb";
        String masterTable = requireNonBlank(str(req.get("master_table")), "事实主表不能为空");

        List<Map<String, Object>> joins = req.get("joins") instanceof List
                ? (List<Map<String, Object>>) req.get("joins") : new ArrayList<>();
        List<Map<String, Object>> fields = req.get("fields") instanceof List
                ? (List<Map<String, Object>>) req.get("fields") : new ArrayList<>();

        // 同步生成白名单 cols 列表（兼容 RsbiProtocolAdapter.toDatasetMeta）
        List<Map<String, Object>> whitelistCols = new ArrayList<>();
        for (Map<String, Object> f : fields) {
            String tname = str(f.get("tableName"));
            String cname = str(f.get("colName"));
            if (tname == null || tname.isEmpty()) tname = masterTable;
            if (cname != null && !cname.isEmpty()) {
                whitelistCols.add(Map.of("tname", tname, "name", cname));
            }
            String codeTable = str(f.get("codeTableName"));
            String codeKey = str(f.get("codeKeyCol"));
            String codeName = str(f.get("codeNameCol"));
            if (codeTable != null && !codeTable.isEmpty()) {
                if (codeKey != null && !codeKey.isEmpty()) whitelistCols.add(Map.of("tname", codeTable, "name", codeKey));
                if (codeName != null && !codeName.isEmpty()) whitelistCols.add(Map.of("tname", codeTable, "name", codeName));
            }
        }

        Map<String, Object> cfg = new LinkedHashMap<>();
        cfg.put("master", masterTable);
        cfg.put("joininfo", joins);
        cfg.put("cols", whitelistCols);
        cfg.put("fields", fields);
        String cfgJson = objectMapper.writeValueAsString(cfg);

        Integer exists = jdbcClient.sql("SELECT COUNT(*) FROM bi_dataset WHERE dset_id = :id")
                .param("id", dsetId)
                .query(Integer.class)
                .single();
        if (exists != null && exists > 0) {
            jdbcClient.sql("UPDATE bi_dataset SET dset_name = :name, ds_id = :dsId, ds_type = :dsType, " +
                    "master_table = :master, cfg_json = :cfg, updated_at = CURRENT_TIMESTAMP WHERE dset_id = :id")
                    .param("id", dsetId)
                    .param("name", dsetName)
                    .param("dsId", dsId)
                    .param("dsType", dsType)
                    .param("master", masterTable)
                    .param("cfg", cfgJson)
                    .update();
        } else {
            jdbcClient.sql("INSERT INTO bi_dataset(dset_id, dset_name, ds_id, ds_type, master_table, cfg_json) " +
                    "VALUES (:id, :name, :dsId, :dsType, :master, :cfg)")
                    .param("id", dsetId)
                    .param("name", dsetName)
                    .param("dsId", dsId)
                    .param("dsType", dsType)
                    .param("master", masterTable)
                    .param("cfg", cfgJson)
                    .update();
        }
        queryCache.invalidateAll();
        return getModel(dsetId);
    }

    @CacheEvict(cacheNames = "datasetMeta", allEntries = true)
    public void deleteModel(String dsetId) {
        jdbcClient.sql("DELETE FROM bi_dataset WHERE dset_id = :id")
                .param("id", dsetId)
                .update();
        queryCache.invalidateAll();
    }

    @Cacheable(cacheNames = "datasetMeta", key = "#dsetId")
    public DatasetMeta loadDatasetMeta(String dsetId) {
        String cfgJson = jdbcClient.sql("SELECT cfg_json FROM bi_dataset WHERE dset_id = :id")
                .param("id", dsetId)
                .query(String.class)
                .single();
        try {
            Map<String, Object> map = objectMapper.readValue(cfgJson, new TypeReference<Map<String, Object>>() {});
            return RsbiProtocolAdapter.toDatasetMeta(map);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to parse dataset metadata for " + dsetId, e);
        }
    }

    private static Map<String, Object> joinMap(String col, String ref, String refKey, String jtype) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("col", col);
        m.put("ref", ref);
        m.put("refKey", refKey);
        m.put("jtype", jtype);
        return m;
    }

    private static Map<String, Object> fieldMap(String tableName, String colName, String label,
                                                String semanticType, String dimType, String dateFormat,
                                                String aggre, String formatPattern, int rate, String unit,
                                                String codeTable, String codeKey, String codeName, boolean enabled) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("tableName", tableName);
        m.put("colName", colName);
        m.put("label", label);
        m.put("semanticType", semanticType);
        m.put("dimType", dimType);
        m.put("dateFormat", dateFormat);
        m.put("aggre", aggre);
        m.put("formatPattern", formatPattern);
        m.put("rate", rate);
        m.put("unit", unit);
        m.put("codeTableName", codeTable);
        m.put("codeKeyCol", codeKey);
        m.put("codeNameCol", codeName);
        m.put("enabled", enabled);
        return m;
    }

    private static String str(Object o) {
        return o == null ? null : o.toString().trim();
    }

    private static String requireNonBlank(String v, String msg) {
        if (v == null || v.isEmpty()) throw new IllegalArgumentException(msg);
        return v;
    }
}
