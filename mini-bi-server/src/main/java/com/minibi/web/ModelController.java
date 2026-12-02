package com.minibi.web;

import com.minibi.auth.AuthContext;
import com.minibi.auth.AuthRepository;
import com.minibi.auth.AuthUser;
import com.minibi.meta.MetaRepository;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 语义分析模型完整 CRUD REST 控制器（H2 持久化 + Caffeine 缓存联动 + 非管理员列级权限字段裁剪）。
 */
@RestController
@RequestMapping("/api/v1/models")
public class ModelController {

    private final MetaRepository metaRepository;
    private final AuthRepository authRepository;

    public ModelController(MetaRepository metaRepository, AuthRepository authRepository) {
        this.metaRepository = metaRepository;
        this.authRepository = authRepository;
    }

    @GetMapping
    public Map<String, Object> list() {
        return ok("models", metaRepository.listDatasets());
    }

    @SuppressWarnings("unchecked")
    @GetMapping("/{modelId}")
    public Map<String, Object> get(@PathVariable("modelId") String modelId) {
        try {
            Map<String, Object> model = new LinkedHashMap<>(metaRepository.getModel(modelId));
            AuthUser cur = AuthContext.get();
            if (cur != null && !cur.isAdmin() && model.get("fields") instanceof List) {
                Map<String, String> colPolicies = authRepository.getUserColumnPolicies(cur.userId(), modelId);
                if (!colPolicies.isEmpty()) {
                    List<Object> visibleFields = new ArrayList<>();
                    for (Object item : (List<?>) model.get("fields")) {
                        if (item instanceof Map<?, ?> f) {
                            String col = f.get("colName") == null ? "" : f.get("colName").toString().trim();
                            if ("HIDE".equals(colPolicies.get(col))) {
                                continue;
                            }
                        }
                        visibleFields.add(item);
                    }
                    model.put("fields", visibleFields);
                }
            }
            return ok("model", model);
        } catch (Exception e) {
            return fail(e.getMessage());
        }
    }

    @PostMapping
    public Map<String, Object> create(@RequestBody Map<String, Object> req) {
        try {
            return ok("model", metaRepository.saveModel(req));
        } catch (Exception e) {
            return fail(e.getMessage());
        }
    }

    @PutMapping("/{modelId}")
    public Map<String, Object> update(@PathVariable("modelId") String modelId,
                                      @RequestBody Map<String, Object> req) {
        try {
            req.put("dset_id", modelId);
            return ok("model", metaRepository.saveModel(req));
        } catch (Exception e) {
            return fail(e.getMessage());
        }
    }

    @DeleteMapping("/{modelId}")
    public Map<String, Object> delete(@PathVariable("modelId") String modelId) {
        try {
            metaRepository.deleteModel(modelId);
            return ok("deleted", modelId);
        } catch (Exception e) {
            return fail(e.getMessage());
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
