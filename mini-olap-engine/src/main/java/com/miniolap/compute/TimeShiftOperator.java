package com.miniolap.compute;

import com.miniolap.model.DataTable;
import com.miniolap.model.OlapQuery;
import com.miniolap.model.OlapQuery.DimSpec;
import com.miniolap.model.OlapQuery.KpiSpec;
import com.miniolap.plan.TimeWindowExpander;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 时间偏移内存算子（O(N) 哈希索引实现）：
 * 统一计算上期(sq)、同期(tq)、增减额(zje)、环比(hb)、同比(tb)。
 */
public class TimeShiftOperator implements TableOperator {

    private static final int RATIO_SCALE = 6;

    @Override
    public DataTable apply(DataTable table, OlapQuery query) {
        if (table.size() == 0 || query.getTimeShiftMode() == 0) {
            return table;
        }

        DimSpec minTimeDim = findFinestTimeDim(query.getAllDims());
        if (minTimeDim == null) {
            return table;
        }

        // 所有非时间维度构成联合分组键
        List<String> keyColAliases = new ArrayList<>();
        for (DimSpec dim : query.getAllDims()) {
            if (!dim.isTimeDim()) {
                keyColAliases.add(dim.getEffectiveKeyAlias());
            }
        }
        String timeColAlias = minTimeDim.getEffectiveKeyAlias();

        // 第一趟：O(N) 构建哈希索引 (nonTimeKey -> (timeVal -> rowKpiValues))
        Map<List<String>, Map<String, Map<String, BigDecimal>>> index = new HashMap<>();
        for (Map<String, Object> row : table.getRows()) {
            List<String> groupKey = extractKey(row, keyColAliases);
            String timeVal = DataTable.toStr(row.get(timeColAlias));

            Map<String, BigDecimal> kpiVals = new HashMap<>();
            for (KpiSpec kpi : query.getKpis()) {
                kpiVals.put(kpi.getAlias(), DataTable.toBigDecimal(row.get(kpi.getAlias())));
            }
            index.computeIfAbsent(groupKey, k -> new HashMap<>()).put(timeVal, kpiVals);
        }

        // 第二趟：O(1) 查找上期/同期值并写回衍生列
        for (Map<String, Object> row : table.getRows()) {
            List<String> groupKey = extractKey(row, keyColAliases);
            String timeVal = DataTable.toStr(row.get(timeColAlias));
            Map<String, Map<String, BigDecimal>> series = index.get(groupKey);

            String prevTime = null;
            String yoyTime = null;

            for (KpiSpec kpi : query.getKpis()) {
                if (kpi.getComputes().isEmpty()) {
                    continue;
                }
                String alias = kpi.getAlias();
                BigDecimal cur = DataTable.toBigDecimal(row.get(alias));

                for (String compute : kpi.getComputes()) {
                    if ("sq".equals(compute) || "zje".equals(compute) || "hb".equals(compute)) {
                        if (prevTime == null) {
                            prevTime = TimeWindowExpander.shift(timeVal, minTimeDim.getType(), minTimeDim.getDateFormat(), "sq");
                        }
                        BigDecimal sq = lookup(series, prevTime, alias);
                        if ("sq".equals(compute)) {
                            row.put(alias + "_sq", sq);
                        } else if ("zje".equals(compute)) {
                            row.put(alias + "_zje", (cur != null && sq != null) ? cur.subtract(sq) : null);
                        } else {
                            row.put(alias + "_hb", calcGrowthRate(cur, sq));
                        }
                    } else if ("tq".equals(compute) || "tb".equals(compute)) {
                        if (yoyTime == null) {
                            yoyTime = TimeWindowExpander.shift(timeVal, minTimeDim.getType(), minTimeDim.getDateFormat(), "tq");
                        }
                        BigDecimal tq = lookup(series, yoyTime, alias);
                        if ("tq".equals(compute)) {
                            row.put(alias + "_tq", tq);
                        } else {
                            row.put(alias + "_tb", calcGrowthRate(cur, tq));
                        }
                    }
                }
            }
        }
        return table;
    }

    private BigDecimal calcGrowthRate(BigDecimal cur, BigDecimal base) {
        if (cur == null || base == null || base.signum() == 0) {
            return null;
        }
        return cur.subtract(base).divide(base.abs(), RATIO_SCALE, RoundingMode.HALF_UP);
    }

    private BigDecimal lookup(Map<String, Map<String, BigDecimal>> series, String timeKey, String kpiAlias) {
        if (series == null) return null;
        Map<String, BigDecimal> vals = series.get(timeKey);
        return vals == null ? null : vals.get(kpiAlias);
    }

    private List<String> extractKey(Map<String, Object> row, List<String> keyColAliases) {
        List<String> key = new ArrayList<>(keyColAliases.size());
        for (String col : keyColAliases) {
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
