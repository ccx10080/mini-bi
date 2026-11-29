package com.miniolap.compute;

import com.miniolap.OlapEngine;
import com.miniolap.model.DataTable;
import com.miniolap.model.OlapQuery;
import com.miniolap.model.OlapQuery.DimSpec;
import com.miniolap.model.OlapQuery.KpiSpec;
import com.miniolap.pivot.OlapTableResult;
import com.miniolap.pivot.OlapTableResult.DataCell;
import com.miniolap.sql.ParameterizedSql.PostFilterRule;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class ComputeOperatorsTest {

    @Test
    void shouldComputeSharePerColumnGroup() {
        OlapQuery query = buildRegionMonthQuery("zb");
        DataTable table = new DataTable();
        table.addRow(row("华东", "202502", "150"));
        table.addRow(row("华北", "202502", "50"));
        table.addRow(row("华东", "202503", "100"));

        new ShareOperator().apply(table, query);

        assertEquals(0, new BigDecimal("0.750000").compareTo((BigDecimal) table.getRows().get(0).get("sales_zb")));
        assertEquals(0, new BigDecimal("0.250000").compareTo((BigDecimal) table.getRows().get(1).get("sales_zb")));
        assertEquals(0, new BigDecimal("1.000000").compareTo((BigDecimal) table.getRows().get(2).get("sales_zb")));
    }

    @Test
    void shouldComputeRankWithTiesAndNulls() {
        OlapQuery query = buildRegionMonthQuery("jxpm");
        DataTable table = new DataTable();
        table.addRow(row("华东", "202502", "200"));
        table.addRow(row("华北", "202502", "200"));
        table.addRow(row("华南", "202502", "100"));
        table.addRow(row("西北", "202502", null));

        new RankOperator().apply(table, query);

        assertEquals(0, new BigDecimal("1").compareTo((BigDecimal) table.getRows().get(0).get("sales_order")));
        assertEquals(0, new BigDecimal("1").compareTo((BigDecimal) table.getRows().get(1).get("sales_order")));
        assertEquals(0, new BigDecimal("3").compareTo((BigDecimal) table.getRows().get(2).get("sales_order")));
        assertNull(table.getRows().get(3).get("sales_order"));
    }

    @Test
    void shouldComputeSlidingWindowMoveAvgPerNonTimeGroup() {
        OlapQuery query = buildRegionMonthQuery("ydpj");
        DataTable table = new DataTable();
        table.addRow(row("华东", "202501", "10"));
        table.addRow(row("华东", "202502", "20"));
        table.addRow(row("华东", "202503", "30"));
        table.addRow(row("华东", "202504", "40"));

        new MoveAvgOperator(3).apply(table, query);

        assertEquals(0, new BigDecimal("10.000000").compareTo((BigDecimal) table.getRows().get(0).get("sales_ydpj")));
        assertEquals(0, new BigDecimal("15.000000").compareTo((BigDecimal) table.getRows().get(1).get("sales_ydpj")));
        assertEquals(0, new BigDecimal("20.000000").compareTo((BigDecimal) table.getRows().get(2).get("sales_ydpj")));
        assertEquals(0, new BigDecimal("30.000000").compareTo((BigDecimal) table.getRows().get(3).get("sales_ydpj")));
    }

    @Test
    void shouldRunFullOlapEnginePipelineWithProperPreAndPostFilterOrder() {
        OlapQuery query = new OlapQuery();
        DimSpec region = new DimSpec();
        region.setId("d_region");
        region.setAlias("region");

        DimSpec ym = new DimSpec();
        ym.setId("d_ym");
        ym.setType("month");
        ym.setAlias("ym");
        ym.setDateFormat("yyyyMM");

        KpiSpec sales = new KpiSpec();
        sales.setId("101");
        sales.setKpiName("销售额");
        sales.setAlias("sales");
        sales.setFormatPattern("#,##0.00");
        sales.setComputes(Arrays.asList("hb", "zb", "jxpm"));

        query.setRows(Collections.singletonList(region));
        query.setCols(Collections.singletonList(ym));
        query.setKpis(Collections.singletonList(sales));

        DataTable raw = new DataTable();
        // 扩展查出的上期数据 202501，以及目标月份 202502
        raw.addRow(row("华东", "202501", "100"));
        raw.addRow(row("华东", "202502", "150")); // hb = +50%, zb = 150/(150+50) = 75%, rank = 1
        raw.addRow(row("华北", "202501", "100"));
        raw.addRow(row("华北", "202502", "50"));  // hb = -50%, zb = 50/(150+50) = 25%, rank = 2

        OlapEngine engine = new OlapEngine();
        OlapTableResult result = engine.processTable(
                query, raw, Collections.singletonList(PostFilterRule.between("ym", "202502", "202502")));

        // 回滤后只剩 202502 一列组，且包含 [销售额, 环比, 占比, 降序排名] 4 个指标列
        assertEquals(1, result.getHeader().get(0).size());
        assertEquals(4, result.getHeader().get(1).size());
        assertEquals(2, result.getDatas().size());

        List<DataCell> eastRow = result.getDatas().get(0);
        assertEquals("华东", eastRow.get(0).getValue());
        assertEquals("150.00", eastRow.get(1).getValue());
        assertEquals("50.00%", eastRow.get(2).getValue());
        assertEquals("75.00%", eastRow.get(3).getValue());
        assertEquals("1", eastRow.get(4).getValue());

        List<DataCell> northRow = result.getDatas().get(1);
        assertEquals("华北", northRow.get(0).getValue());
        assertEquals("50.00", northRow.get(1).getValue());
        assertEquals("-50.00%", northRow.get(2).getValue());
        assertEquals("25.00%", northRow.get(3).getValue());
        assertEquals("2", northRow.get(4).getValue());
    }

    private OlapQuery buildRegionMonthQuery(String compute) {
        OlapQuery query = new OlapQuery();
        DimSpec region = new DimSpec();
        region.setId("d_region");
        region.setAlias("region");

        DimSpec ym = new DimSpec();
        ym.setId("d_ym");
        ym.setType("month");
        ym.setAlias("ym");
        ym.setDateFormat("yyyyMM");

        KpiSpec sales = new KpiSpec();
        sales.setId("101");
        sales.setAlias("sales");
        sales.setComputes(Collections.singletonList(compute));

        query.setRows(Collections.singletonList(region));
        query.setCols(Collections.singletonList(ym));
        query.setKpis(Collections.singletonList(sales));
        return query;
    }

    private Map<String, Object> row(String region, String ym, String sales) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("region", region);
        map.put("ym", ym);
        map.put("sales", sales == null ? null : new BigDecimal(sales));
        return map;
    }
}
