package com.hardware.platform.controller;

import com.hardware.platform.common.ApiResponse;
import com.hardware.platform.common.BizException;
import com.hardware.platform.common.DateTimeParser;
import com.hardware.platform.config.MqttProperties;
import com.hardware.platform.config.RedisConnectivityChecker;
import com.hardware.platform.dto.DailyStatsVO;
import com.hardware.platform.dto.IngestResult;
import com.hardware.platform.dto.SystemStatusVO;
import com.hardware.platform.dto.TelemetryPayload;
import com.hardware.platform.mqtt.MqttSubscriberService;
import com.hardware.platform.service.TelemetryService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 遥测上报、统计与系统连接状态接口。
 */
@RestController
@RequestMapping("/api")
public class TelemetryController {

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

    /**
     * HTTP 备用上报接口：当 MQTT Broker 不可用或硬件临时切换 HTTP 时使用，
     * 请求体与 MQTT Payload 完全一致，复用同一套校验与去重入库逻辑。
     */
    @PostMapping("/telemetry")
    public ApiResponse<Map<String, Object>> reportTelemetry(@RequestBody TelemetryPayload payload) {
        IngestResult result = telemetryService.ingest(payload, "HTTP");
        if (result.getStatus() == IngestResult.Status.INVALID) {
            throw new BizException(40003, result.getReason());
        }

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("status", result.getStatus().name());
        data.put("duplicate", result.getStatus() == IngestResult.Status.DUPLICATE);
        if (result.getTelemetry() != null) {
            data.put("id", result.getTelemetry().getId());
            data.put("deviceId", result.getTelemetry().getDeviceId());
            data.put("recordedAt", result.getTelemetry().getRecordedAt());
        }
        return ApiResponse.ok(data);
    }

    /**
     * 查询指定设备当日最大/最小/平均温湿度。
     */
    @GetMapping("/stats")
    public ApiResponse<DailyStatsVO> getTodayStats(@RequestParam("deviceId") String deviceId) {
        if (deviceId == null || deviceId.isBlank()) {
            throw new BizException(40002, "deviceId 不能为空");
        }
        return ApiResponse.ok(telemetryService.getTodayStats(deviceId.trim()));
    }

    /**
     * 系统连接状态接口：供前端顶部导航栏展示 MQTT 状态灯与基础连接诊断信息。
     */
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
