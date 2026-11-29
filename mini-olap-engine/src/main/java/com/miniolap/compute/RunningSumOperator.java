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
 * 累计求和内存算子（ljqh，对应 Power BI 视觉计算 RUNNINGSUM）：
 * 按列维度分组，沿当前行展示顺序逐行累加每个指标的累计值，写入 alias + "_ljqh"。
 */
public class RunningSumOperator implements TableOperator {

    @Override
    public DataTable apply(DataTable table, OlapQuery query) {
        if (table.size() == 0) {
            return table;
        }
        List<KpiSpec> targetKpis = new ArrayList<>();
        for (KpiSpec kpi : query.getKpis()) {
            if (kpi.getComputes().contains("ljqh")) {
                targetKpis.add(kpi);
            }
        }
        if (targetKpis.isEmpty()) {
            return table;
        }

        List<String> colGroupCols = new ArrayList<>();
        for (DimSpec colDim : query.getCols()) {
            colGroupCols.add(colDim.getEffectiveKeyAlias());
        }

        Map<List<String>, Map<String, BigDecimal>> running = new HashMap<>();
        for (Map<String, Object> row : table.getRows()) {
            List<String> key = extractKey(row, colGroupCols);
            Map<String, BigDecimal> accMap = running.computeIfAbsent(key, k -> new HashMap<>());
            for (KpiSpec kpi : targetKpis) {
                String alias = kpi.getAlias();
                BigDecimal val = DataTable.toBigDecimal(row.get(alias));
                BigDecimal prev = accMap.getOrDefault(alias, BigDecimal.ZERO);
                BigDecimal next = val == null ? prev : prev.add(val);
                accMap.put(alias, next);
                row.put(alias + "_ljqh", next);
            }
        }
        return table;
    }

    private List<String> extractKey(Map<String, Object> row, List<String> groupCols) {
        List<String> key = new ArrayList<>(groupCols.size());
        for (String col : groupCols) {
            key.add(DataTable.toStr(row.get(col)));
        }
        return key;
    }
}
