# Mini BI

轻量级、零外部中间件、单 JAR 可运行的自助多维分析（OLAP）平台。

## 核心架构

- **核心 OLAP 引擎**（`mini-olap-engine`）：纯 Java 参数化 ROLAP SQL 构建、时间窗口扩展（同比/环比/上期/同期/移动平均）、占比/排名/小计、透视树与图表结果构建。
- **单 JAR 服务端**（`mini-bi-server`）：Spring Boot 3 + JDK 21 虚拟线程 + Caffeine 进程内缓存（按登录用户隔离）+ 嵌入式 H2 元数据库 + 嵌入式 DuckDB 列式分析引擎。
- **前端工作台**（`mini-bi-web`）：Vue 3 + TypeScript + Vite + Arco Design Vue + ECharts 5，构建产物直接内嵌至后端静态资源，打包为单个可执行 Fat JAR。

## 主要功能

1. **数据源与 CSV 自助入库**：内置 DuckDB 分析库 + 外部 JDBC 数据源管理、JDBC 协议安全白名单校验、物理表/字段自动探测、流式 CSV 上传自动建表入库。
2. **可视化星型语义模型**：支持搜索与分页的模型列表、可视化星型模型画布、自动推断维表关联键与下拉字段选择、语义字段（维度粒度/指标聚合/格式/码表）H2 持久化 CRUD。
3. **多维自助探索工作台**：动态模型驱动的交叉表与折线/柱状/饼图、行列互换、排序与 Top-N、动态查库维度值筛选、单元格明细穿透分页、UTF-8 BOM CSV 导出（防公式注入）及报表保存/加载。
4. **可自由编排数据看板**：12 列栅格自由编排已保存的分析报表卡片（调整 `4/6/8/12` 宽度与顺序）、全局时间区间联动所有卡片（含无时间轴卡片）并持久化至 H2。
5. **登录鉴权与真实行级数据权限（RBAC + RLS）**：PBKDF2 密码哈希、随机密钥签发的 HMAC-SHA256 Token、登录防爆破限流、实时禁用/降权生效、管理员/分析师/只读角色边界及精确到模型维度字段的行级数据权限隔离。

## 快速构建与启动

前置要求：JDK 21、Maven 3.9+、Node.js 20+。

```bash
# 1. 安装核心 OLAP 引擎到本地 Maven 仓库
cd mini-olap-engine && mvn install -DskipTests

# 2. 构建前端并输出至 mini-bi-server/src/main/resources/static
cd ../mini-bi-web && npm install && npm run build

# 3. 打包单 JAR 并启动
cd ../mini-bi-server && mvn package -DskipTests
java -Xms512m -Xmx2g -jar target/mini-bi-server-1.0.0-SNAPSHOT.jar
```

启动后访问 `http://localhost:8080/#/login`，内置 3 个演示账号：

| 用户名 | 密码 | 角色 | 行级数据权限（RLS） |
| :--- | :--- | :--- | :--- |
| `admin` | `admin123` | `ADMIN` | 全量数据 + 权限/数据源/模型管理 |
| `east_mgr` | `123456` | `ANALYST` | 仅可见华东大区 (`region_id = R1`) |
| `north_mgr` | `123456` | `VIEWER` | 仅可见华东/华北 (`R1, R2`)，全站只读 |
