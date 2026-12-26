package com.hardware.platform.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 统计异常检测记录实体类（映射数据库表 anomaly_record）。
 * <p>
 * 记录固定 3σ 主方法与纯 Java 二维孤立森林的检出结果（两者任一命中即记录，并标注来源方法）。
 */
@TableName("anomaly_record")
public class AnomalyRecord {

    public static final String METHOD_THREE_SIGMA = "THREE_SIGMA";
    public static final String METHOD_ISOLATION_FOREST = "ISOLATION_FOREST";
    public static final String METHOD_BOTH = "BOTH";

    public static final String METRIC_TEMPERATURE = "temperature";
    public static final String METRIC_HUMIDITY = "humidity";
    public static final String METRIC_TEMP_HUMIDITY = "temp_humidity";

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long telemetryId;
    private String deviceId;
    private String metric;
    private String method;
    private BigDecimal temperature;
    private BigDecimal humidity;

    @TableField("z_score")
    @JsonProperty("zScore")
    private BigDecimal zScore;

    @TableField("iforest_score")
    @JsonProperty("iforestScore")
    private BigDecimal iforestScore;
    private String reason;
    private LocalDateTime recordedAt;
    private LocalDateTime detectedAt;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getTelemetryId() {
        return telemetryId;
    }

    public void setTelemetryId(Long telemetryId) {
        this.telemetryId = telemetryId;
    }

    public String getDeviceId() {
        return deviceId;
    }

    public void setDeviceId(String deviceId) {
        this.deviceId = deviceId;
    }

    public String getMetric() {
        return metric;
    }

    public void setMetric(String metric) {
        this.metric = metric;
    }

    // 根据检出方法推导，历史记录也能使用相同的复核规则。
    public String getGrade() {
        return METHOD_BOTH.equals(method) ? "优先复核" : "观察";
    }

    public String getMethod() {
        return method;
    }

    public void setMethod(String method) {
        this.method = method;
    }

    public BigDecimal getTemperature() {
        return temperature;
    }

    public void setTemperature(BigDecimal temperature) {
        this.temperature = temperature;
    }

    public BigDecimal getHumidity() {
        return humidity;
    }

    public void setHumidity(BigDecimal humidity) {
        this.humidity = humidity;
    }

    public BigDecimal getZScore() {
        return zScore;
    }

    public void setZScore(BigDecimal zScore) {
        this.zScore = zScore;
    }

    public BigDecimal getIforestScore() {
        return iforestScore;
    }

    public void setIforestScore(BigDecimal iforestScore) {
        this.iforestScore = iforestScore;
    }

    public String getReason() {
        return reason;
    }

    public void setReason(String reason) {
        this.reason = reason;
    }

    public LocalDateTime getRecordedAt() {
        return recordedAt;
    }

    public void setRecordedAt(LocalDateTime recordedAt) {
        this.recordedAt = recordedAt;
    }

    public LocalDateTime getDetectedAt() {
        return detectedAt;
    }

    public void setDetectedAt(LocalDateTime detectedAt) {
        this.detectedAt = detectedAt;
    }
}
