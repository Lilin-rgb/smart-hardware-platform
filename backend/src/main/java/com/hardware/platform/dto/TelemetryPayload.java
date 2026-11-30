package com.hardware.platform.dto;

import java.math.BigDecimal;

/**
 * 设备上报负载 DTO，MQTT 与 HTTP 备用接口共用同一结构：
 * {"deviceId":"DEV-001","temperature":25.3,"humidity":58.2,"timestamp":1732900000000}
 */
public class TelemetryPayload {

    private String deviceId;
    private BigDecimal temperature;
    private BigDecimal humidity;
    private Long timestamp;

    public TelemetryPayload() {
    }

    public TelemetryPayload(String deviceId, BigDecimal temperature, BigDecimal humidity, Long timestamp) {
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
    public String toString() {
        return "TelemetryPayload{" +
                "deviceId='" + deviceId + '\'' +
                ", temperature=" + temperature +
                ", humidity=" + humidity +
                ", timestamp=" + timestamp +
                '}';
    }
}
