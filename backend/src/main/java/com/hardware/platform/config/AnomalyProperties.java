package com.hardware.platform.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "anomaly")
public class AnomalyProperties {

    private boolean enabled = true;

    private int windowSize = 100;

    private int minSamples = 20;

    private double sigmaMultiplier = 3.0;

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
