package com.minibi.web;

import com.minibi.meta.DashboardRepository;
import com.minibi.meta.ReportRepository;
import com.minibi.meta.ShareRepository;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 个人工作台与资产分享协作 REST 接口。
 */
@RestController
@RequestMapping("/api/v1/workbench")
public class WorkbenchController {

    private final ReportRepository reportRepository;
    private final DashboardRepository dashboardRepository;
    private final ShareRepository shareRepository;

    public WorkbenchController(ReportRepository reportRepository,
                               DashboardRepository dashboardRepository,
                               ShareRepository shareRepository) {
        this.reportRepository = reportRepository;
        this.dashboardRepository = dashboardRepository;
        this.shareRepository = shareRepository;
    }

    /**
     * 获取当前登录用户的「我的工作台」聚合视图：我创建的探索/看板 + 他人分享给我的探索/看板。
     */
    @GetMapping
    public Map<String, Object> overview() {
        List<Map<String, Object>> allReports = reportRepository.listReports();
        List<Map<String, Object>> allDashboards = dashboardRepository.listDashboards();

        List<Map<String, Object>> myReports = new ArrayList<>();
        List<Map<String, Object>> sharedReports = new ArrayList<>();
        for (Map<String, Object> r : allReports) {
            if (Boolean.TRUE.equals(r.get("is_owner"))) {
                myReports.add(r);
            } else {
                sharedReports.add(r);
            }
        }

        List<Map<String, Object>> myDashboards = new ArrayList<>();
        List<Map<String, Object>> sharedDashboards = new ArrayList<>();
        for (Map<String, Object> d : allDashboards) {
            if (Boolean.TRUE.equals(d.get("is_owner"))) {
                myDashboards.add(d);
            } else {
                sharedDashboards.add(d);
            }
        }

        Map<String, Object> stats = new LinkedHashMap<>();
        stats.put("myReportCount", myReports.size());
        stats.put("myDashboardCount", myDashboards.size());
        stats.put("sharedReportCount", sharedReports.size());
        stats.put("sharedDashboardCount", sharedDashboards.size());

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        out.put("stats", stats);
        out.put("myReports", myReports);
        out.put("sharedReports", sharedReports);
        out.put("myDashboards", myDashboards);
        out.put("sharedDashboards", sharedDashboards);
        return out;
    }

    @GetMapping("/users")
    public Map<String, Object> shareableUsers() {
        return Map.of("ok", true, "users", shareRepository.listShareableUsers());
    }

    @GetMapping("/shares")
    public Map<String, Object> getShares(@RequestParam("assetType") String assetType,
                                         @RequestParam("assetId") String assetId) {
        try {
            return Map.of("ok", true, "share", shareRepository.getShareSettings(assetType, assetId));
        } catch (Exception e) {
            return fail(e.getMessage());
        }
    }

    @SuppressWarnings("unchecked")
    @PostMapping("/shares")
    public Map<String, Object> saveShares(@RequestBody Map<String, Object> req) {
        try {
            String assetType = req.get("assetType") == null ? "" : req.get("assetType").toString();
            String assetId = req.get("assetId") == null ? "" : req.get("assetId").toString();
            String shareScope = req.get("shareScope") == null ? "PRIVATE" : req.get("shareScope").toString();
            List<String> targetUsers = new ArrayList<>();
            if (req.get("targetUsers") instanceof List<?> raw) {
                for (Object item : raw) {
                    if (item != null) targetUsers.add(item.toString());
                }
            }
            return Map.of("ok", true, "share", shareRepository.saveShareSettings(assetType, assetId, shareScope, targetUsers));
        } catch (Exception e) {
            return fail(e.getMessage());
        }
    }

    private static Map<String, Object> fail(String msg) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("ok", false);
        m.put("error", msg == null ? "操作失败" : msg);
        return m;
    }
}
