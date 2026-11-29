package com.minibi.web;

import com.minibi.meta.MetaRepository;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 语义分析模型完整 CRUD REST 控制器（H2 持久化 + Caffeine 缓存联动）。
 */
@RestController
@RequestMapping("/api/v1/models")
public class ModelController {

    private final MetaRepository metaRepository;

    public ModelController(MetaRepository metaRepository) {
        this.metaRepository = metaRepository;
    }

    @GetMapping
    public Map<String, Object> list() {
        return ok("models", metaRepository.listDatasets());
    }

    @GetMapping("/{modelId}")
    public Map<String, Object> get(@PathVariable("modelId") String modelId) {
        try {
            return ok("model", metaRepository.getModel(modelId));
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
