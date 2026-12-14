package com.hardware.platform.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;

/**
 * 告警阈值与防抖/冷却规则配置（绑定 application.yml 中的 alert.*）。
 * 所有阈值外部化配置，不在业务代码中写死，方便不同场景或压测/验收时通过环境变量覆盖。
 */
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

    /**
     * 同一设备同一指标连续超限达到此次数才触发告警（默认 3 次），用于过滤传感器瞬时抖动。
     */
    private int consecutiveCount = 3;

    /**
     * 同一设备同一指标触发告警后的冷却时间（分钟，默认 10 分钟），避免告警风暴刷屏。
     */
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

    /**
     * 单个监控指标的上下限与严重级别判定幅度。
     */
    public static class MetricThreshold {
        private BigDecimal min;
        private BigDecimal max;
        /**
         * 超出阈值的幅度 <= criticalDelta 为 warning，> criticalDelta 为 critical。
         */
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
