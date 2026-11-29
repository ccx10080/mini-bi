# Mini-BI 现代精简版多维自助分析系统：页面原型与 API 设计文档

> 架构基线：**单 JAR 极简部署**（`mini-bi-server`：Spring Boot 3 + JDK 21 虚拟线程 + Caffeine + H2 文件库 + 嵌入式 DuckDB + `mini-olap-engine`；前端：Vue 3 + TypeScript + Vite + Element Plus + AntV S2 + ECharts 5，构建产物内嵌至 `resources/static/`）。

---

## 第一部分：前端页面原型与交互设计

### 1. 整体视觉与导航规范

- **设计风格**：现代浅色极简 SaaS 风格（参考 Lightdash / Metabase / Linear）。主背景 `#F5F7FB`，卡片 `#FFFFFF`，1px 柔和边框 `#E2E8F0`，主强调色 `#2563EB`，所有数值列统一启用 `font-variant-numeric: tabular-nums` 等宽数字对齐。
- **全局框架**：左侧可折叠精简导航栏（宽度 `200px` / 折叠 `56px`），仅保留 **3 个一级菜单** + 顶部全局上下文条：
  1. **数据与模型**（数据源接入 + 语义模型配置）
  2. **多维探索**（自助分析工作台，核心高频页）
  3. **仪表盘**（自由栅格看板与分享）

---

### 2. 页面一：数据与语义模型管理（合并原“数据源 / 数据集 / 立方体”）

**解决痛点**：消除睿思BI三层建模割裂与频繁同步字段的问题，用户一次配置即可直接探索。

#### 2.1 布局结构（左右分栏）
- **左侧栏（`260px`）**：
  - 顶部“+ 新建数据源”与“上传 CSV / Parquet 到内置 DuckDB”快捷按钮。
  - 数据源列表（默认置顶**内置 DuckDB 分析库**，下方列外部 MySQL / PostgreSQL / ClickHouse 连接）及对应语义模型列表。
- **右侧主区（双 Tab）**：
  - **Tab A：表关联画布（星型模型）**
    - 选择事实主表（`master`），点击“+ 关联维表”添加 `LEFT / INNER JOIN` 关系，支持一键预览前 50 行样本数据。
  - **Tab B：语义字段配置（维度 & 指标）**
    - 自动扫描主表与关联维表字段，按类型自动归类为**维度**（时间 / 文本）与**指标**（数值），支持拖拽调整归类。
    - 表格内联编辑：中文展示名、时间粒度格式（`yyyyMM` / `yyyyMMdd`）、维度层级组（如 `大区 → 城市` 用于一键下钻）、默认聚合方式（`SUM / AVG / COUNT`）、显示格式（`#,##0.00` / `0.00%`）与单位倍率（`1` / `10000` 万）。
    - 支持“+ 新建计算指标”（白名单表达式校验，如 `SUM(profit) / SUM(amount)`）。

---

### 3. 页面二：自助多维探索工作台（核心页面）

**解决痛点**：彻底替代睿思BI的 jQuery 右键菜单与孤立 Tab，采用显式**字段胶囊（Pills）+ 统一探索画布**。

#### 3.1 布局结构（三段式工作台）
- **顶部工具栏（`48px`）**：
  - 左侧：语义模型切换下拉框 + 预留 **AI 自然语言问数输入框**（后续接 Text2DSL 自动填充胶囊）。
  - 右侧：缓存命中状态徽标（Caffeine 命中耗时）、“查看 SQL”按钮、“导出 CSV/Excel”、“保存为分析卡片”。
- **左侧字段面板（`240px`）**：
  - 搜索框 + 上下分组展示当前模型的**维度（蓝色标签，含层级组折叠）**与**指标（绿色标签）**，支持直接拖拽到右侧槽位或双击自动填入。
- **右侧探索主区**：
  - **1. 胶囊配置区（Shelf）**：四行清晰槽位，支持 `vuedraggable` 拖拽排序与跨槽移动：
    - **行维度（Rows）**：展示已选维度胶囊；点击胶囊弹出轻量 Popover（切换升/降序、开启小计/合计、Top-N 截断、值筛选）。
    - **列维度（Cols）**：同上，点击胶囊支持“与行维度一键互换”。
    - **指标（Values）**：点击胶囊弹出 Popover，直接勾选**同比（`tb`）、环比（`hb`）、上期（`sq`）、同期（`tq`）、增减额（`zje`）、占比（`zb`）、降序排名（`jxpm`）、移动平均（`ydpj`）**以及条件预警色阶。
    - **筛选器（Filters）**：全局时间范围选择器（如 `2025-01 ~ 2025-06`）与维度多选条件。
  - **2. 视图切换与下钻面包屑条（`40px`）**：
    - 左侧：**下钻面包屑**（如 `全部大区 / 华东 / 上海`，点击任意层级即时上卷）。
    - 右侧：**可视化类型切换器**（同一份配置无损切换：`交叉表` / `折线图` / `柱状图` / `饼图` / `指标卡`）。
  - **3. 统一结果画布**：
    - **交叉表模式**：采用 **AntV S2**（Canvas 渲染），支持冻结行/列头、自动小计/总计行、拖拽列宽、红绿预警标识；**单击任意指标单元格**右侧滑出**明细穿透抽屉（Drawer）**。
    - **图表模式**：采用 **ECharts 5**，点击柱子/折点/扇区直接触发维度下钻。
  - **4. 明细穿透抽屉（右侧滑出，宽度 `60%`）**：
    - 顶部展示当前切片标签（如 `大区=华东`、`月份=202502`），分页展示底层原始明细并支持导出 CSV。

---

### 4. 页面三：自助仪表盘看板（Dashboard）

- **顶部全局筛选栏**：绑定跨卡片共享的日期范围与核心维度筛选器，修改后联动刷新页面内所有关联卡片。
- **自由栅格画布**：基于 `grid-layout-plus` 实现 12 列响应式栅格；编辑态可从右侧“已保存分析卡片库”拖入画布并自由缩放位置，预览态隐藏边框工具条并支持单卡全屏查看与手动刷新。

---

## 第二部分：前后端 REST API 接口设计规范

### 1. 通用约定

- **基础路径**：`/api/v1`
- **认证与权限**：通过标准 `Authorization: Bearer <token>`（或 Session）识别当前用户，后端自动从权限上下文解析 `rowPermissions` 并下推至 `SqlBuilder`，**禁止前端透传或覆盖行级权限**。
- **统一响应封装**：

```json
{
  "code": 0,
  "message": "ok",
  "data": {},
  "meta": {
    "elapsedMs": 12,
    "cacheHit": true,
    "engine": "duckdb"
  }
}
```

- **标准错误码**：`0` 成功；`40001` 参数校验/非法标识符；`40301` 无数据权限；`40401` 模型或卡片不存在；`50001` 底层 SQL 执行超时或数据库异常。

---

### 2. 数据源与文件入库接口

| 方法 | 路径 | 说明 |
| :--- | :--- | :--- |
| `GET` | `/api/v1/datasources` | 获取全部数据源（含内置 DuckDB 与外部 JDBC 数据源） |
| `POST` | `/api/v1/datasources` | 新增外部数据源（密码加密存储于 H2） |
| `POST` | `/api/v1/datasources/test` | 测试数据源连通性 |
| `GET` | `/api/v1/datasources/{dsId}/tables` | 列出指定数据源下的物理表与字段元信息 |
| `POST` | `/api/v1/datasources/duckdb/upload` | `multipart/form-data` 上传 CSV / Parquet 文件，自动建表导入嵌入式 DuckDB |

---

### 3. 语义分析模型接口（合并 Dataset + Cube）

| 方法 | 路径 | 说明 |
| :--- | :--- | :--- |
| `GET` | `/api/v1/models` | 获取语义模型列表 |
| `GET` | `/api/v1/models/{modelId}` | 获取模型完整详情（星型 `joins`、维度列表、层级组、指标列表） |
| `POST` | `/api/v1/models` | 创建语义模型并刷新 Caffeine 元数据缓存 |
| `PUT` | `/api/v1/models/{modelId}` | 更新语义模型，并自动失效该模型关联的查询结果缓存 |
| `DELETE` | `/api/v1/models/{modelId}` | 删除语义模型 |

**模型配置数据结构示例（`POST /api/v1/models`）**：

```json
{
  "modelName": "销售分析模型",
  "dsId": "builtin_duckdb",
  "masterTable": "fact_sales",
  "joins": [
    { "masterCol": "region_id", "refTable": "dim_region", "refKey": "region_id", "joinType": "left" }
  ],
  "dimensions": [
    {
      "dimId": "d_region",
      "label": "大区",
      "type": "frd",
      "tableName": "fact_sales",
      "colName": "region_id",
      "codeTableName": "dim_region",
      "codeKeyCol": "region_id",
      "codeNameCol": "region_name",
      "hierarchyGroup": "geo"
    },
    {
      "dimId": "d_ym",
      "label": "月份",
      "type": "month",
      "tableName": "fact_sales",
      "colName": "ym",
      "dateFormat": "yyyyMM"
    }
  ],
  "metrics": [
    {
      "metricId": "m_sales",
      "label": "销售额",
      "tableName": "fact_sales",
      "colName": "amount",
      "aggre": "sum",
      "formatPattern": "#,##0.00",
      "rate": 10000,
      "unit": "元"
    }
  ]
}
```

---

### 4. 多维分析核心查询接口（对接 `mini-olap-engine`）

> **安全原则**：请求体仅传 `modelId`、`dimId`、`metricId` 等语义 ID，后端从 `MetaRepository` 查表解析真实物理字段，彻底杜绝前端伪造表名/列名。

#### 4.1 多维交叉表查询：`POST /api/v1/olap/table`

**请求体**：
```json
{
  "modelId": "model_sales_demo",
  "rows": [
    { "dimId": "d_region", "sortOrder": "asc", "subtotal": true },
    { "dimId": "d_city", "sortOrder": "asc" }
  ],
  "cols": [
    { "dimId": "d_ym", "sortOrder": "asc", "startVal": "202502", "endVal": "202503" }
  ],
  "metrics": [
    {
      "metricId": "m_sales",
      "computes": ["hb", "tb", "zb", "jxpm"],
      "having": { "operator": ">=", "val1": 10.0 }
    }
  ],
  "filters": [
    { "dimId": "d_category", "vals": ["C1", "C2"] }
  ],
  "responseMode": "pivot"
}
```
- `responseMode`：
  - `"pivot"`：返回 `OlapTableResult`（`rowLevel`、`colLevel`、`header[][]`、`datas[][]`），适合直接渲染或兼容老前端；
  - `"flat"`：返回经过算子计算与窗口回滤后的扁平 `rows[]` + 字段元配置，直接喂给前端 **AntV S2** 做客户端透视。

#### 4.2 多维图表查询：`POST /api/v1/olap/chart`

**请求体**：
```json
{
  "modelId": "model_sales_demo",
  "chartType": "line",
  "xDim": { "dimId": "d_ym", "sortOrder": "asc", "startVal": "202501", "endVal": "202506" },
  "seriesDim": { "dimId": "d_region", "sortOrder": "asc" },
  "metric": { "metricId": "m_sales" },
  "filters": []
}
```
- **响应 `data`**：直接返回标准 ECharts `option` 结构（`tooltip`、`legend`、`xAxis`、`yAxis`、`series`）。

#### 4.3 单元格明细穿透：`POST /api/v1/olap/detail`

**请求体**：
```json
{
  "modelId": "model_sales_demo",
  "slice": { "d_region": "R1", "d_city": "上海", "d_ym": "202502" },
  "page": 1,
  "pageSize": 50
}
```
- **响应 `data`**：`{ "total": 128, "columns": [...], "rows": [...] }`，后端强制叠加当前用户的行级数据权限。

#### 4.4 导出接口：`POST /api/v1/olap/export`
- 接收与 `/olap/table` 相同的查询 JSON + `format: "csv" | "xlsx"`，流式写出文件下载响应，限制单次导出最大行数（默认 `50,000` 行）。

---

### 5. 分析卡片、仪表盘与运维治理接口

| 方法 | 路径 | 说明 |
| :--- | :--- | :--- |
| `GET` | `/api/v1/cards` | 获取已保存的分析卡片列表（交叉表/图表配置） |
| `POST` | `/api/v1/cards` | 保存当前探索状态为可复用分析卡片 |
| `PUT` / `DELETE` | `/api/v1/cards/{cardId}` | 更新或删除分析卡片 |
| `GET` | `/api/v1/dashboards` | 获取仪表盘列表 |
| `GET` / `POST` / `PUT` | `/api/v1/dashboards/{id}` | 读取或保存仪表盘（含 `grid-layout-plus` 坐标数组与全局筛选器绑定关系） |
| `GET` | `/api/v1/system/cache/stats` | 查看 Caffeine 本地缓存命中率、条目数与淘汰统计 |
| `POST` | `/api/v1/system/cache/invalidate` | 手动清空全部或指定 `modelId` 的查询缓存 |

---

## 第三部分：单 JAR 生产打包与目录约定

1. Vue 3 前端项目在 `mini-bi-web/vite.config.ts` 中将 `build.outDir` 指向 `../mini-bi-server/src/main/resources/static`。
2. 后端统一配置单页应用路由回退（非 `/api/**` 的路径转发至 `/index.html`），支持 Vue Router History 模式。
3. 最终交付仅需一个可执行 JAR 文件，运行期数据全部落盘在同级 `./data/` 目录（`meta.mv.db` + `olap.duckdb`），零外部中间件依赖。
