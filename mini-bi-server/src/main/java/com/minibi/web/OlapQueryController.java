package com.minibi.web;

import com.minibi.auth.AuthContext;
import com.minibi.auth.AuthRepository;
import com.minibi.auth.AuthUser;
import com.minibi.cache.OlapQueryCache;
import com.minibi.meta.DataSourceRegistry;
import com.minibi.meta.MetaRepository;
import com.miniolap.OlapEngine;
import com.miniolap.chart.OlapChartQuery;
import com.miniolap.chart.OlapChartQuery.ChartType;
import com.miniolap.chart.OlapChartResult;
import com.miniolap.model.DatasetMeta;
import com.miniolap.model.OlapQuery;
import com.miniolap.model.OlapQuery.DimSpec;
import com.miniolap.model.OlapQuery.FilterParam;
import com.miniolap.model.OlapQuery.KpiSpec;
import com.miniolap.model.OlapQuery.RowPermissionFilter;
import com.miniolap.pivot.OlapTableResult;
import com.miniolap.pivot.OlapTableResult.DataCell;
import com.miniolap.pivot.OlapTableResult.HeaderCell;
import com.miniolap.sql.ParameterizedSql;
import com.miniolap.sql.SqlBuilder;
import com.miniolap.sql.SqlDialect;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import javax.sql.DataSource;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 生产级多维自助分析 REST 接口（100% 动态语义模型驱动 + H2 真实行级数据权限 RLS 强制生效）。
 */
@RestController
@RequestMapping("/api/olap")
public class OlapQueryController {

    private final OlapEngine olapEngine;
    private final SqlBuilder sqlBuilder;
    private final MetaRepository metaRepository;
    private final DataSourceRegistry dataSourceRegistry;
    private final OlapQueryCache queryCache;
    private final AuthRepository authRepository;

    public OlapQueryController(OlapEngine olapEngine, SqlBuilder sqlBuilder,
                               MetaRepository metaRepository, DataSourceRegistry dataSourceRegistry,
                               OlapQueryCache queryCache, AuthRepository authRepository) {
        this.olapEngine = olapEngine;
        this.sqlBuilder = sqlBuilder;
        this.metaRepository = metaRepository;
        this.dataSourceRegistry = dataSourceRegistry;
        this.queryCache = queryCache;
        this.authRepository = authRepository;
    }

    @GetMapping("/datasets")
    public Map<String, Object> listDatasets() {
        return Map.of("ok", true, "datasets", metaRepository.listDatasets());
    }

    @GetMapping("/cache/stats")
    public Map<String, Object> cacheStats() {
        return Map.of("ok", true, "stats", queryCache.stats());
    }

    @GetMapping("/dim-values")
    public Map<String, Object> listDimValues(@RequestParam("modelId") String modelId,
                                             @RequestParam("colName") String colName) {
        try {
            Map<String, Object> model = metaRepository.getModel(modelId);
            DatasetMeta meta = metaRepository.loadDatasetMeta(modelId);
            Map<String, String> colPolicies = resolveUserColPolicies(modelId);
            assertColNotHidden(colPolicies, mapLegacyDimKey(colName, model), model);
            String dsId = strOr(model.get("ds_id"), DataSourceRegistry.BUILTIN_DUCKDB_ID);
            DataSource ds = dataSourceRegistry.resolveDataSource(dsId);
            SqlDialect dialect = dataSourceRegistry.resolveDialect(dsId);

            Map<String, Object> field = findField(model, colName);
            String masterTable = strOr(model.get("master_table"), "");
            String codeTable = field == null ? "" : strOr(field.get("codeTableName"), "");
            String codeKey = field == null ? "" : strOr(field.get("codeKeyCol"), "");
            String codeName = field == null ? "" : strOr(field.get("codeNameCol"), "");

            List<String> rlsAllowed = getAllowedValuesForColumn(modelId, colName);
            // Fail-Closed：命中了该列行级权限规则但允许值集合为空时，直接返回空结果
            if (rlsAllowed != null && rlsAllowed.isEmpty()) {
                return Map.of("ok", true, "values", Collections.emptyList());
            }
            List<Object> sqlArgs = new ArrayList<>();
            String sql;
            if (!codeTable.isEmpty() && !codeKey.isEmpty() && !codeName.isEmpty()) {
                meta.validateColumn(codeTable, codeKey);
                meta.validateColumn(codeTable, codeName);
                String where = "";
                if (rlsAllowed != null && !rlsAllowed.isEmpty()) {
                    where = " WHERE " + dialect.quote(codeKey) + " IN (" + String.join(", ", Collections.nCopies(rlsAllowed.size(), "?")) + ")";
                    sqlArgs.addAll(rlsAllowed);
                }
                sql = "SELECT DISTINCT " + dialect.quote(codeKey) + " AS k, " + dialect.quote(codeName) + " AS v " +
                        "FROM " + dialect.quote(codeTable) + where + " ORDER BY k ASC LIMIT 200";
            } else {
                meta.validateColumn(masterTable, colName);
                String qCol = dialect.quote(colName);
                String where = " WHERE " + qCol + " IS NOT NULL";
                if (rlsAllowed != null && !rlsAllowed.isEmpty()) {
                    where += " AND " + qCol + " IN (" + String.join(", ", Collections.nCopies(rlsAllowed.size(), "?")) + ")";
                    sqlArgs.addAll(rlsAllowed);
                }
                sql = "SELECT DISTINCT " + qCol + " AS k, " + qCol + " AS v " +
                        "FROM " + dialect.quote(masterTable) + where + " ORDER BY k ASC LIMIT 200";
            }

            List<Map<String, String>> values = new ArrayList<>();
            try (Connection conn = ds.getConnection();
                 PreparedStatement ps = conn.prepareStatement(sql)) {
                for (int i = 0; i < sqlArgs.size(); i++) ps.setObject(i + 1, sqlArgs.get(i));
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        String k = rs.getObject(1) == null ? "" : rs.getObject(1).toString();
                        String v = rs.getObject(2) == null ? k : rs.getObject(2).toString();
                        values.add(Map.of("value", k, "label", v));
                    }
                }
            }
            return Map.of("ok", true, "values", values);
        } catch (Exception e) {
            return fail(e.getMessage());
        }
    }

    @PostMapping("/table")
    public Map<String, Object> queryTable(@RequestBody Map<String, Object> req) {
        try {
            return queryCache.getOrCompute("table", req, () -> {
                String modelId = resolveModelId(req);
                Map<String, Object> model = metaRepository.getModel(modelId);
                DatasetMeta meta = metaRepository.loadDatasetMeta(modelId);
                String dsId = strOr(model.get("ds_id"), DataSourceRegistry.BUILTIN_DUCKDB_ID);
                DataSource ds = dataSourceRegistry.resolveDataSource(dsId);
                SqlDialect dialect = dataSourceRegistry.resolveDialect(dsId);

                OlapQuery query = buildDynamicTableQuery(req, modelId, model);
                ParameterizedSql psql = sqlBuilder.build(query, meta, dialect);
                OlapTableResult table = olapEngine.executeTable(query, meta, dialect, ds);

                Map<String, Object> resp = new LinkedHashMap<>();
                resp.put("ok", true);
                resp.put("engine", strOr(model.get("ds_type"), "duckdb") + " + mini-olap-engine");
                resp.put("sql", psql.getSql());
                resp.put("args", psql.getArgs());
                resp.put("table", table);
                return resp;
            });
        } catch (Exception e) {
            return fail(unwrapMessage(e));
        }
    }

    @PostMapping("/chart")
    public Map<String, Object> queryChart(@RequestBody Map<String, Object> req) {
        try {
            return queryCache.getOrCompute("chart", req, () -> {
                String modelId = resolveModelId(req);
                Map<String, Object> model = metaRepository.getModel(modelId);
                DatasetMeta meta = metaRepository.loadDatasetMeta(modelId);
                String dsId = strOr(model.get("ds_id"), DataSourceRegistry.BUILTIN_DUCKDB_ID);
                DataSource ds = dataSourceRegistry.resolveDataSource(dsId);
                SqlDialect dialect = dataSourceRegistry.resolveDialect(dsId);

                OlapChartQuery chartQuery = buildDynamicChartQuery(req, modelId, model);
                ParameterizedSql psql = sqlBuilder.build(chartQuery.toOlapQuery(), meta, dialect);
                OlapChartResult chart = olapEngine.executeChart(chartQuery, meta, dialect, ds);

                Map<String, Object> resp = new LinkedHashMap<>();
                resp.put("ok", true);
                resp.put("engine", strOr(model.get("ds_type"), "duckdb") + " + mini-olap-engine");
                resp.put("sql", psql.getSql());
                resp.put("args", psql.getArgs());
                resp.put("chart", chart);
                return resp;
            });
        } catch (Exception e) {
            return fail(unwrapMessage(e));
        }
    }

    @SuppressWarnings("unchecked")
    @PostMapping("/detail")
    public Map<String, Object> queryDetail(@RequestBody Map<String, Object> req) {
        try {
            String modelId = resolveModelId(req);
            Map<String, Object> model = metaRepository.getModel(modelId);
            DatasetMeta meta = metaRepository.loadDatasetMeta(modelId);
            String dsId = strOr(model.get("ds_id"), DataSourceRegistry.BUILTIN_DUCKDB_ID);
            DataSource ds = dataSourceRegistry.resolveDataSource(dsId);
            SqlDialect dialect = dataSourceRegistry.resolveDialect(dsId);

            Map<String, Object> pms = req.get("pms") instanceof Map
                    ? (Map<String, Object>) req.get("pms") : Collections.emptyMap();
            Map<String, Object> dimFilters = req.get("dimFilters") instanceof Map
                    ? (Map<String, Object>) req.get("dimFilters") : Collections.emptyMap();
            String startMonth = strOr(req.get("startMonth"), "");
            String endMonth = strOr(req.get("endMonth"), "");

            int page = Math.max(1, toInt(req.get("page"), 1));
            int pageSize = Math.max(1, Math.min(200, toInt(req.get("pageSize"), 50)));
            int offset = (page - 1) * pageSize;

            String master = meta.getMasterTable();
            StringBuilder fromJoin = new StringBuilder(" FROM ").append(dialect.quote(master)).append(" a0");
            for (DatasetMeta.JoinSpec j : meta.getJoins()) {
                String refAlias = meta.getTableAlias(j.getRefTable());
                String jt = j.getJoinType();
                if ("left".equals(jt) || "right".equals(jt)) {
                    fromJoin.append(" ").append(jt.toUpperCase());
                }
                fromJoin.append(" JOIN ").append(dialect.quote(j.getRefTable())).append(" ").append(refAlias)
                        .append(" ON a0.").append(dialect.quote(j.getMasterCol()))
                        .append(" = ").append(refAlias).append(".").append(dialect.quote(j.getRefKey()));
            }

            Map<String, String> colPolicies = resolveUserColPolicies(modelId);

            List<String> where = new ArrayList<>();
            List<Object> args = new ArrayList<>();
            Set<String> constrainedCols = new HashSet<>();

            for (Map.Entry<String, Object> e : pms.entrySet()) {
                String col = e.getKey();
                if (e.getValue() == null || col == null || col.isEmpty()) continue;
                assertColNotHidden(colPolicies, col, model);
                meta.validateColumn(master, col);
                where.add("a0." + dialect.quote(col) + " = ?");
                args.add(e.getValue().toString());
                constrainedCols.add(col);
            }

            if (!startMonth.isEmpty() && !endMonth.isEmpty()) {
                Map<String, Object> timeField = findFirstTimeField(model);
                if (timeField != null) {
                    String timeCol = strOr(timeField.get("colName"), "");
                    if (!timeCol.isEmpty() && !constrainedCols.contains(timeCol)) {
                        meta.validateColumn(master, timeCol);
                        where.add("a0." + dialect.quote(timeCol) + " BETWEEN ? AND ?");
                        args.add(startMonth);
                        args.add(endMonth);
                    }
                }
            }

            for (Map.Entry<String, Object> e : dimFilters.entrySet()) {
                String col = mapLegacyDimKey(e.getKey(), model);
                List<String> vals = strList(e.getValue());
                if (col.isEmpty() || vals.isEmpty() || constrainedCols.contains(col)) continue;
                assertColNotHidden(colPolicies, col, model);
                meta.validateColumn(master, col);
                String placeholders = String.join(", ", Collections.nCopies(vals.size(), "?"));
                where.add("a0." + dialect.quote(col) + " IN (" + placeholders + ")");
                args.addAll(vals);
            }

            // 强制注入当前登录用户的真实行级数据权限（H2 bi_row_permission）
            for (RowPermissionFilter rpf : resolveRealRowPermissions(modelId, model)) {
                meta.validateColumn(master, rpf.getColName());
                if (rpf.getAllowedValues().isEmpty()) {
                    where.add("1 = 0");
                } else {
                    String placeholders = String.join(", ", Collections.nCopies(rpf.getAllowedValues().size(), "?"));
                    where.add("a0." + dialect.quote(rpf.getColName()) + " IN (" + placeholders + ")");
                    args.addAll(rpf.getAllowedValues());
                }
            }

            // 列级权限：显式裁剪 HIDE 字段，绝不通过 SELECT a0.* 泄露敏感列
            String selectClause = buildVisibleDetailSelect(model, meta, dialect, colPolicies);
            String whereSql = where.isEmpty() ? "" : " WHERE " + String.join(" AND ", where);
            String countSql = "SELECT COUNT(*)" + fromJoin + whereSql;
            String dataSql = "SELECT " + selectClause + fromJoin + whereSql + " LIMIT " + pageSize + " OFFSET " + offset;

            long total = 0;
            List<String> columns = new ArrayList<>();
            List<Map<String, Object>> rows = new ArrayList<>();

            try (Connection conn = ds.getConnection()) {
                try (PreparedStatement cps = conn.prepareStatement(countSql)) {
                    for (int i = 0; i < args.size(); i++) cps.setObject(i + 1, args.get(i));
                    try (ResultSet crs = cps.executeQuery()) {
                        if (crs.next()) total = crs.getLong(1);
                    }
                }
                try (PreparedStatement dps = conn.prepareStatement(dataSql)) {
                    for (int i = 0; i < args.size(); i++) dps.setObject(i + 1, args.get(i));
                    try (ResultSet drs = dps.executeQuery()) {
                        ResultSetMetaData rmd = drs.getMetaData();
                        int cnt = rmd.getColumnCount();
                        List<Integer> visibleIdx = new ArrayList<>();
                        for (int i = 1; i <= cnt; i++) {
                            String colLabel = rmd.getColumnLabel(i);
                            if (!"HIDE".equals(colPolicies.get(colLabel))) {
                                columns.add(colLabel);
                                visibleIdx.add(i);
                            }
                        }
                        while (drs.next()) {
                            Map<String, Object> r = new LinkedHashMap<>(visibleIdx.size());
                            for (int idx = 0; idx < visibleIdx.size(); idx++) {
                                String colLabel = columns.get(idx);
                                Object rawVal = drs.getObject(visibleIdx.get(idx));
                                if ("MASK".equals(colPolicies.get(colLabel))) {
                                    r.put(colLabel, maskSensitiveValue(rawVal));
                                } else {
                                    r.put(colLabel, rawVal);
                                }
                            }
                            rows.add(r);
                        }
                    }
                }
            }

            Map<String, String> columnLabels = new LinkedHashMap<>();
            if (model.get("fields") instanceof List) {
                for (Object o : (List<?>) model.get("fields")) {
                    if (o instanceof Map) {
                        Map<?, ?> f = (Map<?, ?>) o;
                        String cn = strOr(f.get("colName"), "");
                        if ("HIDE".equals(colPolicies.get(cn))) continue;
                        String lb = strOr(f.get("label"), cn);
                        if (!cn.isEmpty()) columnLabels.put(cn, lb.isEmpty() ? cn : lb);
                    }
                }
            }

            Map<String, Object> resp = new LinkedHashMap<>();
            resp.put("ok", true);
            resp.put("total", total);
            resp.put("columns", columns);
            resp.put("columnLabels", columnLabels);
            resp.put("rows", rows);
            resp.put("sql", dataSql);
            resp.put("args", args);
            return resp;
        } catch (Exception e) {
            return fail(e.getMessage());
        }
    }

    @PostMapping("/export")
    public ResponseEntity<byte[]> exportCsv(@RequestBody Map<String, Object> req) {
        try {
            String modelId = resolveModelId(req);
            Map<String, Object> model = metaRepository.getModel(modelId);
            DatasetMeta meta = metaRepository.loadDatasetMeta(modelId);
            String dsId = strOr(model.get("ds_id"), DataSourceRegistry.BUILTIN_DUCKDB_ID);
            DataSource ds = dataSourceRegistry.resolveDataSource(dsId);
            SqlDialect dialect = dataSourceRegistry.resolveDialect(dsId);

            OlapQuery query = buildDynamicTableQuery(req, modelId, model);
            OlapTableResult table = olapEngine.executeTable(query, meta, dialect, ds);

            StringBuilder csv = new StringBuilder("\uFEFF");
            List<String> headerLine = new ArrayList<>();
            for (DimSpec rd : query.getRows()) {
                headerLine.add(csvEscape(rd.getDimDesc() != null ? rd.getDimDesc() : rd.getColName()));
            }
            if (headerLine.isEmpty()) headerLine.add("维度");
            if (table.getHeader() != null && !table.getHeader().isEmpty()) {
                List<HeaderCell> leafHeaders = table.getHeader().get(table.getHeader().size() - 1);
                for (HeaderCell hc : leafHeaders) {
                    headerLine.add(csvEscape(hc.getDesc()));
                }
            }
            csv.append(String.join(",", headerLine)).append("\r\n");

            int rowLevel = Math.max(0, table.getRowLevel());
            String[] activeRowHeaders = new String[rowLevel];
            if (table.getDatas() != null) {
                for (List<DataCell> line : table.getDatas()) {
                    List<String> outCols = new ArrayList<>();
                    List<String> kpiVals = new ArrayList<>();
                    for (DataCell cell : line) {
                        if (cell.getIsRow()) {
                            int lvl = Math.max(0, Math.min(cell.getLevel(), rowLevel - 1));
                            if (rowLevel > 0) {
                                activeRowHeaders[lvl] = cell.getValue();
                                for (int k = lvl + 1; k < rowLevel; k++) {
                                    if ("none".equals(cell.getNodeType())) {
                                        activeRowHeaders[k] = "";
                                    }
                                }
                            }
                        } else {
                            kpiVals.add(csvEscape(cell.getValue()));
                        }
                    }
                    for (int i = 0; i < rowLevel; i++) {
                        outCols.add(csvEscape(activeRowHeaders[i] == null ? "" : activeRowHeaders[i]));
                    }
                    outCols.addAll(kpiVals);
                    csv.append(String.join(",", outCols)).append("\r\n");
                }
            }

            byte[] bytes = csv.toString().getBytes(StandardCharsets.UTF_8);
            return ResponseEntity.ok()
                    .header(HttpHeaders.CONTENT_TYPE, "text/csv; charset=UTF-8")
                    .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"mini-bi-export.csv\"")
                    .body(bytes);
        } catch (Exception e) {
            byte[] err = ("导出失败: " + unwrapMessage(e)).getBytes(StandardCharsets.UTF_8);
            return ResponseEntity.badRequest()
                    .header(HttpHeaders.CONTENT_TYPE, "text/plain; charset=UTF-8")
                    .body(err);
        }
    }

    @SuppressWarnings("unchecked")
    private OlapQuery buildDynamicTableQuery(Map<String, Object> req, String modelId, Map<String, Object> model) {
        OlapQuery q = new OlapQuery();
        boolean subtotal = Boolean.TRUE.equals(req.get("subtotal"));
        boolean rowSubtotals = Boolean.TRUE.equals(req.get("rowSubtotals"));
        String subtotalAggre = strOr(req.get("subtotalAggre"), "sum");
        if (subtotalAggre.isEmpty()) subtotalAggre = "sum";
        String startMonth = strOr(req.get("startMonth"), "");
        String endMonth = strOr(req.get("endMonth"), "");
        Map<String, Object> dimFilters = req.get("dimFilters") instanceof Map
                ? (Map<String, Object>) req.get("dimFilters") : Collections.emptyMap();
        Map<String, Object> dimSorts = req.get("dimSorts") instanceof Map
                ? (Map<String, Object>) req.get("dimSorts") : Collections.emptyMap();
        Integer topN = toIntObj(req.get("topN"));

        Map<String, String> colPolicies = resolveUserColPolicies(modelId);
        Set<String> axisCols = new HashSet<>();
        boolean hasTimeAxis = false;

        List<String> rowKeys = strList(req.get("rows"));
        List<DimSpec> rows = new ArrayList<>();
        for (int i = 0; i < rowKeys.size(); i++) {
            DimSpec dim = buildDimFromModel(rowKeys.get(i), model, startMonth, endMonth, dimFilters, dimSorts);
            assertColNotHidden(colPolicies, dim.getColName(), model);
            if (i == 0 && subtotal) {
                dim.setSubtotal(true);
                dim.setSubtotalAggre(subtotalAggre);
            }
            if (i > 0 && rowSubtotals) {
                dim.setSubtotal(true);
                dim.setSubtotalAggre(subtotalAggre);
            }
            if (i == 0 && topN != null && topN > 0) dim.setTop(topN);
            rows.add(dim);
            axisCols.add(dim.getColName());
            if (dim.isTimeDim()) hasTimeAxis = true;
        }

        List<DimSpec> cols = new ArrayList<>();
        for (String colKey : strList(req.get("cols"))) {
            String mapped = mapLegacyDimKey(colKey, model);
            assertColNotHidden(colPolicies, mapped, model);
            if (!axisCols.contains(mapped)) {
                DimSpec dim = buildDimFromModel(colKey, model, startMonth, endMonth, dimFilters, dimSorts);
                cols.add(dim);
                axisCols.add(dim.getColName());
                if (dim.isTimeDim()) hasTimeAxis = true;
            }
        }

        for (Map.Entry<String, Object> fe : dimFilters.entrySet()) {
            if (!strList(fe.getValue()).isEmpty()) {
                assertColNotHidden(colPolicies, mapLegacyDimKey(fe.getKey(), model), model);
            }
        }

        List<String> computes = strList(req.get("computes"));
        List<KpiSpec> kpis = new ArrayList<>();
        for (String kpiKey : strList(req.get("kpis"))) {
            KpiSpec kpi = buildKpiFromModel(kpiKey, model);
            assertColNotHidden(colPolicies, kpi.getColName(), model);
            kpi.setComputes(computes);
            kpis.add(kpi);
        }
        if (kpis.isEmpty()) {
            KpiSpec fallback = firstMetricFromModel(model, colPolicies);
            if (fallback != null) {
                fallback.setComputes(computes);
                kpis.add(fallback);
            }
        }

        q.setRows(rows);
        q.setCols(cols);
        q.setKpis(kpis);
        q.setParams(buildGlobalFilterParams(model, startMonth, endMonth, dimFilters, axisCols, hasTimeAxis));
        q.setRowPermissions(resolveRealRowPermissions(modelId, model));
        return q;
    }

    @SuppressWarnings("unchecked")
    private OlapChartQuery buildDynamicChartQuery(Map<String, Object> req, String modelId, Map<String, Object> model) {
        OlapChartQuery cq = new OlapChartQuery();
        cq.setChartType(ChartType.fromString(strOr(req.get("chartType"), "line")));
        Map<String, String> colPolicies = resolveUserColPolicies(modelId);

        String startMonth = strOr(req.get("startMonth"), "");
        String endMonth = strOr(req.get("endMonth"), "");
        Map<String, Object> dimFilters = req.get("dimFilters") instanceof Map
                ? (Map<String, Object>) req.get("dimFilters") : Collections.emptyMap();
        String xKey = strOr(req.get("xDim"), "");
        String sKey = strOr(req.get("seriesDim"), "");
        String kpiKey = strOr(req.get("kpi"), "");

        for (Map.Entry<String, Object> fe : dimFilters.entrySet()) {
            if (!strList(fe.getValue()).isEmpty()) {
                assertColNotHidden(colPolicies, mapLegacyDimKey(fe.getKey(), model), model);
            }
        }

        Set<String> axisCols = new HashSet<>();
        boolean hasTimeAxis = false;

        if (!xKey.isEmpty()) {
            DimSpec xDim = buildDimFromModel(xKey, model, startMonth, endMonth, dimFilters, Collections.emptyMap());
            assertColNotHidden(colPolicies, xDim.getColName(), model);
            cq.setXDim(xDim);
            axisCols.add(xDim.getColName());
            if (xDim.isTimeDim()) hasTimeAxis = true;
        }
        if (!sKey.isEmpty() && !"none".equals(sKey) && !sKey.equals(xKey)) {
            DimSpec sDim = buildDimFromModel(sKey, model, startMonth, endMonth, dimFilters, Collections.emptyMap());
            assertColNotHidden(colPolicies, sDim.getColName(), model);
            cq.setSeriesDim(sDim);
            axisCols.add(sDim.getColName());
            if (sDim.isTimeDim()) hasTimeAxis = true;
        }

        KpiSpec kpi = !kpiKey.isEmpty() ? buildKpiFromModel(kpiKey, model) : firstMetricFromModel(model, colPolicies);
        if (kpi != null) {
            assertColNotHidden(colPolicies, kpi.getColName(), model);
        }
        cq.setKpi(kpi);
        cq.setParams(buildGlobalFilterParams(model, startMonth, endMonth, dimFilters, axisCols, hasTimeAxis));
        cq.setRowPermissions(resolveRealRowPermissions(modelId, model));
        return cq;
    }

    /**
     * 解析当前登录用户在目标模型上的真实行级数据权限（ADMIN 默认拥有全量权限）。
     */
    private List<RowPermissionFilter> resolveRealRowPermissions(String modelId, Map<String, Object> model) {
        AuthUser user = AuthContext.get();
        if (user == null || user.isAdmin()) {
            return Collections.emptyList();
        }
        Map<String, List<String>> permMap = authRepository.getUserRowPermissions(user.userId(), modelId);
        if (permMap.isEmpty()) {
            return Collections.emptyList();
        }
        String master = strOr(model.get("master_table"), "");
        List<RowPermissionFilter> out = new ArrayList<>();
        for (Map.Entry<String, List<String>> e : permMap.entrySet()) {
            String col = e.getKey();
            Map<String, Object> field = findField(model, col);
            if (field == null) continue;
            String tbl = strOr(field.get("tableName"), master);
            if (tbl.isEmpty()) tbl = master;
            out.add(new RowPermissionFilter(tbl, col, new ArrayList<>(e.getValue())));
        }
        return out;
    }

    private List<String> getAllowedValuesForColumn(String modelId, String colName) {
        AuthUser user = AuthContext.get();
        if (user == null || user.isAdmin()) return null;
        Map<String, List<String>> permMap = authRepository.getUserRowPermissions(user.userId(), modelId);
        return permMap.get(colName);
    }

    private List<FilterParam> buildGlobalFilterParams(Map<String, Object> model, String startMonth, String endMonth,
                                                      Map<String, Object> dimFilters, Set<String> axisCols,
                                                      boolean hasTimeAxis) {
        List<FilterParam> params = new ArrayList<>();
        String master = strOr(model.get("master_table"), "");

        if (!hasTimeAxis && !startMonth.isEmpty() && !endMonth.isEmpty()) {
            Map<String, Object> timeField = findFirstTimeField(model);
            if (timeField != null) {
                String colName = strOr(timeField.get("colName"), "");
                String tbl = strOr(timeField.get("tableName"), master);
                if (tbl.isEmpty()) tbl = master;
                String dimType = strOr(timeField.get("dimType"), "month");
                String fmt = strOr(timeField.get("dateFormat"), "yyyyMM");
                if (!colName.isEmpty()) {
                    params.add(new FilterParam(tbl, colName, colName, dimType, "string", fmt, startMonth, endMonth, null));
                }
            }
        }

        if (dimFilters != null && !dimFilters.isEmpty()) {
            for (Map.Entry<String, Object> e : dimFilters.entrySet()) {
                String colName = mapLegacyDimKey(e.getKey(), model);
                List<String> vals = strList(e.getValue());
                if (colName.isEmpty() || vals.isEmpty() || axisCols.contains(colName)) continue;
                Map<String, Object> f = findField(model, colName);
                String tbl = f != null && !strOr(f.get("tableName"), "").isEmpty() ? strOr(f.get("tableName"), master) : master;
                String dimType = f != null ? strOr(f.get("dimType"), "frd") : "frd";
                String fmt = f != null ? strOr(f.get("dateFormat"), "") : "";
                params.add(new FilterParam(tbl, colName, colName, dimType.isEmpty() ? "frd" : dimType, "string", fmt, null, null, vals));
            }
        }
        return params;
    }

    private DimSpec buildDimFromModel(String key, Map<String, Object> model, String startMonth, String endMonth,
                                      Map<String, Object> dimFilters, Map<String, Object> dimSorts) {
        String colName = mapLegacyDimKey(key, model);
        Map<String, Object> field = findField(model, colName);
        String master = strOr(model.get("master_table"), "");

        DimSpec d = new DimSpec();
        d.setId("d_" + colName);
        d.setTableName(field != null && !strOr(field.get("tableName"), "").isEmpty() ? strOr(field.get("tableName"), master) : master);
        d.setColName(colName);
        d.setAlias(colName);
        d.setDimDesc(field != null ? strOr(field.get("label"), colName) : colName);

        String dimType = field != null ? strOr(field.get("dimType"), "frd") : "frd";
        d.setType(dimType.isEmpty() ? "frd" : dimType);
        d.setDateFormat(field != null ? strOr(field.get("dateFormat"), "") : "");

        if (field != null) {
            d.setCodeTableName(strOr(field.get("codeTableName"), ""));
            d.setCodeKeyCol(strOr(field.get("codeKeyCol"), ""));
            d.setCodeNameCol(strOr(field.get("codeNameCol"), ""));
        }

        String sort = strOr(dimSorts.get(colName), strOr(dimSorts.get(key), "asc"));
        d.setSortOrder(sort.isEmpty() ? "asc" : sort);

        if (d.isTimeDim() && !startMonth.isEmpty() && !endMonth.isEmpty()) {
            d.setStartVal(startMonth);
            d.setEndVal(endMonth);
        }

        List<String> filterVals = strList(dimFilters.get(colName));
        if (filterVals.isEmpty()) filterVals = strList(dimFilters.get(key));
        if (!filterVals.isEmpty()) {
            d.setVals(filterVals);
        }
        return d;
    }

    private KpiSpec buildKpiFromModel(String key, Map<String, Object> model) {
        String colName = mapLegacyKpiKey(key, model);
        Map<String, Object> field = findField(model, colName);
        String master = strOr(model.get("master_table"), "");

        KpiSpec k = new KpiSpec();
        k.setId("k_" + colName);
        k.setTableName(field != null && !strOr(field.get("tableName"), "").isEmpty() ? strOr(field.get("tableName"), master) : master);
        k.setColName(colName);
        k.setAlias("amount".equals(colName) ? "sales" : colName);
        k.setKpiName(field != null ? strOr(field.get("label"), colName) : colName);
        k.setAggre(field != null && !strOr(field.get("aggre"), "").isEmpty() ? strOr(field.get("aggre"), "sum") : "sum");
        k.setFormatPattern(field != null && !strOr(field.get("formatPattern"), "").isEmpty() ? strOr(field.get("formatPattern"), "#,##0.00") : "#,##0.00");
        k.setRate(field != null ? toInt(field.get("rate"), 1) : 1);
        k.setUnit(field != null ? strOr(field.get("unit"), "") : "");
        return k;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> findFirstTimeField(Map<String, Object> model) {
        if (!(model.get("fields") instanceof List)) return null;
        for (Object o : (List<?>) model.get("fields")) {
            if (o instanceof Map) {
                Map<String, Object> f = (Map<String, Object>) o;
                if ("dimension".equals(f.get("semanticType")) && !Boolean.FALSE.equals(f.get("enabled"))) {
                    String dt = strOr(f.get("dimType"), "");
                    if ("day".equals(dt) || "month".equals(dt) || "quarter".equals(dt) || "year".equals(dt)) {
                        return f;
                    }
                }
            }
        }
        return null;
    }

    private Map<String, String> resolveUserColPolicies(String modelId) {
        AuthUser user = AuthContext.get();
        if (user == null || user.isAdmin()) {
            return Collections.emptyMap();
        }
        return authRepository.getUserColumnPolicies(user.userId(), modelId);
    }

    private void assertColNotHidden(Map<String, String> colPolicies, String colName, Map<String, Object> model) {
        if (colName == null || colName.isEmpty() || colPolicies.isEmpty()) return;
        if ("HIDE".equals(colPolicies.get(colName))) {
            Map<String, Object> field = findField(model, colName);
            String label = field != null ? strOr(field.get("label"), colName) : colName;
            throw new IllegalArgumentException("无权访问受限字段: " + label + " (" + colName + ")");
        }
    }

    private String buildVisibleDetailSelect(Map<String, Object> model, DatasetMeta meta, SqlDialect dialect, Map<String, String> colPolicies) {
        if (colPolicies.isEmpty() || !(model.get("fields") instanceof List)) {
            return "a0.*";
        }
        String master = meta.getMasterTable();
        List<String> visibleCols = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (Object o : (List<?>) model.get("fields")) {
            if (o instanceof Map<?, ?> f) {
                String cn = strOr(f.get("colName"), "");
                String tn = strOr(f.get("tableName"), master);
                if (cn.isEmpty() || !seen.add(cn) || "HIDE".equals(colPolicies.get(cn))) continue;
                if (tn.isEmpty() || master.equals(tn)) {
                    meta.validateColumn(master, cn);
                    visibleCols.add("a0." + dialect.quote(cn));
                }
            }
        }
        if (visibleCols.isEmpty()) {
            throw new IllegalArgumentException("当前账号在该模型下没有可查看的明细字段");
        }
        return String.join(", ", visibleCols);
    }

    private static Object maskSensitiveValue(Object raw) {
        if (raw == null) return null;
        if (raw instanceof Number) return "***";
        String s = raw.toString().trim();
        if (s.isEmpty()) return "";
        if (s.length() <= 1) return "*";
        if (s.length() == 2) return s.charAt(0) + "*";
        if (s.length() <= 6) return s.charAt(0) + "***" + s.charAt(s.length() - 1);
        return s.substring(0, 3) + "****" + s.substring(s.length() - 2);
    }

    @SuppressWarnings("unchecked")
    private KpiSpec firstMetricFromModel(Map<String, Object> model, Map<String, String> colPolicies) {
        if (!(model.get("fields") instanceof List)) return null;
        for (Object o : (List<?>) model.get("fields")) {
            if (o instanceof Map) {
                Map<String, Object> f = (Map<String, Object>) o;
                String colName = strOr(f.get("colName"), "");
                if ("metric".equals(f.get("semanticType")) && !Boolean.FALSE.equals(f.get("enabled"))
                        && !"HIDE".equals(colPolicies.get(colName))) {
                    return buildKpiFromModel(colName, model);
                }
            }
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> findField(Map<String, Object> model, String colName) {
        if (!(model.get("fields") instanceof List)) return null;
        for (Object o : (List<?>) model.get("fields")) {
            if (o instanceof Map) {
                Map<String, Object> f = (Map<String, Object>) o;
                if (colName.equals(f.get("colName"))) return f;
            }
        }
        return null;
    }

    private String mapLegacyDimKey(String key, Map<String, Object> model) {
        if (findField(model, key) != null) return key;
        if ("region".equals(key) && findField(model, "region_id") != null) return "region_id";
        if ("category".equals(key) && findField(model, "cat_id") != null) return "cat_id";
        return key;
    }

    private String mapLegacyKpiKey(String key, Map<String, Object> model) {
        if (findField(model, key) != null) return key;
        if ("sales".equals(key) && findField(model, "amount") != null) return "amount";
        return key;
    }

    private String resolveModelId(Map<String, Object> req) {
        String id = strOr(req.get("modelId"), strOr(req.get("dsetId"), MetaRepository.DEFAULT_DSET_ID));
        return id.isEmpty() ? MetaRepository.DEFAULT_DSET_ID : id;
    }

    private static String csvEscape(String s) {
        if (s == null) return "";
        String safe = s;
        if (!safe.isEmpty()) {
            char first = safe.charAt(0);
            if (first == '=' || first == '+' || first == '-' || first == '@' || first == '\t' || first == '\r') {
                safe = "'" + safe;
            }
        }
        if (safe.contains(",") || safe.contains("\"") || safe.contains("\n") || safe.contains("\r")) {
            return "\"" + safe.replace("\"", "\"\"") + "\"";
        }
        return safe;
    }

    private static String unwrapMessage(Exception e) {
        Throwable cur = e;
        while (cur.getCause() != null) cur = cur.getCause();
        return cur.getMessage() == null ? e.getMessage() : cur.getMessage();
    }

    private static Map<String, Object> fail(String msg) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("ok", false);
        m.put("error", msg == null ? "查询失败" : msg);
        return m;
    }

    private static String strOr(Object o, String def) {
        return o == null ? def : o.toString().trim();
    }

    private static int toInt(Object o, int def) {
        Integer v = toIntObj(o);
        return v == null ? def : v;
    }

    private static Integer toIntObj(Object o) {
        if (o == null) return null;
        if (o instanceof Number) return ((Number) o).intValue();
        String s = o.toString().trim();
        return s.isEmpty() ? null : Integer.valueOf(s);
    }

    private static List<String> strList(Object o) {
        if (!(o instanceof List)) return Collections.emptyList();
        List<String> out = new ArrayList<>();
        for (Object item : (List<?>) o) {
            if (item != null) out.add(item.toString());
        }
        return out;
    }
}
