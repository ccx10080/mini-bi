package com.minibi;

import com.minibi.cache.OlapQueryCache;
import com.minibi.web.OlapQueryController;
import com.miniolap.chart.OlapChartResult;
import com.miniolap.pivot.OlapTableResult;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:meta_test;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
        "mini-bi.duckdb.file-path=:memory:"
})
class MiniBiServerApplicationTests {

    @Autowired
    private OlapQueryController controller;

    @Autowired
    private OlapQueryCache queryCache;

    @Test
    void shouldExecuteTableAndChartAgainstEmbeddedDuckDbWithCaffeineCacheHit() {
        queryCache.invalidateAll();

        Map<String, Object> tableReq = new LinkedHashMap<>();
        tableReq.put("rows", Arrays.asList("region", "city"));
        tableReq.put("cols", Collections.singletonList("ym"));
        tableReq.put("kpis", Collections.singletonList("sales"));
        tableReq.put("computes", Arrays.asList("hb", "tb", "zb", "jxpm"));
        tableReq.put("subtotal", true);
        tableReq.put("startMonth", "202502");
        tableReq.put("endMonth", "202502");
        tableReq.put("permission", "east_north");

        // 第一次请求：未命中缓存，查询嵌入式 DuckDB
        Map<String, Object> resp1 = controller.queryTable(tableReq);
        assertEquals(Boolean.TRUE, resp1.get("ok"));
        OlapTableResult table = (OlapTableResult) resp1.get("table");
        assertNotNull(table);
        assertEquals(2, table.getRowLevel());
        assertEquals(2, table.getColLevel());
        // 华东(3城) + 华北(2城) + 合计(1行) = 6 行（华南已被权限过滤）
        assertEquals(6, table.getDatas().size());

        // 第二次相同请求：命中 Caffeine 进程内缓存
        controller.queryTable(tableReq);
        Map<String, Object> stats = queryCache.stats();
        assertTrue(((Number) stats.get("hitCount")).longValue() >= 1);

        // 验证多维图表（折线图）同样运行在嵌入式 DuckDB 上
        Map<String, Object> chartReq = new LinkedHashMap<>();
        chartReq.put("chartType", "line");
        chartReq.put("xDim", "ym");
        chartReq.put("seriesDim", "region");
        chartReq.put("kpi", "sales");
        chartReq.put("startMonth", "202501");
        chartReq.put("endMonth", "202503");

        Map<String, Object> chartResp = controller.queryChart(chartReq);
        assertEquals(Boolean.TRUE, chartResp.get("ok"));
        OlapChartResult chart = (OlapChartResult) chartResp.get("chart");
        assertNotNull(chart);
        assertEquals(3, chart.getSeries().size()); // 华东、华北、华南
    }
}
