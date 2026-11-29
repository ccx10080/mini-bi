package com.miniolap.pivot;

import com.miniolap.model.DataTable;
import com.miniolap.model.OlapQuery;
import com.miniolap.model.OlapQuery.DimSpec;
import com.miniolap.model.OlapQuery.KpiSpec;
import com.miniolap.pivot.OlapTableResult.DataCell;
import com.miniolap.pivot.OlapTableResult.HeaderCell;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 交叉表双树透视引擎：
 * 1. 按行维度/列维度递归建树，自动注入小计/合计(none)节点与衍生指标叶子；
 * 2. 后序 DFS 计算每个节点的跨度(span)；
 * 3. BFS 展开列头 header[][]，DFS 展开行头 + 坐标索引 O(1) 填充数据区 datas[][]。
 */
public class PivotTreeBuilder {

    public OlapTableResult build(DataTable table, OlapQuery query) {
        List<DimSpec> rowDims = query.getRows();
        List<DimSpec> colDims = query.getCols();
        List<KpiSpec> kpis = query.getKpis();

        // 1. 构建行树与列树
        PivotNode rowRoot = PivotNode.root();
        if (rowDims.isEmpty()) {
            rowRoot.addChild(new PivotNode("sum_row", "none", null, null, "合计",
                    0, "sum", null, null, null, false, rowRoot));
        } else {
            buildDimSubtree(rowRoot, table.getRows(), rowDims, 0);
        }

        PivotNode colRoot = PivotNode.root();
        if (colDims.isEmpty()) {
            attachKpiLeaves(colRoot, kpis, 0);
        } else {
            buildDimSubtree(colRoot, table.getRows(), colDims, 0);
            attachKpisToColLeaves(colRoot, kpis, colDims.size());
        }

        // 2. 后序 DFS 计算 span
        computeSpans(rowRoot);
        computeSpans(colRoot);

        int rowLevel = Math.max(1, rowDims.size());
        int colLevel = colDims.size() + 1; // 维表头层数 + 1 层指标表头

        // 3. BFS 展开列头 header[][]
        List<List<HeaderCell>> header = buildColHeaderMatrix(colRoot, colLevel);

        // 4. 收集行叶节点与列叶节点，并构建精确坐标索引
        List<PivotNode> rowLeaves = new ArrayList<>();
        collectLeaves(rowRoot, rowLeaves);
        List<PivotNode> colLeaves = new ArrayList<>();
        collectLeaves(colRoot, colLeaves);

        Map<Map<String, String>, List<Map<String, Object>>> exactIndex = buildExactIndex(table.getRows(), query);

        // 5. 生成 datas[][]（行表头 + 指标数据单元格）
        List<List<DataCell>> datas = new ArrayList<>(rowLeaves.size());
        Set<PivotNode> emittedRowHeaders = new HashSet<>();

        for (PivotNode rowLeaf : rowLeaves) {
            List<DataCell> line = new ArrayList<>();
            List<PivotNode> rowPath = rowLeaf.collectAncestorsIncludingSelf();

            // 仅在行祖先节点首次出现时输出带 rowSpan 的行表头单元格
            for (PivotNode node : rowPath) {
                if (emittedRowHeaders.add(node)) {
                    int colSpan = node.isSubtotal() ? (rowLevel - node.getLevel()) : 1;
                    line.add(DataCell.rowHeader(
                            node.getDesc(), node.getSpan(), colSpan,
                            node.getLevel(), node.getNodeId(), node.getNodeType()));
                }
            }

            Map<String, String> rowPreds = rowLeaf.collectDimPredicates();
            boolean rowHasSubtotal = hasSubtotalInPath(rowPath);

            // 填充该行对应的全部列指标单元格
            for (PivotNode colLeaf : colLeaves) {
                Map<String, String> colPreds = colLeaf.collectDimPredicates();
                Map<String, String> combinedPreds = new LinkedHashMap<>(rowPreds);
                combinedPreds.putAll(colPreds);

                boolean isAggregatedSubtotal = rowHasSubtotal || hasSubtotalInPath(colLeaf.collectAncestorsIncludingSelf());
                BigDecimal rawVal = evaluateCell(table.getRows(), exactIndex, combinedPreds, colLeaf, isAggregatedSubtotal);
                String formatted = formatValue(rawVal, colLeaf);
                line.add(DataCell.kpiValue(formatted, rawVal, colLeaf.getKpiId(), combinedPreds));
            }
            datas.add(line);
        }

        return new OlapTableResult(rowLevel, colLevel, header, datas);
    }

    private void buildDimSubtree(PivotNode parent, List<Map<String, Object>> sliceRows,
                                 List<DimSpec> dims, int depth) {
        if (depth >= dims.size()) {
            return;
        }
        DimSpec dim = dims.get(depth);
        String keyAlias = dim.getEffectiveKeyAlias();
        String descAlias = dim.getEffectiveDescAlias();

        // 保持原始查询顺序分组
        Map<String, List<Map<String, Object>>> grouped = new LinkedHashMap<>();
        Map<String, String> keyToDesc = new HashMap<>();
        for (Map<String, Object> row : sliceRows) {
            String keyVal = DataTable.toStr(row.get(keyAlias));
            String descVal = DataTable.toStr(row.get(descAlias));
            grouped.computeIfAbsent(keyVal, k -> new ArrayList<>()).add(row);
            keyToDesc.putIfAbsent(keyVal, descVal.isEmpty() ? keyVal : descVal);
        }

        int count = 0;
        for (Map.Entry<String, List<Map<String, Object>>> entry : grouped.entrySet()) {
            if (dim.getTop() != null && dim.getTop() > 0 && count >= dim.getTop()) {
                break;
            }
            PivotNode child = new PivotNode(
                    dim.getId(), "frd", keyAlias, entry.getKey(), keyToDesc.get(entry.getKey()),
                    depth, null, null, null, null, false, parent);
            parent.addChild(child);
            buildDimSubtree(child, entry.getValue(), dims, depth + 1);
            count++;
        }

        // 若该维度启用小计/合计(issum = "y")，追加 none 节点且不再展开子维度
        if (dim.isSubtotal()) {
            PivotNode sumNode = new PivotNode(
                    "sum_" + dim.getId(), "none", null, null, subtotalLabel(dim.getSubtotalAggre(), depth),
                    depth, dim.getSubtotalAggre(), null, null, null, false, parent);
            parent.addChild(sumNode);
        }
    }

    private void attachKpisToColLeaves(PivotNode node, List<KpiSpec> kpis, int kpiLevel) {
        if (node.isLeaf()) {
            attachKpiLeaves(node, kpis, kpiLevel);
            return;
        }
        for (PivotNode child : node.getChildren()) {
            attachKpisToColLeaves(child, kpis, kpiLevel);
        }
    }

    private void attachKpiLeaves(PivotNode parent, List<KpiSpec> kpis, int kpiLevel) {
        if (kpis.isEmpty()) {
            parent.addChild(new PivotNode("0", "kpiOther", "kpi_value", null, "值",
                    kpiLevel, "sum", "0", "#,##0.00", 1, false, parent));
            return;
        }
        for (KpiSpec kpi : kpis) {
            parent.addChild(new PivotNode(
                    kpi.getId(), "kpiOther", kpi.getAlias(), null, kpi.getDisplayDesc(),
                    kpiLevel, kpi.getAggre(), kpi.getId(), kpi.getFormatPattern(), kpi.getRate(),
                    false, parent));
            for (String compute : kpi.getComputes()) {
                parent.addChild(createDerivedKpiNode(kpi, compute, kpiLevel, parent));
            }
        }
    }

    private PivotNode createDerivedKpiNode(KpiSpec kpi, String compute, int kpiLevel, PivotNode parent) {
        String nodeId = "ext_" + kpi.getId() + "_" + compute;
        String colAlias;
        String desc;
        String fmt = kpi.getFormatPattern();
        String aggre = kpi.getAggre();
        boolean isRatio = false;

        switch (compute) {
            case "sq":   colAlias = kpi.getAlias() + "_sq";    desc = "上期值"; break;
            case "tq":   colAlias = kpi.getAlias() + "_tq";    desc = "同期值"; break;
            case "zje":  colAlias = kpi.getAlias() + "_zje";   desc = "增减额"; break;
            case "hb":   colAlias = kpi.getAlias() + "_hb";    desc = "环比";   fmt = "0.00%"; aggre = "avg"; isRatio = true; break;
            case "tb":   colAlias = kpi.getAlias() + "_tb";    desc = "同比";   fmt = "0.00%"; aggre = "avg"; isRatio = true; break;
            case "zb":   colAlias = kpi.getAlias() + "_zb";    desc = "占总计%"; fmt = "0.00%"; aggre = "sum"; isRatio = true; break;
            case "fzzb": colAlias = kpi.getAlias() + "_fzzb";  desc = "占父级%"; fmt = "0.00%"; aggre = "fzzb_sub"; isRatio = true; break;
            case "ljqh": colAlias = kpi.getAlias() + "_ljqh";  desc = "累计求和"; aggre = "last"; break;
            case "sxpm": colAlias = kpi.getAlias() + "_order"; desc = "升序排名"; fmt = "#,##0"; aggre = "none"; isRatio = true; break;
            case "jxpm": colAlias = kpi.getAlias() + "_order"; desc = "排名"; fmt = "#,##0"; aggre = "none"; isRatio = true; break;
            case "ydpj": colAlias = kpi.getAlias() + "_ydpj";  desc = "移动平均"; break;
            default:     colAlias = kpi.getAlias() + "_" + compute; desc = compute;
        }
        return new PivotNode(nodeId, "kpiOther", colAlias, null, desc,
                kpiLevel, aggre, kpi.getId(), fmt, isRatio ? 1 : kpi.getRate(), isRatio, parent);
    }

    private int computeSpans(PivotNode node) {
        if (node.isLeaf()) {
            node.setSpan(1);
            return 1;
        }
        int total = 0;
        for (PivotNode child : node.getChildren()) {
            total += computeSpans(child);
        }
        node.setSpan(total);
        return total;
    }

    private List<List<HeaderCell>> buildColHeaderMatrix(PivotNode colRoot, int colLevel) {
        List<List<HeaderCell>> header = new ArrayList<>(colLevel);
        for (int i = 0; i < colLevel; i++) {
            header.add(new ArrayList<>());
        }
        fillColHeader(colRoot, header, colLevel);
        return header;
    }

    private void fillColHeader(PivotNode node, List<List<HeaderCell>> header, int colLevel) {
        for (PivotNode child : node.getChildren()) {
            int lvl = child.getLevel();
            int rowSpan = 1;
            // 列小计(none)节点若提前终止，纵向跨越剩余维度层直至指标行上方
            if (child.isSubtotal()) {
                rowSpan = Math.max(1, (colLevel - 1) - lvl);
            }
            String colAlias = "kpiOther".equals(child.getNodeType()) ? child.getKeyAlias() : null;
            header.get(lvl).add(new HeaderCell(
                    child.getDesc(), child.getKeyValue() != null ? child.getKeyValue() : child.getDesc(),
                    child.getSpan(), rowSpan, lvl,
                    child.getNodeId(), child.getNodeType(), colAlias, false));
            fillColHeader(child, header, colLevel);
        }
    }

    private void collectLeaves(PivotNode node, List<PivotNode> out) {
        if (node.isLeaf()) {
            if (node.getLevel() >= 0) {
                out.add(node);
            }
            return;
        }
        for (PivotNode child : node.getChildren()) {
            collectLeaves(child, out);
        }
    }

    private Map<Map<String, String>, List<Map<String, Object>>> buildExactIndex(
            List<Map<String, Object>> rows, OlapQuery query) {
        List<DimSpec> allDims = query.getAllDims();
        Map<Map<String, String>, List<Map<String, Object>>> index = new HashMap<>();
        for (Map<String, Object> row : rows) {
            Map<String, String> key = new LinkedHashMap<>();
            for (DimSpec dim : allDims) {
                key.put(dim.getEffectiveKeyAlias(), DataTable.toStr(row.get(dim.getEffectiveKeyAlias())));
            }
            index.computeIfAbsent(key, k -> new ArrayList<>()).add(row);
        }
        return index;
    }

    private BigDecimal evaluateCell(List<Map<String, Object>> allRows,
                                    Map<Map<String, String>, List<Map<String, Object>>> exactIndex,
                                    Map<String, String> predicates,
                                    PivotNode colLeaf,
                                    boolean isSubtotal) {
        List<Map<String, Object>> matched;
        if (!isSubtotal) {
            matched = exactIndex.getOrDefault(predicates, Collections.emptyList());
        } else {
            matched = new ArrayList<>();
            for (Map<String, Object> row : allRows) {
                if (matchesPredicates(row, predicates)) {
                    matched.add(row);
                }
            }
        }
        if (matched.isEmpty()) {
            return null;
        }
        String kpiCol = colLeaf.getKeyAlias();
        if (isSubtotal) {
            if ("none".equalsIgnoreCase(colLeaf.getAggre())) {
                return null;
            }
            if ("fzzb_sub".equalsIgnoreCase(colLeaf.getAggre())) {
                return BigDecimal.ONE;
            }
        }
        if (matched.size() == 1) {
            return DataTable.toBigDecimal(matched.get(0).get(kpiCol));
        }
        return aggregate(matched, kpiCol, colLeaf.getAggre());
    }

    private boolean matchesPredicates(Map<String, Object> row, Map<String, String> predicates) {
        for (Map.Entry<String, String> e : predicates.entrySet()) {
            if (!e.getValue().equals(DataTable.toStr(row.get(e.getKey())))) {
                return false;
            }
        }
        return true;
    }

    private BigDecimal aggregate(List<Map<String, Object>> rows, String col, String aggre) {
        String op = aggre == null ? "sum" : aggre.toLowerCase();
        List<BigDecimal> vals = new ArrayList<>();
        for (Map<String, Object> r : rows) {
            BigDecimal v = DataTable.toBigDecimal(r.get(col));
            if (v != null) vals.add(v);
        }
        if (vals.isEmpty()) return null;

        if ("last".equals(op)) {
            return vals.get(vals.size() - 1);
        }
        if ("count".equals(op)) {
            return BigDecimal.valueOf(vals.size());
        }
        if ("max".equals(op)) {
            return vals.stream().max(BigDecimal::compareTo).orElse(null);
        }
        if ("min".equals(op)) {
            return vals.stream().min(BigDecimal::compareTo).orElse(null);
        }
        BigDecimal sum = BigDecimal.ZERO;
        for (BigDecimal v : vals) {
            sum = sum.add(v);
        }
        if ("avg".equals(op)) {
            return sum.divide(BigDecimal.valueOf(vals.size()), 6, RoundingMode.HALF_UP);
        }
        return sum;
    }

    private boolean hasSubtotalInPath(List<PivotNode> path) {
        for (PivotNode n : path) {
            if (n.isSubtotal()) return true;
        }
        return false;
    }

    private String formatValue(BigDecimal rawVal, PivotNode colLeaf) {
        if (rawVal == null) {
            return "-";
        }
        BigDecimal scaled = rawVal;
        if (!colLeaf.isDerivedRatio() && colLeaf.getRate() != null && colLeaf.getRate() > 1) {
            scaled = rawVal.divide(BigDecimal.valueOf(colLeaf.getRate()), 6, RoundingMode.HALF_UP);
        }
        String pattern = colLeaf.getFormatPattern();
        if (pattern == null || pattern.isEmpty()) {
            return scaled.stripTrailingZeros().toPlainString();
        }
        return new DecimalFormat(pattern).format(scaled);
    }

    private String subtotalLabel(String aggre, int depth) {
        String base;
        if ("avg".equalsIgnoreCase(aggre)) base = "均值";
        else if ("max".equalsIgnoreCase(aggre)) base = "最大值";
        else if ("min".equalsIgnoreCase(aggre)) base = "最小值";
        else if ("count".equalsIgnoreCase(aggre)) base = "计数";
        else base = depth > 0 ? "小计" : "合计";
        return (depth > 0 && !"小计".equals(base)) ? "小计(" + base + ")" : base;
    }
}
