package com.miniolap.demo;

import com.miniolap.OlapEngine;
import com.miniolap.chart.OlapChartQuery;
import com.miniolap.chart.OlapChartQuery.ChartType;
import com.miniolap.chart.OlapChartResult;
import com.miniolap.model.DatasetMeta;
import com.miniolap.model.DatasetMeta.JoinSpec;
import com.miniolap.model.OlapQuery;
import com.miniolap.model.OlapQuery.DimSpec;
import com.miniolap.model.OlapQuery.KpiSpec;
import com.miniolap.model.OlapQuery.RowPermissionFilter;
import com.miniolap.pivot.OlapTableResult;
import com.miniolap.sql.ParameterizedSql;
import com.miniolap.sql.SqlBuilder;
import com.miniolap.sql.SqlDialect;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.h2.jdbcx.JdbcDataSource;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executors;

/**
 * 基于 JDK 内置 HttpServer + H2 内存数据库的 mini-olap-engine 可交互测试 Demo。
 * 启动后在浏览器访问 http://localhost:8090 即可体验多维交叉表、穿透查明细与 ECharts 图表。
 */
public class MiniOlapDemoServer {

    private static final int PORT = Integer.parseInt(System.getProperty("demo.port", "8090"));

    private final JdbcDataSource dataSource;
    private final DatasetMeta datasetMeta;
    private final OlapEngine olapEngine = new OlapEngine();
    private final SqlBuilder sqlBuilder = new SqlBuilder();

    public MiniOlapDemoServer() throws Exception {
        this.dataSource = initH2Database();
        this.datasetMeta = buildDatasetMeta();
    }

    public static void main(String[] args) throws Exception {
        MiniOlapDemoServer demo = new MiniOlapDemoServer();
        demo.start();
    }

    public void start() throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", PORT), 0);
        server.createContext("/", this::handleIndex);
        server.createContext("/api/olap/table", this::handleTableQuery);
        server.createContext("/api/olap/chart", this::handleChartQuery);
        server.createContext("/api/olap/detail", this::handleDetailQuery);
        server.setExecutor(Executors.newFixedThreadPool(4));
        server.start();
        System.out.println("====================================================");
        System.out.println(" mini-olap-engine Demo 已启动: http://localhost:" + PORT);
        System.out.println("====================================================");
    }

    private void handleIndex(HttpExchange ex) throws IOException {
        if (!"GET".equalsIgnoreCase(ex.getRequestMethod())) {
            sendText(ex, 405, "text/plain", "Method Not Allowed");
            return;
        }
        try (InputStream is = MiniOlapDemoServer.class.getResourceAsStream("/demo/index.html")) {
            if (is == null) {
                sendText(ex, 404, "text/plain; charset=utf-8", "index.html not found");
                return;
            }
            byte[] bytes = readAllBytes(is);
            ex.getResponseHeaders().set("Content-Type", "text/html; charset=utf-8");
            ex.sendResponseHeaders(200, bytes.length);
            try (OutputStream os = ex.getResponseBody()) {
                os.write(bytes);
            }
        }
    }

    private void handleTableQuery(HttpExchange ex) throws IOException {
        if (!"POST".equalsIgnoreCase(ex.getRequestMethod())) {
            sendJson(ex, 405, errorMap("Method Not Allowed"));
            return;
        }
        try {
            Map<String, Object> req = SimpleJson.parseObject(readBody(ex));
            OlapQuery query = buildTableQuery(req);
            ParameterizedSql psql = sqlBuilder.build(query, datasetMeta, SqlDialect.MYSQL);
            OlapTableResult table = olapEngine.executeTable(query, datasetMeta, SqlDialect.MYSQL, dataSource);

            Map<String, Object> resp = new LinkedHashMap<>();
            resp.put("ok", true);
            resp.put("sql", psql.getSql());
            resp.put("args", psql.getArgs());
            resp.put("table", table);
            sendJson(ex, 200, resp);
        } catch (Exception e) {
            sendJson(ex, 400, errorMap(e.getMessage()));
        }
    }

    private void handleChartQuery(HttpExchange ex) throws IOException {
        if (!"POST".equalsIgnoreCase(ex.getRequestMethod())) {
            sendJson(ex, 405, errorMap("Method Not Allowed"));
            return;
        }
        try {
            Map<String, Object> req = SimpleJson.parseObject(readBody(ex));
            OlapChartQuery chartQuery = buildChartQuery(req);
            ParameterizedSql psql = sqlBuilder.build(chartQuery.toOlapQuery(), datasetMeta, SqlDialect.MYSQL);
            OlapChartResult chart = olapEngine.executeChart(chartQuery, datasetMeta, SqlDialect.MYSQL, dataSource);

            Map<String, Object> resp = new LinkedHashMap<>();
            resp.put("ok", true);
            resp.put("sql", psql.getSql());
            resp.put("args", psql.getArgs());
            resp.put("chart", chart);
            sendJson(ex, 200, resp);
        } catch (Exception e) {
            sendJson(ex, 400, errorMap(e.getMessage()));
        }
    }

    @SuppressWarnings("unchecked")
    private void handleDetailQuery(HttpExchange ex) throws IOException {
        if (!"POST".equalsIgnoreCase(ex.getRequestMethod())) {
            sendJson(ex, 405, errorMap("Method Not Allowed"));
            return;
        }
        try {
            Map<String, Object> req = SimpleJson.parseObject(readBody(ex));
            Map<String, Object> pms = req.get("pms") instanceof Map
                    ? (Map<String, Object>) req.get("pms") : Collections.emptyMap();

            StringBuilder sql = new StringBuilder(
                    "SELECT a0.`ym`, a1.`region_name`, a0.`city`, a2.`cat_name`, a0.`amount`, a0.`qty` " +
                    "FROM `fact_sales` a0 " +
                    "LEFT JOIN `dim_region` a1 ON a0.`region_id` = a1.`region_id` " +
                    "LEFT JOIN `dim_category` a2 ON a0.`cat_id` = a2.`cat_id` WHERE 1=1");
            List<Object> args = new ArrayList<>();

            for (Map.Entry<String, Object> e : pms.entrySet()) {
                String k = e.getKey();
                if ("region_id".equals(k) || "city".equals(k) || "cat_id".equals(k) || "ym".equals(k)) {
                    sql.append(" AND a0.`").append(k).append("` = ?");
                    args.add(String.valueOf(e.getValue()));
                }
            }
            sql.append(" ORDER BY a0.`ym` DESC, a0.`id` ASC LIMIT 50");

            List<Map<String, Object>> rows = new ArrayList<>();
            try (Connection conn = dataSource.getConnection();
                 PreparedStatement ps = conn.prepareStatement(sql.toString())) {
                for (int i = 0; i < args.size(); i++) {
                    ps.setObject(i + 1, args.get(i));
                }
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        Map<String, Object> r = new LinkedHashMap<>();
                        r.put("ym", rs.getString(1));
                        r.put("region_name", rs.getString(2));
                        r.put("city", rs.getString(3));
                        r.put("cat_name", rs.getString(4));
                        r.put("amount", rs.getBigDecimal(5));
                        r.put("qty", rs.getInt(6));
                        rows.add(r);
                    }
                }
            }
            Map<String, Object> resp = new LinkedHashMap<>();
            resp.put("ok", true);
            resp.put("sql", sql.toString());
            resp.put("args", args);
            resp.put("rows", rows);
            sendJson(ex, 200, resp);
        } catch (Exception e) {
            sendJson(ex, 400, errorMap(e.getMessage()));
        }
    }

    private OlapQuery buildTableQuery(Map<String, Object> req) {
        OlapQuery q = new OlapQuery();
        boolean subtotal = Boolean.TRUE.equals(req.get("subtotal"));
        String startMonth = strOr(req.get("startMonth"), "202502");
        String endMonth = strOr(req.get("endMonth"), "202504");

        List<DimSpec> rows = new ArrayList<>();
        List<String> rowKeys = strList(req.get("rows"));
        for (int i = 0; i < rowKeys.size(); i++) {
            DimSpec dim = createDim(rowKeys.get(i), startMonth, endMonth);
            if (i == 0 && subtotal) {
                dim.setSubtotal(true);
            }
            rows.add(dim);
        }

        List<DimSpec> cols = new ArrayList<>();
        for (String colKey : strList(req.get("cols"))) {
            if (!rowKeys.contains(colKey)) {
                cols.add(createDim(colKey, startMonth, endMonth));
            }
        }

        List<String> computes = strList(req.get("computes"));
        List<KpiSpec> kpis = new ArrayList<>();
        for (String kpiKey : strList(req.get("kpis"))) {
            KpiSpec kpi = createKpi(kpiKey);
            kpi.setComputes(computes);
            kpis.add(kpi);
        }
        if (kpis.isEmpty()) {
            KpiSpec fallback = createKpi("sales");
            fallback.setComputes(computes);
            kpis.add(fallback);
        }

        q.setRows(rows);
        q.setCols(cols);
        q.setKpis(kpis);
        applyPermission(q, strOr(req.get("permission"), "all"));
        return q;
    }

    private OlapChartQuery buildChartQuery(Map<String, Object> req) {
        OlapChartQuery cq = new OlapChartQuery();
        cq.setChartType(ChartType.fromString(strOr(req.get("chartType"), "line")));

        String startMonth = strOr(req.get("startMonth"), "202501");
        String endMonth = strOr(req.get("endMonth"), "202506");
        String xKey = strOr(req.get("xDim"), "ym");
        String sKey = strOr(req.get("seriesDim"), "region");
        String kpiKey = strOr(req.get("kpi"), "sales");

        cq.setXDim(createDim(xKey, startMonth, endMonth));
        if (sKey != null && !sKey.isEmpty() && !"none".equals(sKey) && !sKey.equals(xKey)) {
            cq.setSeriesDim(createDim(sKey, startMonth, endMonth));
        }
        cq.setKpi(createKpi(kpiKey));

        String perm = strOr(req.get("permission"), "all");
        if ("east_north".equals(perm)) {
            cq.setRowPermissions(Collections.singletonList(
                    new RowPermissionFilter("fact_sales", "region_id", Arrays.asList("R1", "R2"))));
        } else if ("east".equals(perm)) {
            cq.setRowPermissions(Collections.singletonList(
                    new RowPermissionFilter("fact_sales", "region_id", Collections.singletonList("R1"))));
        }
        return cq;
    }

    private void applyPermission(OlapQuery q, String perm) {
        if ("east_north".equals(perm)) {
            q.setRowPermissions(Collections.singletonList(
                    new RowPermissionFilter("fact_sales", "region_id", Arrays.asList("R1", "R2"))));
        } else if ("east".equals(perm)) {
            q.setRowPermissions(Collections.singletonList(
                    new RowPermissionFilter("fact_sales", "region_id", Collections.singletonList("R1"))));
        }
    }

    private DimSpec createDim(String key, String startMonth, String endMonth) {
        DimSpec d = new DimSpec();
        if ("region".equals(key)) {
            d.setId("d_region");
            d.setTableName("fact_sales");
            d.setColName("region_id");
            d.setCodeTableName("dim_region");
            d.setCodeKeyCol("region_id");
            d.setCodeNameCol("region_name");
            d.setAlias("region_id");
            d.setDimDesc("大区");
            d.setSortOrder("asc");
        } else if ("city".equals(key)) {
            d.setId("d_city");
            d.setTableName("fact_sales");
            d.setColName("city");
            d.setAlias("city");
            d.setDimDesc("城市");
            d.setSortOrder("asc");
        } else if ("category".equals(key)) {
            d.setId("d_cat");
            d.setTableName("fact_sales");
            d.setColName("cat_id");
            d.setCodeTableName("dim_category");
            d.setCodeKeyCol("cat_id");
            d.setCodeNameCol("cat_name");
            d.setAlias("cat_id");
            d.setDimDesc("品类");
            d.setSortOrder("asc");
        } else {
            d.setId("d_ym");
            d.setType("month");
            d.setTableName("fact_sales");
            d.setColName("ym");
            d.setAlias("ym");
            d.setDimDesc("月份");
            d.setDateFormat("yyyyMM");
            d.setStartVal(startMonth);
            d.setEndVal(endMonth);
            d.setSortOrder("asc");
        }
        return d;
    }

    private KpiSpec createKpi(String key) {
        KpiSpec k = new KpiSpec();
        if ("qty".equals(key)) {
            k.setId("102");
            k.setKpiName("销量");
            k.setTableName("fact_sales");
            k.setColName("qty");
            k.setAggre("sum");
            k.setAlias("qty");
            k.setFormatPattern("#,##0");
            k.setUnit("件");
        } else {
            k.setId("101");
            k.setKpiName("销售额");
            k.setTableName("fact_sales");
            k.setColName("amount");
            k.setAggre("sum");
            k.setAlias("sales");
            k.setFormatPattern("#,##0.00");
            k.setRate(10000);
            k.setUnit("元");
        }
        return k;
    }

    private JdbcDataSource initH2Database() throws Exception {
        JdbcDataSource ds = new JdbcDataSource();
        ds.setURL("jdbc:h2:mem:mini_olap_demo;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1");
        ds.setUser("sa");
        ds.setPassword("");

        try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
            st.execute("CREATE TABLE dim_region (region_id VARCHAR(16) PRIMARY KEY, region_name VARCHAR(32))");
            st.execute("CREATE TABLE dim_category (cat_id VARCHAR(16) PRIMARY KEY, cat_name VARCHAR(32))");
            st.execute("CREATE TABLE fact_sales (id INT AUTO_INCREMENT PRIMARY KEY, ym VARCHAR(6), region_id VARCHAR(16), city VARCHAR(32), cat_id VARCHAR(16), amount DECIMAL(18,2), qty INT)");

            st.execute("INSERT INTO dim_region VALUES ('R1','华东'),('R2','华北'),('R3','华南')");
            st.execute("INSERT INTO dim_category VALUES ('C1','电子产品'),('C2','家居用品'),('C3','服饰鞋包')");

            String[][] cities = {
                    {"R1", "上海", "120"}, {"R1", "杭州", "85"}, {"R1", "南京", "65"},
                    {"R2", "北京", "110"}, {"R2", "天津", "55"},
                    {"R3", "广州", "90"},  {"R3", "深圳", "105"}
            };
            String[] cats = {"C1", "C2", "C3"};
            double[] catFactor = {1.35, 0.90, 0.75};
            String[] months = {
                    "202401", "202402", "202403", "202404", "202405", "202406",
                    "202412", "202501", "202502", "202503", "202504", "202505", "202506"
            };

            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO fact_sales(ym, region_id, city, cat_id, amount, qty) VALUES (?, ?, ?, ?, ?, ?)")) {
                for (int m = 0; m < months.length; m++) {
                    String ym = months[m];
                    double yearBoost = ym.startsWith("2025") ? 1.22 : 1.0;
                    double season = 1.0 + 0.06 * (m % 6);
                    for (String[] c : cities) {
                        double base = Double.parseDouble(c[2]);
                        for (int k = 0; k < cats.length; k++) {
                            double amt = Math.round(base * 1000 * catFactor[k] * yearBoost * season * 100.0) / 100.0;
                            int qty = (int) Math.round(amt / (380 + k * 90));
                            ps.setString(1, ym);
                            ps.setString(2, c[0]);
                            ps.setString(3, c[1]);
                            ps.setString(4, cats[k]);
                            ps.setDouble(5, amt);
                            ps.setInt(6, qty);
                            ps.addBatch();
                        }
                    }
                }
                ps.executeBatch();
            }
        }
        return ds;
    }

    private DatasetMeta buildDatasetMeta() {
        Map<String, Set<String>> validCols = new HashMap<>();
        validCols.put("fact_sales", new HashSet<>(Arrays.asList("ym", "region_id", "city", "cat_id", "amount", "qty")));
        validCols.put("dim_region", new HashSet<>(Arrays.asList("region_id", "region_name")));
        validCols.put("dim_category", new HashSet<>(Arrays.asList("cat_id", "cat_name")));

        return new DatasetMeta(
                "fact_sales",
                Arrays.asList(
                        new JoinSpec("region_id", "dim_region", "region_id", "left"),
                        new JoinSpec("cat_id", "dim_category", "cat_id", "left")
                ),
                validCols
        );
    }

    private static String readBody(HttpExchange ex) throws IOException {
        try (InputStream is = ex.getRequestBody()) {
            return new String(readAllBytes(is), StandardCharsets.UTF_8);
        }
    }

    private static byte[] readAllBytes(InputStream is) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        while ((n = is.read(buf)) != -1) {
            bos.write(buf, 0, n);
        }
        return bos.toByteArray();
    }

    private static void sendJson(HttpExchange ex, int status, Object body) throws IOException {
        sendText(ex, status, "application/json; charset=utf-8", SimpleJson.toJson(body));
    }

    private static void sendText(HttpExchange ex, int status, String contentType, String text) throws IOException {
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", contentType);
        ex.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(bytes);
        }
    }

    private static Map<String, Object> errorMap(String msg) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("ok", false);
        m.put("error", msg == null ? "Unknown error" : msg);
        return m;
    }

    private static String strOr(Object o, String def) {
        return o == null ? def : o.toString();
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
