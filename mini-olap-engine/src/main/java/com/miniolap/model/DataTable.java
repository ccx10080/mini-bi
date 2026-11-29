package com.miniolap.model;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 轻量级内存二维表，作为 JDBC 查询结果与内存算子管线之间的统一数据载体。
 */
public class DataTable {

    private final List<Map<String, Object>> rows;

    public DataTable() {
        this.rows = new ArrayList<>();
    }

    public DataTable(List<Map<String, Object>> rows) {
        this.rows = new ArrayList<>();
        if (rows != null) {
            for (Map<String, Object> r : rows) {
                this.rows.add(new LinkedHashMap<>(r));
            }
        }
    }

    public void addRow(Map<String, Object> row) {
        this.rows.add(new LinkedHashMap<>(row));
    }

    public List<Map<String, Object>> getRows() {
        return rows;
    }

    public int size() {
        return rows.size();
    }

    public static BigDecimal toBigDecimal(Object val) {
        if (val == null) return null;
        if (val instanceof BigDecimal) return (BigDecimal) val;
        if (val instanceof Number) return BigDecimal.valueOf(((Number) val).doubleValue());
        String s = val.toString().trim();
        return s.isEmpty() ? null : new BigDecimal(s);
    }

    public static String toStr(Object val) {
        return val == null ? "" : val.toString();
    }
}
