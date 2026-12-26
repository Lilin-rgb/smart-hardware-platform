package com.hardware.platform.service;

import com.hardware.platform.common.BizException;
import com.hardware.platform.common.DateTimeParser;
import com.hardware.platform.config.AlertProperties;
import com.hardware.platform.dto.AlertStatsVO;
import com.hardware.platform.dto.ThresholdRequest;
import com.hardware.platform.entity.Alert;
import com.hardware.platform.entity.Telemetry;
import com.hardware.platform.mapper.AlertMapper;
import com.hardware.platform.mapper.ThresholdMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 阈值告警引擎单元测试：
 * 覆盖连续 3 次防抖、边界值不算超限、10 分钟冷却、warning/critical 分级以及状态流转。
 */
@ExtendWith(MockitoExtension.class)
class AlertServiceTest {

    @Mock
    private AlertMapper alertMapper;

    @Mock
    private ThresholdMapper thresholds;

    private MutableClock clock;
    private AlertProperties properties;
    private AlertService alertService;

    @BeforeEach
    void setUp() {
        clock = new MutableClock(Instant.parse("2026-11-30T13:00:00Z"), DateTimeParser.DEFAULT_ZONE);
        properties = new AlertProperties();
        alertService = new AlertService(alertMapper, properties, clock, thresholds);
    }

    @Test
    void shouldNormalizeFiltersAndLimitAlertHistory() {
        alertService.listAlerts(" DEV-001 ", " acked ", 500);
        alertService.listAlerts(" ", null, null);
        verify(alertMapper).selectLatestAlerts("DEV-001", Alert.STATUS_ACKED, 200);
        verify(alertMapper).selectLatestAlerts(null, null, 20);
        assertThrows(BizException.class, () -> alertService.listAlerts(null, "INVALID", null));
    }

    @Test
    void shouldSeparateTodaysCountFromAllUnresolvedAlerts() {
        LocalDateTime midnight = LocalDateTime.of(2026, 11, 30, 0, 0);
        when(alertMapper.countByTimeRange("DEV-001", midnight, midnight.plusDays(1))).thenReturn(2L);
        when(alertMapper.countByStatus("DEV-001", Alert.STATUS_TRIGGERED)).thenReturn(4L);
        when(alertMapper.countByStatus("DEV-001", Alert.STATUS_ACKED)).thenReturn(1L);
        when(alertMapper.countUnresolved("DEV-001")).thenReturn(5L);

        AlertStatsVO stats = alertService.getAlertStats(" DEV-001 ");
        assertEquals("2026-11-30", stats.getDate());
        assertEquals(2, stats.getTodayCount());
        assertEquals(4, stats.getTriggeredCount());
        assertEquals(1, stats.getAckedCount());
        assertEquals(5, stats.getUnresolvedCount());
    }

    @Test
    void shouldApplyDeviceOverridesIndependently() {
        ThresholdRequest narrow = new ThresholdRequest(
                BigDecimal.TEN, BigDecimal.valueOf(25), BigDecimal.valueOf(50), BigDecimal.valueOf(70));
        when(thresholds.find("DEV-001")).thenReturn(narrow);
        when(thresholds.find("DEV-002")).thenReturn(null);

        Telemetry point = sample("DEV-001", "26.00", "48.00");
        for (int i = 0; i < 3; i++) {
            assertTrue(alertService.evaluate(sample("DEV-002", "26.00", "48.00")).isEmpty());
        }
        assertTrue(alertService.evaluate(point).isEmpty());
        assertTrue(alertService.evaluate(point).isEmpty());
        List<Alert> triggered = alertService.evaluate(point);
        assertEquals(2, triggered.size());
        assertEquals(new BigDecimal("25.00"), triggered.get(0).getThreshold());
        assertEquals(new BigDecimal("50.00"), triggered.get(1).getThreshold());
    }

    @Test
    void shouldClearCooldownAndPartialCountsOnlyForReconfiguredDevice() {
        Telemetry point = sample("DEV-001", "37.00", "90.00");
        Telemetry other = sample("DEV-002", "37.00", "90.00");
        for (int i = 0; i < 2; i++) {
            alertService.evaluate(point);
            alertService.evaluate(other);
        }
        assertEquals(2, alertService.evaluate(point).size());
        alertService.evaluate(point);
        alertService.evaluate(point);

        // 修改阈值后应重新累计三次，其他设备保留之前的两次超限。
        alertService.clearState("dev-001");
        assertEquals(2, alertService.evaluate(other).size());
        assertTrue(alertService.evaluate(point).isEmpty());
        assertTrue(alertService.evaluate(point).isEmpty());
        assertEquals(2, alertService.evaluate(point).size());
    }

    @Test
    void shouldStartNewStreakWhenBreachDirectionChanges() {
        Telemetry high = sample("DEV-001", "36.00", "55.00");
        Telemetry low = sample("DEV-001", "-2.00", "55.00");
        assertTrue(alertService.evaluate(high).isEmpty());
        assertTrue(alertService.evaluate(high).isEmpty());
        assertTrue(alertService.evaluate(low).isEmpty());
        assertTrue(alertService.evaluate(low).isEmpty());
        Alert triggered = alertService.evaluate(low).get(0);
        assertEquals(Alert.METRIC_TEMPERATURE, triggered.getMetric());
        assertEquals(new BigDecimal("0.00"), triggered.getThreshold());
        verify(alertMapper).insert(triggered);
    }

    private Telemetry sample(String deviceId, String temp, String hum) {
        Telemetry t = new Telemetry();
        t.setDeviceId(deviceId);
        t.setTemperature(new BigDecimal(temp));
        t.setHumidity(new BigDecimal(hum));
        return t;
    }

    @Test
    @DisplayName("连续 3 次超限才记 1 条告警，第 1、2 次不记")
    void shouldTriggerOnlyOnThirdConsecutiveBreach() {
        when(alertMapper.insert(any(Alert.class))).thenReturn(1);

        // 第 1、2 次超温（36.5℃ > 35℃）：不应写库
        assertTrue(alertService.evaluate(sample("DEV-001", "36.50", "55.00")).isEmpty());
        assertTrue(alertService.evaluate(sample("DEV-001", "37.00", "55.00")).isEmpty());
        verify(alertMapper, never()).insert(any(Alert.class));

        // 第 3 次连续超温（38.0℃）：应触发 warning（超出 3℃ <= 5℃）
        List<Alert> triggered = alertService.evaluate(sample("DEV-001", "38.00", "55.00"));
        assertEquals(1, triggered.size());
        Alert alert = triggered.get(0);
        assertEquals("DEV-001", alert.getDeviceId());
        assertEquals(Alert.METRIC_TEMPERATURE, alert.getMetric());
        assertEquals(new BigDecimal("38.00"), alert.getValue());
        assertEquals(new BigDecimal("35.00"), alert.getThreshold());
        assertEquals(Alert.LEVEL_WARNING, alert.getLevel());
        assertEquals(Alert.STATUS_TRIGGERED, alert.getStatus());
        verify(alertMapper, times(1)).insert(any(Alert.class));
    }

    @Test
    @DisplayName("连续超限中途出现正常值时，连续计数应清零重新累计")
    void shouldResetCounterWhenNormalReadingArrives() {
        alertService.evaluate(sample("DEV-001", "36.50", "55.00"));
        alertService.evaluate(sample("DEV-001", "36.80", "55.00"));
        // 中间恢复正常
        alertService.evaluate(sample("DEV-001", "26.00", "55.00"));
        // 再次超限 2 次，仍不应触发
        alertService.evaluate(sample("DEV-001", "36.50", "55.00"));
        alertService.evaluate(sample("DEV-001", "36.80", "55.00"));

        verify(alertMapper, never()).insert(any(Alert.class));
    }

    @Test
    @DisplayName("阈值边界值（刚好等于上下限 35℃/0℃/85%/20%）不算超限")
    void shouldNotTreatExactBoundaryValuesAsBreach() {
        for (int i = 0; i < 5; i++) {
            assertTrue(alertService.evaluate(sample("DEV-001", "35.00", "85.00")).isEmpty());
            assertTrue(alertService.evaluate(sample("DEV-001", "0.00", "20.00")).isEmpty());
        }
        verify(alertMapper, never()).insert(any(Alert.class));
    }

    @Test
    @DisplayName("10 分钟冷却期内不重复记告警，超过冷却期后再次连续 3 次超限应重新告警")
    void shouldSuppressDuplicateAlertsWithinCooldownWindow() {
        when(alertMapper.insert(any(Alert.class))).thenReturn(1);

        // 首次触发（T = 0）
        alertService.evaluate(sample("DEV-001", "41.00", "55.00"));
        alertService.evaluate(sample("DEV-001", "41.50", "55.00"));
        List<Alert> first = alertService.evaluate(sample("DEV-001", "42.00", "55.00"));
        assertEquals(1, first.size());
        // 42℃ 超出上限 35℃ 达 7℃（> 5℃），应判定为 critical
        assertEquals(Alert.LEVEL_CRITICAL, first.get(0).getLevel());

        // 精确到边界前一秒，避免少算一分钟。
        clock.advance(Duration.ofMinutes(10).minusSeconds(1));
        alertService.evaluate(sample("DEV-001", "42.00", "55.00"));
        alertService.evaluate(sample("DEV-001", "42.00", "55.00"));
        assertTrue(alertService.evaluate(sample("DEV-001", "42.00", "55.00")).isEmpty());
        verify(alertMapper, times(1)).insert(any(Alert.class));

        clock.advance(Duration.ofSeconds(1));
        alertService.evaluate(sample("DEV-001", "41.00", "55.00"));
        alertService.evaluate(sample("DEV-001", "41.00", "55.00"));
        List<Alert> second = alertService.evaluate(sample("DEV-001", "41.00", "55.00"));
        assertEquals(1, second.size());
        verify(alertMapper, times(2)).insert(any(Alert.class));
    }

    @Test
    @DisplayName("告警状态应支持 TRIGGERED -> ACKED -> RESOLVED，已解决告警不能再确认")
    void shouldTransitionAlertStatusProperly() {
        Alert existing = new Alert();
        existing.setId(10L);
        existing.setDeviceId("DEV-001");
        existing.setMetric(Alert.METRIC_TEMPERATURE);
        existing.setStatus(Alert.STATUS_TRIGGERED);

        when(alertMapper.selectById(10L)).thenReturn(existing);
        when(alertMapper.updateById(any(Alert.class))).thenReturn(1);

        Alert acked = alertService.acknowledgeAlert(10L);
        assertEquals(Alert.STATUS_ACKED, acked.getStatus());
        assertEquals(acked, alertService.acknowledgeAlert(10L));

        Alert resolved = alertService.resolveAlert(10L);
        assertEquals(Alert.STATUS_RESOLVED, resolved.getStatus());
        assertNotNull(resolved.getResolvedAt());
        assertEquals(resolved, alertService.resolveAlert(10L));

        verify(alertMapper, times(2)).updateById(existing);

        // 已解决告警不允许再确认
        BizException ex = assertThrows(BizException.class, () -> alertService.acknowledgeAlert(10L));
        assertEquals(40012, ex.getCode());
    }

    /**
     * 单元测试用可推进时钟，避免使用 Thread.sleep。
     */
    private static class MutableClock extends Clock {
        private Instant current;
        private final ZoneId zone;

        MutableClock(Instant initial, ZoneId zone) {
            this.current = initial;
            this.zone = zone;
        }

        void advance(Duration duration) {
            this.current = this.current.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return zone;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return new MutableClock(current, zone);
        }

        @Override
        public Instant instant() {
            return current;
        }
    }
}
