package com.hardware.platform.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 统计异常检测配置（绑定 application.yml 中的 anomaly.*）。
 * <p>
 * 依据 Phase 3 预研结论（固定 3σ 主方法 + 二维孤立森林加分项，不接滑动窗口 Z-score），
 * 所有关键参数均外部化，支持通过环境变量灵活调整。
 */
@Component
@ConfigurationProperties(prefix = "anomaly")
public class AnomalyProperties {

    /**
     * 是否开启入库后的异常检测。
     */
    private boolean enabled = true;

    /**
     * 每台设备参与统计基线计算的最近历史遥测条数 N（默认 100）。
     */
    private int windowSize = 100;

    /**
     * 最小历史样本数：少于该条数时不进行异常判定并说明样本不足（默认 20）。
     */
    private int minSamples = 20;

    /**
     * 固定 3σ 的标准差倍数阈值（默认 3.0，即超出 μ ± 3σ 判为异常）。
     */
    private double sigmaMultiplier = 3.0;

    /**
     * 纯 Java 二维孤立森林配置。
     */
    private IsolationForestConfig isolationForest = new IsolationForestConfig();

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public int getWindowSize() {
        return windowSize;
    }

    public void setWindowSize(int windowSize) {
        this.windowSize = windowSize;
    }

    public int getMinSamples() {
        return minSamples;
    }

    public void setMinSamples(int minSamples) {
        this.minSamples = minSamples;
    }

    public double getSigmaMultiplier() {
        return sigmaMultiplier;
    }

    public void setSigmaMultiplier(double sigmaMultiplier) {
        this.sigmaMultiplier = sigmaMultiplier;
    }

    public IsolationForestConfig getIsolationForest() {
        return isolationForest;
    }

    public void setIsolationForest(IsolationForestConfig isolationForest) {
        this.isolationForest = isolationForest;
    }

    public static class IsolationForestConfig {
        private boolean enabled = true;
        private int numTrees = 64;
        private int subSampleSize = 128;
        private double scoreThreshold = 0.65;
        private long randomSeed = 42L;

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public int getNumTrees() {
            return numTrees;
        }

        public void setNumTrees(int numTrees) {
            this.numTrees = numTrees;
        }

        public int getSubSampleSize() {
            return subSampleSize;
        }

        public void setSubSampleSize(int subSampleSize) {
            this.subSampleSize = subSampleSize;
        }

        public double getScoreThreshold() {
            return scoreThreshold;
        }

        public void setScoreThreshold(double scoreThreshold) {
            this.scoreThreshold = scoreThreshold;
        }

        public long getRandomSeed() {
            return randomSeed;
        }

        public void setRandomSeed(long randomSeed) {
            this.randomSeed = randomSeed;
        }
    }
}
