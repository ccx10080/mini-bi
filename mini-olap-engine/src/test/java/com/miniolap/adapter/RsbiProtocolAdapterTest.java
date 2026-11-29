package com.miniolap.adapter;

import com.miniolap.model.DatasetMeta;
import com.miniolap.model.OlapQuery;
import com.miniolap.sql.ParameterizedSql;
import com.miniolap.sql.SqlBuilder;
import com.miniolap.sql.SqlDialect;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RsbiProtocolAdapterTest {

    @Test
    void shouldAdaptRsbiDatasetAndTableQueryDtoToExecutableParameterizedSql() {
        // 1. 模拟 rsbi-os ModelCacheService.getDset(dsetId) 返回的 JSON 结构
        Map<String, Object> dsetJson = new LinkedHashMap<>();
        dsetJson.put("master", "fact_order");

        Map<String, Object> join = new LinkedHashMap<>();
        join.put("col", "area_id");
        join.put("ref", "dim_area");
        join.put("refKey", "area_id");
        join.put("jtype", "left");
        dsetJson.put("joininfo", Collections.singletonList(join));

        dsetJson.put("cols", Arrays.asList(
                col("fact_order", "ym"),
                col("fact_order", "area_id"),
                col("fact_order", "sale_amt"),
                col("dim_area", "area_id"),
                col("dim_area", "area_name")
        ));

        DatasetMeta meta = RsbiProtocolAdapter.toDatasetMeta(dsetJson);

        // 2. 模拟 rsbi-os TableQueryDto 序列化后的 JSON 结构
        Map<String, Object> rowDim = new LinkedHashMap<>();
        rowDim.put("id", 10);
        rowDim.put("type", "frd");
        rowDim.put("tname", "fact_order");
        rowDim.put("colname", "area_id");
        rowDim.put("alias", "area_id");
        rowDim.put("dimdesc", "大区");
        rowDim.put("tableName", "dim_area");
        rowDim.put("tableColKey", "area_id");
        rowDim.put("tableColName", "area_name");
        rowDim.put("issum", "y");

        Map<String, Object> colDim = new LinkedHashMap<>();
        colDim.put("id", 20);
        colDim.put("type", "month");
        colDim.put("tname", "fact_order");
        colDim.put("colname", "ym");
        colDim.put("alias", "ym");
        colDim.put("dateformat", "yyyyMM");
        colDim.put("st", "202502");
        colDim.put("end", "202503");

        Map<String, Object> kpiFilter = new LinkedHashMap<>();
        kpiFilter.put("filterType", "qj"); // rsbi-os 区间简写 -> between
        kpiFilter.put("val1", 10.0);
        kpiFilter.put("val2", 500.0);

        Map<String, Object> kpi = new LinkedHashMap<>();
        kpi.put("kpi_id", 101);
        kpi.put("kpi_name", "销售额");
        kpi.put("tname", "fact_order");
        kpi.put("col_name", "sum(sale_amt)"); // 自动剥离 sum(...) 包装
        kpi.put("aggre", "sum");
        kpi.put("alias", "sales");
        kpi.put("rate", 10000);
        kpi.put("unit", "元");
        kpi.put("compute", "hb,zb");
        kpi.put("filter", kpiFilter);

        Map<String, Object> tableQueryJson = new LinkedHashMap<>();
        tableQueryJson.put("rows", Collections.singletonList(rowDim));
        tableQueryJson.put("cols", Collections.singletonList(colDim));
        tableQueryJson.put("kpiJson", Collections.singletonList(kpi));

        OlapQuery query = RsbiProtocolAdapter.toOlapQuery(tableQueryJson, meta.getMasterTable());

        assertTrue(query.getRows().get(0).isSubtotal());
        assertEquals("sale_amt", query.getKpis().get(0).getColName());
        assertEquals("between", query.getKpis().get(0).getFilter().getOperator());

        // 3. 验证适配后的对象可直接驱动 SqlBuilder 生成安全参数化 SQL
        ParameterizedSql psql = new SqlBuilder().build(query, meta, RsbiProtocolAdapter.toDialect("mysql"));
        assertTrue(psql.getSql().contains("SUM(a0.`sale_amt`) AS `sales`"));
        assertTrue(psql.getSql().contains("HAVING SUM(a0.`sale_amt`) BETWEEN ? AND ?"));
        // hb 触发 202502 扩展为 202501；rate=10000 触发 HAVING 阈值换算为 100000.0 ~ 5000000.0
        assertEquals(Arrays.asList("202501", "202503", 100000.0, 5000000.0), psql.getArgs());
    }

    private Map<String, Object> col(String tname, String name) {
        Map<String, Object> c = new LinkedHashMap<>();
        c.put("tname", tname);
        c.put("name", name);
        return c;
    }
}
