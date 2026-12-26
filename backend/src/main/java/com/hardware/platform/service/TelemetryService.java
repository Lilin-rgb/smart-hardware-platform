package com.hardware.platform.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.hardware.platform.common.DateTimeParser;
import com.hardware.platform.dto.AlertStatsVO;
import com.hardware.platform.dto.InputLimits;
import com.hardware.platform.dto.DailyStatsVO;
import com.hardware.platform.dto.DeviceLatestVO;
import com.hardware.platform.dto.DeviceVO;
import com.hardware.platform.dto.IngestResultVO;
import com.hardware.platform.dto.TelemetryRequest;
import com.hardware.platform.entity.Device;
import com.hardware.platform.entity.Telemetry;
import com.hardware.platform.mapper.DeviceMapper;
import com.hardware.platform.mapper.TelemetryMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

@Service
public class TelemetryService {

    private static final Logger log = LoggerFactory.getLogger(TelemetryService.class);

    private static final int MAX_HISTORY_LIMIT = 5000;
    private static final long DEFAULT_HISTORY_HOURS = 1;
    private static final long STATUS_CHECK_MS = 30_000;
    private static final int DEFAULT_RECENT_LIMIT = 20;
    private static final int MAX_RECENT_LIMIT = 200;

    private final TelemetryMapper telemetryMapper;
    private final DeviceMapper deviceMapper;
    private final TelemetryValidator validator;
    private final LatestTelemetryCache latestCache;
    private final AlertService alertService;
    private final AnomalyDetectionService anomalyDetectionService;
    private final Clock clock;
    private final long offlineThresholdSeconds;

    public TelemetryService(TelemetryMapper telemetryMapper,
                            DeviceMapper deviceMapper,
                            TelemetryValidator validator,
                            LatestTelemetryCache latestCache,
                            AlertService alertService,
                            AnomalyDetectionService anomalyDetectionService,
                            Clock clock,
                            @Value("${platform.device-offline-seconds}") long offlineThresholdSeconds) {
        this.telemetryMapper = telemetryMapper;
        this.deviceMapper = deviceMapper;
        this.validator = validator;
        this.latestCache = latestCache;
        this.alertService = alertService;
        this.anomalyDetectionService = anomalyDetectionService;
        this.clock = clock;
        this.offlineThresholdSeconds = offlineThresholdSeconds;
    }

    // 采样、心跳与阈值告警在同一事务内落库。
    @Transactional
    public IngestResultVO ingest(TelemetryRequest payload, String source) {
        Optional<String> validationError = validator.validate(payload);
        if (validationError.isPresent()) {
            log.warn("[入库丢弃][{}] 校验不通过: reason={}", source, validationError.get());
            return IngestResultVO.invalid(validationError.get());
        }

        String deviceId = payload.getDeviceId().trim();
        LocalDateTime recordedAt = DateTimeParser.fromEpochMillis(payload.getTimestamp());
        LocalDateTime now = LocalDateTime.now(clock);

        Telemetry entity = new Telemetry();
        entity.setDeviceId(deviceId);
        entity.setTemperature(payload.getTemperature().setScale(InputLimits.SCALE, RoundingMode.HALF_UP));
        entity.setHumidity(payload.getHumidity().setScale(InputLimits.SCALE, RoundingMode.HALF_UP));
        entity.setRecordedAt(recordedAt);
        entity.setCreatedAt(now);

        try {
            telemetryMapper.insert(entity);
        } catch (DuplicateKeyException ex) {
            // 以设备和采集时间为唯一键，重传消息不再推进告警计数。
            log.info("[入库去重][{}] 忽略重复上报: deviceId={}, timestamp={}, recordedAt={}",
                    source, deviceId, payload.getTimestamp(), recordedAt);
            return IngestResultVO.duplicate("同一设备相同时间戳已存在，已自动去重");
        }

        deviceMapper.upsertHeartbeat(deviceId, "设备 " + deviceId, "未配置位置", now);
        alertService.evaluate(entity);

        // 避免事务回滚后留下虚假缓存，异步检测也只读取已提交的历史记录。
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    refreshAfterCommit(entity);
                }
            });
        } else {
            refreshAfterCommit(entity);
        }
        return IngestResultVO.accepted(entity);
    }

    private void refreshAfterCommit(Telemetry entity) {
        latestCache.writeThrough(entity);
        try {
            anomalyDetectionService.detectAsync(entity);
        } catch (RuntimeException ex) {
            log.warn("[异常检测降级] 提交任务失败，deviceId={}, error={}", entity.getDeviceId(), ex.getMessage());
        }
    }

    public List<DeviceVO> listDevices() {
        List<Device> devices = deviceMapper.selectList(
                new LambdaQueryWrapper<Device>().orderByAsc(Device::getDeviceId)
        );
        LocalDateTime now = LocalDateTime.now(clock);
        List<DeviceVO> result = new ArrayList<>(devices.size());
        for (Device device : devices) {
            DeviceVO vo = new DeviceVO();
            vo.setDeviceId(device.getDeviceId());
            vo.setName(device.getName());
            vo.setLocation(device.getLocation());
            vo.setLastSeen(device.getLastSeen());
            vo.setStatus(computeStatus(device.getLastSeen(), now));
            result.add(vo);
        }
        return result;
    }

    public List<DeviceLatestVO> getLatestForAllDevices() {
        List<Device> devices = deviceMapper.selectList(
                new LambdaQueryWrapper<Device>().orderByAsc(Device::getDeviceId)
        );
        LocalDateTime now = LocalDateTime.now(clock);
        List<DeviceLatestVO> list = new ArrayList<>(devices.size());

        for (Device device : devices) {
            DeviceLatestVO vo = new DeviceLatestVO();
            vo.setDeviceId(device.getDeviceId());
            vo.setName(device.getName());
            vo.setLocation(device.getLocation());
            vo.setLastSeen(device.getLastSeen());
            vo.setStatus(computeStatus(device.getLastSeen(), now));

            latestCache.getOrLoad(device.getDeviceId()).ifPresent(cached -> {
                vo.setTemperature(cached.getTemperature());
                vo.setHumidity(cached.getHumidity());
                vo.setRecordedAt(cached.getRecordedAt());
                vo.setPrevTemperature(cached.getPrevTemperature());
                vo.setPrevHumidity(cached.getPrevHumidity());
            });
            // 心跳使用接收时间，补发旧数据或设备时钟漂移时另行提示读数失效。
            vo.setStale(vo.getRecordedAt() == null
                    || vo.getRecordedAt().isBefore(now.minusSeconds(offlineThresholdSeconds))
                    || vo.getRecordedAt().isAfter(now.plusSeconds(offlineThresholdSeconds)));
            list.add(vo);
        }
        return list;
    }

    public List<Telemetry> getHistory(String deviceId, LocalDateTime start, LocalDateTime end, Integer limit) {
        LocalDateTime now = LocalDateTime.now(clock);
        LocalDateTime effectiveEnd = (end != null) ? end : now;
        LocalDateTime effectiveStart = (start != null) ? start : effectiveEnd.minusHours(DEFAULT_HISTORY_HOURS);
        if (effectiveStart.isAfter(effectiveEnd)) {
            throw new IllegalArgumentException("start 时间不能晚于 end 时间");
        }
        int effectiveLimit = (limit == null || limit <= 0) ? MAX_HISTORY_LIMIT : Math.min(limit, MAX_HISTORY_LIMIT);
        return telemetryMapper.selectHistoryByRange(deviceId, effectiveStart, effectiveEnd, effectiveLimit);
    }

    public List<Telemetry> getRecent(String deviceId, Integer limit) {
        int effectiveLimit = (limit == null || limit <= 0)
                ? DEFAULT_RECENT_LIMIT
                : Math.min(limit, MAX_RECENT_LIMIT);
        return telemetryMapper.selectRecentByDevice(deviceId, effectiveLimit);
    }

    public DailyStatsVO getTodayStats(String deviceId) {
        LocalDate today = LocalDate.now(clock);
        LocalDateTime startOfDay = today.atStartOfDay();
        LocalDateTime startOfNextDay = today.plusDays(1).atStartOfDay();

        DailyStatsVO stats = telemetryMapper.selectStatsByRange(deviceId, startOfDay, startOfNextDay);
        if (stats == null) {
            stats = new DailyStatsVO();
        }
        stats.setDeviceId(deviceId);
        stats.setDate(today.toString());
        AlertStatsVO alertStats = alertService.getAlertStats(deviceId);
        stats.setTodayAlertCount(alertStats.getTodayCount());
        stats.setUnresolvedAlertCount(alertStats.getUnresolvedCount());
        return stats;
    }

    public String computeStatus(LocalDateTime lastSeen, LocalDateTime now) {
        return lastSeen == null || lastSeen.isBefore(now.minusSeconds(offlineThresholdSeconds))
                ? "offline" : "online";
    }

    // 无人查看看板时，也要让数据库中的在线标记跟随心跳超时。
    @Scheduled(fixedDelay = STATUS_CHECK_MS)
    public void syncOfflineDevices() {
        LocalDateTime threshold = LocalDateTime.now(clock).minusSeconds(offlineThresholdSeconds);
        int updated = deviceMapper.markTimedOutDevicesOffline(threshold);
        if (updated > 0) {
            log.info("[设备状态巡检] 已将 {} 台超过 {} 秒未上报的设备标记为 offline", updated, offlineThresholdSeconds);
        }
    }
}
