package com.miniolap.sql;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 参数化 SQL 构建结果：包含带 ? 占位符的 SQL、绑定参数列表，以及需要后置回滤的原始时间窗口规则。
 */
public class ParameterizedSql {

    private final String sql;
    private final List<Object> args;
    private final List<PostFilterRule> postFilters;

    public ParameterizedSql(String sql, List<Object> args, List<PostFilterRule> postFilters) {
        this.sql = sql;
        this.args = Collections.unmodifiableList(new ArrayList<>(args));
        this.postFilters = Collections.unmodifiableList(new ArrayList<>(postFilters));
    }

    public String getSql() { return sql; }
    public List<Object> getArgs() { return args; }
    public List<PostFilterRule> getPostFilters() { return postFilters; }

    public static class PostFilterRule {
        public enum Type { BETWEEN, IN }

        private final String columnAlias;
        private final Type type;
        private final String startVal;
        private final String endVal;
        private final List<String> allowedVals;

        public static PostFilterRule between(String columnAlias, String startVal, String endVal) {
            return new PostFilterRule(columnAlias, Type.BETWEEN, startVal, endVal, Collections.emptyList());
        }

        public static PostFilterRule in(String columnAlias, List<String> allowedVals) {
            return new PostFilterRule(columnAlias, Type.IN, null, null, allowedVals);
        }

        private PostFilterRule(String columnAlias, Type type, String startVal, String endVal, List<String> allowedVals) {
            this.columnAlias = columnAlias;
            this.type = type;
            this.startVal = startVal;
            this.endVal = endVal;
            this.allowedVals = Collections.unmodifiableList(new ArrayList<>(allowedVals));
        }

        public String getColumnAlias() { return columnAlias; }
        public Type getType() { return type; }
        public String getStartVal() { return startVal; }
        public String getEndVal() { return endVal; }
        public List<String> getAllowedVals() { return allowedVals; }
    }
}
