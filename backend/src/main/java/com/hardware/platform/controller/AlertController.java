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

@RestController
@RequestMapping("/api/alerts")
public class AlertController {

    private final AlertService alertService;

    public AlertController(AlertService alertService) {
        this.alertService = alertService;
    }

    @GetMapping
    public ApiResponse<List<Alert>> listAlerts(
            @RequestParam(value = "deviceId", required = false) String deviceId,
            @RequestParam(value = "status", required = false) String status,
            @RequestParam(value = "limit", required = false, defaultValue = "20") Integer limit) {
        return ApiResponse.ok(alertService.listAlerts(deviceId, status, limit));
    }

    @PostMapping("/{id}/ack")
    public ApiResponse<Alert> acknowledgeAlert(@PathVariable("id") Long id) {
        return ApiResponse.ok(alertService.acknowledgeAlert(id));
    }

    @PostMapping("/{id}/resolve")
    public ApiResponse<Alert> resolveAlert(@PathVariable("id") Long id) {
        return ApiResponse.ok(alertService.resolveAlert(id));
    }

    @GetMapping("/stats")
    public ApiResponse<AlertStatsVO> getAlertStats(
            @RequestParam(value = "deviceId", required = false) String deviceId) {
        return ApiResponse.ok(alertService.getAlertStats(deviceId));
    }
}
