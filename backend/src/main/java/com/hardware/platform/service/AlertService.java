package com.hardware.platform.service;

import com.hardware.platform.common.BizException;
import com.hardware.platform.config.AlertProperties;
import com.hardware.platform.dto.AlertStatsVO;
import com.hardware.platform.dto.InputLimits;
import com.hardware.platform.dto.ThresholdRequest;
import com.hardware.platform.entity.Alert;
import com.hardware.platform.entity.Telemetry;
import com.hardware.platform.mapper.AlertMapper;
import com.hardware.platform.mapper.ThresholdMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** 同一设备的温湿度分别计数。只有严格超限、连续达标且不在冷却期才写入告警。 */
@Service
public class AlertService {

    private static final Logger log = LoggerFactory.getLogger(AlertService.class);

    public static final String UNRESOLVED = "UNRESOLVED";

    private static final int INVALID_STATUS = 40011;
    private static final int ALREADY_RESOLVED = 40012;
    private static final int ALERT_NOT_FOUND = 40401;
    private static final int DEFAULT_LIMIT = 20;
    private static final int MAX_LIMIT = 200;
    private static final Set<String> VALID_STATUSES = Set.of(
            Alert.STATUS_TRIGGERED, Alert.STATUS_ACKED, Alert.STATUS_RESOLVED, UNRESOLVED
    );

    private final AlertMapper alertMapper;
    private final AlertProperties properties;
    private final Clock clock;
    private final ThresholdMapper thresholdMapper;
    private final ConcurrentHashMap<String, DeviceState> states = new ConcurrentHashMap<>();

    public AlertService(AlertMapper alertMapper, AlertProperties properties, Clock clock,
                        ThresholdMapper thresholdMapper) {
        this.alertMapper = alertMapper;
        this.properties = properties;
        this.clock = clock;
        this.thresholdMapper = thresholdMapper;
    }

    public void clearState(String deviceId) {
        // 与数据库的编号大小写规则一致，重置时同时移除两项指标的计数和冷却时间。
        states.remove(deviceId.toUpperCase(Locale.ROOT));
    }

    public List<Alert> evaluate(Telemetry telemetry) {
        List<Alert> triggered = new ArrayList<>();
        if (telemetry == null || telemetry.getDeviceId() == null) {
            return triggered;
        }

        String deviceId = telemetry.getDeviceId();
        DeviceState state = states.computeIfAbsent(deviceId.toUpperCase(Locale.ROOT), key -> new DeviceState());
        // 先取状态再读配置，修改阈值后并发中的旧判定只能写回已移除的状态。
        synchronized (state) {
            ThresholdRequest limits = thresholdMapper.find(deviceId);
            LocalDateTime now = LocalDateTime.now(clock);
            AlertProperties.MetricThreshold temp = properties.getTemperature();
            AlertProperties.MetricThreshold hum = properties.getHumidity();
            if (limits != null) {
                temp = new AlertProperties.MetricThreshold(limits.tempMin(), limits.tempMax(), temp.getCriticalDelta());
                hum = new AlertProperties.MetricThreshold(limits.humMin(), limits.humMax(), hum.getCriticalDelta());
            }
            evaluateMetric(state.temperature, deviceId, Alert.METRIC_TEMPERATURE, "温度", "℃",
                    telemetry.getTemperature(), temp, now).ifPresent(triggered::add);
            evaluateMetric(state.humidity, deviceId, Alert.METRIC_HUMIDITY, "湿度", "%",
                    telemetry.getHumidity(), hum, now).ifPresent(triggered::add);
        }
        return triggered;
    }

    private Optional<Alert> evaluateMetric(MetricBreachState state, String deviceId, String metric,
                                           String label, String unit, BigDecimal value,
                                           AlertProperties.MetricThreshold rule, LocalDateTime now) {
        if (value == null) {
            return Optional.empty();
        }
        boolean high = value.compareTo(rule.getMax()) > 0;
        if (!high && value.compareTo(rule.getMin()) >= 0) {
            state.consecutiveCount = 0;
            return Optional.empty();
        }
        // 上下限方向相反时重新计数，防止把交替跳变描述为持续过高或过低。
        if (state.high != high) {
            state.high = high;
            state.consecutiveCount = 0;
        }
        int requiredCount = properties.getConsecutiveCount();
        if (++state.consecutiveCount < requiredCount) {
            return Optional.empty();
        }
        state.consecutiveCount = 0;
        Duration cooldown = Duration.ofMinutes(properties.getCooldownMinutes());
        if (state.lastAlertAt != null && now.isBefore(state.lastAlertAt.plus(cooldown))) {
            return Optional.empty();
        }

        BigDecimal threshold = high ? rule.getMax() : rule.getMin();
        BigDecimal exceed = value.subtract(threshold).abs();
        String level = exceed.compareTo(rule.getCriticalDelta()) > 0 ? Alert.LEVEL_CRITICAL : Alert.LEVEL_WARNING;
        String message = String.format(Locale.ROOT, "%s连续 %d 次%s，当前 %.2f%s（阈值 %.2f%s，偏差 %.2f%s）",
                label, requiredCount, high ? "超上限" : "低于下限", value, unit, threshold, unit, exceed, unit);

        Alert alert = new Alert();
        alert.setDeviceId(deviceId);
        alert.setMetric(metric);
        alert.setValue(value.setScale(InputLimits.SCALE, RoundingMode.HALF_UP));
        alert.setThreshold(threshold.setScale(InputLimits.SCALE, RoundingMode.HALF_UP));
        alert.setLevel(level);
        alert.setMessage(message);
        alert.setStatus(Alert.STATUS_TRIGGERED);
        alert.setTriggeredAt(now);
        alert.setCreatedAt(now);

        alertMapper.insert(alert);
        state.lastAlertAt = now;
        log.warn("[告警触发] id={}, deviceId={}, level={}, message={}", alert.getId(), deviceId, level, message);
        return Optional.of(alert);
    }

    public List<Alert> listAlerts(String deviceId, String status, Integer limit) {
        String cleanDeviceId = (deviceId == null || deviceId.isBlank()) ? null : deviceId.trim();
        String cleanStatus = null;
        if (status != null && !status.isBlank()) {
            cleanStatus = status.trim().toUpperCase(Locale.ROOT);
            if (!VALID_STATUSES.contains(cleanStatus)) {
                throw new BizException(INVALID_STATUS, "不支持该告警状态");
            }
        }
        int effectiveLimit = (limit == null || limit <= 0) ? DEFAULT_LIMIT : Math.min(limit, MAX_LIMIT);
        return alertMapper.selectLatestAlerts(cleanDeviceId, cleanStatus, effectiveLimit);
    }

    public synchronized Alert acknowledgeAlert(Long id) {
        Alert alert = alertMapper.selectById(id);
        if (alert == null) {
            throw new BizException(ALERT_NOT_FOUND, "告警记录不存在");
        }
        if (Alert.STATUS_RESOLVED.equals(alert.getStatus())) {
            throw new BizException(ALREADY_RESOLVED, "该告警已解决，无法再次确认");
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

    public synchronized Alert resolveAlert(Long id) {
        Alert alert = alertMapper.selectById(id);
        if (alert == null) {
            throw new BizException(ALERT_NOT_FOUND, "告警记录不存在");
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

    private static final class DeviceState {
        final MetricBreachState temperature = new MetricBreachState();
        final MetricBreachState humidity = new MetricBreachState();
    }

    private static final class MetricBreachState {
        boolean high;
        int consecutiveCount;
        LocalDateTime lastAlertAt;
    }
}
