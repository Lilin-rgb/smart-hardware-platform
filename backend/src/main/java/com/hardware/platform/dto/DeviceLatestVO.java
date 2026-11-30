package com.hardware.platform.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 设备最新数据视图对象：
 * 同时携带上一条记录的温湿度（prevTemperature / prevHumidity），
 * 让前端首次打开页面即可准确渲染「上升/下降/持平」趋势箭头，无需等两次轮询。
 */
public class DeviceLatestVO {

    private String deviceId;
    private String name;
    private String location;
    private String status;
    private LocalDateTime lastSeen;

    private BigDecimal temperature;
    private BigDecimal humidity;
    private LocalDateTime recordedAt;

    private BigDecimal prevTemperature;
    private BigDecimal prevHumidity;

    public String getDeviceId() {
        return deviceId;
    }

    public void setDeviceId(String deviceId) {
        this.deviceId = deviceId;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getLocation() {
        return location;
    }

    public void setLocation(String location) {
        this.location = location;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public LocalDateTime getLastSeen() {
        return lastSeen;
    }

    public void setLastSeen(LocalDateTime lastSeen) {
        this.lastSeen = lastSeen;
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
