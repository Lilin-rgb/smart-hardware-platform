package com.hardware.platform.dto;

/**
 * 告警统计视图对象（对应 GET /api/alerts/stats）。
 */
public class AlertStatsVO {

    private String deviceId;
    private String date;
    private long todayCount;
    private long unresolvedCount;
    private long triggeredCount;
    private long ackedCount;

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

    public long getTodayCount() {
        return todayCount;
    }

    public void setTodayCount(long todayCount) {
        this.todayCount = todayCount;
    }

    public long getUnresolvedCount() {
        return unresolvedCount;
    }

    public void setUnresolvedCount(long unresolvedCount) {
        this.unresolvedCount = unresolvedCount;
    }

    public long getTriggeredCount() {
        return triggeredCount;
    }

    public void setTriggeredCount(long triggeredCount) {
        this.triggeredCount = triggeredCount;
    }

    public long getAckedCount() {
        return ackedCount;
    }

    public void setAckedCount(long ackedCount) {
        this.ackedCount = ackedCount;
    }
}
