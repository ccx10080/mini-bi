package com.miniolap.compute;

import com.miniolap.model.DataTable;
import com.miniolap.sql.ParameterizedSql.PostFilterRule;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 后置窗口回滤算子：在同比/环比计算完成后，裁剪因时间区间扩展而多查出的边界行。
 */
public class PostFilterOperator {

    public DataTable apply(DataTable table, List<PostFilterRule> rules) {
        if (rules == null || rules.isEmpty() || table.size() == 0) {
            return table;
        }
        DataTable filtered = new DataTable();
        for (Map<String, Object> row : table.getRows()) {
            if (matchesAll(row, rules)) {
                filtered.addRow(row);
            }
        }
        return filtered;
    }

    private boolean matchesAll(Map<String, Object> row, List<PostFilterRule> rules) {
        for (PostFilterRule rule : rules) {
            String val = DataTable.toStr(row.get(rule.getColumnAlias()));
            if (rule.getType() == PostFilterRule.Type.BETWEEN) {
                if (val.compareTo(rule.getStartVal()) < 0 || val.compareTo(rule.getEndVal()) > 0) {
                    return false;
                }
            } else if (rule.getType() == PostFilterRule.Type.IN) {
                Set<String> allowed = new HashSet<>(rule.getAllowedVals());
                if (!allowed.contains(val)) {
                    return false;
                }
            }
        }
        return true;
    }
}
