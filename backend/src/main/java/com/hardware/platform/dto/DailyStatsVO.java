package com.hardware.platform.dto;

import java.math.BigDecimal;

/**
 * 当日温湿度统计视图对象（对应 GET /api/stats?deviceId=）。
 */
public class DailyStatsVO {

    private String deviceId;
    private String date;
    private long sampleCount;
    private BigDecimal maxTemperature;
    private BigDecimal minTemperature;
    private BigDecimal avgTemperature;
    private BigDecimal maxHumidity;
    private BigDecimal minHumidity;
    private BigDecimal avgHumidity;
    private long todayAlertCount;
    private long unresolvedAlertCount;

    public String getDeviceId() {
        return deviceId;
    }

    public void setDeviceId(String deviceId) {
        this.deviceId = deviceId;
    }

    public String getDate() {
        return date;
    }

    public void setDate(String date) {
        this.date = date;
    }

    public long getSampleCount() {
        return sampleCount;
    }

    public void setSampleCount(long sampleCount) {
        this.sampleCount = sampleCount;
    }

    public BigDecimal getMaxTemperature() {
        return maxTemperature;
    }

    public void setMaxTemperature(BigDecimal maxTemperature) {
        this.maxTemperature = maxTemperature;
    }

    public BigDecimal getMinTemperature() {
        return minTemperature;
    }

    public void setMinTemperature(BigDecimal minTemperature) {
        this.minTemperature = minTemperature;
    }

    public BigDecimal getAvgTemperature() {
        return avgTemperature;
    }

    public void setAvgTemperature(BigDecimal avgTemperature) {
        this.avgTemperature = avgTemperature;
    }

    public BigDecimal getMaxHumidity() {
        return maxHumidity;
    }

    public void setMaxHumidity(BigDecimal maxHumidity) {
        this.maxHumidity = maxHumidity;
    }

    public BigDecimal getMinHumidity() {
        return minHumidity;
    }

    public void setMinHumidity(BigDecimal minHumidity) {
        this.minHumidity = minHumidity;
    }

    public BigDecimal getAvgHumidity() {
        return avgHumidity;
    }

    public void setAvgHumidity(BigDecimal avgHumidity) {
        this.avgHumidity = avgHumidity;
    }

    public long getTodayAlertCount() {
        return todayAlertCount;
    }

    public void setTodayAlertCount(long todayAlertCount) {
        this.todayAlertCount = todayAlertCount;
    }

    public long getUnresolvedAlertCount() {
        return unresolvedAlertCount;
    }

    public void setUnresolvedAlertCount(long unresolvedAlertCount) {
        this.unresolvedAlertCount = unresolvedAlertCount;
    }
}
