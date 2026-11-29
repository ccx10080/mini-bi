package com.miniolap.sql;

import com.miniolap.model.DatasetMeta;
import com.miniolap.model.OlapQuery;
import com.miniolap.model.OlapQuery.DimSpec;
import com.miniolap.model.OlapQuery.FilterParam;
import com.miniolap.model.OlapQuery.KpiFilter;
import com.miniolap.model.OlapQuery.KpiSpec;
import com.miniolap.model.OlapQuery.RowPermissionFilter;
import com.miniolap.plan.TimeWindowExpander;
import com.miniolap.sql.ParameterizedSql.PostFilterRule;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 安全的参数化 ROLAP SQL 构建器：
 * 1. 所有表名、列名、聚合函数、排序方向均走白名单校验与方言转义；
 * 2. 所有筛选值与 HAVING 阈值统一绑定为 PreparedStatement 的 ? 参数；
 * 3. 若包含同比/环比等衍生计算，自动扩展时间查询窗口并生成 PostFilterRule。
 */
public class SqlBuilder {

    private static final Set<String> ALLOWED_AGGRES = new HashSet<>(
            Arrays.asList("sum", "avg", "max", "min", "count"));
    private static final Set<String> ALLOWED_FILTER_OPS = new HashSet<>(
            Arrays.asList(">", ">=", "<", "<=", "=", "between"));
    private static final Set<String> ALLOWED_JOIN_TYPES = new HashSet<>(
            Arrays.asList("inner", "left", "right"));

    public ParameterizedSql build(OlapQuery query, DatasetMeta dset, SqlDialect dialect) {
        List<Object> args = new ArrayList<>();
        List<PostFilterRule> postFilters = new ArrayList<>();
        int shiftMode = query.getTimeShiftMode();

        StringBuilder sql = new StringBuilder();
        List<DimSpec> allDims = query.getAllDims();

        // 1. SELECT
        sql.append("SELECT ");
        List<String> selectItems = new ArrayList<>();
        List<String> groupByItems = new ArrayList<>();

        for (DimSpec dim : allDims) {
            if (hasCodeTable(dim)) {
                dset.validateColumn(dim.getCodeTableName(), dim.getCodeKeyCol());
                dset.validateColumn(dim.getCodeTableName(), dim.getCodeNameCol());
                String tblAlias = dset.getTableAlias(dim.getCodeTableName());
                String keyExpr = tblAlias + "." + dialect.quote(dim.getCodeKeyCol());
                String nameExpr = tblAlias + "." + dialect.quote(dim.getCodeNameCol());
                selectItems.add(keyExpr + " AS " + dialect.quote(dim.getCodeKeyCol()));
                selectItems.add(nameExpr + " AS " + dialect.quote(dim.getCodeNameCol()));
                groupByItems.add(keyExpr);
                groupByItems.add(nameExpr);
            } else {
                dset.validateColumn(dim.getTableName(), dim.getColName());
                String colExpr = dset.getTableAlias(dim.getTableName()) + "." + dialect.quote(dim.getColName());
                selectItems.add(colExpr + " AS " + dialect.quote(dim.getAlias()));
                groupByItems.add(colExpr);
            }
        }

        if (query.getKpis().isEmpty()) {
            selectItems.add("0 AS " + dialect.quote("kpi_value"));
        } else {
            for (KpiSpec kpi : query.getKpis()) {
                selectItems.add(buildKpiExpr(kpi, dset, dialect) + " AS " + dialect.quote(kpi.getAlias()));
            }
        }
        sql.append(String.join(", ", selectItems));

        // 2. FROM & Star-Schema JOINs
        sql.append(" FROM ").append(dialect.quote(dset.getMasterTable())).append(" a0");
        for (DatasetMeta.JoinSpec join : dset.getJoins()) {
            String jt = join.getJoinType();
            if (!ALLOWED_JOIN_TYPES.contains(jt)) {
                throw new IllegalArgumentException("Unsupported join type: " + jt);
            }
            dset.validateColumn(dset.getMasterTable(), join.getMasterCol());
            dset.validateColumn(join.getRefTable(), join.getRefKey());
            String refAlias = dset.getTableAlias(join.getRefTable());
            if ("left".equals(jt) || "right".equals(jt)) {
                sql.append(" ").append(jt.toUpperCase());
            }
            sql.append(" JOIN ").append(dialect.quote(join.getRefTable())).append(" ").append(refAlias)
               .append(" ON a0.").append(dialect.quote(join.getMasterCol()))
               .append(" = ").append(refAlias).append(".").append(dialect.quote(join.getRefKey()));
        }

        // 3. WHERE (行级权限 + 维度过滤 + 全局参数)
        List<String> whereClauses = new ArrayList<>();

        for (RowPermissionFilter perm : query.getRowPermissions()) {
            if (perm.getAllowedValues().isEmpty()) {
                whereClauses.add("1 = 0");
                continue;
            }
            dset.validateColumn(perm.getTableName(), perm.getColName());
            String colExpr = dset.getTableAlias(perm.getTableName()) + "." + dialect.quote(perm.getColName());
            whereClauses.add(buildInClause(colExpr, perm.getAllowedValues(), args));
        }

        for (DimSpec dim : allDims) {
            appendDimFilter(dim, shiftMode, dset, dialect, whereClauses, args, postFilters);
        }

        for (FilterParam param : query.getParams()) {
            appendParamFilter(param, shiftMode, dset, dialect, whereClauses, args, postFilters);
        }

        if (!whereClauses.isEmpty()) {
            sql.append(" WHERE ").append(String.join(" AND ", whereClauses));
        }

        // 4. GROUP BY
        if (!groupByItems.isEmpty()) {
            sql.append(" GROUP BY ").append(String.join(", ", groupByItems));
        }

        // 5. HAVING (指标过滤)
        List<String> havingClauses = new ArrayList<>();
        for (KpiSpec kpi : query.getKpis()) {
            KpiFilter kf = kpi.getFilter();
            if (kf == null) continue;
            String op = kf.getOperator().toLowerCase();
            if (!ALLOWED_FILTER_OPS.contains(op)) {
                throw new IllegalArgumentException("Unsupported HAVING operator: " + kf.getOperator());
            }
            String kpiExpr = buildKpiExpr(kpi, dset, dialect);
            double scale = computeFilterScale(kpi);
            if ("between".equals(op)) {
                if (kf.getVal2() == null) {
                    throw new IllegalArgumentException("HAVING between requires val2");
                }
                havingClauses.add(kpiExpr + " BETWEEN ? AND ?");
                args.add(kf.getVal1() * scale);
                args.add(kf.getVal2() * scale);
            } else {
                havingClauses.add(kpiExpr + " " + op + " ?");
                args.add(kf.getVal1() * scale);
            }
        }
        if (!havingClauses.isEmpty()) {
            sql.append(" HAVING ").append(String.join(" AND ", havingClauses));
        }

        // 6. ORDER BY (列维 -> 指标 -> 行维)
        List<String> orderItems = new ArrayList<>();
        appendDimOrders(query.getCols(), dset, dialect, orderItems);
        for (KpiSpec kpi : query.getKpis()) {
            if (kpi.getSortOrder() != null && !kpi.getSortOrder().isEmpty()) {
                orderItems.add(dialect.quote(kpi.getAlias()) + " " + normalizeOrder(kpi.getSortOrder()));
            }
        }
        appendDimOrders(query.getRows(), dset, dialect, orderItems);

        if (!orderItems.isEmpty()) {
            sql.append(" ORDER BY ").append(String.join(", ", orderItems));
        }

        return new ParameterizedSql(sql.toString(), args, postFilters);
    }

    private void appendDimFilter(DimSpec dim, int shiftMode, DatasetMeta dset, SqlDialect dialect,
                                 List<String> whereClauses, List<Object> args, List<PostFilterRule> postFilters) {
        String colExpr = resolveFilterColExpr(dim.getTableName(), dim.getColName(), dset, dialect);
        boolean hasRange = dim.isTimeDim() && dim.getStartVal() != null && !dim.getStartVal().isEmpty()
                && dim.getEndVal() != null && !dim.getEndVal().isEmpty();

        if (hasRange) {
            String start = dim.getStartVal();
            String end = dim.getEndVal();
            if (shiftMode != 0) {
                String[] expanded = TimeWindowExpander.expandRange(start, end, dim.getType(), dim.getDateFormat(), shiftMode);
                postFilters.add(PostFilterRule.between(dim.getEffectiveKeyAlias(), start, end));
                start = expanded[0];
                end = expanded[1];
            }
            whereClauses.add(colExpr + " BETWEEN ? AND ?");
            args.add(convertVal(start, dim.getValType()));
            args.add(convertVal(end, dim.getValType()));
        } else if (dim.getVals() != null && !dim.getVals().isEmpty()) {
            List<String> queryVals = dim.getVals();
            if (dim.isTimeDim() && shiftMode != 0) {
                postFilters.add(PostFilterRule.in(dim.getEffectiveKeyAlias(), queryVals));
                queryVals = TimeWindowExpander.expandVals(queryVals, dim.getType(), dim.getDateFormat(), shiftMode);
            }
            List<Object> typed = convertVals(queryVals, dim.getValType());
            whereClauses.add(buildInClause(colExpr, typed, args));
        }
    }

    private void appendParamFilter(FilterParam param, int shiftMode, DatasetMeta dset, SqlDialect dialect,
                                   List<String> whereClauses, List<Object> args, List<PostFilterRule> postFilters) {
        String colExpr = resolveFilterColExpr(param.getTableName(), param.getColName(), dset, dialect);
        boolean isTime = "day".equals(param.getType()) || "month".equals(param.getType())
                || "quarter".equals(param.getType()) || "year".equals(param.getType());

        if (isTime && param.getStartVal() != null && !param.getStartVal().isEmpty()
                && param.getEndVal() != null && !param.getEndVal().isEmpty()) {
            String start = param.getStartVal();
            String end = param.getEndVal();
            if (shiftMode != 0) {
                String[] expanded = TimeWindowExpander.expandRange(start, end, param.getType(), param.getDateFormat(), shiftMode);
                postFilters.add(PostFilterRule.between(param.getAlias(), start, end));
                start = expanded[0];
                end = expanded[1];
            }
            whereClauses.add(colExpr + " BETWEEN ? AND ?");
            args.add(convertVal(start, param.getValType()));
            args.add(convertVal(end, param.getValType()));
        } else if (param.getVals() != null && !param.getVals().isEmpty()) {
            List<String> queryVals = param.getVals();
            if (isTime && shiftMode != 0) {
                postFilters.add(PostFilterRule.in(param.getAlias(), queryVals));
                queryVals = TimeWindowExpander.expandVals(queryVals, param.getType(), param.getDateFormat(), shiftMode);
            }
            whereClauses.add(buildInClause(colExpr, convertVals(queryVals, param.getValType()), args));
        }
    }

    private void appendDimOrders(List<DimSpec> dims, DatasetMeta dset, SqlDialect dialect, List<String> orderItems) {
        for (DimSpec dim : dims) {
            if (dim.getSortOrder() == null || dim.getSortOrder().isEmpty()) continue;
            String expr = hasCodeTable(dim)
                    ? dset.getTableAlias(dim.getCodeTableName()) + "." + dialect.quote(dim.getCodeKeyCol())
                    : dset.getTableAlias(dim.getTableName()) + "." + dialect.quote(dim.getColName());
            orderItems.add(expr + " " + normalizeOrder(dim.getSortOrder()));
        }
    }

    private String buildKpiExpr(KpiSpec kpi, DatasetMeta dset, SqlDialect dialect) {
        String aggre = kpi.getAggre() == null ? "sum" : kpi.getAggre().toLowerCase();
        if (!ALLOWED_AGGRES.contains(aggre)) {
            throw new IllegalArgumentException("Unsupported aggregation: " + kpi.getAggre());
        }
        dset.validateColumn(kpi.getTableName(), kpi.getColName());
        String colExpr = dset.getTableAlias(kpi.getTableName()) + "." + dialect.quote(kpi.getColName());
        return aggre.toUpperCase() + "(" + colExpr + ")";
    }

    private String resolveFilterColExpr(String tableName, String colName, DatasetMeta dset, SqlDialect dialect) {
        dset.validateColumn(tableName, colName);
        return dset.getTableAlias(tableName) + "." + dialect.quote(colName);
    }

    private String buildInClause(String colExpr, List<?> values, List<Object> args) {
        StringBuilder placeholders = new StringBuilder();
        for (int i = 0; i < values.size(); i++) {
            if (i > 0) placeholders.append(", ");
            placeholders.append("?");
            args.add(values.get(i));
        }
        return colExpr + " IN (" + placeholders + ")";
    }

    private double computeFilterScale(KpiSpec kpi) {
        double rate = kpi.getRate() == null ? 1.0 : kpi.getRate();
        if (kpi.getFormatPattern() != null && kpi.getFormatPattern().endsWith("%")) {
            return rate / 100.0;
        }
        return rate;
    }

    private String normalizeOrder(String order) {
        String norm = order.trim().toUpperCase();
        if (!"ASC".equals(norm) && !"DESC".equals(norm)) {
            throw new IllegalArgumentException("Invalid sort order: " + order);
        }
        return norm;
    }

    private boolean hasCodeTable(DimSpec dim) {
        return dim.getCodeTableName() != null && !dim.getCodeTableName().isEmpty()
                && dim.getCodeKeyCol() != null && !dim.getCodeKeyCol().isEmpty()
                && dim.getCodeNameCol() != null && !dim.getCodeNameCol().isEmpty();
    }

    private List<Object> convertVals(List<String> vals, String valType) {
        List<Object> out = new ArrayList<>(vals.size());
        for (String v : vals) {
            out.add(convertVal(v, valType));
        }
        return out;
    }

    private Object convertVal(String v, String valType) {
        if ("int".equalsIgnoreCase(valType)) return Long.valueOf(v.trim());
        if ("double".equalsIgnoreCase(valType)) return Double.valueOf(v.trim());
        return v;
    }
}
