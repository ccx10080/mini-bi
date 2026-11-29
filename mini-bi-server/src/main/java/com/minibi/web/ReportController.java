package com.minibi.web;

import com.minibi.meta.ReportRepository;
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
 * 分析报表/卡片的保存、打开、更新与删除接口。
 */
@RestController
@RequestMapping("/api/v1/reports")
public class ReportController {

    private final ReportRepository reportRepository;

    public ReportController(ReportRepository reportRepository) {
        this.reportRepository = reportRepository;
    }

    @GetMapping
    public Map<String, Object> list() {
        return ok("reports", reportRepository.listReports());
    }

    @GetMapping("/{reportId}")
    public Map<String, Object> get(@PathVariable("reportId") String reportId) {
        try {
            return ok("report", reportRepository.getReport(reportId));
        } catch (Exception e) {
            return fail(e.getMessage());
        }
    }

    @PostMapping
    public Map<String, Object> create(@RequestBody Map<String, Object> req) {
        try {
            return ok("report", reportRepository.saveReport(req));
        } catch (Exception e) {
            return fail(e.getMessage());
        }
    }

    @PutMapping("/{reportId}")
    public Map<String, Object> update(@PathVariable("reportId") String reportId,
                                      @RequestBody Map<String, Object> req) {
        try {
            req.put("report_id", reportId);
            return ok("report", reportRepository.saveReport(req));
        } catch (Exception e) {
            return fail(e.getMessage());
        }
    }

    @DeleteMapping("/{reportId}")
    public Map<String, Object> delete(@PathVariable("reportId") String reportId) {
        try {
            reportRepository.deleteReport(reportId);
            return ok("deleted", reportId);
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
