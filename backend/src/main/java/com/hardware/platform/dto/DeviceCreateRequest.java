package com.hardware.platform.dto;

/**
 * 新增设备请求体（对应 POST /api/devices）。
 */
public class DeviceCreateRequest {

    private String deviceId;
    private String name;
    private String location;

    public DeviceCreateRequest() {
    }

    public DeviceCreateRequest(String deviceId, String name, String location) {
        this.deviceId = deviceId;
        this.name = name;
        this.location = location;
    }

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
}
