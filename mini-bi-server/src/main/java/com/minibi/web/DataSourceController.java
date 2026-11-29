package com.minibi.web;

import com.minibi.meta.DataSourceRegistry;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 数据源管理、CSV 上传自动入库 DuckDB、物理表与字段探测接口。
 */
@RestController
@RequestMapping("/api/v1/datasources")
public class DataSourceController {

    private final DataSourceRegistry registry;

    public DataSourceController(DataSourceRegistry registry) {
        this.registry = registry;
    }

    @GetMapping
    public Map<String, Object> list() {
        return ok("datasources", registry.listDataSources());
    }

    @PostMapping
    public Map<String, Object> save(@RequestBody Map<String, Object> req) {
        try {
            return ok("datasource", registry.saveDataSource(req));
        } catch (Exception e) {
            return fail(e.getMessage());
        }
    }

    @DeleteMapping("/{dsId}")
    public Map<String, Object> delete(@PathVariable("dsId") String dsId) {
        try {
            registry.deleteDataSource(dsId);
            return ok("deleted", dsId);
        } catch (Exception e) {
            return fail(e.getMessage());
        }
    }

    @PostMapping("/test")
    public Map<String, Object> test(@RequestBody Map<String, Object> req) {
        try {
            String url = req.get("jdbc_url") == null ? "" : req.get("jdbc_url").toString();
            String user = req.get("username") == null ? "" : req.get("username").toString();
            String pwd = req.get("password") == null ? "" : req.get("password").toString();
            return ok("result", registry.testConnection(url, user, pwd));
        } catch (Exception e) {
            return fail(e.getMessage());
        }
    }

    @GetMapping("/{dsId}/tables")
    public Map<String, Object> listTables(@PathVariable("dsId") String dsId) {
        try {
            return ok("tables", registry.listTables(dsId));
        } catch (Exception e) {
            return fail(e.getMessage());
        }
    }

    @GetMapping("/{dsId}/tables/{tableName}/columns")
    public Map<String, Object> listColumns(@PathVariable("dsId") String dsId,
                                           @PathVariable("tableName") String tableName) {
        try {
            return ok("columns", registry.listTableColumns(dsId, tableName));
        } catch (Exception e) {
            return fail(e.getMessage());
        }
    }

    @GetMapping("/{dsId}/tables/{tableName}/preview")
    public Map<String, Object> preview(@PathVariable("dsId") String dsId,
                                       @PathVariable("tableName") String tableName,
                                       @RequestParam(value = "limit", defaultValue = "50") int limit) {
        try {
            return ok("preview", registry.previewTable(dsId, tableName, limit));
        } catch (Exception e) {
            return fail(e.getMessage());
        }
    }

    @PostMapping(value = "/duckdb/upload-csv", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Map<String, Object> uploadCsv(@RequestParam("file") MultipartFile file,
                                         @RequestParam("tableName") String tableName) {
        try {
            if (file.isEmpty()) {
                return fail("上传文件不能为空");
            }
            try (var in = file.getInputStream()) {
                return ok("imported", registry.importCsvToDuckDb(tableName, in));
            }
        } catch (Exception e) {
            return fail("CSV 导入失败：" + e.getMessage());
        }
    }

    private static Map<String, Object> ok(String key, Object value) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("ok", true);
        m.put(key, value);
        return m;
    }

    private static Map<String, Object> fail(String msg) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("ok", false);
        m.put("error", msg == null ? "操作失败" : msg);
        return m;
    }
}
