package com.hardware.platform.dto;

import com.hardware.platform.common.RequestBean;
import org.springframework.validation.Errors;

import java.math.BigDecimal;

public class TelemetryRequest implements RequestBean {

    private String deviceId;
    private BigDecimal temperature;
    private BigDecimal humidity;
    private Long timestamp;

    public TelemetryRequest() {
    }

    public TelemetryRequest(String deviceId, BigDecimal temperature, BigDecimal humidity, Long timestamp) {
        this.deviceId = deviceId;
        this.temperature = temperature;
        this.humidity = humidity;
        this.timestamp = timestamp;
    }

    public String getDeviceId() {
        return deviceId;
    }

    public void setDeviceId(String deviceId) {
        this.deviceId = deviceId;
    }

    public BigDecimal getTemperature() {
        return temperature;
    }

    public void setTemperature(BigDecimal temperature) {
        this.temperature = temperature;
    }

    public BigDecimal getHumidity() {
        return humidity;
    }

    public void setHumidity(BigDecimal humidity) {
        this.humidity = humidity;
    }

    public Long getTimestamp() {
        return timestamp;
    }

    public void setTimestamp(Long timestamp) {
        this.timestamp = timestamp;
    }

    @Override
    public void validate(Errors errors) {
        InputLimits.validateDeviceId(errors, deviceId);
        InputLimits.validateReading(errors, temperature, humidity);
        if (timestamp == null || timestamp <= 0 || timestamp > InputLimits.LAST_EPOCH_MS) {
            errors.reject("invalid", "采集时间必须为有效的正整数毫秒时间戳");
        }
    }
}
