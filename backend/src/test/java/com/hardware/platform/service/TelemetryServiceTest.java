package com.hardware.platform.service;

import com.hardware.platform.common.DateTimeParser;
import com.hardware.platform.dto.AlertStatsVO;
import com.hardware.platform.dto.DailyStatsVO;
import com.hardware.platform.dto.DeviceVO;
import com.hardware.platform.dto.IngestResultVO;
import com.hardware.platform.dto.TelemetryRequest;
import com.hardware.platform.entity.Device;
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
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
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

    @Mock
    private LatestTelemetryCache cache;

    @Mock
    private AlertService alerts;

    @Mock
    private AnomalyDetectionService anomalies;

    private TelemetryService service;
    private Clock fixedClock;

    @BeforeEach
    void setUp() {
        fixedClock = Clock.fixed(Instant.parse("2026-11-29T13:30:00Z"), DateTimeParser.DEFAULT_ZONE);
        service = new TelemetryService(telemetryMapper, deviceMapper, new TelemetryValidator(),
                cache, alerts, anomalies, fixedClock, 90L);
    }

    @Test
    @DisplayName("合法上报应成功写入 telemetry 并刷新设备心跳")
    void shouldIngestValidPayload() {
        TelemetryRequest payload = new TelemetryRequest(
                "DEV-001", new BigDecimal("25.34"), new BigDecimal("58.20"), 1732900000000L
        );
        when(telemetryMapper.insert(any(Telemetry.class))).thenReturn(1);

        IngestResultVO result = service.ingest(payload, "MQTT");

        assertEquals(IngestResultVO.Status.ACCEPTED, result.getStatus());
        assertNotNull(result.getTelemetry());
        assertEquals("DEV-001", result.getTelemetry().getDeviceId());
        verify(telemetryMapper).insert(any(Telemetry.class));
        verify(deviceMapper).upsertHeartbeat(eq("DEV-001"), any(), any(), eq(LocalDateTime.now(fixedClock)));
        verify(cache).writeThrough(result.getTelemetry());
        verify(alerts).evaluate(result.getTelemetry());
        verify(anomalies).detectAsync(result.getTelemetry());
    }

    @Test
    @DisplayName("超范围数据应直接丢弃且不触碰数据库")
    void shouldDiscardInvalidPayloadWithoutDbCall() {
        TelemetryRequest payload = new TelemetryRequest(
                "DEV-001", new BigDecimal("120.0"), new BigDecimal("55.0"), 1732900000000L
        );

        IngestResultVO result = service.ingest(payload, "HTTP");

        assertEquals(IngestResultVO.Status.INVALID, result.getStatus());
        verify(telemetryMapper, never()).insert(any(Telemetry.class));
        verifyNoInteractions(deviceMapper, cache, alerts, anomalies);
    }

    @Test
    @DisplayName("同一 deviceId + timestamp 重复上报触发 DuplicateKeyException 时应优雅去重")
    void shouldDeduplicateOnDuplicateKeyException() {
        TelemetryRequest payload = new TelemetryRequest(
                "DEV-001", new BigDecimal("25.3"), new BigDecimal("58.2"), 1732900000000L
        );
        when(telemetryMapper.insert(any(Telemetry.class)))
                .thenThrow(new DuplicateKeyException("Duplicate entry for uk_device_recorded"));

        IngestResultVO result = service.ingest(payload, "MQTT");

        assertEquals(IngestResultVO.Status.DUPLICATE, result.getStatus());
        verifyNoInteractions(deviceMapper, cache, alerts, anomalies);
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

    @Test
    void shouldDeriveDeviceStatusFromHeartbeatInsteadOfStoredFlag() {
        Device active = new Device();
        active.setDeviceId("DEV-001");
        active.setLastSeen(LocalDateTime.now(fixedClock).minusSeconds(20));
        active.setStatus("offline");
        Device silent = new Device();
        silent.setDeviceId("DEV-002");
        silent.setStatus("online");
        when(deviceMapper.selectList(any())).thenReturn(List.of(active, silent));

        List<DeviceVO> devices = service.listDevices();

        assertThat(devices).extracting(DeviceVO::getDeviceId).containsExactly("DEV-001", "DEV-002");
        assertThat(devices).extracting(DeviceVO::getStatus).containsExactly("online", "offline");
    }

    @Test
    void shouldUseSameOfflineCutoffForScheduledSweep() {
        service.syncOfflineDevices();
        verify(deviceMapper).markTimedOutDevicesOffline(LocalDateTime.now(fixedClock).minusSeconds(90));
    }

    @Test
    void shouldDefaultToLastHourAndBoundHistoryQueries() {
        LocalDateTime now = LocalDateTime.now(fixedClock);
        service.getHistory("DEV-001", null, null, null);
        verify(telemetryMapper).selectHistoryByRange("DEV-001", now.minusHours(1), now, 5000);
        service.getHistory("DEV-001", now.minusDays(1), now, 5001);
        verify(telemetryMapper).selectHistoryByRange("DEV-001", now.minusDays(1), now, 5000);
    }

    @Test
    void shouldRejectReversedTimeRangeBeforeQuery() {
        LocalDateTime now = LocalDateTime.now(fixedClock);
        assertThrows(IllegalArgumentException.class,
                () -> service.getHistory("DEV-001", now, now.minusSeconds(1), 30));
        verifyNoInteractions(telemetryMapper);
    }

    @Test
    void shouldDefaultAndCapRecentRecordCount() {
        service.getRecent("DEV-001", null);
        service.getRecent("DEV-001", 201);
        verify(telemetryMapper).selectRecentByDevice("DEV-001", 20);
        verify(telemetryMapper).selectRecentByDevice("DEV-001", 200);
    }

    @Test
    void shouldCombineDailyReadingsWithAlertsEvenWhenNoSamplesExist() {
        AlertStatsVO counts = new AlertStatsVO();
        counts.setTodayCount(2);
        counts.setUnresolvedCount(3);
        when(alerts.getAlertStats("DEV-001")).thenReturn(counts);

        DailyStatsVO result = service.getTodayStats("DEV-001");

        LocalDateTime midnight = LocalDateTime.of(2026, 11, 29, 0, 0);
        verify(telemetryMapper).selectStatsByRange("DEV-001", midnight, midnight.plusDays(1));
        assertEquals("2026-11-29", result.getDate());
        assertEquals("DEV-001", result.getDeviceId());
        assertEquals(0, result.getSampleCount());
        assertThat(result.getAvgTemperature()).isNull();
        assertEquals(2, result.getTodayAlertCount());
        assertEquals(3, result.getUnresolvedAlertCount());
    }

    @Test
    void shouldPublishCacheAndAnalysisOnlyAfterCommit() {
        TelemetryRequest point = new TelemetryRequest(
                "DEV-001", BigDecimal.valueOf(25), BigDecimal.valueOf(55), 1796044805123L);
        TransactionSynchronizationManager.initSynchronization();
        try {
            IngestResultVO result = service.ingest(point, "MQTT");
            verify(alerts).evaluate(result.getTelemetry());
            verifyNoInteractions(cache, anomalies);

            TransactionSynchronizationManager.getSynchronizations().forEach(TransactionSynchronization::afterCommit);
            verify(cache).writeThrough(result.getTelemetry());
            verify(anomalies).detectAsync(result.getTelemetry());
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }
}
