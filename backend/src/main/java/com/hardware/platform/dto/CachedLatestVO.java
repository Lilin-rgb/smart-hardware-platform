package com.hardware.platform.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public class CachedLatestVO {

    private String deviceId;
    private BigDecimal temperature;
    private BigDecimal humidity;
    private LocalDateTime recordedAt;
    private BigDecimal prevTemperature;
    private BigDecimal prevHumidity;

    public CachedLatestVO() {
    }

    public CachedLatestVO(String deviceId,
                                 BigDecimal temperature,
                                 BigDecimal humidity,
                                 LocalDateTime recordedAt,
                                 BigDecimal prevTemperature,
                                 BigDecimal prevHumidity) {
        this.deviceId = deviceId;
        this.temperature = temperature;
        this.humidity = humidity;
        this.recordedAt = recordedAt;
        this.prevTemperature = prevTemperature;
        this.prevHumidity = prevHumidity;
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

    public LocalDateTime getRecordedAt() {
        return recordedAt;
    }

    public void setRecordedAt(LocalDateTime recordedAt) {
        this.recordedAt = recordedAt;
    }

    public BigDecimal getPrevTemperature() {
        return prevTemperature;
    }

    public void setPrevTemperature(BigDecimal prevTemperature) {
        this.prevTemperature = prevTemperature;
    }

    public BigDecimal getPrevHumidity() {
        return prevHumidity;
    }

    public void setPrevHumidity(BigDecimal prevHumidity) {
        this.prevHumidity = prevHumidity;
    }
}
