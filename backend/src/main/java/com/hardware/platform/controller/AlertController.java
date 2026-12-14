package com.hardware.platform.controller;

import com.hardware.platform.common.ApiResponse;
import com.hardware.platform.dto.AlertStatsVO;
import com.hardware.platform.entity.Alert;
import com.hardware.platform.service.AlertService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 告警管理接口：查询告警列表、确认告警、解决告警与告警统计。
 */
@RestController
@RequestMapping("/api/alerts")
public class AlertController {

    private final AlertService alertService;

    public AlertController(AlertService alertService) {
        this.alertService = alertService;
    }

    /**
     * 告警列表查询（最新触发在前），支持按 deviceId、status（TRIGGERED/ACKED/RESOLVED）过滤。
     */
    @GetMapping
    public ApiResponse<List<Alert>> listAlerts(
            @RequestParam(value = "deviceId", required = false) String deviceId,
            @RequestParam(value = "status", required = false) String status,
            @RequestParam(value = "limit", required = false, defaultValue = "20") Integer limit) {
        return ApiResponse.ok(alertService.listAlerts(deviceId, status, limit));
    }

    /**
     * 确认告警（TRIGGERED -> ACKED）。
     */
    @PostMapping("/{id}/ack")
    public ApiResponse<Alert> acknowledgeAlert(@PathVariable("id") Long id) {
        return ApiResponse.ok(alertService.acknowledgeAlert(id));
    }

    /**
     * 解决告警（TRIGGERED / ACKED -> RESOLVED）。
     */
    @PostMapping("/{id}/resolve")
    public ApiResponse<Alert> resolveAlert(@PathVariable("id") Long id) {
        return ApiResponse.ok(alertService.resolveAlert(id));
    }

    /**
     * 告警统计：当日告警数、未处理数（TRIGGERED + ACKED）、待确认数与已确认数。
     */
    @GetMapping("/stats")
    public ApiResponse<AlertStatsVO> getAlertStats(
            @RequestParam(value = "deviceId", required = false) String deviceId) {
        return ApiResponse.ok(alertService.getAlertStats(deviceId));
    }
}
