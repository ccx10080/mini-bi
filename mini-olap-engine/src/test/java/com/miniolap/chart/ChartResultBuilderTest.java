package com.miniolap.chart;

import com.miniolap.OlapEngine;
import com.miniolap.chart.OlapChartQuery.ChartType;
import com.miniolap.chart.OlapChartResult.ChartSeries;
import com.miniolap.chart.OlapChartResult.PieItem;
import com.miniolap.model.DataTable;
import com.miniolap.model.DatasetMeta;
import com.miniolap.model.DatasetMeta.JoinSpec;
import com.miniolap.model.OlapQuery.DimSpec;
import com.miniolap.model.OlapQuery.KpiSpec;
import com.miniolap.sql.SqlDialect;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.Statement;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class ChartResultBuilderTest {

    @Test
    @SuppressWarnings("unchecked")
    void shouldBuildMultiSeriesLineChartWithScalingAndMissingPointAsNull() {
        OlapChartQuery query = new OlapChartQuery();
        query.setChartType(ChartType.LINE);

        DimSpec ym = new DimSpec();
        ym.setAlias("ym");
        ym.setDimDesc("月份");

        DimSpec region = new DimSpec();
        region.setAlias("region");

        KpiSpec sales = new KpiSpec();
        sales.setKpiName("销售额");
        sales.setAlias("sales");
        sales.setRate(10000);
        sales.setUnit("元");

        query.setXDim(ym);
        query.setSeriesDim(region);
        query.setKpi(sales);

        DataTable table = new DataTable();
        table.addRow(row("202501", "华东", "120000"));
        table.addRow(row("202502", "华东", "150000"));
        table.addRow(row("202501", "华北", "80000"));
        // 华北在 202502 缺失，预期该点为 null

        OlapChartResult result = new ChartResultBuilder().build(table, query);

        assertEquals(Arrays.asList("202501", "202502"), result.getXAxis().get("data"));
        assertEquals("销售额(万元)", result.getYAxis().get("name"));
        assertEquals(Arrays.asList("华东", "华北"), result.getLegend().get("data"));
        assertEquals(2, result.getSeries().size());

        ChartSeries east = result.getSeries().get(0);
        assertEquals("line", east.getType());
        assertEquals("华东", east.getName());
        assertEquals(0, new BigDecimal("12").compareTo(((List<BigDecimal>) east.getData()).get(0)));
        assertEquals(0, new BigDecimal("15").compareTo(((List<BigDecimal>) east.getData()).get(1)));

        ChartSeries north = result.getSeries().get(1);
        assertEquals(0, new BigDecimal("8").compareTo(((List<BigDecimal>) north.getData()).get(0)));
        assertNull(((List<BigDecimal>) north.getData()).get(1));
    }

    @Test
    @SuppressWarnings("unchecked")
    void shouldBuildColumnChartWithTopNTruncation() {
        OlapChartQuery query = new OlapChartQuery();
        query.setChartType(ChartType.COLUMN);

        DimSpec city = new DimSpec();
        city.setAlias("city");
        city.setTop(2);

        KpiSpec sales = new KpiSpec();
        sales.setKpiName("销售额");
        sales.setAlias("sales");

        query.setXDim(city);
        query.setKpi(sales);

        DataTable table = new DataTable();
        table.addRow(singleDimRow("上海", "300"));
        table.addRow(singleDimRow("北京", "200"));
        table.addRow(singleDimRow("杭州", "100"));

        OlapChartResult result = new ChartResultBuilder().build(table, query);

        assertEquals(Arrays.asList("上海", "北京"), result.getXAxis().get("data"));
        assertEquals(1, result.getSeries().size());
        assertEquals("bar", result.getSeries().get(0).getType());
        assertEquals(2, result.getSeries().get(0).getData().size());
    }

    @Test
    @SuppressWarnings("unchecked")
    void shouldBuildPieChartWithDrillRawKey() {
        OlapChartQuery query = new OlapChartQuery();
        query.setChartType(ChartType.PIE);

        DimSpec region = new DimSpec();
        region.setCodeKeyCol("region_id");
        region.setCodeNameCol("region_name");

        KpiSpec sales = new KpiSpec();
        sales.setKpiName("销售额");
        sales.setAlias("sales");

        query.setXDim(region);
        query.setKpi(sales);

        DataTable table = new DataTable();
        table.addRow(codeRow("R1", "华东", "200"));
        table.addRow(codeRow("R2", "华北", "100"));

        OlapChartResult result = new ChartResultBuilder().build(table, query);

        assertNull(result.getXAxis());
        assertNull(result.getYAxis());
        assertEquals(Arrays.asList("华东", "华北"), result.getLegend().get("data"));
        assertEquals("pie", result.getSeries().get(0).getType());

        List<PieItem> items = (List<PieItem>) result.getSeries().get(0).getData();
        assertEquals(2, items.size());
        assertEquals("华东", items.get(0).getName());
        assertEquals("R1", items.get(0).getRawKey());
        assertEquals(0, new BigDecimal("200").compareTo(items.get(0).getValue()));
    }

    @Test
    @SuppressWarnings("unchecked")
    void shouldExecuteChartEndToEndOnH2() throws Exception {
        JdbcDataSource ds = new JdbcDataSource();
        ds.setURL("jdbc:h2:mem:olap_chart_it;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1");
        ds.setUser("sa");
        ds.setPassword("");

        try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
            st.execute("CREATE TABLE dim_area (area_id VARCHAR(16) PRIMARY KEY, area_name VARCHAR(32))");
            st.execute("CREATE TABLE fact_rev (ym VARCHAR(6), area_id VARCHAR(16), rev DECIMAL(18,2))");
            st.execute("INSERT INTO dim_area VALUES ('A1', '华东'), ('A2', '华北')");
            st.execute("INSERT INTO fact_rev VALUES ('202501', 'A1', 100), ('202502', 'A1', 160), ('202501', 'A2', 90), ('202502', 'A2', 110)");
        }

        Map<String, Set<String>> cols = new HashMap<>();
        cols.put("fact_rev", new HashSet<>(Arrays.asList("ym", "area_id", "rev")));
        cols.put("dim_area", new HashSet<>(Arrays.asList("area_id", "area_name")));
        DatasetMeta meta = new DatasetMeta("fact_rev",
                Collections.singletonList(new JoinSpec("area_id", "dim_area", "area_id", "left")), cols);

        OlapChartQuery q = new OlapChartQuery();
        q.setChartType(ChartType.LINE);

        DimSpec ym = new DimSpec();
        ym.setTableName("fact_rev");
        ym.setColName("ym");
        ym.setAlias("ym");
        ym.setSortOrder("asc");

        DimSpec area = new DimSpec();
        area.setTableName("fact_rev");
        area.setColName("area_id");
        area.setCodeTableName("dim_area");
        area.setCodeKeyCol("area_id");
        area.setCodeNameCol("area_name");
        area.setAlias("area_id");
        area.setSortOrder("asc");

        KpiSpec rev = new KpiSpec();
        rev.setKpiName("营收");
        rev.setTableName("fact_rev");
        rev.setColName("rev");
        rev.setAggre("sum");
        rev.setAlias("rev");

        q.setXDim(ym);
        q.setSeriesDim(area);
        q.setKpi(rev);

        OlapChartResult result = new OlapEngine().executeChart(q, meta, SqlDialect.MYSQL, ds);
        assertEquals(Arrays.asList("202501", "202502"), result.getXAxis().get("data"));
        assertEquals(2, result.getSeries().size());
        assertEquals("华东", result.getSeries().get(0).getName());
        assertEquals(0, new BigDecimal("160.00").compareTo(((List<BigDecimal>) result.getSeries().get(0).getData()).get(1)));
    }

    private Map<String, Object> row(String ym, String region, String sales) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("ym", ym);
        m.put("region", region);
        m.put("sales", new BigDecimal(sales));
        return m;
    }

    private Map<String, Object> singleDimRow(String city, String sales) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("city", city);
        m.put("sales", new BigDecimal(sales));
        return m;
    }

    private Map<String, Object> codeRow(String id, String name, String sales) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("region_id", id);
        m.put("region_name", name);
        m.put("sales", new BigDecimal(sales));
        return m;
    }
}
