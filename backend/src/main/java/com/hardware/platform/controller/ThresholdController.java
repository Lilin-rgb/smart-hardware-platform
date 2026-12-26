package com.hardware.platform.controller;

import com.hardware.platform.common.ApiResponse;
import com.hardware.platform.dto.ThresholdRequest;
import com.hardware.platform.dto.ThresholdVO;
import com.hardware.platform.service.ThresholdService;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/devices/{deviceId}/thresholds")
public class ThresholdController {

    private final ThresholdService thresholdService;

    public ThresholdController(ThresholdService thresholdService) {
        this.thresholdService = thresholdService;
    }

    @GetMapping
    public ApiResponse<ThresholdVO> get(@PathVariable("deviceId") String deviceId) {
        return ApiResponse.ok(thresholdService.get(deviceId));
    }

    @PutMapping
    public ApiResponse<ThresholdVO> update(
            @PathVariable("deviceId") String deviceId, @Validated @RequestBody ThresholdRequest limits) {
        return ApiResponse.ok(thresholdService.update(deviceId, limits));
    }

    @DeleteMapping
    public ApiResponse<ThresholdVO> reset(@PathVariable("deviceId") String deviceId) {
        return ApiResponse.ok(thresholdService.reset(deviceId));
    }
}
