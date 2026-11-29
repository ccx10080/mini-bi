package com.miniolap.pivot;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 交叉表行树/列树节点。
 */
public class PivotNode {

    private final String nodeId;      // 维度ID、指标ID 或衍生指标 ext_{id}_{compute}
    private final String nodeType;    // "frd"(普通/时间维度), "none"(小计/合计), "kpiOther"(指标叶子)
    private final String keyAlias;    // 维度 Key 列别名（或指标列别名）
    private final String keyValue;    // 当前节点对应的维度键值
    private final String desc;        // 表头展示文本
    private final int level;          // 树深度（根节点为 -1，首层为 0）
    private final String aggre;       // 聚合方式（用于小计/合计或指标聚合）
    private final String kpiId;       // 仅 kpiOther 节点有效
    private final String formatPattern;
    private final Integer rate;
    private final boolean derivedRatio; // hb / tb / zb 等比率类衍生指标不除以 rate

    private final PivotNode parent;
    private final List<PivotNode> children = new ArrayList<>();
    private int span = 1;             // 叶子为 1，非叶为所有子节点 span 之和

    public PivotNode(String nodeId, String nodeType, String keyAlias, String keyValue, String desc,
                     int level, String aggre, String kpiId, String formatPattern, Integer rate,
                     boolean derivedRatio, PivotNode parent) {
        this.nodeId = nodeId;
        this.nodeType = nodeType;
        this.keyAlias = keyAlias;
        this.keyValue = keyValue;
        this.desc = desc;
        this.level = level;
        this.aggre = aggre;
        this.kpiId = kpiId;
        this.formatPattern = formatPattern;
        this.rate = rate;
        this.derivedRatio = derivedRatio;
        this.parent = parent;
    }

    public static PivotNode root() {
        return new PivotNode("root", "root", null, null, "root", -1, null, null, null, null, false, null);
    }

    public void addChild(PivotNode child) {
        this.children.add(child);
    }

    public boolean isLeaf() {
        return children.isEmpty();
    }

    public boolean isSubtotal() {
        return "none".equals(nodeType);
    }

    /**
     * 收集从根到当前节点的全部有效维度过滤条件（忽略 root、none、kpiOther）。
     */
    public Map<String, String> collectDimPredicates() {
        List<PivotNode> path = collectAncestorsIncludingSelf();
        Map<String, String> preds = new LinkedHashMap<>();
        for (PivotNode n : path) {
            if ("frd".equals(n.nodeType) && n.keyAlias != null) {
                preds.put(n.keyAlias, n.keyValue);
            }
        }
        return preds;
    }

    public List<PivotNode> collectAncestorsIncludingSelf() {
        List<PivotNode> path = new ArrayList<>();
        PivotNode cur = this;
        while (cur != null && cur.level >= 0) {
            path.add(cur);
            cur = cur.parent;
        }
        Collections.reverse(path);
        return path;
    }

    public String getNodeId() { return nodeId; }
    public String getNodeType() { return nodeType; }
    public String getKeyAlias() { return keyAlias; }
    public String getKeyValue() { return keyValue; }
    public String getDesc() { return desc; }
    public int getLevel() { return level; }
    public String getAggre() { return aggre; }
    public String getKpiId() { return kpiId; }
    public String getFormatPattern() { return formatPattern; }
    public Integer getRate() { return rate; }
    public boolean isDerivedRatio() { return derivedRatio; }
    public PivotNode getParent() { return parent; }
    public List<PivotNode> getChildren() { return children; }
    public int getSpan() { return span; }
    public void setSpan(int span) { this.span = span; }
}
