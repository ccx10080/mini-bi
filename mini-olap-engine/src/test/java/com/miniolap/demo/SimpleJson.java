package com.miniolap.demo;

import com.miniolap.chart.OlapChartResult;
import com.miniolap.chart.OlapChartResult.ChartSeries;
import com.miniolap.chart.OlapChartResult.PieItem;
import com.miniolap.pivot.OlapTableResult;
import com.miniolap.pivot.OlapTableResult.DataCell;
import com.miniolap.pivot.OlapTableResult.HeaderCell;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 零依赖轻量级 JSON 序列化与解析工具，仅供本地 Demo 服务使用。
 */
public final class SimpleJson {

    private SimpleJson() {
    }

    public static String toJson(Object obj) {
        StringBuilder sb = new StringBuilder();
        writeValue(obj, sb);
        return sb.toString();
    }

    private static void writeValue(Object obj, StringBuilder sb) {
        if (obj == null) {
            sb.append("null");
        } else if (obj instanceof String) {
            writeString((String) obj, sb);
        } else if (obj instanceof BigDecimal) {
            sb.append(((BigDecimal) obj).stripTrailingZeros().toPlainString());
        } else if (obj instanceof Number || obj instanceof Boolean) {
            sb.append(obj.toString());
        } else if (obj instanceof Map) {
            writeMap((Map<?, ?>) obj, sb);
        } else if (obj instanceof Collection) {
            writeCollection((Collection<?>) obj, sb);
        } else if (obj instanceof OlapTableResult) {
            OlapTableResult r = (OlapTableResult) obj;
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("rowLevel", r.getRowLevel());
            m.put("colLevel", r.getColLevel());
            m.put("header", r.getHeader());
            m.put("datas", r.getDatas());
            writeMap(m, sb);
        } else if (obj instanceof HeaderCell) {
            HeaderCell h = (HeaderCell) obj;
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("desc", h.getDesc());
            m.put("value", h.getValue());
            m.put("colSpan", h.getColSpan());
            m.put("rowSpan", h.getRowSpan());
            m.put("level", h.getLevel());
            m.put("nodeId", h.getNodeId());
            m.put("nodeType", h.getNodeType());
            m.put("col", h.getCol());
            m.put("isCross", h.getIsCross());
            writeMap(m, sb);
        } else if (obj instanceof DataCell) {
            DataCell d = (DataCell) obj;
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("isRow", d.getIsRow());
            m.put("value", d.getValue());
            m.put("rawValue", d.getRawValue());
            m.put("rowSpan", d.getRowSpan());
            m.put("colSpan", d.getColSpan());
            m.put("level", d.getLevel());
            m.put("nodeId", d.getNodeId());
            m.put("nodeType", d.getNodeType());
            m.put("colRef", d.getColRef());
            m.put("pms", d.getPms());
            writeMap(m, sb);
        } else if (obj instanceof OlapChartResult) {
            OlapChartResult c = (OlapChartResult) obj;
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("tooltip", c.getTooltip());
            m.put("legend", c.getLegend());
            if (c.getXAxis() != null) m.put("xAxis", c.getXAxis());
            if (c.getYAxis() != null) m.put("yAxis", c.getYAxis());
            m.put("series", c.getSeries());
            writeMap(m, sb);
        } else if (obj instanceof ChartSeries) {
            ChartSeries s = (ChartSeries) obj;
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("name", s.getName());
            m.put("type", s.getType());
            if (s.getRadius() != null) m.put("radius", s.getRadius());
            m.put("data", s.getData());
            writeMap(m, sb);
        } else if (obj instanceof PieItem) {
            PieItem p = (PieItem) obj;
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("name", p.getName());
            m.put("value", p.getValue());
            m.put("rawKey", p.getRawKey());
            writeMap(m, sb);
        } else {
            writeString(obj.toString(), sb);
        }
    }

    private static void writeMap(Map<?, ?> map, StringBuilder sb) {
        sb.append('{');
        boolean first = true;
        for (Map.Entry<?, ?> e : map.entrySet()) {
            if (!first) sb.append(',');
            first = false;
            writeString(String.valueOf(e.getKey()), sb);
            sb.append(':');
            writeValue(e.getValue(), sb);
        }
        sb.append('}');
    }

    private static void writeCollection(Collection<?> col, StringBuilder sb) {
        sb.append('[');
        boolean first = true;
        for (Object item : col) {
            if (!first) sb.append(',');
            first = false;
            writeValue(item, sb);
        }
        sb.append(']');
    }

    private static void writeString(String s, StringBuilder sb) {
        sb.append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"':  sb.append("\\\""); break;
                case '\\': sb.append("\\\\"); break;
                case '\b': sb.append("\\b"); break;
                case '\f': sb.append("\\f"); break;
                case '\n': sb.append("\\n"); break;
                case '\r': sb.append("\\r"); break;
                case '\t': sb.append("\\t"); break;
                default:
                    if (c < 0x20) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
            }
        }
        sb.append('"');
    }

    @SuppressWarnings("unchecked")
    public static Map<String, Object> parseObject(String json) {
        Parser p = new Parser(json);
        Object val = p.parseValue();
        if (!(val instanceof Map)) {
            throw new IllegalArgumentException("Expected JSON object");
        }
        return (Map<String, Object>) val;
    }

    private static final class Parser {
        private final String s;
        private int pos = 0;

        Parser(String s) {
            this.s = s == null ? "" : s;
        }

        Object parseValue() {
            skipWs();
            if (pos >= s.length()) return null;
            char c = s.charAt(pos);
            if (c == '{') return parseObj();
            if (c == '[') return parseArr();
            if (c == '"') return parseStr();
            if (c == 't' && s.startsWith("true", pos)) { pos += 4; return Boolean.TRUE; }
            if (c == 'f' && s.startsWith("false", pos)) { pos += 5; return Boolean.FALSE; }
            if (c == 'n' && s.startsWith("null", pos)) { pos += 4; return null; }
            return parseNum();
        }

        private Map<String, Object> parseObj() {
            pos++; // '{'
            Map<String, Object> map = new LinkedHashMap<>();
            skipWs();
            if (pos < s.length() && s.charAt(pos) == '}') { pos++; return map; }
            while (pos < s.length()) {
                skipWs();
                String key = parseStr();
                skipWs();
                if (pos < s.length() && s.charAt(pos) == ':') pos++;
                Object val = parseValue();
                map.put(key, val);
                skipWs();
                if (pos < s.length() && s.charAt(pos) == ',') { pos++; continue; }
                if (pos < s.length() && s.charAt(pos) == '}') { pos++; break; }
                break;
            }
            return map;
        }

        private List<Object> parseArr() {
            pos++; // '['
            List<Object> list = new ArrayList<>();
            skipWs();
            if (pos < s.length() && s.charAt(pos) == ']') { pos++; return list; }
            while (pos < s.length()) {
                list.add(parseValue());
                skipWs();
                if (pos < s.length() && s.charAt(pos) == ',') { pos++; continue; }
                if (pos < s.length() && s.charAt(pos) == ']') { pos++; break; }
                break;
            }
            return list;
        }

        private String parseStr() {
            pos++; // '"'
            StringBuilder sb = new StringBuilder();
            while (pos < s.length()) {
                char c = s.charAt(pos++);
                if (c == '"') break;
                if (c == '\\' && pos < s.length()) {
                    char esc = s.charAt(pos++);
                    switch (esc) {
                        case '"': sb.append('"'); break;
                        case '\\': sb.append('\\'); break;
                        case '/': sb.append('/'); break;
                        case 'b': sb.append('\b'); break;
                        case 'f': sb.append('\f'); break;
                        case 'n': sb.append('\n'); break;
                        case 'r': sb.append('\r'); break;
                        case 't': sb.append('\t'); break;
                        case 'u':
                            String hex = s.substring(pos, pos + 4);
                            sb.append((char) Integer.parseInt(hex, 16));
                            pos += 4;
                            break;
                        default: sb.append(esc);
                    }
                } else {
                    sb.append(c);
                }
            }
            return sb.toString();
        }

        private Number parseNum() {
            int start = pos;
            while (pos < s.length()) {
                char c = s.charAt(pos);
                if ((c >= '0' && c <= '9') || c == '-' || c == '+' || c == '.' || c == 'e' || c == 'E') {
                    pos++;
                } else {
                    break;
                }
            }
            String num = s.substring(start, pos);
            return (num.contains(".") || num.contains("e") || num.contains("E"))
                    ? Double.valueOf(num) : Long.valueOf(num);
        }

        private void skipWs() {
            while (pos < s.length() && Character.isWhitespace(s.charAt(pos))) {
                pos++;
            }
        }
    }
}
