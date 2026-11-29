package com.minibi.meta;

import com.minibi.cache.OlapQueryCache;
import com.minibi.config.DuckDbEngineManager;
import com.miniolap.sql.SqlDialect;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import javax.sql.DataSource;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 多数据源注册中心：
 * 1. 管理内置 DuckDB 与用户新增的外部 JDBC 数据源（持久化至 H2 bi_datasource）；
 * 2. 提供 JDBC URL 安全白名单校验、连接测试、物理表/字段自动探测、样本数据预览；
 * 3. 支持流式上传 CSV 文件通过 DuckDB read_csv_auto() 自动建表入库并联动清理查询缓存。
 */
@Service
public class DataSourceRegistry {

    public static final String BUILTIN_DUCKDB_ID = "builtin_duckdb";

    private static final List<String> ALLOWED_JDBC_PREFIXES = List.of(
            "jdbc:mysql:", "jdbc:postgresql:", "jdbc:clickhouse:", "jdbc:oracle:", "jdbc:h2:", "jdbc:duckdb:"
    );
    private static final List<String> BLOCKED_JDBC_TOKENS = List.of(
            "autodeserialize", "allowloadlocalinfile", "init=runscript",
            "queryinterceptors", "statementinterceptors", "detectcustomcollations", "socketfactory"
    );

    private final JdbcClient metaJdbc;
    private final DuckDbEngineManager duckDbManager;
    private final OlapQueryCache queryCache;
    private final Map<String, HikariDataSource> externalPools = new ConcurrentHashMap<>();

    public DataSourceRegistry(JdbcClient metaJdbc, DuckDbEngineManager duckDbManager, OlapQueryCache queryCache) {
        this.metaJdbc = metaJdbc;
        this.duckDbManager = duckDbManager;
        this.queryCache = queryCache;
    }

    @PostConstruct
    public void initBuiltinDataSource() {
        Integer cnt = metaJdbc.sql("SELECT COUNT(*) FROM bi_datasource WHERE ds_id = :id")
                .param("id", BUILTIN_DUCKDB_ID)
                .query(Integer.class)
                .single();
        if (cnt == null || cnt == 0) {
            metaJdbc.sql("INSERT INTO bi_datasource(ds_id, ds_name, ds_type, jdbc_url, username, password, is_builtin) " +
                    "VALUES (:id, :name, :type, :url, '', '', TRUE)")
                    .param("id", BUILTIN_DUCKDB_ID)
                    .param("name", "内置 DuckDB 分析库")
                    .param("type", "duckdb")
                    .param("url", "jdbc:duckdb:./data/olap.duckdb")
                    .update();
        }
    }

    public List<Map<String, Object>> listDataSources() {
        return metaJdbc.sql("SELECT ds_id, ds_name, ds_type, jdbc_url, username, is_builtin, updated_at " +
                "FROM bi_datasource ORDER BY is_builtin DESC, ds_id ASC")
                .query()
                .listOfRows();
    }

    public Map<String, Object> saveDataSource(Map<String, Object> req) {
        String dsId = str(req.get("ds_id"));
        if (dsId == null || dsId.isEmpty()) {
            dsId = "ds_" + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        }
        if (BUILTIN_DUCKDB_ID.equals(dsId)) {
            throw new IllegalArgumentException("内置 DuckDB 数据源不允许修改");
        }
        String dsName = requireNonBlank(str(req.get("ds_name")), "数据源名称不能为空");
        String dsType = requireNonBlank(str(req.get("ds_type")), "数据源类型不能为空").toLowerCase();
        String jdbcUrl = requireNonBlank(str(req.get("jdbc_url")), "JDBC URL 不能为空");
        validateJdbcUrl(jdbcUrl);
        String username = str(req.get("username"));
        String password = str(req.get("password"));

        Integer exists = metaJdbc.sql("SELECT COUNT(*) FROM bi_datasource WHERE ds_id = :id")
                .param("id", dsId)
                .query(Integer.class)
                .single();
        if (exists != null && exists > 0) {
            // 编辑已有数据源时若未传新密码，保留原有密码避免误清空
            if (password == null || password.isEmpty()) {
                metaJdbc.sql("UPDATE bi_datasource SET ds_name = :name, ds_type = :type, jdbc_url = :url, " +
                        "username = :user, updated_at = CURRENT_TIMESTAMP WHERE ds_id = :id")
                        .param("id", dsId)
                        .param("name", dsName)
                        .param("type", dsType)
                        .param("url", jdbcUrl)
                        .param("user", username == null ? "" : username)
                        .update();
            } else {
                metaJdbc.sql("UPDATE bi_datasource SET ds_name = :name, ds_type = :type, jdbc_url = :url, " +
                        "username = :user, password = :pwd, updated_at = CURRENT_TIMESTAMP WHERE ds_id = :id")
                        .param("id", dsId)
                        .param("name", dsName)
                        .param("type", dsType)
                        .param("url", jdbcUrl)
                        .param("user", username == null ? "" : username)
                        .param("pwd", password)
                        .update();
            }
            closePool(dsId);
        } else {
            metaJdbc.sql("INSERT INTO bi_datasource(ds_id, ds_name, ds_type, jdbc_url, username, password, is_builtin) " +
                    "VALUES (:id, :name, :type, :url, :user, :pwd, FALSE)")
                    .param("id", dsId)
                    .param("name", dsName)
                    .param("type", dsType)
                    .param("url", jdbcUrl)
                    .param("user", username == null ? "" : username)
                    .param("pwd", password == null ? "" : password)
                    .update();
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ds_id", dsId);
        out.put("ds_name", dsName);
        out.put("ds_type", dsType);
        out.put("jdbc_url", jdbcUrl);
        return out;
    }

    public void deleteDataSource(String dsId) {
        if (BUILTIN_DUCKDB_ID.equals(dsId)) {
            throw new IllegalArgumentException("内置 DuckDB 数据源不允许删除");
        }
        closePool(dsId);
        metaJdbc.sql("DELETE FROM bi_datasource WHERE ds_id = :id")
                .param("id", dsId)
                .update();
    }

    public Map<String, Object> testConnection(String jdbcUrl, String username, String password) {
        validateJdbcUrl(requireNonBlank(str(jdbcUrl), "JDBC URL 不能为空"));
        long start = System.currentTimeMillis();
        try (Connection conn = DriverManager.getConnection(jdbcUrl.trim(), username, password)) {
            boolean valid = conn.isValid(5);
            long elapsed = System.currentTimeMillis() - start;
            Map<String, Object> res = new LinkedHashMap<>();
            res.put("connected", valid);
            res.put("elapsedMs", elapsed);
            res.put("productName", conn.getMetaData().getDatabaseProductName());
            res.put("productVersion", conn.getMetaData().getDatabaseProductVersion());
            return res;
        } catch (Exception e) {
            throw new IllegalStateException("连接失败：" + e.getMessage(), e);
        }
    }

    public DataSource resolveDataSource(String dsId) {
        if (dsId == null || dsId.isEmpty() || BUILTIN_DUCKDB_ID.equals(dsId)) {
            return duckDbManager.getDataSource();
        }
        return externalPools.computeIfAbsent(dsId, id -> {
            Map<String, Object> row = metaJdbc.sql("SELECT ds_type, jdbc_url, username, password FROM bi_datasource WHERE ds_id = :id")
                    .param("id", id)
                    .query()
                    .listOfRows()
                    .stream()
                    .findFirst()
                    .orElseThrow(() -> new IllegalArgumentException("数据源不存在: " + id));
            String url = str(row.get("jdbc_url"));
            validateJdbcUrl(url);
            HikariConfig cfg = new HikariConfig();
            cfg.setPoolName("ext-pool-" + id);
            cfg.setJdbcUrl(url);
            cfg.setUsername(str(row.get("username")));
            cfg.setPassword(str(row.get("password")));
            cfg.setMaximumPoolSize(6);
            cfg.setConnectionTimeout(10_000);
            return new HikariDataSource(cfg);
        });
    }

    public SqlDialect resolveDialect(String dsId) {
        if (dsId == null || dsId.isEmpty() || BUILTIN_DUCKDB_ID.equals(dsId)) {
            return SqlDialect.POSTGRESQL;
        }
        String dsType = metaJdbc.sql("SELECT ds_type FROM bi_datasource WHERE ds_id = :id")
                .param("id", dsId)
                .query(String.class)
                .optional()
                .orElse("mysql")
                .toLowerCase();
        if (dsType.contains("mysql")) return SqlDialect.MYSQL;
        if (dsType.contains("clickhouse")) return SqlDialect.CLICKHOUSE;
        if (dsType.contains("oracle")) return SqlDialect.ORACLE;
        return SqlDialect.POSTGRESQL;
    }

    public List<String> listTables(String dsId) throws SQLException {
        DataSource ds = resolveDataSource(dsId);
        List<String> tables = new ArrayList<>();
        try (Connection conn = ds.getConnection()) {
            if (BUILTIN_DUCKDB_ID.equals(dsId) || dsId == null || dsId.isEmpty()) {
                try (Statement st = conn.createStatement();
                     ResultSet rs = st.executeQuery("SELECT table_name FROM information_schema.tables WHERE table_schema = 'main' ORDER BY table_name")) {
                    while (rs.next()) {
                        tables.add(rs.getString(1));
                    }
                }
            } else {
                DatabaseMetaData meta = conn.getMetaData();
                try (ResultSet rs = meta.getTables(conn.getCatalog(), null, "%", new String[]{"TABLE", "VIEW"})) {
                    while (rs.next()) {
                        tables.add(rs.getString("TABLE_NAME"));
                    }
                }
            }
        }
        return tables;
    }

    public List<Map<String, Object>> listTableColumns(String dsId, String tableName) throws SQLException {
        validateIdentifier(tableName);
        DataSource ds = resolveDataSource(dsId);
        SqlDialect dialect = resolveDialect(dsId);
        List<Map<String, Object>> cols = new ArrayList<>();

        String sql = "SELECT * FROM " + dialect.quote(tableName) + " WHERE 1 = 0";
        try (Connection conn = ds.getConnection();
             Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery(sql)) {
            ResultSetMetaData meta = rs.getMetaData();
            for (int i = 1; i <= meta.getColumnCount(); i++) {
                String colName = meta.getColumnLabel(i);
                int jdbcType = meta.getColumnType(i);
                String typeName = meta.getColumnTypeName(i);

                boolean isNumeric = isNumericType(jdbcType, typeName) && !colName.toLowerCase().endsWith("_id") && !colName.equalsIgnoreCase("id");
                boolean isDate = isDateType(jdbcType, typeName) || colName.toLowerCase().endsWith("_ym") || colName.equalsIgnoreCase("ym");

                Map<String, Object> col = new LinkedHashMap<>();
                col.put("colName", colName);
                col.put("label", colName);
                col.put("dataType", typeName);
                col.put("semanticType", isNumeric ? "metric" : "dimension");
                col.put("dimType", isDate ? "month" : "frd");
                col.put("dateFormat", isDate ? "yyyyMM" : "");
                col.put("aggre", isNumeric ? "sum" : "");
                col.put("formatPattern", isNumeric ? "#,##0.00" : "");
                col.put("rate", 1);
                col.put("unit", "");
                col.put("enabled", true);
                cols.add(col);
            }
        }
        return cols;
    }

    public Map<String, Object> previewTable(String dsId, String tableName, int limit) throws SQLException {
        validateIdentifier(tableName);
        int safeLimit = Math.max(1, Math.min(limit, 100));
        DataSource ds = resolveDataSource(dsId);
        SqlDialect dialect = resolveDialect(dsId);
        String sql = "SELECT * FROM " + dialect.quote(tableName) + " LIMIT " + safeLimit;

        List<String> columns = new ArrayList<>();
        List<Map<String, Object>> rows = new ArrayList<>();
        try (Connection conn = ds.getConnection();
             Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery(sql)) {
            ResultSetMetaData meta = rs.getMetaData();
            int cnt = meta.getColumnCount();
            for (int i = 1; i <= cnt; i++) {
                columns.add(meta.getColumnLabel(i));
            }
            while (rs.next()) {
                Map<String, Object> row = new LinkedHashMap<>(cnt);
                for (int i = 1; i <= cnt; i++) {
                    row.put(columns.get(i - 1), rs.getObject(i));
                }
                rows.add(row);
            }
        }
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("columns", columns);
        res.put("rows", rows);
        return res;
    }

    /**
     * 流式接收上传的 CSV 并通过 DuckDB read_csv_auto() 自动推断建表入库，同时失效查询缓存。
     */
    public Map<String, Object> importCsvToDuckDb(String tableName, InputStream csvStream) throws SQLException, IOException {
        validateIdentifier(tableName);
        Path tmpFile = Files.createTempFile("minibi_upload_", ".csv");
        try {
            Files.copy(csvStream, tmpFile, StandardCopyOption.REPLACE_EXISTING);
            String absPath = tmpFile.toAbsolutePath().toString();
            String quotedTable = SqlDialect.POSTGRESQL.quote(tableName);

            long rowCount = 0;
            try (Connection conn = duckDbManager.getDataSource().getConnection()) {
                try (PreparedStatement ps = conn.prepareStatement(
                        "CREATE OR REPLACE TABLE " + quotedTable + " AS SELECT * FROM read_csv_auto(?)")) {
                    ps.setString(1, absPath);
                    ps.execute();
                }
                try (Statement st = conn.createStatement();
                     ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM " + quotedTable)) {
                    if (rs.next()) {
                        rowCount = rs.getLong(1);
                    }
                }
            }
            // 覆盖建表后立即清理 Caffeine 缓存，避免命中旧表数据
            queryCache.invalidateAll();

            List<Map<String, Object>> cols = listTableColumns(BUILTIN_DUCKDB_ID, tableName);
            Map<String, Object> res = new LinkedHashMap<>();
            res.put("tableName", tableName);
            res.put("rowCount", rowCount);
            res.put("columns", cols);
            return res;
        } finally {
            Files.deleteIfExists(tmpFile);
        }
    }

    private void closePool(String dsId) {
        HikariDataSource old = externalPools.remove(dsId);
        if (old != null) {
            old.close();
        }
    }

    @PreDestroy
    public void shutdownPools() {
        for (HikariDataSource pool : externalPools.values()) {
            pool.close();
        }
        externalPools.clear();
    }

    private static void validateJdbcUrl(String jdbcUrl) {
        if (jdbcUrl == null || jdbcUrl.trim().isEmpty()) {
            throw new IllegalArgumentException("JDBC URL 不能为空");
        }
        String low = jdbcUrl.trim().toLowerCase();
        boolean prefixAllowed = ALLOWED_JDBC_PREFIXES.stream().anyMatch(low::startsWith);
        if (!prefixAllowed) {
            throw new IllegalArgumentException("不支持的 JDBC 协议，仅允许 mysql/postgresql/clickhouse/oracle/h2/duckdb");
        }
        for (String blocked : BLOCKED_JDBC_TOKENS) {
            if (low.contains(blocked)) {
                throw new IllegalArgumentException("JDBC URL 包含被禁止的高危参数: " + blocked);
            }
        }
    }

    private static void validateIdentifier(String name) {
        if (name == null || !name.matches("^[a-zA-Z_][a-zA-Z0-9_]*$")) {
            throw new IllegalArgumentException("非法表名（仅允许字母、数字与下划线且不能以数字开头）: " + name);
        }
    }

    private static boolean isNumericType(int jdbcType, String typeName) {
        if (jdbcType == Types.INTEGER || jdbcType == Types.BIGINT || jdbcType == Types.SMALLINT
                || jdbcType == Types.TINYINT || jdbcType == Types.DECIMAL || jdbcType == Types.NUMERIC
                || jdbcType == Types.DOUBLE || jdbcType == Types.FLOAT || jdbcType == Types.REAL) {
            return true;
        }
        String t = typeName == null ? "" : typeName.toUpperCase();
        return t.contains("INT") || t.contains("DECIMAL") || t.contains("DOUBLE") || t.contains("FLOAT") || t.contains("HUGEINT");
    }

    private static boolean isDateType(int jdbcType, String typeName) {
        if (jdbcType == Types.DATE || jdbcType == Types.TIMESTAMP || jdbcType == Types.TIMESTAMP_WITH_TIMEZONE) {
            return true;
        }
        String t = typeName == null ? "" : typeName.toUpperCase();
        return t.contains("DATE") || t.contains("TIME");
    }

    private static String str(Object o) {
        return o == null ? null : o.toString().trim();
    }

    private static String requireNonBlank(String v, String msg) {
        if (v == null || v.isEmpty()) throw new IllegalArgumentException(msg);
        return v;
    }
}
