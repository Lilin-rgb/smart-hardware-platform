package com.hardware.platform.service;

import com.hardware.platform.common.BizException;
import com.hardware.platform.config.AlertProperties;
import com.hardware.platform.dto.ThresholdRequest;
import com.hardware.platform.dto.ThresholdVO;
import com.hardware.platform.mapper.DeviceMapper;
import com.hardware.platform.mapper.ThresholdMapper;
import org.springframework.stereotype.Service;

@Service
public class ThresholdService {

    private final ThresholdMapper thresholdMapper;
    private final DeviceMapper deviceMapper;
    private final AlertProperties properties;
    private final AlertService alertService;

    public ThresholdService(ThresholdMapper thresholdMapper, DeviceMapper deviceMapper,
                            AlertProperties properties, AlertService alertService) {
        this.thresholdMapper = thresholdMapper;
        this.deviceMapper = deviceMapper;
        this.properties = properties;
        this.alertService = alertService;
    }

    public ThresholdVO get(String deviceId) {
        requireDevice(deviceId);
        ThresholdRequest custom = thresholdMapper.find(deviceId);
        return custom == null ? defaults() : new ThresholdVO(true, custom);
    }

    public ThresholdVO update(String deviceId, ThresholdRequest limits) {
        requireDevice(deviceId);
        thresholdMapper.save(deviceId, limits);
        alertService.clearState(deviceId);
        return new ThresholdVO(true, limits);
    }

    public ThresholdVO reset(String deviceId) {
        requireDevice(deviceId);
        thresholdMapper.delete(deviceId);
        alertService.clearState(deviceId);
        return defaults();
    }

    private void requireDevice(String deviceId) {
        if (deviceMapper.find(deviceId) == null) {
            throw new BizException(DeviceService.DEVICE_NOT_FOUND, "设备不存在");
        }
    }

    private ThresholdVO defaults() {
        return new ThresholdVO(false, new ThresholdRequest(
                properties.getTemperature().getMin(), properties.getTemperature().getMax(),
                properties.getHumidity().getMin(), properties.getHumidity().getMax()));
    }
}
