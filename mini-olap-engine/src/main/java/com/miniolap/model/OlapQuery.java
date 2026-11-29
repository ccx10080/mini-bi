package com.miniolap.model;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 标准化多维查询请求，字段语义与 rsbi-os 的 TableQueryDto / DimDto / KpiDto 一一对应。
 */
public class OlapQuery {

    private List<DimSpec> rows = new ArrayList<>();
    private List<DimSpec> cols = new ArrayList<>();
    private List<KpiSpec> kpis = new ArrayList<>();
    private List<FilterParam> params = new ArrayList<>();
    private List<RowPermissionFilter> rowPermissions = new ArrayList<>();

    public List<DimSpec> getRows() { return rows; }
    public void setRows(List<DimSpec> rows) { this.rows = rows == null ? new ArrayList<>() : rows; }

    public List<DimSpec> getCols() { return cols; }
    public void setCols(List<DimSpec> cols) { this.cols = cols == null ? new ArrayList<>() : cols; }

    public List<KpiSpec> getKpis() { return kpis; }
    public void setKpis(List<KpiSpec> kpis) { this.kpis = kpis == null ? new ArrayList<>() : kpis; }

    public List<FilterParam> getParams() { return params; }
    public void setParams(List<FilterParam> params) { this.params = params == null ? new ArrayList<>() : params; }

    public List<RowPermissionFilter> getRowPermissions() { return rowPermissions; }
    public void setRowPermissions(List<RowPermissionFilter> rowPermissions) {
        this.rowPermissions = rowPermissions == null ? new ArrayList<>() : rowPermissions;
    }

    public List<DimSpec> getAllDims() {
        List<DimSpec> all = new ArrayList<>(cols.size() + rows.size());
        all.addAll(cols);
        all.addAll(rows);
        return all;
    }

    /**
     * 判断衍生计算需求：0=无时间偏移，1=仅上期(sq/zje/hb)，2=仅同期(tq/tb)，3=两者皆需。
     */
    public int getTimeShiftMode() {
        boolean needPrev = false;
        boolean needYoy = false;
        for (KpiSpec kpi : kpis) {
            for (String c : kpi.getComputes()) {
                if ("sq".equals(c) || "zje".equals(c) || "hb".equals(c)) {
                    needPrev = true;
                } else if ("tq".equals(c) || "tb".equals(c)) {
                    needYoy = true;
                }
            }
        }
        if (needPrev && needYoy) return 3;
        if (needPrev) return 1;
        if (needYoy) return 2;
        return 0;
    }

    public static class DimSpec {
        private String id;
        private String type = "frd"; // frd, year, quarter, month, day
        private String tableName;    // 维度所在表
        private String colName;      // 物理列名
        private String alias;        // 结果集别名
        private String dimDesc;      // 展示名称
        private String codeTableName;// 关联维表名（可选）
        private String codeKeyCol;   // 维表 Key 列（可选）
        private String codeNameCol;  // 维表显示名列（可选）
        private String valType = "string"; // string / int / double
        private String dateFormat;   // 如 yyyyMMdd, yyyyMM, yyyy
        private String sortOrder;    // asc / desc
        private boolean subtotal;    // 对应 issum = "y"
        private String subtotalAggre = "sum"; // sum / avg / max / min / count
        private Integer top;         // Top-N 截断
        private String startVal;     // 时间区间起点（day / month）
        private String endVal;       // 时间区间终点（day / month）
        private List<String> vals = new ArrayList<>(); // 离散值过滤

        public String getEffectiveKeyAlias() {
            return (codeKeyCol != null && !codeKeyCol.isEmpty() && codeNameCol != null && !codeNameCol.isEmpty())
                    ? codeKeyCol : alias;
        }

        public String getEffectiveDescAlias() {
            return (codeKeyCol != null && !codeKeyCol.isEmpty() && codeNameCol != null && !codeNameCol.isEmpty())
                    ? codeNameCol : alias;
        }

        public boolean isTimeDim() {
            return "day".equals(type) || "month".equals(type) || "quarter".equals(type) || "year".equals(type);
        }

        public String getId() { return id; }
        public void setId(String id) { this.id = id; }
        public String getType() { return type; }
        public void setType(String type) { this.type = type; }
        public String getTableName() { return tableName; }
        public void setTableName(String tableName) { this.tableName = tableName; }
        public String getColName() { return colName; }
        public void setColName(String colName) { this.colName = colName; }
        public String getAlias() { return alias; }
        public void setAlias(String alias) { this.alias = alias; }
        public String getDimDesc() { return dimDesc; }
        public void setDimDesc(String dimDesc) { this.dimDesc = dimDesc; }
        public String getCodeTableName() { return codeTableName; }
        public void setCodeTableName(String codeTableName) { this.codeTableName = codeTableName; }
        public String getCodeKeyCol() { return codeKeyCol; }
        public void setCodeKeyCol(String codeKeyCol) { this.codeKeyCol = codeKeyCol; }
        public String getCodeNameCol() { return codeNameCol; }
        public void setCodeNameCol(String codeNameCol) { this.codeNameCol = codeNameCol; }
        public String getValType() { return valType; }
        public void setValType(String valType) { this.valType = valType; }
        public String getDateFormat() { return dateFormat; }
        public void setDateFormat(String dateFormat) { this.dateFormat = dateFormat; }
        public String getSortOrder() { return sortOrder; }
        public void setSortOrder(String sortOrder) { this.sortOrder = sortOrder; }
        public boolean isSubtotal() { return subtotal; }
        public void setSubtotal(boolean subtotal) { this.subtotal = subtotal; }
        public String getSubtotalAggre() { return subtotalAggre; }
        public void setSubtotalAggre(String subtotalAggre) { this.subtotalAggre = subtotalAggre; }
        public Integer getTop() { return top; }
        public void setTop(Integer top) { this.top = top; }
        public String getStartVal() { return startVal; }
        public void setStartVal(String startVal) { this.startVal = startVal; }
        public String getEndVal() { return endVal; }
        public void setEndVal(String endVal) { this.endVal = endVal; }
        public List<String> getVals() { return vals; }
        public void setVals(List<String> vals) { this.vals = vals == null ? new ArrayList<>() : vals; }
    }

    public static class KpiSpec {
        private String id;
        private String kpiName;
        private String tableName;
        private String colName;      // 物理列名
        private String aggre = "sum";// sum / avg / max / min / count
        private String alias;        // SQL 别名
        private String formatPattern = "#,##0.00";
        private Integer rate = 1;    // 单位倍率（如 10000 表示万）
        private String unit = "";
        private String sortOrder;    // asc / desc
        private List<String> computes = new ArrayList<>(); // sq, tq, zje, hb, tb, zb, sxpm, jxpm, ydpj
        private KpiFilter filter;    // HAVING 过滤

        public String getDisplayDesc() {
            String prefix = rateLabel(rate) + (unit == null ? "" : unit);
            return prefix.isEmpty() ? kpiName : kpiName + "(" + prefix + ")";
        }

        private static String rateLabel(Integer r) {
            if (r == null || r == 1) return "";
            if (r == 100) return "百";
            if (r == 1000) return "千";
            if (r == 10000) return "万";
            if (r == 1000000) return "百万";
            if (r == 100000000) return "亿";
            return "*" + r;
        }

        public String getId() { return id; }
        public void setId(String id) { this.id = id; }
        public String getKpiName() { return kpiName; }
        public void setKpiName(String kpiName) { this.kpiName = kpiName; }
        public String getTableName() { return tableName; }
        public void setTableName(String tableName) { this.tableName = tableName; }
        public String getColName() { return colName; }
        public void setColName(String colName) { this.colName = colName; }
        public String getAggre() { return aggre; }
        public void setAggre(String aggre) { this.aggre = aggre; }
        public String getAlias() { return alias; }
        public void setAlias(String alias) { this.alias = alias; }
        public String getFormatPattern() { return formatPattern; }
        public void setFormatPattern(String formatPattern) { this.formatPattern = formatPattern; }
        public Integer getRate() { return rate; }
        public void setRate(Integer rate) { this.rate = rate; }
        public String getUnit() { return unit; }
        public void setUnit(String unit) { this.unit = unit; }
        public String getSortOrder() { return sortOrder; }
        public void setSortOrder(String sortOrder) { this.sortOrder = sortOrder; }
        public List<String> getComputes() { return computes; }
        public void setComputes(List<String> computes) { this.computes = computes == null ? new ArrayList<>() : computes; }
        public KpiFilter getFilter() { return filter; }
        public void setFilter(KpiFilter filter) { this.filter = filter; }
    }

    public static class KpiFilter {
        private final String operator; // >, >=, <, <=, =, between
        private final double val1;
        private final Double val2;

        public KpiFilter(String operator, double val1, Double val2) {
            this.operator = operator;
            this.val1 = val1;
            this.val2 = val2;
        }

        public String getOperator() { return operator; }
        public double getVal1() { return val1; }
        public Double getVal2() { return val2; }
    }

    public static class FilterParam {
        private final String tableName;
        private final String colName;
        private final String alias;
        private final String type;       // frd / day / month / quarter / year
        private final String valType;    // string / int / double
        private final String dateFormat;
        private final String startVal;
        private final String endVal;
        private final List<String> vals;

        public FilterParam(String tableName, String colName, String alias, String type,
                           String valType, String dateFormat, String startVal, String endVal, List<String> vals) {
            this.tableName = tableName;
            this.colName = colName;
            this.alias = alias;
            this.type = type;
            this.valType = valType;
            this.dateFormat = dateFormat;
            this.startVal = startVal;
            this.endVal = endVal;
            this.vals = vals == null ? Collections.emptyList() : Collections.unmodifiableList(new ArrayList<>(vals));
        }

        public String getTableName() { return tableName; }
        public String getColName() { return colName; }
        public String getAlias() { return alias; }
        public String getType() { return type; }
        public String getValType() { return valType; }
        public String getDateFormat() { return dateFormat; }
        public String getStartVal() { return startVal; }
        public String getEndVal() { return endVal; }
        public List<String> getVals() { return vals; }
    }

    public static class RowPermissionFilter {
        private final String tableName;
        private final String colName;
        private final List<Object> allowedValues;

        public RowPermissionFilter(String tableName, String colName, List<Object> allowedValues) {
            this.tableName = tableName;
            this.colName = colName;
            this.allowedValues = allowedValues == null ? Collections.emptyList() : Collections.unmodifiableList(new ArrayList<>(allowedValues));
        }

        public String getTableName() { return tableName; }
        public String getColName() { return colName; }
        public List<Object> getAllowedValues() { return allowedValues; }
    }
}
