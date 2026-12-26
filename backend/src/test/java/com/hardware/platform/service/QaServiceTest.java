package com.hardware.platform.service;

import com.hardware.platform.common.BizException;
import com.hardware.platform.common.DateTimeParser;
import com.hardware.platform.dto.AlertStatsVO;
import com.hardware.platform.dto.AnomalyStatsVO;
import com.hardware.platform.dto.DailyStatsVO;
import com.hardware.platform.dto.DeviceVO;
import com.hardware.platform.dto.PageVO;
import com.hardware.platform.dto.QaRequest;
import com.hardware.platform.dto.QaVO;
import com.hardware.platform.entity.Alert;
import com.hardware.platform.entity.AnomalyRecord;
import com.hardware.platform.entity.Telemetry;
import com.hardware.platform.mapper.TelemetryMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 受限模板问答服务单元测试：
 * 覆盖 5 大必备模板（当前温湿度、今日最高/最低温、最近告警、设备在线/离线、最近上报时间）、
 * 异常查询模板、无数据/未知设备不编造原则以及超出模板范围拒绝回答。
 */
@ExtendWith(MockitoExtension.class)
class QaServiceTest {

    @Mock
    private TelemetryService telemetryService;

    @Mock
    private TelemetryMapper telemetryMapper;

    @Mock
    private AlertService alertService;

    @Mock
    private AnomalyDetectionService anomalyDetectionService;

    private Clock fixedClock;
    private QaService qaService;

    @BeforeEach
    void setUp() {
        fixedClock = Clock.fixed(Instant.parse("2026-12-14T02:30:00Z"), DateTimeParser.DEFAULT_ZONE);
        qaService = new QaService(
                telemetryService, telemetryMapper, alertService, anomalyDetectionService, fixedClock
        );
    }

    private DeviceVO device(String id, String name, String status, LocalDateTime lastSeen) {
        DeviceVO vo = new DeviceVO();
        vo.setDeviceId(id);
        vo.setName(name);
        vo.setStatus(status);
        vo.setLastSeen(lastSeen);
        return vo;
    }

    @Test
    @DisplayName("问答模板 1：<设备>现在温度/湿度多少 — 返回数据库真实最新值")
    void shouldAnswerCurrentTemperatureAndHumidityFromDb() {
        LocalDateTime ts = LocalDateTime.of(2026, 12, 14, 10, 28, 15);
        when(telemetryService.listDevices()).thenReturn(List.of(
                device("DEV-001", "实验室节点01", "online", ts)
        ));
        Telemetry latest = new Telemetry();
        latest.setDeviceId("DEV-001");
        latest.setTemperature(new BigDecimal("25.60"));
        latest.setHumidity(new BigDecimal("54.30"));
        latest.setRecordedAt(ts);
        when(telemetryMapper.selectRecentByDevice("DEV-001", 1)).thenReturn(List.of(latest));

        QaVO tempRes = qaService.answer(new QaRequest("DEV-001现在温度多少"));
        assertTrue(tempRes.isMatched());
        assertTrue(tempRes.isHasData());
        assertEquals(QaService.INTENT_CURRENT_READING, tempRes.getIntent());
        assertTrue(tempRes.getAnswer().contains("25.60℃"));
        assertTrue(tempRes.getAnswer().contains("DEV-001"));

        QaVO humRes = qaService.answer(new QaRequest("DEV-001现在湿度多少"));
        assertTrue(humRes.isMatched());
        assertTrue(humRes.isHasData());
        assertTrue(humRes.getAnswer().contains("54.30%"));
    }

    @Test
    @DisplayName("问答模板 2：今天最高/最低温 — 查当日统计，无数据时如实告知不编造")
    void shouldAnswerTodayExtremesAndHandleEmptyDayHonestly() {
        when(telemetryService.listDevices()).thenReturn(List.of(
                device("DEV-001", "实验室节点01", "online", LocalDateTime.of(2026, 12, 14, 10, 29, 0))
        ));
        DailyStatsVO stats = new DailyStatsVO();
        stats.setSampleCount(48);
        stats.setMaxTemperature(new BigDecimal("34.15"));
        stats.setMinTemperature(new BigDecimal("24.20"));
        stats.setAvgTemperature(new BigDecimal("25.18"));
        when(telemetryMapper.selectStatsByRange(eq("DEV-001"), any(), any())).thenReturn(stats);

        QaVO res = qaService.answer(new QaRequest("今天最高/最低温"));
        assertTrue(res.isMatched());
        assertTrue(res.isHasData());
        assertEquals(QaService.INTENT_TODAY_EXTREMES, res.getIntent());
        assertTrue(res.getAnswer().contains("34.15℃"));
        assertTrue(res.getAnswer().contains("24.20℃"));

        // 无数据时绝不编造数字
        DailyStatsVO emptyStats = new DailyStatsVO();
        emptyStats.setSampleCount(0);
        when(telemetryMapper.selectStatsByRange(eq("DEV-001"), any(), any())).thenReturn(emptyStats);

        QaVO noData = qaService.answer(new QaRequest("今天最高温"));
        assertTrue(noData.isMatched());
        assertFalse(noData.isHasData());
        assertTrue(noData.getAnswer().contains("暂无遥测数据"));
    }

    @Test
    @DisplayName("问答模板 3：最近告警 — 返回真实告警列表与统计")
    void shouldAnswerRecentAlertsFromDb() {
        when(telemetryService.listDevices()).thenReturn(List.of());
        Alert a = new Alert();
        a.setId(1L);
        a.setDeviceId("DEV-001");
        a.setMetric(Alert.METRIC_TEMPERATURE);
        a.setValue(new BigDecimal("37.50"));
        a.setThreshold(new BigDecimal("35.00"));
        a.setLevel(Alert.LEVEL_WARNING);
        a.setStatus(Alert.STATUS_TRIGGERED);
        a.setTriggeredAt(LocalDateTime.of(2026, 12, 14, 10, 15, 0));

        AlertStatsVO stats = new AlertStatsVO();
        stats.setTodayCount(2);
        stats.setUnresolvedCount(1);
        when(alertService.listAlerts(null, null, 5)).thenReturn(List.of(a));
        when(alertService.getAlertStats(null)).thenReturn(stats);

        QaVO res = qaService.answer(new QaRequest("最近告警"));
        assertTrue(res.isMatched());
        assertTrue(res.isHasData());
        assertEquals(QaService.INTENT_RECENT_ALERTS, res.getIntent());
        assertTrue(res.getAnswer().contains("37.50℃"));
        assertTrue(res.getAnswer().contains("DEV-001"));
        assertTrue(res.getAnswer().contains("待确认"));
    }

    @Test
    @DisplayName("问答模板 4：哪些设备在线/离线 — 按真实在线状态分组列出")
    void shouldAnswerOnlineAndOfflineDevices() {
        when(telemetryService.listDevices()).thenReturn(List.of(
                device("DEV-001", "实验室节点01", "online", LocalDateTime.of(2026, 12, 14, 10, 29, 50)),
                device("DEV-002", "走廊节点02", "offline", LocalDateTime.of(2026, 12, 14, 9, 0, 0))
        ));

        QaVO both = qaService.answer(new QaRequest("哪些设备在线/离线"));
        assertTrue(both.isMatched());
        assertTrue(both.isHasData());
        assertEquals(QaService.INTENT_DEVICE_STATUS, both.getIntent());
        assertTrue(both.getAnswer().contains("在线 1 台"));
        assertTrue(both.getAnswer().contains("离线 1 台"));
        assertTrue(both.getAnswer().contains("DEV-001"));
        assertTrue(both.getAnswer().contains("DEV-002"));

        QaVO onlyOnline = qaService.answer(new QaRequest("哪些设备在线"));
        assertTrue(onlyOnline.getAnswer().contains("DEV-001"));
        assertFalse(onlyOnline.getAnswer().contains("DEV-002"));

        QaVO onlyOffline = qaService.answer(new QaRequest("哪些设备离线"));
        assertTrue(onlyOffline.getAnswer().contains("DEV-002"));
        assertFalse(onlyOffline.getAnswer().contains("DEV-001"));
    }

    @Test
    @DisplayName("问答模板 5：<设备>最近一次上报时间 — 返回真实心跳与采集时间，未上报时如实说明")
    void shouldAnswerLastReportTime() {
        LocalDateTime ts = LocalDateTime.of(2026, 12, 14, 10, 29, 30);
        when(telemetryService.listDevices()).thenReturn(List.of(
                device("DEV-001", "实验室节点01", "online", ts),
                device("DEV-002", "新装节点02", "offline", null)
        ));
        Telemetry latest = new Telemetry();
        latest.setDeviceId("DEV-001");
        latest.setTemperature(new BigDecimal("24.80"));
        latest.setHumidity(new BigDecimal("52.10"));
        latest.setRecordedAt(ts);
        when(telemetryMapper.selectRecentByDevice("DEV-001", 1)).thenReturn(List.of(latest));
        when(telemetryMapper.selectRecentByDevice("DEV-002", 1)).thenReturn(List.of());

        QaVO res = qaService.answer(new QaRequest("DEV-001最近一次上报时间"));
        assertTrue(res.isMatched());
        assertTrue(res.isHasData());
        assertEquals(QaService.INTENT_LAST_REPORT_TIME, res.getIntent());
        assertTrue(res.getAnswer().contains("2026-12-14 10:29:30"));

        QaVO neverReported = qaService.answer(new QaRequest("DEV-002最近一次上报时间"));
        assertTrue(neverReported.isMatched());
        assertFalse(neverReported.isHasData());
        assertTrue(neverReported.getAnswer().contains("从未上报"));
    }

    @Test
    @DisplayName("问答模板 6：最近异常检测情况 — 返回数据库真实统计与方法分布")
    void shouldAnswerRecentAnomalies() {
        when(telemetryService.listDevices()).thenReturn(List.of());
        AnomalyStatsVO stats = new AnomalyStatsVO();
        stats.setTodayCount(2);
        stats.setTotalCount(2);
        stats.setThreeSigmaCount(0);
        stats.setIsolationForestCount(0);
        stats.setBothCount(2);
        AnomalyRecord rec = new AnomalyRecord();
        rec.setDeviceId("DEV-001");
        rec.setTemperature(new BigDecimal("34.15"));
        rec.setHumidity(new BigDecimal("55.00"));
        rec.setMethod(AnomalyRecord.METHOD_BOTH);
        rec.setRecordedAt(LocalDateTime.of(2026, 12, 14, 10, 20, 0));

        when(anomalyDetectionService.getAnomalyStats(null)).thenReturn(stats);
        when(anomalyDetectionService.listAnomalies(null, null, null, null, 1, 5))
                .thenReturn(new PageVO<>(List.of(rec), 2, 1, 5));

        QaVO res = qaService.answer(new QaRequest("最近异常检测情况"));
        assertTrue(res.isMatched());
        assertTrue(res.isHasData());
        assertEquals(QaService.INTENT_RECENT_ANOMALIES, res.getIntent());
        assertTrue(res.getAnswer().contains("34.15℃"));
        assertTrue(res.getAnswer().contains("固定 3σ + 孤立森林"));
    }

    @Test
    @DisplayName("查询不存在的显式设备编号时应明确答出未找到，不能张冠李戴")
    void shouldRefuseUnknownExplicitDeviceId() {
        when(telemetryService.listDevices()).thenReturn(List.of(
                device("DEV-001", "实验室节点01", "online", LocalDateTime.of(2026, 12, 14, 10, 29, 0))
        ));

        QaVO res = qaService.answer(new QaRequest("DEV-999现在温度多少", "DEV-001"));
        assertTrue(res.isMatched());
        assertFalse(res.isHasData());
        assertTrue(res.getAnswer().contains("DEV-999"));
        assertTrue(res.getAnswer().contains("未找到"));
    }

    @Test
    @DisplayName("无法解析的问题应明确说明答不出且不编造，空白问题返回 40041 校验错误")
    void shouldRejectUnsupportedOrBlankQuestions() {
        when(telemetryService.listDevices()).thenReturn(List.of());

        QaVO res = qaService.answer(new QaRequest("明天北京会下雨吗？"));
        assertFalse(res.isMatched());
        assertFalse(res.isHasData());
        assertEquals(QaService.INTENT_UNSUPPORTED, res.getIntent());
        assertTrue(res.getAnswer().contains("无法解析"));
        assertFalse(res.getSupportedExamples().isEmpty());

        BizException ex = assertThrows(BizException.class, () -> qaService.answer(new QaRequest("   ")));
        assertEquals(40041, ex.getCode());
    }

    @Test
    void shouldFilterUnresolvedAlertsBeforeLimitingResults() {
        when(telemetryService.listDevices()).thenReturn(List.of());
        when(alertService.getAlertStats(null)).thenReturn(new AlertStatsVO());

        QaVO result = qaService.answer(new QaRequest("最近有哪些未解决告警"));

        verify(alertService).listAlerts(null, "UNRESOLVED", 5);
        assertEquals(QaService.INTENT_RECENT_ALERTS, result.getIntent());
        assertFalse(result.isHasData());
        assertTrue(result.getAnswer().contains("暂无未解决告警"));
    }
}
