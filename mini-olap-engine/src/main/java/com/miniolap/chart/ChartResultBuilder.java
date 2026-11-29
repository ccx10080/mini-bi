package com.miniolap.chart;

import com.miniolap.chart.OlapChartQuery.ChartType;
import com.miniolap.chart.OlapChartResult.ChartSeries;
import com.miniolap.chart.OlapChartResult.PieItem;
import com.miniolap.model.DataTable;
import com.miniolap.model.OlapQuery.DimSpec;
import com.miniolap.model.OlapQuery.KpiSpec;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 多维图表结果构建器（对应 rsbi-os 的 ChartService）：
 * 将二维聚合结果 DataTable 转换为 ECharts 可直接渲染的折线图、柱状图、饼图结构。
 */
public class ChartResultBuilder {

    private static final int SCALE = 4;

    public OlapChartResult build(DataTable table, OlapChartQuery query) {
        if (query.getKpi() == null) {
            throw new IllegalArgumentException("Chart query requires at least one KPI");
        }
        if (query.getChartType() == ChartType.PIE) {
            return buildPie(table, query);
        }
        return buildCartesian(table, query);
    }

    private OlapChartResult buildPie(DataTable table, OlapChartQuery query) {
        DimSpec xDim = query.getXDim();
        KpiSpec kpi = query.getKpi();
        Integer topN = xDim == null ? null : xDim.getTop();

        List<String> legendData = new ArrayList<>();
        List<PieItem> items = new ArrayList<>();

        int count = 0;
        for (Map<String, Object> row : table.getRows()) {
            if (topN != null && topN > 0 && count >= topN) {
                break;
            }
            String rawKey = xDim == null ? kpi.getKpiName() : DataTable.toStr(row.get(xDim.getEffectiveKeyAlias()));
            String desc = xDim == null ? kpi.getKpiName() : DataTable.toStr(row.get(xDim.getEffectiveDescAlias()));
            if (desc.isEmpty()) desc = rawKey;

            BigDecimal val = scaleValue(DataTable.toBigDecimal(row.get(kpi.getAlias())), kpi.getRate());
            legendData.add(desc);
            items.add(new PieItem(desc, val, rawKey));
            count++;
        }

        Map<String, Object> tooltip = new LinkedHashMap<>();
        tooltip.put("trigger", "item");

        Map<String, Object> legend = new LinkedHashMap<>();
        legend.put("data", legendData);

        ChartSeries series = ChartSeries.pie(kpi.getDisplayDesc(), items);
        return new OlapChartResult(tooltip, legend, null, null, Collections.singletonList(series));
    }

    private OlapChartResult buildCartesian(DataTable table, OlapChartQuery query) {
        DimSpec xDim = query.getXDim();
        DimSpec sDim = query.getSeriesDim();
        KpiSpec kpi = query.getKpi();
        Integer topN = xDim == null ? null : xDim.getTop();

        // 1. 提取有序的 X 轴分类（支持 topN 截断）与有序系列列表
        Map<String, String> xKeyToDesc = new LinkedHashMap<>();
        Map<String, String> sKeyToDesc = new LinkedHashMap<>();
        Map<String, Map<String, BigDecimal>> matrix = new HashMap<>(); // seriesKey -> (xKey -> val)

        String defaultSeriesKey = "__default__";
        String defaultSeriesName = kpi.getKpiName() == null ? kpi.getAlias() : kpi.getKpiName();

        for (Map<String, Object> row : table.getRows()) {
            String xKey = xDim == null ? "合计" : DataTable.toStr(row.get(xDim.getEffectiveKeyAlias()));
            String xDesc = xDim == null ? "合计" : DataTable.toStr(row.get(xDim.getEffectiveDescAlias()));
            if (xDesc.isEmpty()) xDesc = xKey;

            if (!xKeyToDesc.containsKey(xKey)) {
                if (topN != null && topN > 0 && xKeyToDesc.size() >= topN) {
                    continue;
                }
                xKeyToDesc.put(xKey, xDesc);
            }

            String sKey = sDim == null ? defaultSeriesKey : DataTable.toStr(row.get(sDim.getEffectiveKeyAlias()));
            String sDesc = sDim == null ? defaultSeriesName : DataTable.toStr(row.get(sDim.getEffectiveDescAlias()));
            if (sDesc.isEmpty()) sDesc = sKey;
            sKeyToDesc.putIfAbsent(sKey, sDesc);

            BigDecimal val = scaleValue(DataTable.toBigDecimal(row.get(kpi.getAlias())), kpi.getRate());
            matrix.computeIfAbsent(sKey, k -> new HashMap<>()).put(xKey, val);
        }

        List<String> xCategories = new ArrayList<>(xKeyToDesc.values());
        List<String> xKeys = new ArrayList<>(xKeyToDesc.keySet());
        List<String> legendData = new ArrayList<>(sKeyToDesc.values());

        // 2. 按系列对齐 X 轴顺序组装 series（缺失坐标填 null，不伪造 0）
        String echartsType = query.getChartType().getEchartsType();
        List<ChartSeries> seriesList = new ArrayList<>(sKeyToDesc.size());
        for (Map.Entry<String, String> sEntry : sKeyToDesc.entrySet()) {
            Map<String, BigDecimal> sVals = matrix.getOrDefault(sEntry.getKey(), Collections.emptyMap());
            List<BigDecimal> dataPoints = new ArrayList<>(xKeys.size());
            for (String xKey : xKeys) {
                dataPoints.add(sVals.get(xKey));
            }
            seriesList.add(ChartSeries.cartesian(sEntry.getValue(), echartsType, dataPoints));
        }

        Map<String, Object> tooltip = new LinkedHashMap<>();
        tooltip.put("trigger", "axis");

        Map<String, Object> legend = new LinkedHashMap<>();
        legend.put("data", legendData);

        Map<String, Object> xAxis = OlapChartResult.axisMap("category", xDim == null ? null : xDim.getDimDesc(), xCategories);
        xAxis.put("keys", xKeys);
        Map<String, Object> yAxis = OlapChartResult.axisMap("value", kpi.getDisplayDesc(), null);

        return new OlapChartResult(tooltip, legend, xAxis, yAxis, seriesList);
    }

    private BigDecimal scaleValue(BigDecimal raw, Integer rate) {
        if (raw == null) return null;
        if (rate == null || rate <= 1) return raw;
        return raw.divide(BigDecimal.valueOf(rate), SCALE, RoundingMode.HALF_UP).stripTrailingZeros();
    }
}
