package com.miniolap.plan;

import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 基于 java.time 的时间偏移与查询区间自动扩展工具。
 * 支持 day / month / quarter / year 四种时间粒度的上期(sq)与同期(tq)计算。
 */
public final class TimeWindowExpander {

    private static final Pattern QUARTER_PATTERN = Pattern.compile("^(\\d{4})([-Q]*)([1-4])$");

    private TimeWindowExpander() {
    }

    /**
     * 计算单个时间值偏移后的目标时间值。
     *
     * @param value      原始时间字符串，如 "202503"、"2025-03-15"、"2025Q1"、"2025"
     * @param dimType    day / month / quarter / year
     * @param dateFormat 日期格式，如 "yyyyMMdd"、"yyyy-MM-dd"、"yyyyMM"
     * @param shiftType  "sq"(上期) 或 "tq"(去年同期)
     */
    public static String shift(String value, String dimType, String dateFormat, String shiftType) {
        if (value == null || value.trim().isEmpty()) {
            return value;
        }
        String v = value.trim();
        boolean isSq = "sq".equals(shiftType);
        boolean isTq = "tq".equals(shiftType);
        if (!isSq && !isTq) {
            throw new IllegalArgumentException("Unsupported shiftType: " + shiftType);
        }

        if ("day".equals(dimType)) {
            String fmt = (dateFormat == null || dateFormat.isEmpty()) ? "yyyyMMdd" : dateFormat;
            DateTimeFormatter dtf = DateTimeFormatter.ofPattern(fmt);
            LocalDate date = LocalDate.parse(v, dtf);
            LocalDate shifted = isSq ? date.minusDays(1) : date.minusYears(1);
            return shifted.format(dtf);
        }

        if ("month".equals(dimType)) {
            String fmt = (dateFormat == null || dateFormat.isEmpty()) ? "yyyyMM" : dateFormat;
            DateTimeFormatter dtf = DateTimeFormatter.ofPattern(fmt);
            YearMonth ym = YearMonth.parse(v, dtf);
            YearMonth shifted = isSq ? ym.minusMonths(1) : ym.minusYears(1);
            return shifted.format(dtf);
        }

        if ("quarter".equals(dimType)) {
            Matcher m = QUARTER_PATTERN.matcher(v);
            if (!m.matches()) {
                throw new IllegalArgumentException("Invalid quarter value: " + v);
            }
            int year = Integer.parseInt(m.group(1));
            String sep = m.group(2);
            int q = Integer.parseInt(m.group(3));
            if (isSq) {
                if (q == 1) {
                    year -= 1;
                    q = 4;
                } else {
                    q -= 1;
                }
            } else {
                year -= 1;
            }
            return year + sep + q;
        }

        if ("year".equals(dimType)) {
            int year = Integer.parseInt(v);
            return String.valueOf(year - 1);
        }

        throw new IllegalArgumentException("Unsupported time dimension type: " + dimType);
    }

    /**
     * 扩展连续时间区间 [start, end]，确保 SQL 查回足够的边界数据用于上期/同期计算。
     */
    public static String[] expandRange(String start, String end, String dimType, String dateFormat, int timeShiftMode) {
        if (timeShiftMode == 0 || start == null || end == null) {
            return new String[]{start, end};
        }
        String earliest = start;
        if (timeShiftMode == 1 || timeShiftMode == 3) {
            String sqStart = shift(start, dimType, dateFormat, "sq");
            if (sqStart.compareTo(earliest) < 0) {
                earliest = sqStart;
            }
        }
        if (timeShiftMode == 2 || timeShiftMode == 3) {
            String tqStart = shift(start, dimType, dateFormat, "tq");
            if (tqStart.compareTo(earliest) < 0) {
                earliest = tqStart;
            }
        }
        return new String[]{earliest, end};
    }

    /**
     * 扩展离散时间值列表（IN 条件），保留原值并补充所需的上期/同期值。
     */
    public static List<String> expandVals(List<String> vals, String dimType, String dateFormat, int timeShiftMode) {
        if (vals == null || vals.isEmpty() || timeShiftMode == 0) {
            return vals == null ? new ArrayList<>() : new ArrayList<>(vals);
        }
        Set<String> expanded = new LinkedHashSet<>();
        for (String val : vals) {
            expanded.add(val);
            if (timeShiftMode == 1 || timeShiftMode == 3) {
                expanded.add(shift(val, dimType, dateFormat, "sq"));
            }
            if (timeShiftMode == 2 || timeShiftMode == 3) {
                expanded.add(shift(val, dimType, dateFormat, "tq"));
            }
        }
        return new ArrayList<>(expanded);
    }
}
