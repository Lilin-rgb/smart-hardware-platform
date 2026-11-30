package com.hardware.platform.service;

import com.hardware.platform.common.DateTimeParser;
import com.hardware.platform.dto.IngestResult;
import com.hardware.platform.dto.TelemetryPayload;
import com.hardware.platform.entity.Telemetry;
import com.hardware.platform.mapper.DeviceMapper;
import com.hardware.platform.mapper.TelemetryMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DuplicateKeyException;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 遥测核心服务单元测试：验证正常入库、非法丢弃、唯一索引重复去重和 90 秒在线判定。
 */
@ExtendWith(MockitoExtension.class)
class TelemetryServiceTest {

    @Mock
    private TelemetryMapper telemetryMapper;

    @Mock
    private DeviceMapper deviceMapper;

    private TelemetryService service;
    private Clock fixedClock;

    @BeforeEach
    void setUp() {
        fixedClock = Clock.fixed(Instant.parse("2026-11-29T13:30:00Z"), DateTimeParser.DEFAULT_ZONE);
        service = new TelemetryService(telemetryMapper, deviceMapper, new TelemetryValidator(), fixedClock, 90L);
    }

    @Test
    @DisplayName("合法上报应成功写入 telemetry 并刷新设备心跳")
    void shouldIngestValidPayload() {
        TelemetryPayload payload = new TelemetryPayload(
                "DEV-001", new BigDecimal("25.34"), new BigDecimal("58.20"), 1732900000000L
        );
        when(telemetryMapper.insert(any(Telemetry.class))).thenReturn(1);

        IngestResult result = service.ingest(payload, "MQTT");

        assertEquals(IngestResult.Status.ACCEPTED, result.getStatus());
        assertNotNull(result.getTelemetry());
        assertEquals("DEV-001", result.getTelemetry().getDeviceId());
        verify(telemetryMapper).insert(any(Telemetry.class));
        verify(deviceMapper).upsertHeartbeat(eq("DEV-001"), any(), any(), any(LocalDateTime.class));
    }

    @Test
    @DisplayName("超范围数据应直接丢弃且不触碰数据库")
    void shouldDiscardInvalidPayloadWithoutDbCall() {
        TelemetryPayload payload = new TelemetryPayload(
                "DEV-001", new BigDecimal("120.0"), new BigDecimal("55.0"), 1732900000000L
        );

        IngestResult result = service.ingest(payload, "HTTP");

        assertEquals(IngestResult.Status.INVALID, result.getStatus());
        verify(telemetryMapper, never()).insert(any(Telemetry.class));
        verify(deviceMapper, never()).upsertHeartbeat(any(), any(), any(), any());
    }

    @Test
    @DisplayName("同一 deviceId + timestamp 重复上报触发 DuplicateKeyException 时应优雅去重")
    void shouldDeduplicateOnDuplicateKeyException() {
        TelemetryPayload payload = new TelemetryPayload(
                "DEV-001", new BigDecimal("25.3"), new BigDecimal("58.2"), 1732900000000L
        );
        when(telemetryMapper.insert(any(Telemetry.class)))
                .thenThrow(new DuplicateKeyException("Duplicate entry for uk_device_recorded"));

        IngestResult result = service.ingest(payload, "MQTT");

        assertEquals(IngestResult.Status.DUPLICATE, result.getStatus());
        verify(deviceMapper, never()).upsertHeartbeat(any(), any(), any(), any());
    }

    @Test
    @DisplayName("90 秒内上报为 online，超过 90 秒或从未上报为 offline")
    void shouldComputeOnlineStatusWith90SecondRule() {
        LocalDateTime now = LocalDateTime.now(fixedClock);

        assertEquals("online", service.computeStatus(now.minusSeconds(10), now));
        assertEquals("online", service.computeStatus(now.minusSeconds(90), now));
        assertEquals("offline", service.computeStatus(now.minusSeconds(91), now));
        assertEquals("offline", service.computeStatus(null, now));
    }
}
