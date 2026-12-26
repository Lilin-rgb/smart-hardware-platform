package com.hardware.platform.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.hardware.platform.common.GlobalExceptionHandler;
import com.hardware.platform.dto.AnomalyStatsVO;
import com.hardware.platform.dto.PageVO;
import com.hardware.platform.dto.QaVO;
import com.hardware.platform.entity.AnomalyRecord;
import com.hardware.platform.service.AnomalyDetectionService;
import com.hardware.platform.service.QaService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 分析控制器 HTTP 契约与 JSON 序列化测试（standalone MockMvc，不依赖外部数据库）：
 * 验证 GET /api/anomalies、GET /api/anomalies/stats 与 POST /api/qa 的统一 ApiResponse 格式及字段命名。
 */
@ExtendWith(MockitoExtension.class)
class AnalysisControllerTest {

    @Mock
    private AnomalyDetectionService anomalyDetectionService;

    @Mock
    private QaService qaService;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        ObjectMapper mapper = new ObjectMapper();
        mapper.registerModule(new JavaTimeModule());

        mockMvc = MockMvcBuilders
                .standaloneSetup(new AnomalyController(anomalyDetectionService), new QaController(qaService))
                .setControllerAdvice(new GlobalExceptionHandler())
                .setMessageConverters(new MappingJackson2HttpMessageConverter(mapper))
                .build();
    }

    @Test
    @DisplayName("GET /api/anomalies 应返回分页 ApiResponse 且正确序列化 zScore / iforestScore")
    void shouldReturnPagedAnomaliesWithExpectedJsonFields() throws Exception {
        AnomalyRecord rec = new AnomalyRecord();
        rec.setId(7L);
        rec.setTelemetryId(101L);
        rec.setDeviceId("DEV-001");
        rec.setMetric(AnomalyRecord.METRIC_TEMPERATURE);
        rec.setMethod(AnomalyRecord.METHOD_BOTH);
        rec.setTemperature(new BigDecimal("34.15"));
        rec.setHumidity(new BigDecimal("73.82"));
        rec.setZScore(new BigDecimal("6.860"));
        rec.setIforestScore(new BigDecimal("0.8421"));
        rec.setReason("固定 3σ 与孤立森林同时命中");
        rec.setRecordedAt(LocalDateTime.of(2026, 12, 14, 10, 20, 0));

        when(anomalyDetectionService.listAnomalies(eq("DEV-001"), eq("BOTH"), any(), any(), eq(1), eq(10)))
                .thenReturn(new PageVO<>(List.of(rec), 1L, 1, 10));

        mockMvc.perform(get("/api/anomalies")
                        .param("deviceId", "DEV-001")
                        .param("method", "BOTH")
                        .param("page", "1")
                        .param("size", "10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.msg").value("ok"))
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.page").value(1))
                .andExpect(jsonPath("$.data.records[0].deviceId").value("DEV-001"))
                .andExpect(jsonPath("$.data.records[0].method").value("BOTH"))
                .andExpect(jsonPath("$.data.records[0].grade").value("优先复核"))
                .andExpect(jsonPath("$.data.records[0].zScore").value(6.86))
                .andExpect(jsonPath("$.data.records[0].iforestScore").value(0.8421));
    }

    @Test
    @DisplayName("GET /api/anomalies/stats 应返回统计 ApiResponse")
    void shouldReturnAnomalyStats() throws Exception {
        AnomalyStatsVO stats = new AnomalyStatsVO();
        stats.setDeviceId("DEV-001");
        stats.setDate("2026-12-14");
        stats.setTotalCount(4);
        stats.setTodayCount(2);
        stats.setThreeSigmaCount(1);
        stats.setIsolationForestCount(1);
        stats.setBothCount(2);
        stats.setWindowSize(100);
        stats.setMinSamples(20);
        when(anomalyDetectionService.getAnomalyStats("DEV-001")).thenReturn(stats);

        mockMvc.perform(get("/api/anomalies/stats").param("deviceId", "DEV-001"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.totalCount").value(4))
                .andExpect(jsonPath("$.data.bothCount").value(2))
                .andExpect(jsonPath("$.data.windowSize").value(100));
    }

    @Test
    @DisplayName("POST /api/qa 应返回标准 ApiResponse 包装的问答结果")
    void shouldReturnQaVO() throws Exception {
        QaVO qa = QaVO.answered(
                "DEV-001现在温度多少",
                QaService.INTENT_CURRENT_READING,
                true,
                "设备 DEV-001 最新采集时间为 2026-12-14 10:20:00，当前温度为 25.30℃。",
                null,
                List.of("DEV-001现在温度多少")
        );
        when(qaService.answer(any())).thenReturn(qa);

        mockMvc.perform(post("/api/qa")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"question\":\"DEV-001现在温度多少\",\"deviceId\":\"DEV-001\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.matched").value(true))
                .andExpect(jsonPath("$.data.intent").value("CURRENT_READING"))
                .andExpect(jsonPath("$.data.answer").value("设备 DEV-001 最新采集时间为 2026-12-14 10:20:00，当前温度为 25.30℃。"));
    }
}
