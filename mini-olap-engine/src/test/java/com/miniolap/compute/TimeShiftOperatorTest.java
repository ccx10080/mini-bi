package com.miniolap.compute;

import com.miniolap.model.DataTable;
import com.miniolap.model.OlapQuery;
import com.miniolap.model.OlapQuery.DimSpec;
import com.miniolap.model.OlapQuery.KpiSpec;
import com.miniolap.plan.TimeWindowExpander;
import com.miniolap.sql.ParameterizedSql.PostFilterRule;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class TimeShiftOperatorTest {

    @Test
    void shouldComputeSqTqZjeHbTbWithoutCrossGroupLeakageAndRestoreWindow() {
        OlapQuery query = new OlapQuery();

        DimSpec region = new DimSpec();
        region.setId("d_region");
        region.setType("frd");
        region.setAlias("region");

        DimSpec ym = new DimSpec();
        ym.setId("d_ym");
        ym.setType("month");
        ym.setAlias("ym");
        ym.setDateFormat("yyyyMM");

        KpiSpec sales = new KpiSpec();
        sales.setId("k1");
        sales.setAlias("sales");
        sales.setComputes(Arrays.asList("sq", "tq", "zje", "hb", "tb"));

        query.setRows(Collections.singletonList(region));
        query.setCols(Collections.singletonList(ym));
        query.setKpis(Collections.singletonList(sales));

        DataTable table = new DataTable();
        // 华东：202402=80, 202501=100, 202502=120
        table.addRow(row("华东", "202402", 80));
        table.addRow(row("华东", "202501", 100));
        table.addRow(row("华东", "202502", 120));
        // 华北：202501=0 (测试除零保护), 202502=50 (无去年同期)
        table.addRow(row("华北", "202501", 0));
        table.addRow(row("华北", "202502", 50));

        TimeShiftOperator shiftOp = new TimeShiftOperator();
        shiftOp.apply(table, query);

        // 回滤到用户原始查询月份 202502
        PostFilterOperator filterOp = new PostFilterOperator();
        DataTable trimmed = filterOp.apply(table, Collections.singletonList(PostFilterRule.between("ym", "202502", "202502")));

        assertEquals(2, trimmed.size());

        Map<String, Object> east = trimmed.getRows().get(0);
        assertEquals(0, new BigDecimal("100").compareTo((BigDecimal) east.get("sales_sq")));
        assertEquals(0, new BigDecimal("80").compareTo((BigDecimal) east.get("sales_tq")));
        assertEquals(0, new BigDecimal("20").compareTo((BigDecimal) east.get("sales_zje")));
        assertEquals(0, new BigDecimal("0.200000").compareTo((BigDecimal) east.get("sales_hb")));
        assertEquals(0, new BigDecimal("0.500000").compareTo((BigDecimal) east.get("sales_tb")));

        Map<String, Object> north = trimmed.getRows().get(1);
        assertEquals(0, BigDecimal.ZERO.compareTo((BigDecimal) north.get("sales_sq")));
        assertEquals(0, new BigDecimal("50").compareTo((BigDecimal) north.get("sales_zje")));
        assertNull(north.get("sales_hb")); // 上期为 0 时环比返回 null，不抛除零异常
        assertNull(north.get("sales_tq"));
        assertNull(north.get("sales_tb"));
    }

    @Test
    void shouldShiftQuarterAcrossYearBoundary() {
        assertEquals("2024Q4", TimeWindowExpander.shift("2025Q1", "quarter", null, "sq"));
        assertEquals("2024Q1", TimeWindowExpander.shift("2025Q1", "quarter", null, "tq"));
    }

    private Map<String, Object> row(String region, String ym, double sales) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("region", region);
        map.put("ym", ym);
        map.put("sales", BigDecimal.valueOf(sales));
        return map;
    }
}
