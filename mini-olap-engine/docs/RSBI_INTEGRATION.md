# 在 `rsbi-os` 中接入 `mini-olap-engine` 替换 `ext3-1.5.jar`

## 1. 引入依赖

先在 `mini-olap-engine` 目录执行 `mvn install` 安装到本地仓库，然后在 `rsbi-os/pom.xml` 中加入：

```xml
<dependency>
    <groupId>com.miniolap</groupId>
    <artifactId>mini-olap-engine</artifactId>
    <version>1.0.0-SNAPSHOT</version>
</dependency>
```

## 2. 替换 `TableController.tableView()`

在 `rsbi-os` 的 `com.ruisitech.bi.web.bireport.TableController` 中，可以直接移除 `ExtContext`、`TableService.json2MV` 与 `CompPreviewService.buildMV` 调用，改用 `RsbiProtocolAdapter` + `OlapEngine`：

```java
package com.ruisitech.bi.web.bireport;

import com.alibaba.fastjson.JSONObject;
import com.miniolap.OlapEngine;
import com.miniolap.adapter.RsbiProtocolAdapter;
import com.miniolap.model.DatasetMeta;
import com.miniolap.model.OlapQuery;
import com.miniolap.pivot.OlapTableResult;
import com.miniolap.sql.SqlDialect;
import com.ruisitech.bi.entity.bireport.TableQueryDto;
import com.ruisitech.bi.entity.model.DataSource;
import com.ruisitech.bi.service.bireport.ModelCacheService;
import com.ruisitech.bi.service.model.DataSourceService;
import com.ruisitech.bi.util.BaseController;
import org.apache.log4j.Logger;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.ResponseBody;

import java.sql.Connection;

@Controller
@RequestMapping(value = "/bireport")
public class TableController extends BaseController {

    private static final Logger logger = Logger.getLogger(TableController.class);

    @Autowired
    private ModelCacheService cacheService;

    @Autowired
    private DataSourceService dataSourceService;

    private final OlapEngine olapEngine = new OlapEngine();

    @RequestMapping(value = "/TableView.action", method = RequestMethod.POST)
    public @ResponseBody Object tableView(@RequestBody TableQueryDto tableJson) {
        try {
            // 1. 适配 Dataset 元数据与 TableQueryDto
            JSONObject dsetJson = cacheService.getDset(tableJson.getDsetId());
            DatasetMeta meta = RsbiProtocolAdapter.toDatasetMeta(dsetJson);

            JSONObject queryMap = (JSONObject) JSONObject.toJSON(tableJson);
            OlapQuery query = RsbiProtocolAdapter.toOlapQuery(queryMap, meta.getMasterTable());

            // 2. 获取目标数据源并映射方言（生产环境建议替换为 HikariCP 连接池按 dsid 缓存）
            DataSource ds = cacheService.getDsource(tableJson.getDsid());
            SqlDialect dialect = RsbiProtocolAdapter.toDialect(ds.getLinkType());

            // 3. 执行参数化 SQL + 内存二次计算 + 透视树构建
            try (Connection conn = dataSourceService.getJDBC(ds)) {
                javax.sql.DataSource singleConnDs = new SingleConnectionDataSource(conn);
                OlapTableResult result = olapEngine.executeTable(query, meta, dialect, singleConnDs);
                return super.buildSucces(result);
            }
        } catch (Exception ex) {
            logger.error("表格展现出错", ex);
            return super.buildError(ex.getMessage());
        }
    }
}
```

> 注：前端 `rsbi-vue/src/view/bireport/ReportTable.vue` 直接消费 `resp.rows` 中的 `rowLevel`、`colLevel`、`header`、`datas`，与 `OlapTableResult` 字段完全一致，无需修改前端代码。
