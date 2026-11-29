package com.miniolap;

import com.miniolap.model.DatasetMeta;
import com.miniolap.model.DatasetMeta.JoinSpec;
import com.miniolap.model.OlapQuery;
import com.miniolap.model.OlapQuery.DimSpec;
import com.miniolap.model.OlapQuery.KpiSpec;
import com.miniolap.model.OlapQuery.RowPermissionFilter;
import com.miniolap.pivot.OlapTableResult;
import com.miniolap.pivot.OlapTableResult.DataCell;
import com.miniolap.pivot.OlapTableResult.HeaderCell;
import com.miniolap.sql.SqlDialect;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.Statement;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 基于 H2 内存数据库的端到端集成测试：
 * 真实建表 -> 星型 JOIN 参数化查询 -> 同比/环比/占比/排名内存计算 -> 扩展窗口回滤 -> 交叉表透视树输出。
 */
class OlapEngineH2IntegrationTest {

    private static JdbcDataSource dataSource;
    private static DatasetMeta datasetMeta;

    @BeforeAll
    static void initDatabase() throws Exception {
        dataSource = new JdbcDataSource();
        dataSource.setURL("jdbc:h2:mem:olap_it;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1");
        dataSource.setUser("sa");
        dataSource.setPassword("");

        try (Connection conn = dataSource.getConnection(); Statement st = conn.createStatement()) {
            st.execute("CREATE TABLE dim_region (region_id VARCHAR(16) PRIMARY KEY, region_name VARCHAR(32))");
            st.execute("CREATE TABLE fact_sales (id INT AUTO_INCREMENT PRIMARY KEY, ym VARCHAR(6), region_id VARCHAR(16), city VARCHAR(32), amount DECIMAL(18,2))");

            st.execute("INSERT INTO dim_region VALUES ('R1', '华东'), ('R2', '华北'), ('R3', '华南')");

            // 华东 - 上海：202402=80, 202501=100, 202502=120 (hb=+20%, tb=+50%)
            st.execute("INSERT INTO fact_sales(ym, region_id, city, amount) VALUES ('202402', 'R1', '上海', 80.00)");
            st.execute("INSERT INTO fact_sales(ym, region_id, city, amount) VALUES ('202501', 'R1', '上海', 100.00)");
            st.execute("INSERT INTO fact_sales(ym, region_id, city, amount) VALUES ('202502', 'R1', '上海', 50.00)");
            st.execute("INSERT INTO fact_sales(ym, region_id, city, amount) VALUES ('202502', 'R1', '上海', 70.00)"); // 两条明细测试 GROUP BY 汇总=120

            // 华东 - 杭州：202402=50, 202501=80, 202502=80 (hb=0%, tb=+60%)
            st.execute("INSERT INTO fact_sales(ym, region_id, city, amount) VALUES ('202402', 'R1', '杭州', 50.00)");
            st.execute("INSERT INTO fact_sales(ym, region_id, city, amount) VALUES ('202501', 'R1', '杭州', 80.00)");
            st.execute("INSERT INTO fact_sales(ym, region_id, city, amount) VALUES ('202502', 'R1', '杭州', 80.00)");

            // 华北 - 北京：202402=200, 202501=200, 202502=200 (hb=0%, tb=0%)
            st.execute("INSERT INTO fact_sales(ym, region_id, city, amount) VALUES ('202402', 'R2', '北京', 200.00)");
            st.execute("INSERT INTO fact_sales(ym, region_id, city, amount) VALUES ('202501', 'R2', '北京', 200.00)");
            st.execute("INSERT INTO fact_sales(ym, region_id, city, amount) VALUES ('202502', 'R2', '北京', 200.00)");

            // 华南 - 广州：用于验证行级数据权限隔离（不在 R1/R2 权限内）
            st.execute("INSERT INTO fact_sales(ym, region_id, city, amount) VALUES ('202502', 'R3', '广州', 999.00)");
        }

        Map<String, Set<String>> validCols = new HashMap<>();
        validCols.put("fact_sales", new HashSet<>(Arrays.asList("ym", "region_id", "city", "amount")));
        validCols.put("dim_region", new HashSet<>(Arrays.asList("region_id", "region_name")));

        datasetMeta = new DatasetMeta(
                "fact_sales",
                Collections.singletonList(new JoinSpec("region_id", "dim_region", "region_id", "left")),
                validCols
        );
    }

    @Test
    void shouldExecuteFullOlapPipelineEndToEndOnH2() throws Exception {
        OlapQuery query = new OlapQuery();

        DimSpec region = new DimSpec();
        region.setId("d_region");
        region.setTableName("fact_sales");
        region.setColName("region_id");
        region.setCodeTableName("dim_region");
        region.setCodeKeyCol("region_id");
        region.setCodeNameCol("region_name");
        region.setAlias("region_id");
        region.setSortOrder("asc");
        region.setSubtotal(true); // 启用总计行

        DimSpec city = new DimSpec();
        city.setId("d_city");
        city.setTableName("fact_sales");
        city.setColName("city");
        city.setAlias("city");
        city.setSortOrder("desc"); // 华东下：上海、杭州

        DimSpec ym = new DimSpec();
        ym.setId("d_ym");
        ym.setType("month");
        ym.setTableName("fact_sales");
        ym.setColName("ym");
        ym.setAlias("ym");
        ym.setDateFormat("yyyyMM");
        ym.setStartVal("202502");
        ym.setEndVal("202502");
        ym.setSortOrder("asc");

        KpiSpec sales = new KpiSpec();
        sales.setId("101");
        sales.setKpiName("销售额");
        sales.setTableName("fact_sales");
        sales.setColName("amount");
        sales.setAggre("sum");
        sales.setAlias("sales");
        sales.setFormatPattern("#,##0.00");
        sales.setComputes(Arrays.asList("hb", "tb", "zb", "jxpm"));

        query.setRows(Arrays.asList(region, city));
        query.setCols(Collections.singletonList(ym));
        query.setKpis(Collections.singletonList(sales));
        // 行级权限：仅允许查看 R1(华东) 与 R2(华北)，自动屏蔽 R3(华南)
        query.setRowPermissions(Collections.singletonList(
                new RowPermissionFilter("fact_sales", "region_id", Arrays.asList("R1", "R2"))
        ));

        OlapEngine engine = new OlapEngine();
        OlapTableResult result = engine.executeTable(query, datasetMeta, SqlDialect.MYSQL, dataSource);

        // 1. 校验列头：扩展查出的 202402/202501 已被回滤，只保留 202502（跨越 5 个指标列）
        assertEquals(2, result.getRowLevel());
        assertEquals(2, result.getColLevel());
        List<HeaderCell> ymRow = result.getHeader().get(0);
        assertEquals(1, ymRow.size());
        assertEquals("202502", ymRow.get(0).getDesc());
        assertEquals(5, ymRow.get(0).getColSpan());

        List<HeaderCell> kpiRow = result.getHeader().get(1);
        assertEquals(Arrays.asList("101", "ext_101_hb", "ext_101_tb", "ext_101_zb", "ext_101_jxpm"),
                Arrays.asList(
                        kpiRow.get(0).getNodeId(), kpiRow.get(1).getNodeId(),
                        kpiRow.get(2).getNodeId(), kpiRow.get(3).getNodeId(), kpiRow.get(4).getNodeId()));

        // 2. 校验数据行共 4 行：华东-杭州/上海(2行) + 华北-北京(1行) + 合计(1行)，华南已被权限过滤
        assertEquals(4, result.getDatas().size());

        // 查找上海与北京所在行（避免受 H2 中文排序规则影响）
        List<DataCell> shanghaiRow = findRowByCity(result.getDatas(), "上海");
        List<DataCell> beijingRow = findRowByCity(result.getDatas(), "北京");
        List<DataCell> sumRow = result.getDatas().get(3);

        // 上海：sales=120.00, hb=20.00%, tb=50.00%, zb=120/400=30.00%, jxpm=2
        List<DataCell> shKpis = extractKpiCells(shanghaiRow);
        assertEquals("120.00", shKpis.get(0).getValue());
        assertEquals("20.00%", shKpis.get(1).getValue());
        assertEquals("50.00%", shKpis.get(2).getValue());
        assertEquals("30.00%", shKpis.get(3).getValue());
        assertEquals("2", shKpis.get(4).getValue());
        // 校验明细穿透切片参数（码表 Key 为 R1 而非展示名）
        assertEquals("R1", shKpis.get(0).getPms().get("region_id"));
        assertEquals("上海", shKpis.get(0).getPms().get("city"));
        assertEquals("202502", shKpis.get(0).getPms().get("ym"));

        // 北京：sales=200.00, hb=0.00%, tb=0.00%, zb=200/400=50.00%, jxpm=1
        List<DataCell> bjKpis = extractKpiCells(beijingRow);
        assertEquals("200.00", bjKpis.get(0).getValue());
        assertEquals("0.00%", bjKpis.get(1).getValue());
        assertEquals("0.00%", bjKpis.get(2).getValue());
        assertEquals("50.00%", bjKpis.get(3).getValue());
        assertEquals("1", bjKpis.get(4).getValue());

        // 合计行：横跨 2 列行头，销售额总计 120 + 80 + 200 = 400.00（不含被权限过滤的广州 999）
        assertTrue(sumRow.get(0).getIsRow());
        assertEquals("合计", sumRow.get(0).getValue());
        assertEquals(2, sumRow.get(0).getColSpan());
        assertFalse(sumRow.get(1).getIsRow());
        assertEquals("400.00", sumRow.get(1).getValue());
    }

    private List<DataCell> findRowByCity(List<List<DataCell>> datas, String cityName) {
        for (List<DataCell> row : datas) {
            for (DataCell cell : row) {
                if (cell.getIsRow() && cityName.equals(cell.getValue())) {
                    return row;
                }
            }
        }
        throw new AssertionError("City row not found: " + cityName);
    }

    private List<DataCell> extractKpiCells(List<DataCell> row) {
        return row.stream().filter(c -> !c.getIsRow()).collect(java.util.stream.Collectors.toList());
    }
}
