package com.miniolap.sql;

import com.miniolap.model.DatasetMeta;
import com.miniolap.model.DatasetMeta.JoinSpec;
import com.miniolap.model.OlapQuery;
import com.miniolap.model.OlapQuery.DimSpec;
import com.miniolap.model.OlapQuery.KpiFilter;
import com.miniolap.model.OlapQuery.KpiSpec;
import com.miniolap.model.OlapQuery.RowPermissionFilter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SqlBuilderTest {

    private DatasetMeta dataset;
    private SqlBuilder sqlBuilder;

    @BeforeEach
    void setUp() {
        Map<String, Set<String>> validCols = new HashMap<>();
        validCols.put("fact_sales", new HashSet<>(Arrays.asList("ym", "region_id", "city", "amount")));
        validCols.put("dim_region", new HashSet<>(Arrays.asList("region_id", "region_name")));

        dataset = new DatasetMeta(
                "fact_sales",
                Collections.singletonList(new JoinSpec("region_id", "dim_region", "region_id", "left")),
                validCols
        );
        sqlBuilder = new SqlBuilder();
    }

    @Test
    void shouldBuildParameterizedStarSchemaSqlWithWindowExpansion() {
        OlapQuery query = new OlapQuery();

        DimSpec region = new DimSpec();
        region.setId("d1");
        region.setTableName("fact_sales");
        region.setColName("region_id");
        region.setCodeTableName("dim_region");
        region.setCodeKeyCol("region_id");
        region.setCodeNameCol("region_name");
        region.setAlias("region_id");
        region.setSortOrder("asc");

        DimSpec ym = new DimSpec();
        ym.setId("d2");
        ym.setType("month");
        ym.setTableName("fact_sales");
        ym.setColName("ym");
        ym.setAlias("ym");
        ym.setDateFormat("yyyyMM");
        ym.setStartVal("202502");
        ym.setEndVal("202503");

        KpiSpec sales = new KpiSpec();
        sales.setId("k1");
        sales.setKpiName("销售额");
        sales.setTableName("fact_sales");
        sales.setColName("amount");
        sales.setAggre("sum");
        sales.setAlias("sales");
        sales.setComputes(Arrays.asList("hb", "tb")); // 同时需要上期与同期 -> 窗口扩展至 202402
        sales.setFilter(new KpiFilter(">=", 100.0, null));
        sales.setSortOrder("desc");

        query.setRows(Collections.singletonList(region));
        query.setCols(Collections.singletonList(ym));
        query.setKpis(Collections.singletonList(sales));
        query.setRowPermissions(Collections.singletonList(
                new RowPermissionFilter("fact_sales", "region_id", Arrays.asList("R1", "R2"))
        ));

        ParameterizedSql result = sqlBuilder.build(query, dataset, SqlDialect.MYSQL);

        assertTrue(result.getSql().contains("LEFT JOIN `dim_region` a1 ON a0.`region_id` = a1.`region_id`"));
        assertTrue(result.getSql().contains("a0.`region_id` IN (?, ?)"));
        assertTrue(result.getSql().contains("a0.`ym` BETWEEN ? AND ?"));
        assertTrue(result.getSql().contains("HAVING SUM(a0.`amount`) >= ?"));
        assertTrue(result.getSql().contains("ORDER BY `sales` DESC, a1.`region_id` ASC"));

        // 校验参数绑定顺序与自动扩展后的时间起点
        assertEquals(Arrays.asList("R1", "R2", "202402", "202503", 100.0), result.getArgs());

        // 校验后置回滤规则保留了用户原始区间 202502..202503
        assertEquals(1, result.getPostFilters().size());
        assertEquals("ym", result.getPostFilters().get(0).getColumnAlias());
        assertEquals("202502", result.getPostFilters().get(0).getStartVal());
        assertEquals("202503", result.getPostFilters().get(0).getEndVal());
    }

    @Test
    void shouldRejectSqlInjectionInColumnOrOrder() {
        OlapQuery query = new OlapQuery();
        DimSpec malicious = new DimSpec();
        malicious.setId("d_bad");
        malicious.setTableName("fact_sales");
        malicious.setColName("city; DROP TABLE fact_sales--");
        malicious.setAlias("city");
        query.setRows(Collections.singletonList(malicious));

        assertThrows(IllegalArgumentException.class,
                () -> sqlBuilder.build(query, dataset, SqlDialect.MYSQL));
    }
}
