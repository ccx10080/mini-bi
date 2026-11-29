package com.miniolap.chart;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 兼容 ECharts option 与 rsbi-vue ReportChart.vue 的多维图表结果对象。
 */
public class OlapChartResult {

    private final Map<String, Object> tooltip;
    private final Map<String, Object> legend;
    private final Map<String, Object> xAxis;
    private final Map<String, Object> yAxis;
    private final List<ChartSeries> series;

    public OlapChartResult(Map<String, Object> tooltip, Map<String, Object> legend,
                           Map<String, Object> xAxis, Map<String, Object> yAxis,
                           List<ChartSeries> series) {
        this.tooltip = tooltip;
        this.legend = legend;
        this.xAxis = xAxis;
        this.yAxis = yAxis;
        this.series = Collections.unmodifiableList(series);
    }

    public Map<String, Object> getTooltip() { return tooltip; }
    public Map<String, Object> getLegend() { return legend; }
    public Map<String, Object> getXAxis() { return xAxis; }
    public Map<String, Object> getYAxis() { return yAxis; }
    public List<ChartSeries> getSeries() { return series; }

    public static class ChartSeries {
        private final String name;
        private final String type;       // "line" | "bar" | "pie"
        private final String radius;     // 仅 pie 有效
        private final List<?> data;      // line/bar 为 List<BigDecimal>，pie 为 List<PieItem>

        public static ChartSeries cartesian(String name, String type, List<BigDecimal> data) {
            return new ChartSeries(name, type, null, data);
        }

        public static ChartSeries pie(String name, List<PieItem> data) {
            return new ChartSeries(name, "pie", "60%", data);
        }

        private ChartSeries(String name, String type, String radius, List<?> data) {
            this.name = name;
            this.type = type;
            this.radius = radius;
            this.data = Collections.unmodifiableList(data);
        }

        public String getName() { return name; }
        public String getType() { return type; }
        public String getRadius() { return radius; }
        public List<?> getData() { return data; }
    }

    public static class PieItem {
        private final String name;
        private final BigDecimal value;
        private final String rawKey;     // 保留维度键值用于点击下钻

        public PieItem(String name, BigDecimal value, String rawKey) {
            this.name = name;
            this.value = value;
            this.rawKey = rawKey;
        }

        public String getName() { return name; }
        public BigDecimal getValue() { return value; }
        public String getRawKey() { return rawKey; }
    }

    /**
     * 辅助方法：构建标准 ECharts 分类轴/数值轴配置 Map。
     */
    public static Map<String, Object> axisMap(String type, String name, List<String> data) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("type", type);
        if (name != null && !name.isEmpty()) {
            map.put("name", name);
        }
        if (data != null) {
            map.put("data", data);
        }
        return map;
    }
}
