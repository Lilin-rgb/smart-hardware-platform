package com.hardware.platform.dto;

import com.hardware.platform.common.RequestBean;
import org.springframework.validation.Errors;

public class DeviceUpdateRequest implements RequestBean {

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

    @Override
    public void validate(Errors errors) {
        InputLimits.validateLabel(errors, name, location);
    }
}
