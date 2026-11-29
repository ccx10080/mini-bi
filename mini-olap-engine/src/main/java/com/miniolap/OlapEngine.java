package com.miniolap;

import com.miniolap.chart.ChartResultBuilder;
import com.miniolap.chart.OlapChartQuery;
import com.miniolap.chart.OlapChartResult;
import com.miniolap.compute.MoveAvgOperator;
import com.miniolap.compute.PostFilterOperator;
import com.miniolap.compute.RankOperator;
import com.miniolap.compute.RunningSumOperator;
import com.miniolap.compute.ShareOperator;
import com.miniolap.compute.TableOperator;
import com.miniolap.compute.TimeShiftOperator;
import com.miniolap.exec.JdbcQueryExecutor;
import com.miniolap.model.DataTable;
import com.miniolap.model.DatasetMeta;
import com.miniolap.model.OlapQuery;
import com.miniolap.pivot.OlapTableResult;
import com.miniolap.pivot.PivotTreeBuilder;
import com.miniolap.sql.ParameterizedSql;
import com.miniolap.sql.ParameterizedSql.PostFilterRule;
import com.miniolap.sql.SqlBuilder;
import com.miniolap.sql.SqlDialect;

import javax.sql.DataSource;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.List;

/**
 * 轻量级 OLAP 引擎统一门面，串联完整执行管线：
 * SqlBuilder -> JdbcQueryExecutor -> (TimeShift -> MoveAvg) -> PostFilter -> (Share -> Rank) -> PivotTreeBuilder / ChartResultBuilder。
 *
 * 注意算子顺序：同比/环比与移动平均必须在窗口回滤前执行（需要扩展边界数据）；
 * 占比与排名必须在窗口回滤后执行（避免多查出的历史边界行污染总和与名次）。
 */
public class OlapEngine {

    private final SqlBuilder sqlBuilder;
    private final JdbcQueryExecutor queryExecutor;
    private final List<TableOperator> preFilterOperators;
    private final PostFilterOperator postFilterOperator;
    private final List<TableOperator> postFilterOperators;
    private final PivotTreeBuilder pivotTreeBuilder;
    private final ChartResultBuilder chartResultBuilder;

    public OlapEngine() {
        this(new SqlBuilder(), new JdbcQueryExecutor(), new PivotTreeBuilder(), new ChartResultBuilder());
    }

    public OlapEngine(SqlBuilder sqlBuilder, JdbcQueryExecutor queryExecutor,
                      PivotTreeBuilder pivotTreeBuilder, ChartResultBuilder chartResultBuilder) {
        this.sqlBuilder = sqlBuilder;
        this.queryExecutor = queryExecutor;
        this.preFilterOperators = Arrays.asList(
                new TimeShiftOperator(),
                new MoveAvgOperator()
        );
        this.postFilterOperator = new PostFilterOperator();
        this.postFilterOperators = Arrays.asList(
                new ShareOperator(),
                new RunningSumOperator(),
                new RankOperator()
        );
        this.pivotTreeBuilder = pivotTreeBuilder;
        this.chartResultBuilder = chartResultBuilder;
    }

    /**
     * 完整端到端执行多维交叉表：生成参数化 SQL -> JDBC 查询 -> 内存二次计算 -> 构建交叉表 olapJson。
     */
    public OlapTableResult executeTable(OlapQuery query, DatasetMeta dset, SqlDialect dialect, DataSource dataSource)
            throws SQLException {
        ParameterizedSql psql = sqlBuilder.build(query, dset, dialect);
        DataTable rawTable = queryExecutor.execute(dataSource, psql);
        return processTable(query, rawTable, psql.getPostFilters());
    }

    /**
     * 仅执行内存算子管线与透视树构建（便于单元测试或对接自定义查询引擎）。
     */
    public OlapTableResult processTable(OlapQuery query, DataTable rawTable, List<PostFilterRule> postFilters) {
        DataTable current = runOperators(query, rawTable, postFilters);
        return pivotTreeBuilder.build(current, query);
    }

    /**
     * 完整端到端执行多维图表（折线图 / 柱状图 / 饼图）。
     */
    public OlapChartResult executeChart(OlapChartQuery chartQuery, DatasetMeta dset, SqlDialect dialect, DataSource dataSource)
            throws SQLException {
        OlapQuery olapQuery = chartQuery.toOlapQuery();
        ParameterizedSql psql = sqlBuilder.build(olapQuery, dset, dialect);
        DataTable rawTable = queryExecutor.execute(dataSource, psql);
        DataTable processed = runOperators(olapQuery, rawTable, psql.getPostFilters());
        return chartResultBuilder.build(processed, chartQuery);
    }

    /**
     * 仅基于内存二维表构建多维图表结果（便于单元测试）。
     */
    public OlapChartResult processChart(OlapChartQuery chartQuery, DataTable table) {
        return chartResultBuilder.build(table, chartQuery);
    }

    private DataTable runOperators(OlapQuery query, DataTable rawTable, List<PostFilterRule> postFilters) {
        DataTable current = rawTable;
        for (TableOperator op : preFilterOperators) {
            current = op.apply(current, query);
        }
        current = postFilterOperator.apply(current, postFilters);
        for (TableOperator op : postFilterOperators) {
            current = op.apply(current, query);
        }
        return current;
    }
}
