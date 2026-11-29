# mini-olap-engine

轻量级、无状态的 Java OLAP 核心引擎模块，用于替代睿思BI（`rsbi-os`）中的闭源核心库 `libs/ext3-1.5.jar`。

## 模块结构

- `com.miniolap.OlapEngine`：统一执行门面，编排 `SqlBuilder -> JdbcQueryExecutor -> (TimeShift -> MoveAvg) -> PostFilter -> (Share -> Rank) -> PivotTreeBuilder` 完整管线
- `com.miniolap.model`：`DatasetMeta`（星型模型与标识符白名单）、`OlapQuery`（对应 `TableQueryDto`）、`DataTable`（内存二维表）
- `com.miniolap.plan`：`TimeWindowExpander`（基于 `java.time` 的日/月/季/年时间偏移与区间自动扩展）
- `com.miniolap.sql`：`SqlBuilder`、`ParameterizedSql`、`SqlDialect`（全参数化 ROLAP SQL 生成与多方言转义）
- `com.miniolap.exec`：`JdbcQueryExecutor`（基于标准 JDBC `PreparedStatement` 的参数化执行器，带超时与最大行数保护）
- `com.miniolap.compute`：`TableOperator`、`TimeShiftOperator`（同比/环比/上期/同期/增减额）、`MoveAvgOperator`（移动平均）、`PostFilterOperator`（扩展窗口回滤）、`ShareOperator`（占比）、`RankOperator`（升/降序排名）
- `com.miniolap.pivot`：`PivotNode`、`PivotTreeBuilder`、`OlapTableResult`（行/列双树透视、小计合计注入、`rowSpan`/`colSpan` 计算与兼容 `ReportTable.vue` 的 `olapJson` 输出）

## 运行单元测试

本模块零运行时第三方依赖（仅测试依赖 JUnit 5），安装 JDK 8+ 与 Maven 后执行：

```bash
cd /Users/a1/Documents/Gemini/bi/mini-olap-engine
mvn test
```
