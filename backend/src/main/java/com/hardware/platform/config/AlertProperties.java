package com.hardware.platform.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;

@Component
@ConfigurationProperties(prefix = "alert")
public class AlertProperties {

    private MetricThreshold temperature = new MetricThreshold(
            new BigDecimal("0"),
            new BigDecimal("35"),
            new BigDecimal("5")
    );

    private MetricThreshold humidity = new MetricThreshold(
            new BigDecimal("20"),
            new BigDecimal("85"),
            new BigDecimal("5")
    );

    private int consecutiveCount = 3;

    private long cooldownMinutes = 10;

    public MetricThreshold getTemperature() {
        return temperature;
    }

    public void setTemperature(MetricThreshold temperature) {
        this.temperature = temperature;
    }

    public MetricThreshold getHumidity() {
        return humidity;
    }

    public void setHumidity(MetricThreshold humidity) {
        this.humidity = humidity;
    }

    public int getConsecutiveCount() {
        return consecutiveCount;
    }

    public void setConsecutiveCount(int consecutiveCount) {
        this.consecutiveCount = consecutiveCount;
    }

    public long getCooldownMinutes() {
        return cooldownMinutes;
    }

    public void setCooldownMinutes(long cooldownMinutes) {
        this.cooldownMinutes = cooldownMinutes;
    }

    public static class MetricThreshold {
        private BigDecimal min;
        private BigDecimal max;
        private BigDecimal criticalDelta;

        public MetricThreshold() {
        }

        public MetricThreshold(BigDecimal min, BigDecimal max, BigDecimal criticalDelta) {
            this.min = min;
            this.max = max;
            this.criticalDelta = criticalDelta;
        }

        public BigDecimal getMin() {
            return min;
        }

        public void setMin(BigDecimal min) {
            this.min = min;
        }

        public BigDecimal getMax() {
            return max;
        }

        public void setMax(BigDecimal max) {
            this.max = max;
        }

        public BigDecimal getCriticalDelta() {
            return criticalDelta;
        }

        public void setCriticalDelta(BigDecimal criticalDelta) {
            this.criticalDelta = criticalDelta;
        }
    }
}
