package com.hardware.platform.controller;

import com.hardware.platform.common.ApiResponse;
import com.hardware.platform.common.DateTimeParser;
import com.hardware.platform.dto.DeviceCreateRequest;
import com.hardware.platform.dto.DeviceLatestVO;
import com.hardware.platform.dto.DeviceUpdateRequest;
import com.hardware.platform.dto.DeviceVO;
import com.hardware.platform.entity.Telemetry;
import com.hardware.platform.service.DeviceService;
import com.hardware.platform.service.TelemetryService;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/devices")
public class DeviceController {

    private final TelemetryService telemetryService;
    private final DeviceService deviceService;

    public DeviceController(TelemetryService telemetryService, DeviceService deviceService) {
        this.telemetryService = telemetryService;
        this.deviceService = deviceService;
    }

    @GetMapping
    public ApiResponse<List<DeviceVO>> listDevices() {
        return ApiResponse.ok(telemetryService.listDevices());
    }

    @PostMapping
    public ApiResponse<DeviceVO> createDevice(@Validated @RequestBody DeviceCreateRequest request) {
        return ApiResponse.ok(deviceService.createDevice(request));
    }

    @PutMapping("/{deviceId}")
    public ApiResponse<DeviceVO> updateDevice(
            @PathVariable("deviceId") String deviceId,
            @Validated @RequestBody DeviceUpdateRequest request) {
        return ApiResponse.ok(deviceService.updateDevice(deviceId, request));
    }

    @DeleteMapping("/{deviceId}")
    public ApiResponse<Map<String, String>> deleteDevice(@PathVariable("deviceId") String deviceId) {
        deviceService.deleteDevice(deviceId);
        return ApiResponse.ok(Map.of("deletedDeviceId", deviceId.trim()));
    }

    @GetMapping("/latest")
    public ApiResponse<List<DeviceLatestVO>> getLatestAll() {
        return ApiResponse.ok(telemetryService.getLatestForAllDevices());
    }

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

    @GetMapping("/{deviceId}/recent")
    public ApiResponse<List<Telemetry>> getRecent(
            @PathVariable("deviceId") String deviceId,
            @RequestParam(value = "limit", required = false, defaultValue = "20") Integer limit) {
        return ApiResponse.ok(telemetryService.getRecent(deviceId.trim(), limit));
    }
}
