package com.hardware.platform.controller;

import com.hardware.platform.common.ApiResponse;
import com.hardware.platform.common.DateTimeParser;
import com.hardware.platform.dto.AnomalyStatsVO;
import com.hardware.platform.dto.PageVO;
import com.hardware.platform.entity.AnomalyRecord;
import com.hardware.platform.service.AnomalyDetectionService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;

@RestController
@RequestMapping("/api/anomalies")
public class AnomalyController {

    private final AnomalyDetectionService anomalyDetectionService;

    public AnomalyController(AnomalyDetectionService anomalyDetectionService) {
        this.anomalyDetectionService = anomalyDetectionService;
    }

    @GetMapping
    public ApiResponse<PageVO<AnomalyRecord>> listAnomalies(
            @RequestParam(value = "deviceId", required = false) String deviceId,
            @RequestParam(value = "method", required = false) String method,
            @RequestParam(value = "start", required = false) String start,
            @RequestParam(value = "end", required = false) String end,
            @RequestParam(value = "page", required = false, defaultValue = "1") Integer page,
            @RequestParam(value = "size", required = false, defaultValue = "20") Integer size) {
        LocalDateTime startTime = DateTimeParser.parseFlexible(start);
        LocalDateTime endTime = DateTimeParser.parseFlexible(end);
        return ApiResponse.ok(
                anomalyDetectionService.listAnomalies(deviceId, method, startTime, endTime, page, size)
        );
    }

    @GetMapping("/stats")
    public ApiResponse<AnomalyStatsVO> getAnomalyStats(
            @RequestParam(value = "deviceId", required = false) String deviceId) {
        return ApiResponse.ok(anomalyDetectionService.getAnomalyStats(deviceId));
    }
}
