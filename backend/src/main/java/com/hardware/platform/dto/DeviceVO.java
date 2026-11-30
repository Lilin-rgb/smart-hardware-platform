package com.hardware.platform.dto;

import java.time.LocalDateTime;

/**
 * 设备列表视图对象：返回给前端的在线状态是基于 lastSeen 与当前时间差（<= 90 秒）实时计算的。
 */
public class DeviceVO {

    private String deviceId;
    private String name;
    private String location;
    private String status;
    private LocalDateTime lastSeen;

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
}
