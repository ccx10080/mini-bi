package com.miniolap.model;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 星型模型数据集元数据，同时作为 SQL 标识符白名单来源，防止 SQL 注入。
 */
public class DatasetMeta {

    private final String masterTable;
    private final List<JoinSpec> joins;
    private final Map<String, String> tableAliases;
    private final Map<String, Set<String>> validColumnsByTable;

    public DatasetMeta(String masterTable, List<JoinSpec> joins, Map<String, Set<String>> validColumnsByTable) {
        this.masterTable = masterTable;
        this.joins = joins == null ? Collections.emptyList() : Collections.unmodifiableList(new ArrayList<>(joins));
        Map<String, String> aliases = new HashMap<>();
        aliases.put(masterTable, "a0");
        for (int i = 0; i < this.joins.size(); i++) {
            aliases.put(this.joins.get(i).getRefTable(), "a" + (i + 1));
        }
        this.tableAliases = Collections.unmodifiableMap(aliases);

        Map<String, Set<String>> colsCopy = new HashMap<>();
        if (validColumnsByTable != null) {
            for (Map.Entry<String, Set<String>> e : validColumnsByTable.entrySet()) {
                colsCopy.put(e.getKey(), Collections.unmodifiableSet(new HashSet<>(e.getValue())));
            }
        }
        this.validColumnsByTable = Collections.unmodifiableMap(colsCopy);
    }

    public String getMasterTable() {
        return masterTable;
    }

    public List<JoinSpec> getJoins() {
        return joins;
    }

    public String getTableAlias(String tableName) {
        String alias = tableAliases.get(tableName);
        if (alias == null) {
            throw new IllegalArgumentException("Unregistered table in dataset metadata: " + tableName);
        }
        return alias;
    }

    public void validateColumn(String tableName, String columnName) {
        if (!tableAliases.containsKey(tableName)) {
            throw new IllegalArgumentException("Unregistered table: " + tableName);
        }
        Set<String> cols = validColumnsByTable.get(tableName);
        if (cols != null && !cols.contains(columnName)) {
            throw new IllegalArgumentException("Unregistered column '" + columnName + "' on table '" + tableName + "'");
        }
    }

    public static class JoinSpec {
        private final String masterCol;
        private final String refTable;
        private final String refKey;
        private final String joinType; // inner, left, right

        public JoinSpec(String masterCol, String refTable, String refKey, String joinType) {
            this.masterCol = masterCol;
            this.refTable = refTable;
            this.refKey = refKey;
            this.joinType = joinType == null ? "inner" : joinType.toLowerCase();
        }

        public String getMasterCol() { return masterCol; }
        public String getRefTable() { return refTable; }
        public String getRefKey() { return refKey; }
        public String getJoinType() { return joinType; }
    }
}
