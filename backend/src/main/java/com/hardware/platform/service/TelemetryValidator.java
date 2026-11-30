package com.hardware.platform.service;

import com.hardware.platform.dto.TelemetryPayload;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.Optional;

/**
 * 遥测数据校验器（纯逻辑组件，无外部依赖，便于单元测试完整覆盖）：
 * 规则与任务书第 5 节保持严格一致：
 * 1. deviceId、temperature、humidity、timestamp 均不可为空（deviceId 不可为空白，timestamp 必须 > 0）；
 * 2. 温度合法范围：[-40, 80] ℃（覆盖常见温湿度传感器的物理极限，过滤异常跳变）；
 * 3. 湿度合法范围：[0, 100] %RH。
 */
@Component
public class TelemetryValidator {

    public static final BigDecimal MIN_TEMPERATURE = new BigDecimal("-40");
    public static final BigDecimal MAX_TEMPERATURE = new BigDecimal("80");
    public static final BigDecimal MIN_HUMIDITY = BigDecimal.ZERO;
    public static final BigDecimal MAX_HUMIDITY = new BigDecimal("100");

    /**
     * 校验上报负载。
     *
     * @param payload 待校验的遥测数据
     * @return 校验通过返回 Optional.empty()；不通过返回具体拒绝原因
     */
    public Optional<String> validate(TelemetryPayload payload) {
        if (payload == null) {
            return Optional.of("上报数据体为空");
        }
        if (payload.getDeviceId() == null || payload.getDeviceId().isBlank()) {
            return Optional.of("deviceId 不能为空");
        }
        if (payload.getDeviceId().length() > 64) {
            return Optional.of("deviceId 长度超过 64 字符");
        }
        if (payload.getTemperature() == null) {
            return Optional.of("temperature 不能为空");
        }
        if (payload.getHumidity() == null) {
            return Optional.of("humidity 不能为空");
        }
        if (payload.getTimestamp() == null || payload.getTimestamp() <= 0) {
            return Optional.of("timestamp 必须为正整数毫秒时间戳");
        }
        if (payload.getTemperature().compareTo(MIN_TEMPERATURE) < 0
                || payload.getTemperature().compareTo(MAX_TEMPERATURE) > 0) {
            return Optional.of("温度超出合法范围 [-40, 80]℃: " + payload.getTemperature());
        }
        if (payload.getHumidity().compareTo(MIN_HUMIDITY) < 0
                || payload.getHumidity().compareTo(MAX_HUMIDITY) > 0) {
            return Optional.of("湿度超出合法范围 [0, 100]%: " + payload.getHumidity());
        }
        return Optional.empty();
    }
}
