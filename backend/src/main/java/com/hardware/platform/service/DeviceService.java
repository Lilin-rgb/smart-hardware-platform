package com.hardware.platform.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.hardware.platform.common.BizException;
import com.hardware.platform.common.RequestBean;
import com.hardware.platform.dto.DeviceCreateRequest;
import com.hardware.platform.dto.DeviceUpdateRequest;
import com.hardware.platform.dto.DeviceVO;
import com.hardware.platform.entity.Device;
import com.hardware.platform.mapper.DeviceMapper;
import com.hardware.platform.mapper.TelemetryMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.SimpleErrors;

import java.time.Clock;
import java.time.LocalDateTime;

@Service
public class DeviceService {

    private static final Logger log = LoggerFactory.getLogger(DeviceService.class);
    private static final int INVALID_REQUEST = 40020;
    private static final int INVALID_DEVICE_ID = 40021;
    private static final int DUPLICATE_DEVICE = 40901;
    private static final int DEVICE_HAS_HISTORY = 40902;
    static final int DEVICE_NOT_FOUND = 40402;

    private final DeviceMapper deviceMapper;
    private final TelemetryMapper telemetryMapper;
    private final LatestTelemetryCache latestCache;
    private final Clock clock;
    private final long offlineThresholdSeconds;

    public DeviceService(DeviceMapper deviceMapper, TelemetryMapper telemetryMapper,
                         LatestTelemetryCache latestCache, Clock clock,
                         @Value("${platform.device-offline-seconds}") long offlineThresholdSeconds) {
        this.deviceMapper = deviceMapper;
        this.telemetryMapper = telemetryMapper;
        this.latestCache = latestCache;
        this.clock = clock;
        this.offlineThresholdSeconds = offlineThresholdSeconds;
    }

    public DeviceVO createDevice(DeviceCreateRequest request) {
        validate(request);
        String deviceId = request.getDeviceId().trim();
        if (deviceMapper.selectOne(new LambdaQueryWrapper<Device>().eq(Device::getDeviceId, deviceId)) != null) {
            throw new BizException(DUPLICATE_DEVICE, "设备编号已存在");
        }

        LocalDateTime now = LocalDateTime.now(clock);
        Device device = new Device();
        device.setDeviceId(deviceId);
        device.setName(request.getName().trim());
        device.setLocation(cleanLocation(request.getLocation()));
        device.setStatus("offline");
        device.setCreatedAt(now);
        device.setUpdatedAt(now);

        try {
            deviceMapper.insert(device);
        } catch (DuplicateKeyException ex) {
            // 首次上报会自动登记，可能与人工新增同时发生。
            throw new BizException(DUPLICATE_DEVICE, "设备编号已存在");
        }
        log.info("[设备管理] 新增设备 deviceId={}", deviceId);
        return toVO(device);
    }

    @Transactional
    public DeviceVO updateDevice(String deviceId, DeviceUpdateRequest request) {
        validate(request);
        Device existing = lockDevice(deviceId);
        existing.setName(request.getName().trim());
        existing.setLocation(cleanLocation(request.getLocation()));
        existing.setUpdatedAt(LocalDateTime.now(clock));
        deviceMapper.updateById(existing);
        log.info("[设备管理] 编辑设备 deviceId={}", existing.getDeviceId());
        return toVO(existing);
    }

    @Transactional
    public void deleteDevice(String deviceId) {
        Device existing = lockDevice(deviceId);
        String id = existing.getDeviceId();
        long telemetryCount = telemetryMapper.countByDeviceId(id);
        if (telemetryCount > 0) {
            throw new BizException(DEVICE_HAS_HISTORY, "设备已有 " + telemetryCount + " 条历史记录，无法删除");
        }
        deviceMapper.deleteById(existing.getId());
        latestCache.evict(id);
        log.info("[设备管理] 删除设备 deviceId={}", id);
    }

    private Device lockDevice(String deviceId) {
        if (deviceId == null || deviceId.isBlank()) {
            throw new BizException(INVALID_DEVICE_ID, "设备编号不能为空");
        }
        // 防止改名时覆盖并发上报的心跳，删除时也要保护历史数据检查。
        Device device = deviceMapper.selectOne(new LambdaQueryWrapper<Device>()
                .eq(Device::getDeviceId, deviceId.trim()).last("FOR UPDATE"));
        if (device == null) {
            throw new BizException(DEVICE_NOT_FOUND, "设备不存在");
        }
        return device;
    }

    private void validate(RequestBean request) {
        if (request == null) {
            throw new BizException(INVALID_REQUEST, "请求体不能为空");
        }
        SimpleErrors errors = new SimpleErrors(request);
        request.validate(errors);
        if (errors.hasErrors()) {
            throw new BizException(INVALID_REQUEST, errors.getAllErrors().get(0).getDefaultMessage());
        }
    }

    private String cleanLocation(String location) {
        return location == null ? "" : location.trim();
    }

    private DeviceVO toVO(Device device) {
        DeviceVO vo = new DeviceVO();
        vo.setDeviceId(device.getDeviceId());
        vo.setName(device.getName());
        vo.setLocation(device.getLocation());
        vo.setLastSeen(device.getLastSeen());
        LocalDateTime cutoff = LocalDateTime.now(clock).minusSeconds(offlineThresholdSeconds);
        boolean online = device.getLastSeen() != null && !device.getLastSeen().isBefore(cutoff);
        vo.setStatus(online ? "online" : "offline");
        return vo;
    }
}
