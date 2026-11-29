package com.miniolap.chart;

import com.miniolap.model.OlapQuery;
import com.miniolap.model.OlapQuery.DimSpec;
import com.miniolap.model.OlapQuery.FilterParam;
import com.miniolap.model.OlapQuery.KpiSpec;
import com.miniolap.model.OlapQuery.RowPermissionFilter;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 多维图表查询请求（对应 rsbi-os 的 ChartQueryDto），支持折线图、柱状图、饼图。
 */
public class OlapChartQuery {

    public enum ChartType {
        LINE("line"),
        COLUMN("bar"),
        BAR("bar"),
        PIE("pie");

        private final String echartsType;

        ChartType(String echartsType) {
            this.echartsType = echartsType;
        }

        public String getEchartsType() {
            return echartsType;
        }

        public static ChartType fromString(String type) {
            if (type == null) return LINE;
            String t = type.trim().toLowerCase();
            if ("column".equals(t)) return COLUMN;
            if ("bar".equals(t)) return BAR;
            if ("pie".equals(t)) return PIE;
            return LINE;
        }
    }

    private ChartType chartType = ChartType.LINE;
    private DimSpec xDim;          // 横轴维度（饼图为分类维度）
    private DimSpec seriesDim;     // 图例/系列维度（可选，饼图忽略）
    private KpiSpec kpi;           // 主指标
    private List<FilterParam> params = new ArrayList<>();
    private List<RowPermissionFilter> rowPermissions = new ArrayList<>();

    /**
     * 转换为统一 OlapQuery，直接复用 SqlBuilder 与 JdbcQueryExecutor。
     */
    public OlapQuery toOlapQuery() {
        OlapQuery q = new OlapQuery();
        List<DimSpec> rows = new ArrayList<>();
        if (xDim != null) {
            rows.add(xDim);
        }
        q.setRows(rows);

        List<DimSpec> cols = new ArrayList<>();
        if (seriesDim != null && chartType != ChartType.PIE) {
            cols.add(seriesDim);
        }
        q.setCols(cols);

        if (kpi != null) {
            q.setKpis(Collections.singletonList(kpi));
        }
        q.setParams(params);
        q.setRowPermissions(rowPermissions);
        return q;
    }

    public ChartType getChartType() { return chartType; }
    public void setChartType(ChartType chartType) { this.chartType = chartType == null ? ChartType.LINE : chartType; }
    public DimSpec getXDim() { return xDim; }
    public void setXDim(DimSpec xDim) { this.xDim = xDim; }
    public DimSpec getSeriesDim() { return seriesDim; }
    public void setSeriesDim(DimSpec seriesDim) { this.seriesDim = seriesDim; }
    public KpiSpec getKpi() { return kpi; }
    public void setKpi(KpiSpec kpi) { this.kpi = kpi; }
    public List<FilterParam> getParams() { return params; }
    public void setParams(List<FilterParam> params) { this.params = params == null ? new ArrayList<>() : params; }
    public List<RowPermissionFilter> getRowPermissions() { return rowPermissions; }
    public void setRowPermissions(List<RowPermissionFilter> rowPermissions) {
        this.rowPermissions = rowPermissions == null ? new ArrayList<>() : rowPermissions;
    }
}
