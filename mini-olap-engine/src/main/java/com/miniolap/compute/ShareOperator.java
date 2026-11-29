package com.miniolap.compute;

import com.miniolap.model.DataTable;
import com.miniolap.model.OlapQuery;
import com.miniolap.model.OlapQuery.DimSpec;
import com.miniolap.model.OlapQuery.KpiSpec;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 占比内存算子（zb）：按列维度分组汇总指标总和，计算每行占所属列组总和的比例。
 * 当没有列维度时，按全表总和计算占比。
 */
public class ShareOperator implements TableOperator {

    private static final int RATIO_SCALE = 6;

    @Override
    public DataTable apply(DataTable table, OlapQuery query) {
        if (table.size() == 0) {
            return table;
        }
        List<KpiSpec> targetKpis = new ArrayList<>();
        for (KpiSpec kpi : query.getKpis()) {
            if (kpi.getComputes().contains("zb")) {
                targetKpis.add(kpi);
            }
        }
        if (targetKpis.isEmpty()) {
            return table;
        }

        List<String> groupCols = new ArrayList<>();
        for (DimSpec colDim : query.getCols()) {
            groupCols.add(colDim.getEffectiveKeyAlias());
        }

        // 第一趟：按列维度分组累加各指标总和
        Map<List<String>, Map<String, BigDecimal>> groupSums = new HashMap<>();
        for (Map<String, Object> row : table.getRows()) {
            List<String> key = extractKey(row, groupCols);
            Map<String, BigDecimal> sums = groupSums.computeIfAbsent(key, k -> new HashMap<>());
            for (KpiSpec kpi : targetKpis) {
                BigDecimal val = DataTable.toBigDecimal(row.get(kpi.getAlias()));
                if (val != null) {
                    sums.merge(kpi.getAlias(), val, BigDecimal::add);
                }
            }
        }

        // 第二趟：写入每行占比 val / groupSum
        for (Map<String, Object> row : table.getRows()) {
            List<String> key = extractKey(row, groupCols);
            Map<String, BigDecimal> sums = groupSums.get(key);
            for (KpiSpec kpi : targetKpis) {
                String alias = kpi.getAlias();
                BigDecimal val = DataTable.toBigDecimal(row.get(alias));
                BigDecimal total = sums == null ? null : sums.get(alias);
                if (val == null || total == null || total.signum() == 0) {
                    row.put(alias + "_zb", null);
                } else {
                    row.put(alias + "_zb", val.divide(total, RATIO_SCALE, RoundingMode.HALF_UP));
                }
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
