package com.hardware.platform.controller;

import com.hardware.platform.common.ApiResponse;
import com.hardware.platform.common.BizException;
import com.hardware.platform.common.DateTimeParser;
import com.hardware.platform.config.MqttProperties;
import com.hardware.platform.config.RedisConnectivityChecker;
import com.hardware.platform.dto.DailyStatsVO;
import com.hardware.platform.dto.IngestResultVO;
import com.hardware.platform.dto.SystemStatusVO;
import com.hardware.platform.dto.TelemetryRequest;
import com.hardware.platform.mqtt.MqttSubscriberService;
import com.hardware.platform.service.TelemetryService;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

@RestController
@RequestMapping("/api")
public class TelemetryController {

    private static final int INVALID_PARAMETER = 40002;
    private static final int INVALID_TELEMETRY = 40003;

    private final TelemetryService telemetryService;
    private final MqttSubscriberService mqttSubscriberService;
    private final MqttProperties mqttProperties;
    private final RedisConnectivityChecker redisChecker;

    public TelemetryController(TelemetryService telemetryService,
                               MqttSubscriberService mqttSubscriberService,
                               MqttProperties mqttProperties,
                               RedisConnectivityChecker redisChecker) {
        this.telemetryService = telemetryService;
        this.mqttSubscriberService = mqttSubscriberService;
        this.mqttProperties = mqttProperties;
        this.redisChecker = redisChecker;
    }

    // HTTP 备用链路与 MQTT 使用相同的校验、去重和心跳逻辑。
    @PostMapping("/telemetry")
    public ApiResponse<Map<String, Object>> reportTelemetry(@Validated @RequestBody TelemetryRequest payload) {
        IngestResultVO result = telemetryService.ingest(payload, "HTTP");
        if (result.getStatus() == IngestResultVO.Status.INVALID) {
            throw new BizException(INVALID_TELEMETRY, result.getReason());
        }

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("status", result.getStatus().name());
        data.put("duplicate", result.getStatus() == IngestResultVO.Status.DUPLICATE);
        if (result.getTelemetry() != null) {
            data.put("id", result.getTelemetry().getId());
            data.put("deviceId", result.getTelemetry().getDeviceId());
            data.put("recordedAt", result.getTelemetry().getRecordedAt());
        }
        return ApiResponse.ok(data);
    }

    @GetMapping("/stats")
    public ApiResponse<DailyStatsVO> getTodayStats(@RequestParam("deviceId") String deviceId) {
        if (deviceId == null || deviceId.isBlank()) {
            throw new BizException(INVALID_PARAMETER, "设备编号不能为空");
        }
        return ApiResponse.ok(telemetryService.getTodayStats(deviceId.trim()));
    }

    @GetMapping("/system/status")
    public ApiResponse<SystemStatusVO> getSystemStatus() {
        SystemStatusVO vo = new SystemStatusVO();
        vo.setMqttConnected(mqttSubscriberService.isConnected());
        vo.setMqttBroker(mqttProperties.getBrokerUrl());
        vo.setMqttTopic(mqttProperties.getTopic());
        vo.setRedisConnected(redisChecker.isConnected());
        vo.setServerTime(LocalDateTime.now(DateTimeParser.DEFAULT_ZONE));
        return ApiResponse.ok(vo);
    }
}
