package com.hardware.platform.dto;

/**
 * 编辑设备请求体（对应 PUT /api/devices/{deviceId}）。
 */
public class DeviceUpdateRequest {

    private String name;
    private String location;

    public DeviceUpdateRequest() {
    }

    public DeviceUpdateRequest(String name, String location) {
        this.name = name;
        this.location = location;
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
