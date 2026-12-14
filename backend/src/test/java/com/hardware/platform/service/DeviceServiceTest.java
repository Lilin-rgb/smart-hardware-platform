package com.hardware.platform.service;

import com.hardware.platform.common.BizException;
import com.hardware.platform.common.DateTimeParser;
import com.hardware.platform.dto.DeviceCreateRequest;
import com.hardware.platform.dto.DeviceUpdateRequest;
import com.hardware.platform.dto.DeviceVO;
import com.hardware.platform.entity.Device;
import com.hardware.platform.mapper.DeviceMapper;
import com.hardware.platform.mapper.TelemetryMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 设备管理服务单元测试：
 * 覆盖新增校验、重复 device_id 拒绝、更新设备与有遥测数据时的删除保护。
 */
@ExtendWith(MockitoExtension.class)
class DeviceServiceTest {

    @Mock
    private DeviceMapper deviceMapper;

    @Mock
    private TelemetryMapper telemetryMapper;

    @Mock
    private LatestTelemetryCache latestCache;

    private DeviceService deviceService;

    @BeforeEach
    void setUp() {
        Clock fixedClock = Clock.fixed(Instant.parse("2026-11-30T13:30:00Z"), DateTimeParser.DEFAULT_ZONE);
        deviceService = new DeviceService(deviceMapper, telemetryMapper, latestCache, fixedClock, 90L);
    }

    @Test
    @DisplayName("新增合法设备应成功写入并返回 offline 初始状态")
    void shouldCreateNewDevice() {
        when(deviceMapper.selectOne(any())).thenReturn(null);
        when(deviceMapper.insert(any(Device.class))).thenReturn(1);

        DeviceVO vo = deviceService.createDevice(new DeviceCreateRequest("DEV-002", "二楼温湿度节点", "201 实验室"));

        assertEquals("DEV-002", vo.getDeviceId());
        assertEquals("二楼温湿度节点", vo.getName());
        assertEquals("201 实验室", vo.getLocation());
        assertEquals("offline", vo.getStatus());
        verify(deviceMapper).insert(any(Device.class));
    }

    @Test
    @DisplayName("重复 device_id 新增应拒绝并抛出明确错误码")
    void shouldRejectDuplicateDeviceId() {
        Device existing = new Device();
        existing.setId(1L);
        existing.setDeviceId("DEV-001");
        when(deviceMapper.selectOne(any())).thenReturn(existing);

        BizException ex = assertThrows(
                BizException.class,
                () -> deviceService.createDevice(new DeviceCreateRequest("DEV-001", "重复设备", "工位"))
        );
        assertEquals(40901, ex.getCode());
        assertTrue(ex.getMessage().contains("已存在"));
        verify(deviceMapper, never()).insert(any(Device.class));
    }

    @Test
    @DisplayName("device_id 或 name 为空时应拒绝创建")
    void shouldRejectBlankDeviceIdOrName() {
        assertThrows(BizException.class,
                () -> deviceService.createDevice(new DeviceCreateRequest("   ", "节点", "机房")));
        assertThrows(BizException.class,
                () -> deviceService.createDevice(new DeviceCreateRequest("DEV-003", "", "机房")));
    }

    @Test
    @DisplayName("编辑已有设备应更新名称与部署位置")
    void shouldUpdateDeviceMetadata() {
        Device existing = new Device();
        existing.setId(2L);
        existing.setDeviceId("DEV-002");
        existing.setName("旧名称");
        existing.setLocation("旧位置");
        when(deviceMapper.selectOne(any())).thenReturn(existing);
        when(deviceMapper.updateById(any(Device.class))).thenReturn(1);

        DeviceVO vo = deviceService.updateDevice("DEV-002", new DeviceUpdateRequest("新名称", "新机房"));

        assertEquals("新名称", vo.getName());
        assertEquals("新机房", vo.getLocation());
        verify(deviceMapper).updateById(existing);
    }

    @Test
    @DisplayName("存在历史遥测数据的设备必须拒绝删除并说明原因")
    void shouldRejectDeleteWhenTelemetryExists() {
        Device existing = new Device();
        existing.setId(1L);
        existing.setDeviceId("DEV-001");
        when(deviceMapper.selectOne(any())).thenReturn(existing);
        when(telemetryMapper.countByDeviceId("DEV-001")).thenReturn(25L);

        BizException ex = assertThrows(BizException.class, () -> deviceService.deleteDevice("DEV-001"));

        assertEquals(40902, ex.getCode());
        assertTrue(ex.getMessage().contains("25"));
        verify(deviceMapper, never()).deleteById(any(Long.class));
    }

    @Test
    @DisplayName("无遥测数据的设备允许删除并同步清理缓存")
    void shouldDeleteDeviceWithoutTelemetry() {
        Device existing = new Device();
        existing.setId(3L);
        existing.setDeviceId("DEV-EMPTY");
        when(deviceMapper.selectOne(any())).thenReturn(existing);
        when(telemetryMapper.countByDeviceId("DEV-EMPTY")).thenReturn(0L);
        when(deviceMapper.deleteById(3L)).thenReturn(1);

        deviceService.deleteDevice("DEV-EMPTY");

        verify(deviceMapper).deleteById(3L);
        verify(latestCache).evict("DEV-EMPTY");
    }
}
