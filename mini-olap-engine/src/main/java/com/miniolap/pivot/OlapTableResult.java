package com.miniolap.pivot;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/**
 * 兼容 rsbi-vue ReportTable.vue 渲染契约的多维交叉表结果对象（olapJson）。
 */
public class OlapTableResult {

    private final int rowLevel;
    private final int colLevel;
    private final List<List<HeaderCell>> header;
    private final List<List<DataCell>> datas;

    public OlapTableResult(int rowLevel, int colLevel, List<List<HeaderCell>> header, List<List<DataCell>> datas) {
        this.rowLevel = rowLevel;
        this.colLevel = colLevel;
        this.header = header;
        this.datas = datas;
    }

    public int getRowLevel() { return rowLevel; }
    public int getColLevel() { return colLevel; }
    public List<List<HeaderCell>> getHeader() { return header; }
    public List<List<DataCell>> getDatas() { return datas; }

    public static class HeaderCell {
        private final String desc;
        private final String value;
        private final int colSpan;
        private final int rowSpan;
        private final int level;
        private final String nodeId;
        private final String nodeType;
        private final String col;       // 指标列别名（仅最后一行指标表头有值）
        private final boolean isCross;  // 兼容 ReportTable.vue

        public HeaderCell(String desc, String value, int colSpan, int rowSpan, int level,
                          String nodeId, String nodeType, String col, boolean isCross) {
            this.desc = desc;
            this.value = value;
            this.colSpan = colSpan;
            this.rowSpan = rowSpan;
            this.level = level;
            this.nodeId = nodeId;
            this.nodeType = nodeType;
            this.col = col;
            this.isCross = isCross;
        }

        public String getDesc() { return desc; }
        public String getValue() { return value; }
        public int getColSpan() { return colSpan; }
        public int getRowSpan() { return rowSpan; }
        public int getLevel() { return level; }
        public String getNodeId() { return nodeId; }
        public String getNodeType() { return nodeType; }
        public String getCol() { return col; }
        public boolean getIsCross() { return isCross; }
    }

    public static class DataCell {
        private final boolean isRow;    // true=行维度表头单元格，false=指标数据单元格
        private final String value;
        private final BigDecimal rawValue;
        private final int rowSpan;
        private final int colSpan;
        private final int level;
        private final String nodeId;
        private final String nodeType;
        private final String colRef;    // 指标 ID（仅数据单元格有效）
        private final Map<String, String> pms; // 维度切片参数，供点击单元格穿透查明细

        public static DataCell rowHeader(String value, int rowSpan, int colSpan, int level,
                                         String nodeId, String nodeType) {
            return new DataCell(true, value, null, rowSpan, colSpan, level, nodeId, nodeType, null, null);
        }

        public static DataCell kpiValue(String formattedValue, BigDecimal rawValue, String colRef,
                                        Map<String, String> pms) {
            return new DataCell(false, formattedValue, rawValue, 1, 1, -1, null, null, colRef, pms);
        }

        private DataCell(boolean isRow, String value, BigDecimal rawValue, int rowSpan, int colSpan,
                         int level, String nodeId, String nodeType, String colRef, Map<String, String> pms) {
            this.isRow = isRow;
            this.value = value;
            this.rawValue = rawValue;
            this.rowSpan = rowSpan;
            this.colSpan = colSpan;
            this.level = level;
            this.nodeId = nodeId;
            this.nodeType = nodeType;
            this.colRef = colRef;
            this.pms = pms;
        }

        public boolean getIsRow() { return isRow; }
        public String getValue() { return value; }
        public BigDecimal getRawValue() { return rawValue; }
        public int getRowSpan() { return rowSpan; }
        public int getColSpan() { return colSpan; }
        public int getLevel() { return level; }
        public String getNodeId() { return nodeId; }
        public String getNodeType() { return nodeType; }
        public String getColRef() { return colRef; }
        public Map<String, String> getPms() { return pms; }
    }
}
