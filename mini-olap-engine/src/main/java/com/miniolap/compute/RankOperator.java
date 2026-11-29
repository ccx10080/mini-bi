package com.miniolap.compute;

import com.miniolap.model.DataTable;
import com.miniolap.model.OlapQuery;
import com.miniolap.model.OlapQuery.DimSpec;
import com.miniolap.model.OlapQuery.KpiSpec;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 组内排名内存算子（sxpm 升序排名 / jxpm 降序排名）：
 * 按列维度分区，对分区内行按指标值排序并写入标准竞争排名（如 1, 2, 2, 4），不改变原表行顺序。
 */
public class RankOperator implements TableOperator {

    @Override
    public DataTable apply(DataTable table, OlapQuery query) {
        if (table.size() == 0) {
            return table;
        }
        List<String> groupCols = new ArrayList<>();
        for (DimSpec colDim : query.getCols()) {
            groupCols.add(colDim.getEffectiveKeyAlias());
        }

        for (KpiSpec kpi : query.getKpis()) {
            boolean asc = kpi.getComputes().contains("sxpm");
            boolean desc = kpi.getComputes().contains("jxpm");
            if (!asc && !desc) {
                continue;
            }
            String alias = kpi.getAlias();
            String rankCol = alias + "_order";

            // 按列维度分区
            Map<List<String>, List<Map<String, Object>>> partitions = new HashMap<>();
            for (Map<String, Object> row : table.getRows()) {
                List<String> key = extractKey(row, groupCols);
                partitions.computeIfAbsent(key, k -> new ArrayList<>()).add(row);
            }

            // 对每个分区独立排序并赋名次（null 值排最后且不赋名次）
            for (List<Map<String, Object>> group : partitions.values()) {
                List<Map<String, Object>> sorted = new ArrayList<>(group);
                sorted.sort((r1, r2) -> compareValues(
                        DataTable.toBigDecimal(r1.get(alias)),
                        DataTable.toBigDecimal(r2.get(alias)),
                        asc));

                BigDecimal prevVal = null;
                int currentRank = 0;
                for (int i = 0; i < sorted.size(); i++) {
                    Map<String, Object> row = sorted.get(i);
                    BigDecimal val = DataTable.toBigDecimal(row.get(alias));
                    if (val == null) {
                        row.put(rankCol, null);
                        continue;
                    }
                    if (prevVal == null || val.compareTo(prevVal) != 0) {
                        currentRank = i + 1;
                        prevVal = val;
                    }
                    row.put(rankCol, BigDecimal.valueOf(currentRank));
                }
            }
        }
        return table;
    }

    private int compareValues(BigDecimal v1, BigDecimal v2, boolean asc) {
        if (v1 == null && v2 == null) return 0;
        if (v1 == null) return 1;  // null 始终置后
        if (v2 == null) return -1;
        return asc ? v1.compareTo(v2) : v2.compareTo(v1);
    }

    private List<String> extractKey(Map<String, Object> row, List<String> groupCols) {
        List<String> key = new ArrayList<>(groupCols.size());
        for (String col : groupCols) {
            key.add(DataTable.toStr(row.get(col)));
        }
        return key;
    }
}
