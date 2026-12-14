package com.hardware.platform.service.anomaly;

import com.hardware.platform.entity.Telemetry;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 固定 3σ 异常检测器（Phase 3 主方法）。
 * <p>
 * 对单台设备使用最近 N 条历史遥测分别计算温度、湿度的均值（μ）与样本标准差（σ，n-1 无偏估计）：
 * - 当历史样本数不足 minSamples 时不判定异常，并返回明确说明；
 * - 新数据严格超出 [μ - kσ, μ + kσ]（默认 k=3.0）时判定异常；
 * - 若历史样本标准差为 0（全部完全一致），新数据偏离均值超过 1e-6 时判为异常。
 */
@Component
public class ThreeSigmaDetector {

    private static final double EPSILON = 1e-9;
    private static final double ZERO_STD_DIFF_THRESHOLD = 1e-6;
    private static final double MAX_RECORDED_Z_SCORE = 99.999;

    public ThreeSigmaResult detect(List<Telemetry> history,
                                   BigDecimal currentTemp,
                                   BigDecimal currentHum,
                                   int minSamples,
                                   double sigmaMultiplier) {
        int effectiveMin = Math.max(2, minSamples);
        int actualSize = history == null ? 0 : history.size();
        if (actualSize < effectiveMin) {
            String msg = String.format(Locale.ROOT,
                    "固定 3σ 样本不足（当前 %d 条，至少需要 %d 条历史遥测，暂不判定）",
                    actualSize, effectiveMin);
            return ThreeSigmaResult.insufficient(actualSize, effectiveMin, msg);
        }

        double[] temps = new double[actualSize];
        double[] hums = new double[actualSize];
        int tCount = 0;
        int hCount = 0;
        for (Telemetry item : history) {
            if (item == null) {
                continue;
            }
            if (item.getTemperature() != null) {
                temps[tCount++] = item.getTemperature().doubleValue();
            }
            if (item.getHumidity() != null) {
                hums[hCount++] = item.getHumidity().doubleValue();
            }
        }

        if (tCount < effectiveMin || hCount < effectiveMin) {
            int validMin = Math.min(tCount, hCount);
            String msg = String.format(Locale.ROOT,
                    "固定 3σ 有效历史样本不足（当前 %d 条，至少需要 %d 条，暂不判定）",
                    validMin, effectiveMin);
            return ThreeSigmaResult.insufficient(validMin, effectiveMin, msg);
        }

        MetricCheck tempCheck = checkMetric(temps, tCount,
                currentTemp != null ? currentTemp.doubleValue() : null,
                sigmaMultiplier, "温度", "℃");
        MetricCheck humCheck = checkMetric(hums, hCount,
                currentHum != null ? currentHum.doubleValue() : null,
                sigmaMultiplier, "湿度", "%");

        boolean anomalous = tempCheck.anomalous || humCheck.anomalous;
        double maxZ = 0.0;
        if (tempCheck.anomalous && humCheck.anomalous) {
            maxZ = Math.max(tempCheck.zScore, humCheck.zScore);
        } else if (tempCheck.anomalous) {
            maxZ = tempCheck.zScore;
        } else if (humCheck.anomalous) {
            maxZ = humCheck.zScore;
        } else {
            maxZ = Math.max(tempCheck.zScore, humCheck.zScore);
        }

        String summary;
        if (anomalous) {
            List<String> parts = new ArrayList<>(2);
            if (tempCheck.anomalous) {
                parts.add(tempCheck.detail);
            }
            if (humCheck.anomalous) {
                parts.add(humCheck.detail);
            }
            summary = "固定 3σ 检出：" + String.join("；", parts);
        } else {
            summary = String.format(Locale.ROOT,
                    "固定 3σ 正常（样本=%d，温度范围 [%.2f, %.2f]℃，湿度范围 [%.2f, %.2f]%%）",
                    actualSize, tempCheck.lower, tempCheck.upper, humCheck.lower, humCheck.upper);
        }

        return new ThreeSigmaResult(
                true,
                anomalous,
                tempCheck.anomalous,
                humCheck.anomalous,
                actualSize,
                tempCheck.mean,
                tempCheck.std,
                tempCheck.lower,
                tempCheck.upper,
                tempCheck.zScore,
                humCheck.mean,
                humCheck.std,
                humCheck.lower,
                humCheck.upper,
                humCheck.zScore,
                maxZ,
                summary
        );
    }

    private MetricCheck checkMetric(double[] values,
                                    int count,
                                    Double currentValue,
                                    double sigmaMultiplier,
                                    String label,
                                    String unit) {
        double sum = 0.0;
        for (int i = 0; i < count; i++) {
            sum += values[i];
        }
        double mean = sum / count;

        double sqSum = 0.0;
        for (int i = 0; i < count; i++) {
            double diff = values[i] - mean;
            sqSum += diff * diff;
        }
        // 使用样本标准差（n - 1），与 Phase 3 预研脚本 statistics.stdev 保持一致
        double std = Math.sqrt(sqSum / (count - 1));
        double k = Math.max(0.1, sigmaMultiplier);
        double lower = mean - k * std;
        double upper = mean + k * std;

        if (currentValue == null) {
            return new MetricCheck(false, mean, std, lower, upper, 0.0, "");
        }

        double absDiff = Math.abs(currentValue - mean);
        boolean anomalous;
        double zScore;
        if (std <= EPSILON) {
            anomalous = absDiff > ZERO_STD_DIFF_THRESHOLD;
            zScore = anomalous ? MAX_RECORDED_Z_SCORE : 0.0;
        } else {
            anomalous = currentValue > upper || currentValue < lower;
            zScore = Math.min(absDiff / std, MAX_RECORDED_Z_SCORE);
        }

        String detail = "";
        if (anomalous) {
            String dir = currentValue > upper
                    ? String.format(Locale.ROOT, "超过上限 %.2f%s", upper, unit)
                    : String.format(Locale.ROOT, "低于下限 %.2f%s", lower, unit);
            detail = String.format(Locale.ROOT,
                    "%s %.2f%s %s（μ=%.2f%s, σ=%.2f, |Z|=%.2f）",
                    label, currentValue, unit, dir, mean, unit, std, zScore);
        }

        return new MetricCheck(anomalous, mean, std, lower, upper, zScore, detail);
    }

    private record MetricCheck(
            boolean anomalous,
            double mean,
            double std,
            double lower,
            double upper,
            double zScore,
            String detail
    ) {
    }

    public static final class ThreeSigmaResult {
        private final boolean sufficientSamples;
        private final boolean anomalous;
        private final boolean tempAnomalous;
        private final boolean humAnomalous;
        private final int sampleCount;
        private final double tempMean;
        private final double tempStd;
        private final double tempLower;
        private final double tempUpper;
        private final double tempZScore;
        private final double humMean;
        private final double humStd;
        private final double humLower;
        private final double humUpper;
        private final double humZScore;
        private final double maxZScore;
        private final String summary;

        public ThreeSigmaResult(boolean sufficientSamples,
                                boolean anomalous,
                                boolean tempAnomalous,
                                boolean humAnomalous,
                                int sampleCount,
                                double tempMean,
                                double tempStd,
                                double tempLower,
                                double tempUpper,
                                double tempZScore,
                                double humMean,
                                double humStd,
                                double humLower,
                                double humUpper,
                                double humZScore,
                                double maxZScore,
                                String summary) {
            this.sufficientSamples = sufficientSamples;
            this.anomalous = anomalous;
            this.tempAnomalous = tempAnomalous;
            this.humAnomalous = humAnomalous;
            this.sampleCount = sampleCount;
            this.tempMean = tempMean;
            this.tempStd = tempStd;
            this.tempLower = tempLower;
            this.tempUpper = tempUpper;
            this.tempZScore = tempZScore;
            this.humMean = humMean;
            this.humStd = humStd;
            this.humLower = humLower;
            this.humUpper = humUpper;
            this.humZScore = humZScore;
            this.maxZScore = maxZScore;
            this.summary = summary;
        }

        public static ThreeSigmaResult insufficient(int actualSamples, int requiredSamples, String summary) {
            return new ThreeSigmaResult(false, false, false, false, actualSamples,
                    0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, summary);
        }

        public boolean isSufficientSamples() {
            return sufficientSamples;
        }

        public boolean isAnomalous() {
            return anomalous;
        }

        public boolean isTempAnomalous() {
            return tempAnomalous;
        }

        public boolean isHumAnomalous() {
            return humAnomalous;
        }

        public int getSampleCount() {
            return sampleCount;
        }

        public double getTempMean() {
            return tempMean;
        }

        public double getTempStd() {
            return tempStd;
        }

        public double getTempLower() {
            return tempLower;
        }

        public double getTempUpper() {
            return tempUpper;
        }

        public double getTempZScore() {
            return tempZScore;
        }

        public double getHumMean() {
            return humMean;
        }

        public double getHumStd() {
            return humStd;
        }

        public double getHumLower() {
            return humLower;
        }

        public double getHumUpper() {
            return humUpper;
        }

        public double getHumZScore() {
            return humZScore;
        }

        public double getMaxZScore() {
            return maxZScore;
        }

        public String getSummary() {
            return summary;
        }
    }
}
