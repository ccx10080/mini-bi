package com.miniolap.compute;

import com.miniolap.model.DataTable;
import com.miniolap.model.OlapQuery;
import com.miniolap.model.OlapQuery.DimSpec;
import com.miniolap.model.OlapQuery.KpiSpec;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 移动平均内存算子（ydpj）：
 * 按非时间维度分区并按最细时间维度升序排列，计算长度为 windowSize（默认 3）的滑动窗口均值。
 */
public class MoveAvgOperator implements TableOperator {

    private static final int DEFAULT_WINDOW_SIZE = 3;
    private static final int SCALE = 6;
    private final int windowSize;

    public MoveAvgOperator() {
        this(DEFAULT_WINDOW_SIZE);
    }

    public MoveAvgOperator(int windowSize) {
        if (windowSize <= 0) {
            throw new IllegalArgumentException("windowSize must be positive");
        }
        this.windowSize = windowSize;
    }

    @Override
    public DataTable apply(DataTable table, OlapQuery query) {
        if (table.size() == 0) {
            return table;
        }
        List<KpiSpec> targetKpis = new ArrayList<>();
        for (KpiSpec kpi : query.getKpis()) {
            if (kpi.getComputes().contains("ydpj")) {
                targetKpis.add(kpi);
            }
        }
        if (targetKpis.isEmpty()) {
            return table;
        }

        DimSpec minTimeDim = findFinestTimeDim(query.getAllDims());
        String timeCol = minTimeDim == null ? null : minTimeDim.getEffectiveKeyAlias();

        List<String> nonTimeCols = new ArrayList<>();
        for (DimSpec dim : query.getAllDims()) {
            if (!dim.isTimeDim()) {
                nonTimeCols.add(dim.getEffectiveKeyAlias());
            }
        }

        // 按非时间维度分区
        Map<List<String>, List<Map<String, Object>>> partitions = new HashMap<>();
        for (Map<String, Object> row : table.getRows()) {
            List<String> key = extractKey(row, nonTimeCols);
            partitions.computeIfAbsent(key, k -> new ArrayList<>()).add(row);
        }

        for (List<Map<String, Object>> series : partitions.values()) {
            List<Map<String, Object>> ordered = new ArrayList<>(series);
            if (timeCol != null) {
                ordered.sort(Comparator.comparing(r -> DataTable.toStr(r.get(timeCol))));
            }
            for (KpiSpec kpi : targetKpis) {
                String alias = kpi.getAlias();
                String outCol = alias + "_ydpj";
                for (int i = 0; i < ordered.size(); i++) {
                    int start = Math.max(0, i - windowSize + 1);
                    BigDecimal sum = BigDecimal.ZERO;
                    int count = 0;
                    for (int j = start; j <= i; j++) {
                        BigDecimal v = DataTable.toBigDecimal(ordered.get(j).get(alias));
                        if (v != null) {
                            sum = sum.add(v);
                            count++;
                        }
                    }
                    BigDecimal avg = count == 0 ? null : sum.divide(BigDecimal.valueOf(count), SCALE, RoundingMode.HALF_UP);
                    ordered.get(i).put(outCol, avg);
                }
            }
        }
        return table;
    }

    private List<String> extractKey(Map<String, Object> row, List<String> cols) {
        List<String> key = new ArrayList<>(cols.size());
        for (String col : cols) {
            key.add(DataTable.toStr(row.get(col)));
        }
        return key;
    }

    private DimSpec findFinestTimeDim(List<DimSpec> dims) {
        DimSpec best = null;
        int bestRank = Integer.MAX_VALUE;
        for (DimSpec dim : dims) {
            int rank = timeRank(dim.getType());
            if (rank < bestRank) {
                bestRank = rank;
                best = dim;
            }
        }
        return best;
    }

    private int timeRank(String type) {
        if ("day".equals(type)) return 1;
        if ("month".equals(type)) return 2;
        if ("quarter".equals(type)) return 3;
        if ("year".equals(type)) return 4;
        return Integer.MAX_VALUE;
    }
}
