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
 * 占比内存算子：
 * 1. zb（占总计%）：按列维度分组汇总指标总和，计算每行占所属列组总和的比例；
 * 2. fzzb（占父级%）：按「列维度 + 父级行维度（rows[0..N-2]）」分组汇总，计算每行占其直接父级分组的比例
 *    （当仅有 1 个或 0 个行维度时，自动退化为占总计%）。
 */
public class ShareOperator implements TableOperator {

    private static final int RATIO_SCALE = 6;

    @Override
    public DataTable apply(DataTable table, OlapQuery query) {
        if (table.size() == 0) {
            return table;
        }
        List<KpiSpec> totalShareKpis = new ArrayList<>();
        List<KpiSpec> parentShareKpis = new ArrayList<>();
        for (KpiSpec kpi : query.getKpis()) {
            if (kpi.getComputes().contains("zb")) {
                totalShareKpis.add(kpi);
            }
            if (kpi.getComputes().contains("fzzb")) {
                parentShareKpis.add(kpi);
            }
        }
        if (totalShareKpis.isEmpty() && parentShareKpis.isEmpty()) {
            return table;
        }

        List<String> colGroupCols = new ArrayList<>();
        for (DimSpec colDim : query.getCols()) {
            colGroupCols.add(colDim.getEffectiveKeyAlias());
        }

        if (!totalShareKpis.isEmpty()) {
            computeShare(table, totalShareKpis, colGroupCols, "_zb");
        }

        if (!parentShareKpis.isEmpty()) {
            List<String> parentGroupCols = new ArrayList<>(colGroupCols);
            List<DimSpec> rowDims = query.getRows();
            // 取前 N-1 个行维度作为父级分组键
            for (int i = 0; i < rowDims.size() - 1; i++) {
                parentGroupCols.add(rowDims.get(i).getEffectiveKeyAlias());
            }
            computeShare(table, parentShareKpis, parentGroupCols, "_fzzb");
        }
        return table;
    }

    private void computeShare(DataTable table, List<KpiSpec> targetKpis,
                              List<String> groupCols, String suffix) {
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

        for (Map<String, Object> row : table.getRows()) {
            List<String> key = extractKey(row, groupCols);
            Map<String, BigDecimal> sums = groupSums.get(key);
            for (KpiSpec kpi : targetKpis) {
                String alias = kpi.getAlias();
                BigDecimal val = DataTable.toBigDecimal(row.get(alias));
                BigDecimal total = sums == null ? null : sums.get(alias);
                if (val == null || total == null || total.signum() == 0) {
                    row.put(alias + suffix, null);
                } else {
                    row.put(alias + suffix, val.divide(total, RATIO_SCALE, RoundingMode.HALF_UP));
                }
            }
        }
    }

    private List<String> extractKey(Map<String, Object> row, List<String> groupCols) {
        List<String> key = new ArrayList<>(groupCols.size());
        for (String col : groupCols) {
            key.add(DataTable.toStr(row.get(col)));
        }
        return key;
    }
}
