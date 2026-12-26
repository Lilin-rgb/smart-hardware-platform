package com.hardware.platform.service;

import com.hardware.platform.common.BizException;
import com.hardware.platform.common.DateTimeParser;
import com.hardware.platform.config.AnomalyProperties;
import com.hardware.platform.dto.AnomalyStatsVO;
import com.hardware.platform.dto.IngestResultVO;
import com.hardware.platform.dto.PageVO;
import com.hardware.platform.dto.TelemetryRequest;
import com.hardware.platform.entity.AnomalyRecord;
import com.hardware.platform.entity.Telemetry;
import com.hardware.platform.mapper.AnomalyRecordMapper;
import com.hardware.platform.mapper.DeviceMapper;
import com.hardware.platform.mapper.TelemetryMapper;
import com.hardware.platform.service.anomaly.IsolationForestDetector;
import com.hardware.platform.service.anomaly.ThreeSigmaDetector;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DuplicateKeyException;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 异常检测编排服务单元测试：
 * 覆盖样本不足跳过、3σ 与孤立森林融合（THREE_SIGMA / ISOLATION_FOREST / BOTH）、
 * 检测失败降级不拖慢/不影响入库主流程、分页查询与统计接口。
 */
@ExtendWith(MockitoExtension.class)
class AnomalyDetectionServiceTest {

    @Mock
    private TelemetryMapper telemetryMapper;

    @Mock
    private AnomalyRecordMapper anomalyRecordMapper;

    @Mock
    private DeviceMapper deviceMapper;

    private AnomalyProperties properties;
    private Clock fixedClock;
    private AnomalyDetectionService service;

    @BeforeEach
    void setUp() {
        fixedClock = Clock.fixed(Instant.parse("2026-12-14T02:30:00Z"), DateTimeParser.DEFAULT_ZONE);
        properties = new AnomalyProperties();
        service = new AnomalyDetectionService(
                telemetryMapper,
                anomalyRecordMapper,
                new ThreeSigmaDetector(),
                new IsolationForestDetector(),
                properties,
                fixedClock
        );
    }

    private List<Telemetry> makeHistory(int count, LocalDateTime baseTime) {
        List<Telemetry> list = new ArrayList<>(count);
        for (int i = 1; i <= count; i++) {
            Telemetry t = new Telemetry();
            t.setId((long) i);
            t.setDeviceId("DEV-001");
            t.setTemperature(BigDecimal.valueOf(25.0 + 0.45 * Math.sin(i * 0.35)));
            t.setHumidity(BigDecimal.valueOf(55.0 + 2.5 * Math.cos(i * 0.25)));
            t.setRecordedAt(baseTime.minusSeconds(i * 5L));
            list.add(t);
        }
        return list;
    }

    private Telemetry makeSample(long id, String temp, String hum, LocalDateTime time) {
        Telemetry t = new Telemetry();
        t.setId(id);
        t.setDeviceId("DEV-001");
        t.setTemperature(new BigDecimal(temp));
        t.setHumidity(new BigDecimal(hum));
        t.setRecordedAt(time);
        return t;
    }

    @Test
    @DisplayName("3σ 与孤立森林同时命中温度尖峰时应记录 method=BOTH 且同时保存两种评分")
    void shouldRecordBothWhenThreeSigmaAndIsolationForestBothHit() {
        LocalDateTime now = LocalDateTime.now(fixedClock);
        when(telemetryMapper.selectRecentBefore(eq("DEV-001"), eq(now), eq(100)))
                .thenReturn(makeHistory(100, now));
        when(anomalyRecordMapper.insert(any(AnomalyRecord.class))).thenReturn(1);

        Optional<AnomalyRecord> result = service.detectAndRecord(makeSample(101L, "34.15", "55.20", now));

        assertTrue(result.isPresent());
        AnomalyRecord rec = result.get();
        assertEquals(AnomalyRecord.METHOD_BOTH, rec.getMethod());
        assertEquals("优先复核", rec.getGrade());
        assertEquals(AnomalyRecord.METRIC_TEMPERATURE, rec.getMetric());
        assertEquals(101L, rec.getTelemetryId());
        assertNotNull(rec.getZScore());
        assertNotNull(rec.getIforestScore());
        assertTrue(rec.getZScore().doubleValue() > 3.0);
        assertTrue(rec.getIforestScore().doubleValue() >= 0.65);

        ArgumentCaptor<AnomalyRecord> captor = ArgumentCaptor.forClass(AnomalyRecord.class);
        verify(anomalyRecordMapper).insert(captor.capture());
        assertEquals(AnomalyRecord.METHOD_BOTH, captor.getValue().getMethod());
    }

    @Test
    @DisplayName("仅 3σ 命中（关闭孤立森林时）应标注来源 method=THREE_SIGMA")
    void shouldRecordThreeSigmaOnlyWhenIsolationForestDisabled() {
        properties.getIsolationForest().setEnabled(false);
        LocalDateTime now = LocalDateTime.now(fixedClock);
        when(telemetryMapper.selectRecentBefore(eq("DEV-001"), eq(now), eq(100)))
                .thenReturn(makeHistory(60, now));
        when(anomalyRecordMapper.insert(any(AnomalyRecord.class))).thenReturn(1);

        Optional<AnomalyRecord> result = service.detectAndRecord(makeSample(61L, "34.00", "55.00", now));

        assertTrue(result.isPresent());
        assertEquals(AnomalyRecord.METHOD_THREE_SIGMA, result.get().getMethod());
        assertEquals("观察", result.get().getGrade());
        assertEquals(AnomalyRecord.METRIC_TEMPERATURE, result.get().getMetric());
    }

    @Test
    @DisplayName("仅孤立森林命中时也应记录并标注来源 method=ISOLATION_FOREST")
    void shouldRecordIsolationForestOnlyWhenOnlyIForestHits() {
        // 调高 3σ 倍数使单维 3σ 不命中，而孤立森林仍命中
        properties.setSigmaMultiplier(50.0);
        LocalDateTime now = LocalDateTime.now(fixedClock);
        when(telemetryMapper.selectRecentBefore(eq("DEV-001"), eq(now), eq(100)))
                .thenReturn(makeHistory(100, now));
        when(anomalyRecordMapper.insert(any(AnomalyRecord.class))).thenReturn(1);

        Optional<AnomalyRecord> result = service.detectAndRecord(makeSample(102L, "34.50", "55.00", now));

        assertTrue(result.isPresent());
        assertEquals(AnomalyRecord.METHOD_ISOLATION_FOREST, result.get().getMethod());
        assertEquals("观察", result.get().getGrade());
        assertEquals(AnomalyRecord.METRIC_TEMP_HUMIDITY, result.get().getMetric());
    }

    @Test
    @DisplayName("历史样本不足时跳过检测且不写入异常表")
    void shouldSkipAndNotInsertWhenHistoryTooShort() {
        LocalDateTime now = LocalDateTime.now(fixedClock);
        when(telemetryMapper.selectRecentBefore(eq("DEV-001"), eq(now), eq(100)))
                .thenReturn(makeHistory(5, now));

        Optional<AnomalyRecord> result = service.detectAndRecord(makeSample(6L, "40.00", "90.00", now));

        assertTrue(result.isEmpty());
        verify(anomalyRecordMapper, never()).insert(any(AnomalyRecord.class));
    }

    @Test
    @DisplayName("异常检测故障时应自动降级，既不向外抛异常也不影响 TelemetryService 入库主流程")
    void shouldDegradeGracefullyWithoutBreakingIngest() {
        LocalDateTime now = LocalDateTime.now(fixedClock);
        when(telemetryMapper.selectRecentBefore(any(), any(), anyInt()))
                .thenThrow(new RuntimeException("Simulated DB timeout during anomaly query"));

        assertDoesNotThrow(() -> service.detectAsync(makeSample(10L, "35.00", "55.00", now)));

        // 同时验证 TelemetryService.ingest() 即使遇到异步提交抛出异常也照常返回 ACCEPTED
        AnomalyDetectionService failingDetector = mock(AnomalyDetectionService.class);
        doThrow(new RuntimeException("Executor rejected")).when(failingDetector).detectAsync(any());
        when(telemetryMapper.insert(any(Telemetry.class))).thenReturn(1);

        TelemetryService telemetryService = new TelemetryService(
                telemetryMapper, deviceMapper, new TelemetryValidator(),
                mock(LatestTelemetryCache.class), mock(AlertService.class),
                failingDetector, fixedClock, 90L
        );
        IngestResultVO ingestResult = telemetryService.ingest(
                new TelemetryRequest("DEV-001", new BigDecimal("25.50"), new BigDecimal("54.00"), 1797215400000L),
                "HTTP"
        );
        assertEquals(IngestResultVO.Status.ACCEPTED, ingestResult.getStatus());
        verify(telemetryMapper).insert(any(Telemetry.class));
    }

    @Test
    @DisplayName("分页查询与异常统计接口应正确透传筛选参数并校验非法 method")
    void shouldListPagedAnomaliesAndComputeStats() {
        AnomalyRecord rec = new AnomalyRecord();
        rec.setId(1L);
        rec.setDeviceId("DEV-001");
        rec.setMethod(AnomalyRecord.METHOD_BOTH);
        when(anomalyRecordMapper.countByCondition("DEV-001", "BOTH", null, null)).thenReturn(1L);
        when(anomalyRecordMapper.selectPageByCondition("DEV-001", "BOTH", null, null, 10, 0))
                .thenReturn(List.of(rec));

        PageVO<AnomalyRecord> page = service.listAnomalies("DEV-001", "both", null, null, 1, 10);
        assertEquals(1L, page.getTotal());
        assertEquals(1, page.getTotalPages());
        assertEquals(1, page.getRecords().size());

        BizException ex = assertThrows(BizException.class,
                () -> service.listAnomalies("DEV-001", "SLIDING_WINDOW", null, null, 1, 10));
        assertEquals(40031, ex.getCode());

        when(anomalyRecordMapper.countByCondition("DEV-001", null, null, null)).thenReturn(5L);
        when(anomalyRecordMapper.countByTimeRange(eq("DEV-001"), any(), any())).thenReturn(2L);
        when(anomalyRecordMapper.countByMethod("DEV-001", AnomalyRecord.METHOD_THREE_SIGMA)).thenReturn(2L);
        when(anomalyRecordMapper.countByMethod("DEV-001", AnomalyRecord.METHOD_ISOLATION_FOREST)).thenReturn(1L);
        when(anomalyRecordMapper.countByMethod("DEV-001", AnomalyRecord.METHOD_BOTH)).thenReturn(2L);

        AnomalyStatsVO stats = service.getAnomalyStats("DEV-001");
        assertEquals(5L, stats.getTotalCount());
        assertEquals(2L, stats.getTodayCount());
        assertEquals(2L, stats.getThreeSigmaCount());
        assertEquals(1L, stats.getIsolationForestCount());
        assertEquals(2L, stats.getBothCount());
        assertEquals(100, stats.getWindowSize());
    }

    @Test
    void shouldIgnoreDuplicateAnomalyWithoutWritingSecondRecord() {
        LocalDateTime now = LocalDateTime.now(fixedClock);
        when(telemetryMapper.selectRecentBefore("DEV-001", now, 100)).thenReturn(makeHistory(100, now));
        when(anomalyRecordMapper.insert(any(AnomalyRecord.class))).thenThrow(new DuplicateKeyException("重复记录"));

        assertTrue(service.detectAndRecord(makeSample(101L, "34.15", "55.20", now)).isEmpty());
        verify(anomalyRecordMapper).insert(any(AnomalyRecord.class));
    }

    @Test
    void shouldSkipDatabaseWorkWhenDetectionIsDisabled() {
        properties.setEnabled(false);
        service.detectAsync(makeSample(101L, "34.15", "55.20", LocalDateTime.now(fixedClock)));
        verifyNoInteractions(telemetryMapper, anomalyRecordMapper);
    }

    @Test
    void shouldRejectReversedAnomalyTimeRange() {
        LocalDateTime now = LocalDateTime.now(fixedClock);
        assertThrows(IllegalArgumentException.class,
                () -> service.listAnomalies("DEV-001", null, now, now.minusMinutes(1), 1, 10));
        verifyNoInteractions(anomalyRecordMapper);
    }

    @Test
    void shouldRejectOverflowingPageOffsetBeforeQuery() {
        assertThrows(IllegalArgumentException.class,
                () -> service.listAnomalies(null, null, null, null, Integer.MAX_VALUE, 200));
        verifyNoInteractions(anomalyRecordMapper);
    }
}
