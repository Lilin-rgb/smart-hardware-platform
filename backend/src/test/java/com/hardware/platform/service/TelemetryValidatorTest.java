package com.hardware.platform.service;

import com.hardware.platform.dto.TelemetryRequest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 遥测数据校验器单元测试：覆盖正常值、边界值、超范围与空值丢弃规则。
 */
class TelemetryValidatorTest {

    private final TelemetryValidator validator = new TelemetryValidator();

    @Test
    @DisplayName("合法温湿度与边界值应通过校验")
    void shouldPassValidAndBoundaryValues() {
        assertTrue(validator.validate(new TelemetryRequest(
                "DEV-001", new BigDecimal("25.3"), new BigDecimal("58.2"), 1732900000000L
        )).isEmpty());

        // 温度下限 -40℃，湿度下限 0%
        assertTrue(validator.validate(new TelemetryRequest(
                "DEV-001", new BigDecimal("-40.0"), new BigDecimal("0.0"), 1732900000000L
        )).isEmpty());

        // 温度上限 80℃，湿度上限 100%
        assertTrue(validator.validate(new TelemetryRequest(
                "DEV-001", new BigDecimal("80.0"), new BigDecimal("100.0"), 1732900000000L
        )).isEmpty());
    }

    @Test
    @DisplayName("温度低于 -40℃ 或高于 80℃ 应被拒绝")
    void shouldRejectOutOfRangeTemperature() {
        assertTrue(validator.validate(new TelemetryRequest(
                "DEV-001", new BigDecimal("-40.01"), new BigDecimal("50.0"), 1732900000000L
        )).isPresent());

        assertTrue(validator.validate(new TelemetryRequest(
                "DEV-001", new BigDecimal("80.01"), new BigDecimal("50.0"), 1732900000000L
        )).isPresent());
    }

    @Test
    @DisplayName("湿度低于 0% 或高于 100% 应被拒绝")
    void shouldRejectOutOfRangeHumidity() {
        assertTrue(validator.validate(new TelemetryRequest(
                "DEV-001", new BigDecimal("25.0"), new BigDecimal("-0.1"), 1732900000000L
        )).isPresent());

        assertTrue(validator.validate(new TelemetryRequest(
                "DEV-001", new BigDecimal("25.0"), new BigDecimal("100.1"), 1732900000000L
        )).isPresent());
    }

    @Test
    @DisplayName("关键字段为空或非法时间戳应被拒绝")
    void shouldRejectNullOrBlankFields() {
        assertTrue(validator.validate(null).isPresent());
        assertTrue(validator.validate(new TelemetryRequest(
                null, new BigDecimal("25.0"), new BigDecimal("55.0"), 1732900000000L
        )).isPresent());
        assertTrue(validator.validate(new TelemetryRequest(
                "   ", new BigDecimal("25.0"), new BigDecimal("55.0"), 1732900000000L
        )).isPresent());
        assertTrue(validator.validate(new TelemetryRequest(
                "DEV-001", null, new BigDecimal("55.0"), 1732900000000L
        )).isPresent());
        assertTrue(validator.validate(new TelemetryRequest(
                "DEV-001", new BigDecimal("25.0"), null, 1732900000000L
        )).isPresent());
        assertTrue(validator.validate(new TelemetryRequest(
                "DEV-001", new BigDecimal("25.0"), new BigDecimal("55.0"), null
        )).isPresent());
        assertTrue(validator.validate(new TelemetryRequest(
                "DEV-001", new BigDecimal("25.0"), new BigDecimal("55.0"), 0L
        )).isPresent());
    }

    @Test
    void shouldRejectDeviceOrTimeThatCannotFitDatabase() {
        assertTrue(validator.validate(new TelemetryRequest(
                "x".repeat(65), BigDecimal.ZERO, BigDecimal.ONE, 1732900000000L)).isPresent());
        assertTrue(validator.validate(new TelemetryRequest(
                "DEV-001", BigDecimal.ZERO, BigDecimal.ONE, Long.MAX_VALUE)).isPresent());
    }
}
