package com.hardware.platform.service.anomaly;

import com.hardware.platform.entity.Telemetry;
import com.hardware.platform.service.anomaly.ThreeSigmaDetector.ThreeSigmaResult;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 固定 3σ 异常检测器单元测试：
 * 覆盖样本不足跳过、正常值不误报、温度尖峰检出、湿度异常检出、双指标异常与零标准差保护。
 */
class ThreeSigmaDetectorTest {

    private final ThreeSigmaDetector detector = new ThreeSigmaDetector();

    private List<Telemetry> buildBaseline(int count) {
        List<Telemetry> list = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            Telemetry t = new Telemetry();
            // 温度围绕 25.0℃ 小幅波动（24.4 ~ 25.6℃），湿度围绕 55.0% 波动（52 ~ 58%）
            double temp = 25.0 + 0.5 * Math.sin(i * 0.45);
            double hum = 55.0 + 2.5 * Math.cos(i * 0.35);
            t.setDeviceId("DEV-001");
            t.setTemperature(BigDecimal.valueOf(temp));
            t.setHumidity(BigDecimal.valueOf(hum));
            list.add(t);
        }
        return list;
    }

    @Test
    @DisplayName("历史样本不足 minSamples 时不应判定异常并返回明确说明")
    void shouldSkipWhenSamplesInsufficient() {
        List<Telemetry> smallHistory = buildBaseline(10);

        ThreeSigmaResult res = detector.detect(
                smallHistory, new BigDecimal("40.00"), new BigDecimal("95.00"), 20, 3.0
        );

        assertFalse(res.isSufficientSamples());
        assertFalse(res.isAnomalous());
        assertTrue(res.getSummary().contains("样本不足"));
        assertTrue(res.getSummary().contains("10"));
        assertTrue(res.getSummary().contains("20"));
    }

    @Test
    @DisplayName("处于 μ±3σ 区间内的正常读数不应误报")
    void shouldAcceptNormalReadingWithinThreeSigma() {
        List<Telemetry> history = buildBaseline(100);

        ThreeSigmaResult res = detector.detect(
                history, new BigDecimal("25.30"), new BigDecimal("56.20"), 20, 3.0
        );

        assertTrue(res.isSufficientSamples());
        assertFalse(res.isAnomalous());
        assertFalse(res.isTempAnomalous());
        assertFalse(res.isHumAnomalous());
        assertTrue(res.getTempZScore() < 3.0);
        assertTrue(res.getHumZScore() < 3.0);
    }

    @Test
    @DisplayName("温度超出 μ+3σ 尖峰应准确检出并输出均值/标准差与 Z-score")
    void shouldDetectTemperatureSpikeBeyondUpperBound() {
        List<Telemetry> history = buildBaseline(100);

        ThreeSigmaResult res = detector.detect(
                history, new BigDecimal("34.15"), new BigDecimal("55.10"), 20, 3.0
        );

        assertTrue(res.isSufficientSamples());
        assertTrue(res.isAnomalous());
        assertTrue(res.isTempAnomalous());
        assertFalse(res.isHumAnomalous());
        assertTrue(res.getTempZScore() > 3.0);
        assertTrue(res.getSummary().contains("温度"));
        assertTrue(res.getSummary().contains("34.15"));
    }

    @Test
    @DisplayName("湿度低于 μ-3σ 应准确检出湿度异常")
    void shouldDetectHumidityDropBeyondLowerBound() {
        List<Telemetry> history = buildBaseline(80);

        ThreeSigmaResult res = detector.detect(
                history, new BigDecimal("25.00"), new BigDecimal("30.00"), 20, 3.0
        );

        assertTrue(res.isSufficientSamples());
        assertTrue(res.isAnomalous());
        assertFalse(res.isTempAnomalous());
        assertTrue(res.isHumAnomalous());
        assertTrue(res.getHumZScore() > 3.0);
        assertTrue(res.getSummary().contains("湿度"));
    }

    @Test
    @DisplayName("历史数据完全恒定（σ=0）时，相同值正常、偏离值异常且不产生 NaN/Infinity")
    void shouldHandleZeroStandardDeviationSafely() {
        List<Telemetry> constantHistory = new ArrayList<>(30);
        for (int i = 0; i < 30; i++) {
            Telemetry t = new Telemetry();
            t.setDeviceId("DEV-001");
            t.setTemperature(new BigDecimal("25.00"));
            t.setHumidity(new BigDecimal("50.00"));
            constantHistory.add(t);
        }

        ThreeSigmaResult normal = detector.detect(
                constantHistory, new BigDecimal("25.00"), new BigDecimal("50.00"), 20, 3.0
        );
        assertFalse(normal.isAnomalous());
        assertEquals(0.0, normal.getMaxZScore(), 1e-6);

        ThreeSigmaResult spike = detector.detect(
                constantHistory, new BigDecimal("33.00"), new BigDecimal("50.00"), 20, 3.0
        );
        assertTrue(spike.isAnomalous());
        assertTrue(spike.isTempAnomalous());
        assertTrue(Double.isFinite(spike.getMaxZScore()));
    }
}
