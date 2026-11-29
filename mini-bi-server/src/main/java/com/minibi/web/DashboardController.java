package com.minibi.web;

import com.minibi.meta.DashboardRepository;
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
 * 自由编排仪表盘 CRUD REST 控制器。
 */
@RestController
@RequestMapping("/api/v1/dashboards")
public class DashboardController {

    private final DashboardRepository dashboardRepository;

    public DashboardController(DashboardRepository dashboardRepository) {
        this.dashboardRepository = dashboardRepository;
    }

    @GetMapping
    public Map<String, Object> list() {
        return ok("dashboards", dashboardRepository.listDashboards());
    }

    @GetMapping("/{dashId}")
    public Map<String, Object> get(@PathVariable("dashId") String dashId) {
        try {
            return ok("dashboard", dashboardRepository.getDashboard(dashId));
        } catch (Exception e) {
            return fail(e.getMessage());
        }
    }

    @PostMapping
    public Map<String, Object> create(@RequestBody Map<String, Object> req) {
        try {
            return ok("dashboard", dashboardRepository.saveDashboard(req));
        } catch (Exception e) {
            return fail(e.getMessage());
        }
    }

    @PutMapping("/{dashId}")
    public Map<String, Object> update(@PathVariable("dashId") String dashId,
                                      @RequestBody Map<String, Object> req) {
        try {
            req.put("dash_id", dashId);
            return ok("dashboard", dashboardRepository.saveDashboard(req));
        } catch (Exception e) {
            return fail(e.getMessage());
        }
    }

    @DeleteMapping("/{dashId}")
    public Map<String, Object> delete(@PathVariable("dashId") String dashId) {
        try {
            dashboardRepository.deleteDashboard(dashId);
            return ok("deleted", dashId);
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
