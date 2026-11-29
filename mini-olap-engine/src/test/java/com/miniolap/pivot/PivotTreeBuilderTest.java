package com.miniolap.pivot;

import com.miniolap.model.DataTable;
import com.miniolap.model.OlapQuery;
import com.miniolap.model.OlapQuery.DimSpec;
import com.miniolap.model.OlapQuery.KpiSpec;
import com.miniolap.pivot.OlapTableResult.DataCell;
import com.miniolap.pivot.OlapTableResult.HeaderCell;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PivotTreeBuilderTest {

    @Test
    void shouldBuildCrossTableWithRowSpanColSpanSubtotalAndDrillPms() {
        OlapQuery query = new OlapQuery();

        DimSpec region = new DimSpec();
        region.setId("d_region");
        region.setAlias("region");
        region.setSubtotal(true); // 启用行总计

        DimSpec city = new DimSpec();
        city.setId("d_city");
        city.setAlias("city");

        DimSpec ym = new DimSpec();
        ym.setId("d_ym");
        ym.setType("month");
        ym.setAlias("ym");

        KpiSpec sales = new KpiSpec();
        sales.setId("101");
        sales.setKpiName("销售额");
        sales.setAlias("sales");
        sales.setFormatPattern("#,##0.00");
        sales.setComputes(Collections.singletonList("tb"));

        query.setRows(Arrays.asList(region, city));
        query.setCols(Collections.singletonList(ym));
        query.setKpis(Collections.singletonList(sales));

        DataTable table = new DataTable();
        table.addRow(row("华东", "上海", "202502", "120", "0.25"));
        table.addRow(row("华东", "杭州", "202502", "80", "0.15"));
        table.addRow(row("华北", "北京", "202502", "100", "0.10"));

        PivotTreeBuilder builder = new PivotTreeBuilder();
        OlapTableResult result = builder.build(table, query);

        // 1. 校验层级
        assertEquals(2, result.getRowLevel());
        assertEquals(2, result.getColLevel());

        // 2. 校验列头：第一层 202502 跨越 2 个指标列(销售额 + 同比)
        List<HeaderCell> colDimRow = result.getHeader().get(0);
        assertEquals(1, colDimRow.size());
        assertEquals("202502", colDimRow.get(0).getDesc());
        assertEquals(2, colDimRow.get(0).getColSpan());

        List<HeaderCell> kpiRow = result.getHeader().get(1);
        assertEquals(2, kpiRow.size());
        assertEquals("101", kpiRow.get(0).getNodeId());
        assertEquals("ext_101_tb", kpiRow.get(1).getNodeId()); // 兼容 ReportTable.vue 衍生指标删除逻辑

        // 3. 校验数据区共 4 行：上海、杭州、北京、合计
        assertEquals(4, result.getDatas().size());

        // 第 0 行（华东-上海）：包含 [华东(rowSpan=2), 上海(rowSpan=1), 120.00, 25.00%]
        List<DataCell> row0 = result.getDatas().get(0);
        assertTrue(row0.get(0).getIsRow());
        assertEquals("华东", row0.get(0).getValue());
        assertEquals(2, row0.get(0).getRowSpan());
        assertEquals("上海", row0.get(1).getValue());
        assertFalse(row0.get(2).getIsRow());
        assertEquals("120.00", row0.get(2).getValue());
        assertEquals("25.00%", row0.get(3).getValue());
        assertEquals("上海", row0.get(2).getPms().get("city"));
        assertEquals("202502", row0.get(2).getPms().get("ym"));

        // 第 1 行（华东-杭州）：华东已由上一行 rowSpan 覆盖，故行头只输出 [杭州]
        List<DataCell> row1 = result.getDatas().get(1);
        assertEquals(3, row1.size());
        assertEquals("杭州", row1.get(0).getValue());
        assertEquals("80.00", row1.get(1).getValue());

        // 第 3 行（合计）：合计节点 colSpan=2 横跨 region+city，销售额自动汇总 120+80+100=300.00
        List<DataCell> sumRow = result.getDatas().get(3);
        assertEquals("合计", sumRow.get(0).getValue());
        assertEquals("none", sumRow.get(0).getNodeType());
        assertEquals(2, sumRow.get(0).getColSpan());
        assertEquals("300.00", sumRow.get(1).getValue());
    }

    private Map<String, Object> row(String region, String city, String ym, String sales, String tb) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("region", region);
        map.put("city", city);
        map.put("ym", ym);
        map.put("sales", new BigDecimal(sales));
        map.put("sales_tb", new BigDecimal(tb));
        return map;
    }
}
