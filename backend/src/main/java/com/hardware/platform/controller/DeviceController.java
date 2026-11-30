package com.hardware.platform.controller;

import com.hardware.platform.common.ApiResponse;
import com.hardware.platform.common.DateTimeParser;
import com.hardware.platform.dto.DeviceLatestVO;
import com.hardware.platform.dto.DeviceVO;
import com.hardware.platform.entity.Telemetry;
import com.hardware.platform.service.TelemetryService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 设备与历史数据查询接口。
 */
@RestController
@RequestMapping("/api/devices")
public class DeviceController {

    private final TelemetryService telemetryService;

    public DeviceController(TelemetryService telemetryService) {
        this.telemetryService = telemetryService;
    }

    /**
     * 设备列表及实时在线状态（90 秒未上报即判 offline）。
     */
    @GetMapping
    public ApiResponse<List<DeviceVO>> listDevices() {
        return ApiResponse.ok(telemetryService.listDevices());
    }

    /**
     * 每台设备最新一条温湿度数据（附带前一条数值，便于计算趋势箭头）。
     */
    @GetMapping("/latest")
    public ApiResponse<List<DeviceLatestVO>> getLatestAll() {
        return ApiResponse.ok(telemetryService.getLatestForAllDevices());
    }

    /**
     * 按时间范围查询指定设备的历史曲线数据。
     * start / end 支持 ISO-8601、yyyy-MM-dd HH:mm:ss 或 13 位毫秒时间戳；省略时默认查近 1 小时。
     */
    @GetMapping("/{deviceId}/history")
    public ApiResponse<List<Telemetry>> getHistory(
            @PathVariable("deviceId") String deviceId,
            @RequestParam(value = "start", required = false) String start,
            @RequestParam(value = "end", required = false) String end,
            @RequestParam(value = "limit", required = false) Integer limit) {
        LocalDateTime startTime = DateTimeParser.parseFlexible(start);
        LocalDateTime endTime = DateTimeParser.parseFlexible(end);
        return ApiResponse.ok(telemetryService.getHistory(deviceId.trim(), startTime, endTime, limit));
    }

    /**
     * 查询指定设备最新 N 条记录（默认 20 条，按时间倒序），供看板最近数据表展示。
     */
    @GetMapping("/{deviceId}/recent")
    public ApiResponse<List<Telemetry>> getRecent(
            @PathVariable("deviceId") String deviceId,
            @RequestParam(value = "limit", required = false, defaultValue = "20") Integer limit) {
        return ApiResponse.ok(telemetryService.getRecent(deviceId.trim(), limit));
    }
}
