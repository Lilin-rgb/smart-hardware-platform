package com.hardware.platform.dto;

import com.hardware.platform.common.RequestBean;
import org.springframework.validation.Errors;

public class DeviceCreateRequest implements RequestBean {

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

    @Override
    public void validate(Errors errors) {
        InputLimits.validateDeviceId(errors, deviceId);
        InputLimits.validateLabel(errors, name, location);
    }
}
