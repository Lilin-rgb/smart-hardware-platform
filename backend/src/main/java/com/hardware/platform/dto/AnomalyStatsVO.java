package com.hardware.platform.dto;

import java.time.LocalDateTime;

/**
 * 异常检测统计视图对象（对应 GET /api/anomalies/stats）。
 */
public class AnomalyStatsVO {

    private String deviceId;
    private String date;
    private long totalCount;
    private long todayCount;
    private long threeSigmaCount;
    private long isolationForestCount;
    private long bothCount;
    private LocalDateTime latestAnomalyAt;
    private int windowSize;
    private int minSamples;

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

    public long getTotalCount() {
        return totalCount;
    }

    public void setTotalCount(long totalCount) {
        this.totalCount = totalCount;
    }

    public long getTodayCount() {
        return todayCount;
    }

    public void setTodayCount(long todayCount) {
        this.todayCount = todayCount;
    }

    public long getThreeSigmaCount() {
        return threeSigmaCount;
    }

    public void setThreeSigmaCount(long threeSigmaCount) {
        this.threeSigmaCount = threeSigmaCount;
    }

    public long getIsolationForestCount() {
        return isolationForestCount;
    }

    public void setIsolationForestCount(long isolationForestCount) {
        this.isolationForestCount = isolationForestCount;
    }

    public long getBothCount() {
        return bothCount;
    }

    public void setBothCount(long bothCount) {
        this.bothCount = bothCount;
    }

    public LocalDateTime getLatestAnomalyAt() {
        return latestAnomalyAt;
    }

    public void setLatestAnomalyAt(LocalDateTime latestAnomalyAt) {
        this.latestAnomalyAt = latestAnomalyAt;
    }

    public int getWindowSize() {
        return windowSize;
    }

    public void setWindowSize(int windowSize) {
        this.windowSize = windowSize;
    }

    public int getMinSamples() {
        return minSamples;
    }

    public void setMinSamples(int minSamples) {
        this.minSamples = minSamples;
    }
}
