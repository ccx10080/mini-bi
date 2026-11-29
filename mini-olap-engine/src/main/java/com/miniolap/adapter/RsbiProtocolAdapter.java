package com.miniolap.adapter;

import com.miniolap.model.DatasetMeta;
import com.miniolap.model.DatasetMeta.JoinSpec;
import com.miniolap.model.OlapQuery;
import com.miniolap.model.OlapQuery.DimSpec;
import com.miniolap.model.OlapQuery.FilterParam;
import com.miniolap.model.OlapQuery.KpiFilter;
import com.miniolap.model.OlapQuery.KpiSpec;
import com.miniolap.sql.SqlDialect;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 睿思BI（rsbi-os）协议适配器（零第三方依赖）：
 * 直接接收标准 Map/List（兼容 Fastjson JSONObject / JSONArray 与 Jackson Map），
 * 将 rsbi-os 的 Dataset 缓存配置与 TableQueryDto 转换为 mini-olap-engine 的 DatasetMeta 与 OlapQuery。
 */
public final class RsbiProtocolAdapter {

    private static final Pattern AGGRE_WRAP_PATTERN = Pattern.compile("^[a-zA-Z]+\\(([^()]+)\\)$");

    private RsbiProtocolAdapter() {
    }

    /**
     * 将 rsbi-os ModelCacheService.getDset(dsetId) 返回的 JSONObject 转换为 DatasetMeta。
     */
    @SuppressWarnings("unchecked")
    public static DatasetMeta toDatasetMeta(Map<String, Object> dsetJson) {
        String master = str(dsetJson.get("master"));
        if (master == null || master.isEmpty()) {
            throw new IllegalArgumentException("Dataset JSON missing 'master' table");
        }

        List<JoinSpec> joins = new ArrayList<>();
        Object joinObj = dsetJson.get("joininfo");
        if (joinObj instanceof List) {
            for (Object item : (List<?>) joinObj) {
                if (item instanceof Map) {
                    Map<String, Object> j = (Map<String, Object>) item;
                    joins.add(new JoinSpec(
                            str(j.get("col")),
                            str(j.get("ref")),
                            str(j.get("refKey")),
                            str(j.get("jtype"))
                    ));
                }
            }
        }

        Map<String, Set<String>> validColsByTable = new HashMap<>();
        Object colsObj = dsetJson.get("cols");
        if (colsObj instanceof List) {
            for (Object item : (List<?>) colsObj) {
                if (item instanceof Map) {
                    Map<String, Object> c = (Map<String, Object>) item;
                    String tname = str(c.get("tname"));
                    String cname = str(c.get("name"));
                    if (tname != null && cname != null) {
                        validColsByTable.computeIfAbsent(tname, k -> new HashSet<>()).add(cname);
                    }
                }
            }
        }
        // 确保关联键也在白名单内
        for (JoinSpec join : joins) {
            validColsByTable.computeIfAbsent(master, k -> new HashSet<>()).add(join.getMasterCol());
            validColsByTable.computeIfAbsent(join.getRefTable(), k -> new HashSet<>()).add(join.getRefKey());
        }

        return new DatasetMeta(master, joins, validColsByTable);
    }

    /**
     * 将 rsbi-os TableQueryDto（通过 JSONObject.toJSON(tableJson) 转为 Map）转换为 OlapQuery。
     */
    @SuppressWarnings("unchecked")
    public static OlapQuery toOlapQuery(Map<String, Object> tableQueryJson, String defaultMasterTable) {
        OlapQuery query = new OlapQuery();

        query.setRows(parseDims(tableQueryJson.get("rows"), defaultMasterTable));
        query.setCols(parseDims(tableQueryJson.get("cols"), defaultMasterTable));
        query.setKpis(parseKpis(tableQueryJson.get("kpiJson"), defaultMasterTable));
        query.setParams(parseParams(tableQueryJson.get("params"), defaultMasterTable));

        return query;
    }

    /**
     * 将 rsbi-os DataSource.linkType 映射为 SqlDialect。
     */
    public static SqlDialect toDialect(String linkType) {
        if (linkType == null) {
            return SqlDialect.MYSQL;
        }
        String lt = linkType.trim().toLowerCase();
        if (lt.contains("postgre") || lt.equals("pg")) {
            return SqlDialect.POSTGRESQL;
        }
        if (lt.contains("clickhouse")) {
            return SqlDialect.CLICKHOUSE;
        }
        if (lt.contains("oracle")) {
            return SqlDialect.ORACLE;
        }
        return SqlDialect.MYSQL;
    }

    @SuppressWarnings("unchecked")
    private static List<DimSpec> parseDims(Object rawList, String defaultTable) {
        if (!(rawList instanceof List)) {
            return Collections.emptyList();
        }
        List<DimSpec> result = new ArrayList<>();
        for (Object item : (List<?>) rawList) {
            if (!(item instanceof Map)) continue;
            Map<String, Object> m = (Map<String, Object>) item;
            String type = str(m.get("type"));
            if ("kpiOther".equals(type)) continue; // 忽略内部虚拟指标维度

            DimSpec dim = new DimSpec();
            dim.setId(str(m.get("id")));
            dim.setType(type == null || type.isEmpty() ? "frd" : type);
            String tname = str(m.get("tname"));
            dim.setTableName(tname == null || tname.isEmpty() ? defaultTable : tname);
            dim.setColName(str(m.get("colname")));
            dim.setAlias(str(m.get("alias")));
            dim.setDimDesc(str(m.get("dimdesc")));
            dim.setCodeTableName(str(m.get("tableName")));
            dim.setCodeKeyCol(str(m.get("tableColKey")));
            dim.setCodeNameCol(str(m.get("tableColName")));
            String valType = str(m.get("valType"));
            dim.setValType(valType == null || valType.isEmpty() ? "string" : valType);
            dim.setDateFormat(str(m.get("dateformat")));
            dim.setSortOrder(str(m.get("dimord")));
            dim.setSubtotal("y".equalsIgnoreCase(str(m.get("issum"))));
            String aggre = str(m.get("aggre"));
            if (aggre != null && !aggre.isEmpty() && !"auto".equalsIgnoreCase(aggre)) {
                dim.setSubtotalAggre(aggre);
            }
            dim.setTop(toInt(m.get("top")));
            dim.setVals(toStrList(m.get("vals")));

            // 兼容 st/end 以及嵌套的 day{startDay,endDay} / month{startMonth,endMonth}
            String st = str(m.get("st"));
            String end = str(m.get("end"));
            if ((st == null || st.isEmpty()) && m.get("day") instanceof Map) {
                Map<String, Object> day = (Map<String, Object>) m.get("day");
                st = str(day.get("startDay"));
                end = str(day.get("endDay"));
            } else if ((st == null || st.isEmpty()) && m.get("month") instanceof Map) {
                Map<String, Object> month = (Map<String, Object>) m.get("month");
                st = str(month.get("startMonth"));
                end = str(month.get("endMonth"));
            }
            dim.setStartVal(st);
            dim.setEndVal(end);

            result.add(dim);
        }
        return result;
    }

    @SuppressWarnings("unchecked")
    private static List<KpiSpec> parseKpis(Object rawList, String defaultTable) {
        if (!(rawList instanceof List)) {
            return Collections.emptyList();
        }
        List<KpiSpec> result = new ArrayList<>();
        for (Object item : (List<?>) rawList) {
            if (!(item instanceof Map)) continue;
            Map<String, Object> m = (Map<String, Object>) item;

            KpiSpec kpi = new KpiSpec();
            kpi.setId(str(m.get("kpi_id")));
            kpi.setKpiName(str(m.get("kpi_name")));
            String tname = str(m.get("tname"));
            kpi.setTableName(tname == null || tname.isEmpty() ? defaultTable : tname);

            String rawCol = str(m.get("col_name"));
            kpi.setColName(unwrapAggreColumn(rawCol));
            String aggre = str(m.get("aggre"));
            kpi.setAggre(aggre == null || aggre.isEmpty() ? "sum" : aggre);
            kpi.setAlias(str(m.get("alias")));
            String fmt = str(m.get("fmt"));
            if (fmt != null && !fmt.isEmpty()) {
                kpi.setFormatPattern(fmt);
            }
            Integer rate = toInt(m.get("rate"));
            kpi.setRate(rate == null ? 1 : rate);
            String unit = str(m.get("unit"));
            kpi.setUnit(unit == null ? "" : unit);
            kpi.setSortOrder(str(m.get("sort")));

            String compute = str(m.get("compute"));
            if (compute != null && !compute.isEmpty()) {
                List<String> computes = new ArrayList<>();
                for (String c : compute.split(",")) {
                    String trimmed = c.trim();
                    if (!trimmed.isEmpty()) computes.add(trimmed);
                }
                kpi.setComputes(computes);
            }

            if (m.get("filter") instanceof Map) {
                Map<String, Object> f = (Map<String, Object>) m.get("filter");
                String op = str(f.get("filterType"));
                if ("qj".equalsIgnoreCase(op)) {
                    op = "between";
                }
                Double v1 = toDouble(f.get("val1"));
                Double v2 = toDouble(f.get("val2"));
                if (op != null && v1 != null) {
                    kpi.setFilter(new KpiFilter(op, v1, v2));
                }
            }
            result.add(kpi);
        }
        return result;
    }

    @SuppressWarnings("unchecked")
    private static List<FilterParam> parseParams(Object rawList, String defaultTable) {
        if (!(rawList instanceof List)) {
            return Collections.emptyList();
        }
        List<FilterParam> result = new ArrayList<>();
        for (Object item : (List<?>) rawList) {
            if (!(item instanceof Map)) continue;
            Map<String, Object> m = (Map<String, Object>) item;
            String tname = str(m.get("tname"));
            result.add(new FilterParam(
                    tname == null || tname.isEmpty() ? defaultTable : tname,
                    str(m.get("colname")),
                    str(m.get("alias")),
                    str(m.get("type")),
                    str(m.get("valType")),
                    str(m.get("dateformat")),
                    str(m.get("st")),
                    str(m.get("end")),
                    toStrList(m.get("vals"))
            ));
        }
        return result;
    }

    /**
     * 剥离 rsbi-os 中 KpiDto.col_name 常见的聚合包装，如 "sum(amount)" -> "amount"。
     */
    static String unwrapAggreColumn(String rawCol) {
        if (rawCol == null) return null;
        String trimmed = rawCol.trim();
        Matcher m = AGGRE_WRAP_PATTERN.matcher(trimmed);
        return m.matches() ? m.group(1).trim() : trimmed;
    }

    private static String str(Object o) {
        return o == null ? null : o.toString();
    }

    private static Integer toInt(Object o) {
        if (o == null) return null;
        if (o instanceof Number) return ((Number) o).intValue();
        String s = o.toString().trim();
        return s.isEmpty() ? null : Integer.valueOf(s);
    }

    private static Double toDouble(Object o) {
        if (o == null) return null;
        if (o instanceof Number) return ((Number) o).doubleValue();
        String s = o.toString().trim();
        return s.isEmpty() ? null : Double.valueOf(s);
    }

    private static List<String> toStrList(Object o) {
        if (o == null) return Collections.emptyList();
        if (o instanceof List) {
            List<String> list = new ArrayList<>();
            for (Object e : (List<?>) o) {
                if (e != null) list.add(e.toString());
            }
            return list;
        }
        String s = o.toString().trim();
        return s.isEmpty() ? Collections.emptyList() : Arrays.asList(s.split(","));
    }
}
