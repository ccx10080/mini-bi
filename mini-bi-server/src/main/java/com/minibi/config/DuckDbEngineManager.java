package com.minibi.config;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.io.File;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;

/**
 * 嵌入式 DuckDB 列式向量化分析引擎管理器：
 * 随单 JAR 同进程启动，自动初始化示例星型分析宽表（幂等），支持 Parquet/CSV 与高并发读。
 */
@Component
public class DuckDbEngineManager {

    private final HikariDataSource duckDbDataSource;

    public DuckDbEngineManager(
            @Value("${mini-bi.duckdb.file-path:./data/olap.duckdb}") String filePath,
            @Value("${mini-bi.duckdb.memory-limit:1GB}") String memoryLimit,
            @Value("${mini-bi.duckdb.threads:4}") int threads) {
        if (!":memory:".equals(filePath)) {
            File file = new File(filePath);
            if (file.getParentFile() != null) {
                file.getParentFile().mkdirs();
            }
        }
        String jdbcUrl = ":memory:".equals(filePath) ? "jdbc:duckdb:" : "jdbc:duckdb:" + filePath;

        HikariConfig cfg = new HikariConfig();
        cfg.setPoolName("embedded-duckdb-pool");
        cfg.setJdbcUrl(jdbcUrl);
        cfg.setDriverClassName("org.duckdb.DuckDBDriver");
        cfg.setMaximumPoolSize(4);
        cfg.setConnectionInitSql("SET memory_limit='" + memoryLimit + "'; SET threads=" + threads + ";");
        this.duckDbDataSource = new HikariDataSource(cfg);
    }

    public DataSource getDataSource() {
        return duckDbDataSource;
    }

    @PostConstruct
    public void initSampleWarehouse() throws Exception {
        try (Connection conn = duckDbDataSource.getConnection(); Statement st = conn.createStatement()) {
            st.execute("CREATE TABLE IF NOT EXISTS dim_region (region_id VARCHAR PRIMARY KEY, region_name VARCHAR)");
            st.execute("CREATE TABLE IF NOT EXISTS dim_category (cat_id VARCHAR PRIMARY KEY, cat_name VARCHAR)");
            st.execute("CREATE TABLE IF NOT EXISTS fact_sales (ym VARCHAR, region_id VARCHAR, city VARCHAR, cat_id VARCHAR, amount DECIMAL(18,2), qty INTEGER)");

            long count = 0;
            try (ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM fact_sales")) {
                if (rs.next()) {
                    count = rs.getLong(1);
                }
            }
            if (count > 0) {
                return;
            }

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
    }

    @PreDestroy
    public void close() {
        duckDbDataSource.close();
    }
}
