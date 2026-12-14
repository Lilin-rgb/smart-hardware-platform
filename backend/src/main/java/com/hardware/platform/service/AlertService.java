package com.hardware.platform.service;

import com.hardware.platform.common.BizException;
import com.hardware.platform.common.DateTimeParser;
import com.hardware.platform.config.AlertProperties;
import com.hardware.platform.dto.AlertStatsVO;
import com.hardware.platform.entity.Alert;
import com.hardware.platform.entity.Telemetry;
import com.hardware.platform.mapper.AlertMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 阈值告警引擎服务：
 * 1. 挂载在 TelemetryService.ingest() 统一入库链路上，MQTT 与 HTTP 两条上报链路共用同一份判定逻辑；
 * 2. 边界判定：严格大于上限（> max）或严格小于下限（< min）才算超限，刚好等于阈值不算超限；
 * 3. 防抖规则：同一设备同一指标连续超限达到 consecutiveCount（默认 3 次）才记一条告警，恢复正常则计数清零；
 * 4. 冷却规则：同一设备同一指标触发告警后，cooldownMinutes（默认 10 分钟）内不再重复写入告警；
 * 5. 级别判定：超限幅度 <= criticalDelta（默认 5℃ / 5%）为 warning，> 5 为 critical；
 * 6. 状态流转：TRIGGERED -> ACKED -> RESOLVED。
 */
@Service
public class AlertService {

    private static final Logger log = LoggerFactory.getLogger(AlertService.class);

    private static final int DEFAULT_LIMIT = 20;
    private static final int MAX_LIMIT = 200;
    private static final Set<String> VALID_STATUSES = Set.of(
            Alert.STATUS_TRIGGERED, Alert.STATUS_ACKED, Alert.STATUS_RESOLVED
    );

    private final AlertMapper alertMapper;
    private final AlertProperties properties;
    private final Clock clock;

    /**
     * 按 "deviceId:metric" 维护各指标的连续超限次数与上次告警时间（内存轻量状态，防抖与冷却不依赖外部组件）。
     */
    private final ConcurrentHashMap<String, MetricBreachState> breachStates = new ConcurrentHashMap<>();

    @Autowired
    public AlertService(AlertMapper alertMapper, AlertProperties properties) {
        this(alertMapper, properties, Clock.system(DateTimeParser.DEFAULT_ZONE));
    }

    /**
     * 供单元测试注入可控 Clock，精确验证冷却期边界。
     */
    AlertService(AlertMapper alertMapper, AlertProperties properties, Clock clock) {
        this.alertMapper = alertMapper;
        this.properties = properties;
        this.clock = clock;
    }

    /**
     * 对单条已入库的遥测数据执行温湿度双指标阈值判定。
     *
     * @return 本次触发并落库的新告警列表（0~2 条）
     */
    public List<Alert> evaluate(Telemetry telemetry) {
        List<Alert> triggered = new ArrayList<>();
        if (telemetry == null || telemetry.getDeviceId() == null) {
            return triggered;
        }
        LocalDateTime now = LocalDateTime.now(clock);

        if (telemetry.getTemperature() != null) {
            evaluateMetric(
                    telemetry.getDeviceId(),
                    Alert.METRIC_TEMPERATURE,
                    "温度",
                    "℃",
                    telemetry.getTemperature(),
                    properties.getTemperature(),
                    now
            ).ifPresent(triggered::add);
        }

        if (telemetry.getHumidity() != null) {
            evaluateMetric(
                    telemetry.getDeviceId(),
                    Alert.METRIC_HUMIDITY,
                    "湿度",
                    "%",
                    telemetry.getHumidity(),
                    properties.getHumidity(),
                    now
            ).ifPresent(triggered::add);
        }

        return triggered;
    }

    private java.util.Optional<Alert> evaluateMetric(String deviceId,
                                                     String metric,
                                                     String metricLabel,
                                                     String unit,
                                                     BigDecimal value,
                                                     AlertProperties.MetricThreshold rule,
                                                     LocalDateTime now) {
        if (rule == null || rule.getMin() == null || rule.getMax() == null) {
            return java.util.Optional.empty();
        }

        String stateKey = deviceId + ":" + metric;
        MetricBreachState state = breachStates.computeIfAbsent(stateKey, k -> new MetricBreachState());

        // 判定是否超限：严格大于上限或严格小于下限；边界值（value == max 或 value == min）不算超限
        boolean overMax = value.compareTo(rule.getMax()) > 0;
        boolean belowMin = value.compareTo(rule.getMin()) < 0;

        synchronized (state) {
            if (!overMax && !belowMin) {
                // 指标恢复正常，立即清零连续超限计数
                if (state.consecutiveCount > 0) {
                    log.debug("[告警防抖] 指标恢复正常，重置连续计数: key={}, value={}", stateKey, value);
                    state.consecutiveCount = 0;
                }
                return java.util.Optional.empty();
            }

            state.consecutiveCount++;
            int requiredCount = Math.max(1, properties.getConsecutiveCount());
            if (state.consecutiveCount < requiredCount) {
                log.info("[告警防抖] 检测到超限（第 {}/{} 次，暂不告警）: deviceId={}, metric={}, value={}{}, range=[{}, {}]",
                        state.consecutiveCount, requiredCount, deviceId, metric, value, unit, rule.getMin(), rule.getMax());
                return java.util.Optional.empty();
            }

            // 已达到连续超限次数，检查冷却期（默认 10 分钟内不重复记录）
            long cooldownMinutes = Math.max(0, properties.getCooldownMinutes());
            if (state.lastAlertAt != null && cooldownMinutes > 0) {
                Duration sinceLast = Duration.between(state.lastAlertAt, now);
                if (sinceLast.compareTo(Duration.ofMinutes(cooldownMinutes)) < 0) {
                    log.info("[告警冷却] 处于 {} 分钟冷却期内，跳过重复告警并重置本次防抖计数: deviceId={}, metric={}, value={}{}, lastAlertAt={}",
                            cooldownMinutes, deviceId, metric, value, unit, state.lastAlertAt);
                    // 重置计数，避免冷却结束后残留的旧计数导致单次毛刺立即误报
                    state.consecutiveCount = 0;
                    return java.util.Optional.empty();
                }
            }

            BigDecimal threshold = overMax ? rule.getMax() : rule.getMin();
            BigDecimal exceed = overMax ? value.subtract(rule.getMax()) : rule.getMin().subtract(value);
            BigDecimal criticalDelta = rule.getCriticalDelta() != null ? rule.getCriticalDelta() : new BigDecimal("5");
            // 超限幅度 <= criticalDelta（5℃ 或 5%）为 warning，超过为 critical
            String level = exceed.compareTo(criticalDelta) > 0 ? Alert.LEVEL_CRITICAL : Alert.LEVEL_WARNING;

            String direction = overMax ? "超上限" : "低于下限";
            String message = String.format("%s连续 %d 次%s：当前 %s%s（阈值 %s%s，偏差 %s%s）",
                    metricLabel,
                    requiredCount,
                    direction,
                    value.setScale(2, RoundingMode.HALF_UP),
                    unit,
                    threshold.setScale(2, RoundingMode.HALF_UP),
                    unit,
                    exceed.setScale(2, RoundingMode.HALF_UP),
                    unit
            );

            Alert alert = new Alert();
            alert.setDeviceId(deviceId);
            alert.setMetric(metric);
            alert.setValue(value.setScale(2, RoundingMode.HALF_UP));
            alert.setThreshold(threshold.setScale(2, RoundingMode.HALF_UP));
            alert.setLevel(level);
            alert.setMessage(message);
            alert.setStatus(Alert.STATUS_TRIGGERED);
            alert.setTriggeredAt(now);
            alert.setResolvedAt(null);
            alert.setCreatedAt(now);

            alertMapper.insert(alert);
            state.lastAlertAt = now;
            state.consecutiveCount = 0;

            log.warn("[告警触发] id={}, deviceId={}, metric={}, level={}, value={}{}, threshold={}{}, msg={}",
                    alert.getId(), deviceId, metric, level, alert.getValue(), unit, alert.getThreshold(), unit, message);
            return java.util.Optional.of(alert);
        }
    }

    /**
     * 查询最新告警列表（最新在前），支持按 deviceId 与 status 过滤。
     */
    public List<Alert> listAlerts(String deviceId, String status, Integer limit) {
        String cleanDeviceId = (deviceId == null || deviceId.isBlank()) ? null : deviceId.trim();
        String cleanStatus = null;
        if (status != null && !status.isBlank()) {
            cleanStatus = status.trim().toUpperCase();
            if (!VALID_STATUSES.contains(cleanStatus)) {
                throw new BizException(40011, "不支持的告警状态筛选值: " + status + "（仅支持 TRIGGERED / ACKED / RESOLVED）");
            }
        }
        int effectiveLimit = (limit == null || limit <= 0) ? DEFAULT_LIMIT : Math.min(limit, MAX_LIMIT);
        return alertMapper.selectLatestAlerts(cleanDeviceId, cleanStatus, effectiveLimit);
    }

    /**
     * 确认告警：状态由 TRIGGERED 流转为 ACKED。
     */
    public Alert acknowledgeAlert(Long id) {
        Alert alert = alertMapper.selectById(id);
        if (alert == null) {
            throw new BizException(40401, "告警记录不存在: id=" + id);
        }
        if (Alert.STATUS_RESOLVED.equals(alert.getStatus())) {
            throw new BizException(40012, "该告警已解决，无法再次确认");
        }
        if (Alert.STATUS_ACKED.equals(alert.getStatus())) {
            return alert;
        }
        alert.setStatus(Alert.STATUS_ACKED);
        alertMapper.updateById(alert);
        log.info("[告警确认] id={}, deviceId={}, metric={}, status=TRIGGERED->ACKED",
                alert.getId(), alert.getDeviceId(), alert.getMetric());
        return alert;
    }

    /**
     * 解决告警：状态由 TRIGGERED / ACKED 流转为 RESOLVED，并记录恢复时间。
     */
    public Alert resolveAlert(Long id) {
        Alert alert = alertMapper.selectById(id);
        if (alert == null) {
            throw new BizException(40401, "告警记录不存在: id=" + id);
        }
        if (Alert.STATUS_RESOLVED.equals(alert.getStatus())) {
            return alert;
        }
        String previousStatus = alert.getStatus();
        LocalDateTime now = LocalDateTime.now(clock);
        alert.setStatus(Alert.STATUS_RESOLVED);
        alert.setResolvedAt(now);
        alertMapper.updateById(alert);
        log.info("[告警解决] id={}, deviceId={}, metric={}, status={}->RESOLVED",
                alert.getId(), alert.getDeviceId(), alert.getMetric(), previousStatus);
        return alert;
    }

    /**
     * 统计当日告警总数、未处理数（TRIGGERED + ACKED）以及各未完结状态计数。
     */
    public AlertStatsVO getAlertStats(String deviceId) {
        String cleanDeviceId = (deviceId == null || deviceId.isBlank()) ? null : deviceId.trim();
        LocalDate today = LocalDate.now(clock);
        LocalDateTime startOfDay = today.atStartOfDay();
        LocalDateTime startOfNextDay = today.plusDays(1).atStartOfDay();

        AlertStatsVO vo = new AlertStatsVO();
        vo.setDeviceId(cleanDeviceId);
        vo.setDate(today.toString());
        vo.setTodayCount(alertMapper.countByTimeRange(cleanDeviceId, startOfDay, startOfNextDay));
        vo.setUnresolvedCount(alertMapper.countUnresolved(cleanDeviceId));
        vo.setTriggeredCount(alertMapper.countByStatus(cleanDeviceId, Alert.STATUS_TRIGGERED));
        vo.setAckedCount(alertMapper.countByStatus(cleanDeviceId, Alert.STATUS_ACKED));
        return vo;
    }

    /**
     * 单个设备单个指标的防抖与冷却内存状态。
     */
    private static class MetricBreachState {
        int consecutiveCount = 0;
        LocalDateTime lastAlertAt = null;
    }
}
