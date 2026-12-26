package com.hardware.platform.service.anomaly;

import com.hardware.platform.entity.Telemetry;
import com.hardware.platform.service.anomaly.IsolationForestDetector.IsolationForestResult;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 纯 Java 二维孤立森林异常检测器单元测试：
 * 覆盖样本不足、正常聚集点不误报、温湿度离群尖峰高分检出、二维联合异常识别及固定种子可复现性。
 */
class IsolationForestDetectorTest {

    private final IsolationForestDetector detector = new IsolationForestDetector();

    private List<Telemetry> buildDriftHistory(int count) {
        List<Telemetry> list = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            Telemetry t = new Telemetry();
            // 模拟 DEV-001 真实环境漂移：温度 24.3 ~ 25.8℃，湿度 50 ~ 60%
            double temp = 25.0 + 0.55 * Math.sin(i * 0.17) + 0.15 * Math.cos(i * 0.71);
            double hum = 55.0 + 3.5 * Math.cos(i * 0.13) + 0.8 * Math.sin(i * 0.53);
            t.setDeviceId("DEV-001");
            t.setTemperature(BigDecimal.valueOf(temp));
            t.setHumidity(BigDecimal.valueOf(hum));
            list.add(t);
        }
        return list;
    }

    @Test
    @DisplayName("历史样本不足 minSamples 时孤立森林应跳过判定并说明原因")
    void shouldSkipWhenInsufficientSamples() {
        List<Telemetry> small = buildDriftHistory(8);

        IsolationForestResult res = detector.detect(
                small, new BigDecimal("35.00"), new BigDecimal("55.00"), 20, 64, 128, 0.65, 42L
        );

        assertFalse(res.isSufficientSamples());
        assertFalse(res.isAnomalous());
        assertTrue(res.getSummary().contains("样本不足"));
    }

    @Test
    @DisplayName("处于正常温湿度聚类中心附近的点孤立分数应较低且不误报")
    void shouldScoreNormalCenterPointBelowThreshold() {
        List<Telemetry> history = buildDriftHistory(100);

        IsolationForestResult res = detector.detect(
                history, new BigDecimal("25.05"), new BigDecimal("55.20"), 20, 64, 128, 0.65, 42L
        );

        assertTrue(res.isSufficientSamples());
        assertFalse(res.isAnomalous(), "正常点不应误报，实际分数=" + res.getScore());
        assertTrue(res.getScore() < 0.60, "正常中心点孤立分数应 < 0.60，实际=" + res.getScore());
    }

    @Test
    @DisplayName("明显温度尖峰（34.15℃）与正常点相比应快速隔离并超过 0.65 阈值")
    void shouldDetectTemperatureOutlierSpike() {
        List<Telemetry> history = buildDriftHistory(100);

        IsolationForestResult spike = detector.detect(
                history, new BigDecimal("34.15"), new BigDecimal("54.80"), 20, 64, 128, 0.65, 42L
        );

        assertTrue(spike.isSufficientSamples());
        assertTrue(spike.isAnomalous(), "34.15℃ 尖峰应被孤立森林检出，实际分数=" + spike.getScore());
        assertTrue(spike.getScore() >= 0.65, "尖峰孤立分数应 >= 0.65，实际=" + spike.getScore());
    }

    @Test
    @DisplayName("明显湿度离群点应被二维孤立森林准确检出")
    void shouldDetectHumidityOutlierSpike() {
        List<Telemetry> history = buildDriftHistory(100);

        IsolationForestResult spike = detector.detect(
                history, new BigDecimal("25.10"), new BigDecimal("92.00"), 20, 64, 128, 0.65, 42L
        );

        assertTrue(spike.isSufficientSamples());
        assertTrue(spike.isAnomalous(), "92% 湿度尖峰应被检出，实际分数=" + spike.getScore());
        assertTrue(spike.getScore() >= 0.65);
    }

    @Test
    @DisplayName("固定随机种子下两次检测结果应完全一致，且离群点分数显著高于正常点")
    void shouldBeDeterministicWithFixedSeedAndSeparateOutlier() {
        List<double[]> clusterPoints = new ArrayList<>(100);
        // 构造高度相关的二维正态状簇：低温配低湿、高温配高湿
        for (int i = 0; i < 50; i++) {
            double offset = (i % 10 - 4.5) * 0.1;
            clusterPoints.add(new double[]{20.0 + offset, 40.0 + offset * 2});
        }
        for (int i = 0; i < 50; i++) {
            double offset = (i % 10 - 4.5) * 0.1;
            clusterPoints.add(new double[]{30.0 + offset, 70.0 + offset * 2});
        }

        IsolationForestResult first = detector.detectPoints(
                clusterPoints, new double[]{30.0, 40.0}, 64, 128, 0.60, 42L
        );
        IsolationForestResult second = detector.detectPoints(
                clusterPoints, new double[]{30.0, 40.0}, 64, 128, 0.60, 42L
        );
        IsolationForestResult inCluster = detector.detectPoints(
                clusterPoints, new double[]{20.0, 40.0}, 64, 128, 0.60, 42L
        );

        assertEquals(first.getScore(), second.getScore(), 1e-12);
        assertTrue(first.getScore() > inCluster.getScore(),
                "跨簇孤立组合 (30℃, 40%) 评分应高于簇内正常点 (20℃, 40%)");
    }

    @Test
    void shouldNormalizeConstantSubsamplesWithoutInvalidSplits() {
        List<Telemetry> records = new ArrayList<>();
        for (int i = 0; i < 50; i++) {
            Telemetry constant = new Telemetry();
            constant.setTemperature(BigDecimal.valueOf(25));
            constant.setHumidity(BigDecimal.valueOf(55));
            records.add(constant);
        }

        IsolationForestResult result = detector.detect(
                records, BigDecimal.valueOf(25), BigDecimal.valueOf(55), 20, 32, 16, 0.65, 42L);

        assertEquals(16, result.getSampleSize());
        assertEquals(IsolationForestDetector.averagePathLength(16), result.getAvgPathLength(), 1e-12);
        assertEquals(0.5, result.getScore(), 1e-12);
        assertFalse(result.isAnomalous());
    }

    @Test
    void shouldNormalizePathLengthAtSmallLeafSizes() {
        assertEquals(0.0, IsolationForestDetector.averagePathLength(0));
        assertEquals(0.0, IsolationForestDetector.averagePathLength(1));
        assertEquals(1.0, IsolationForestDetector.averagePathLength(2));
    }
}
