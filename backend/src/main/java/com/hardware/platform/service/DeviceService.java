package com.hardware.platform.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.hardware.platform.common.BizException;
import com.hardware.platform.common.DateTimeParser;
import com.hardware.platform.dto.DeviceCreateRequest;
import com.hardware.platform.dto.DeviceUpdateRequest;
import com.hardware.platform.dto.DeviceVO;
import com.hardware.platform.entity.Device;
import com.hardware.platform.mapper.DeviceMapper;
import com.hardware.platform.mapper.TelemetryMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;

/**
 * 设备管理业务服务：负责设备的新增、编辑与带数据保护的删除。
 * 设计要点：
 * - deviceId 全局唯一（应用层校验 + 数据库唯一索引 uk_device_id 双保险）；
 * - 删除保护：只要该设备在 telemetry 表中存在历史遥测数据，就禁止删除并明确告知原因，避免孤儿时序数据。
 */
@Service
public class DeviceService {

    private static final Logger log = LoggerFactory.getLogger(DeviceService.class);

    private final DeviceMapper deviceMapper;
    private final TelemetryMapper telemetryMapper;
    private final LatestTelemetryCache latestCache;
    private final Clock clock;
    private final long offlineThresholdSeconds;

    @Autowired
    public DeviceService(DeviceMapper deviceMapper,
                         TelemetryMapper telemetryMapper,
                         LatestTelemetryCache latestCache,
                         @Value("${platform.device-offline-seconds:90}") long offlineThresholdSeconds) {
        this(deviceMapper, telemetryMapper, latestCache, Clock.system(DateTimeParser.DEFAULT_ZONE), offlineThresholdSeconds);
    }

    DeviceService(DeviceMapper deviceMapper,
                  TelemetryMapper telemetryMapper,
                  LatestTelemetryCache latestCache,
                  Clock clock,
                  long offlineThresholdSeconds) {
        this.deviceMapper = deviceMapper;
        this.telemetryMapper = telemetryMapper;
        this.latestCache = latestCache;
        this.clock = clock;
        this.offlineThresholdSeconds = offlineThresholdSeconds;
    }

    /**
     * 新增设备：校验 deviceId 与 name 非空、deviceId 唯一。
     */
    public DeviceVO createDevice(DeviceCreateRequest request) {
        if (request == null) {
            throw new BizException(40020, "请求体不能为空");
        }
        String deviceId = request.getDeviceId() == null ? "" : request.getDeviceId().trim();
        String name = request.getName() == null ? "" : request.getName().trim();
        String location = request.getLocation() == null ? "" : request.getLocation().trim();

        if (deviceId.isEmpty()) {
            throw new BizException(40021, "deviceId 不能为空");
        }
        if (deviceId.length() > 64) {
            throw new BizException(40021, "deviceId 长度不能超过 64 个字符");
        }
        if (name.isEmpty()) {
            throw new BizException(40022, "设备名称 name 不能为空");
        }
        if (name.length() > 128) {
            throw new BizException(40022, "设备名称长度不能超过 128 个字符");
        }
        if (location.length() > 128) {
            throw new BizException(40023, "部署位置长度不能超过 128 个字符");
        }

        Device existing = findByDeviceId(deviceId);
        if (existing != null) {
            throw new BizException(40901, "设备编号已存在，不能重复创建: " + deviceId);
        }

        LocalDateTime now = LocalDateTime.now(clock);
        Device device = new Device();
        device.setDeviceId(deviceId);
        device.setName(name);
        device.setLocation(location);
        device.setStatus("offline");
        device.setLastSeen(null);
        device.setCreatedAt(now);
        device.setUpdatedAt(now);

        try {
            deviceMapper.insert(device);
        } catch (DuplicateKeyException ex) {
            throw new BizException(40901, "设备编号已存在，不能重复创建: " + deviceId);
        }

        log.info("[设备管理] 新增设备成功: deviceId={}, name={}, location={}", deviceId, name, location);
        return toVO(device);
    }

    /**
     * 修改设备名称与部署位置。
     */
    public DeviceVO updateDevice(String deviceId, DeviceUpdateRequest request) {
        if (request == null) {
            throw new BizException(40020, "请求体不能为空");
        }
        String cleanId = deviceId == null ? "" : deviceId.trim();
        String name = request.getName() == null ? "" : request.getName().trim();
        String location = request.getLocation() == null ? "" : request.getLocation().trim();

        if (cleanId.isEmpty()) {
            throw new BizException(40021, "deviceId 不能为空");
        }
        if (name.isEmpty()) {
            throw new BizException(40022, "设备名称 name 不能为空");
        }
        if (name.length() > 128) {
            throw new BizException(40022, "设备名称长度不能超过 128 个字符");
        }
        if (location.length() > 128) {
            throw new BizException(40023, "部署位置长度不能超过 128 个字符");
        }

        Device existing = findByDeviceId(cleanId);
        if (existing == null) {
            throw new BizException(40402, "设备不存在: " + cleanId);
        }

        existing.setName(name);
        existing.setLocation(location);
        existing.setUpdatedAt(LocalDateTime.now(clock));
        deviceMapper.updateById(existing);

        log.info("[设备管理] 更新设备成功: deviceId={}, name={}, location={}", cleanId, name, location);
        return toVO(existing);
    }

    /**
     * 删除设备：若该设备已有遥测数据，拒绝删除并给出明确原因。
     */
    public void deleteDevice(String deviceId) {
        String cleanId = deviceId == null ? "" : deviceId.trim();
        if (cleanId.isEmpty()) {
            throw new BizException(40021, "deviceId 不能为空");
        }

        Device existing = findByDeviceId(cleanId);
        if (existing == null) {
            throw new BizException(40402, "设备不存在: " + cleanId);
        }

        long telemetryCount = telemetryMapper.countByDeviceId(cleanId);
        if (telemetryCount > 0) {
            throw new BizException(
                    40902,
                    "无法删除设备 " + cleanId + "：该设备已有 " + telemetryCount + " 条遥测历史数据，受数据完整性保护不允许删除"
            );
        }

        deviceMapper.deleteById(existing.getId());
        if (latestCache != null) {
            latestCache.evict(cleanId);
        }
        log.info("[设备管理] 删除设备成功: deviceId={}", cleanId);
    }

    private Device findByDeviceId(String deviceId) {
        return deviceMapper.selectOne(
                new LambdaQueryWrapper<Device>().eq(Device::getDeviceId, deviceId)
        );
    }

    private DeviceVO toVO(Device device) {
        DeviceVO vo = new DeviceVO();
        vo.setDeviceId(device.getDeviceId());
        vo.setName(device.getName());
        vo.setLocation(device.getLocation());
        vo.setLastSeen(device.getLastSeen());
        LocalDateTime now = LocalDateTime.now(clock);
        if (device.getLastSeen() != null
                && Duration.between(device.getLastSeen(), now).getSeconds() <= offlineThresholdSeconds) {
            vo.setStatus("online");
        } else {
            vo.setStatus("offline");
        }
        return vo;
    }
}
