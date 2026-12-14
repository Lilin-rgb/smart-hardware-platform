package com.hardware.platform.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.hardware.platform.common.DateTimeParser;
import com.hardware.platform.dto.AlertStatsVO;
import com.hardware.platform.dto.CachedLatestTelemetry;
import com.hardware.platform.dto.DailyStatsVO;
import com.hardware.platform.dto.DeviceLatestVO;
import com.hardware.platform.dto.DeviceVO;
import com.hardware.platform.dto.IngestResult;
import com.hardware.platform.dto.TelemetryPayload;
import com.hardware.platform.entity.Device;
import com.hardware.platform.entity.Telemetry;
import com.hardware.platform.mapper.DeviceMapper;
import com.hardware.platform.mapper.TelemetryMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.math.RoundingMode;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * 遥测核心业务服务：
 * 1. 统一承接 MQTT 订阅与 HTTP 备用接口两条链路的数据入库；
 * 2. 负责数据合法性校验、基于唯一索引的幂等去重、设备心跳更新与 90 秒在线判定；
 * 3. 数据落库后同步写穿 Redis 最新值缓存（device:{deviceId}:latest）并执行阈值告警判定；
 * 4. 提供看板所需的最新值（优先走 Redis，异常自动降级 MySQL 并回填）、历史曲线、最近记录和当日统计查询。
 */
@Service
public class TelemetryService {

    private static final Logger log = LoggerFactory.getLogger(TelemetryService.class);

    private static final int MAX_HISTORY_LIMIT = 5000;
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

    @Autowired
    public TelemetryService(TelemetryMapper telemetryMapper,
                            DeviceMapper deviceMapper,
                            TelemetryValidator validator,
                            LatestTelemetryCache latestCache,
                            AlertService alertService,
                            AnomalyDetectionService anomalyDetectionService,
                            @Value("${platform.device-offline-seconds:90}") long offlineThresholdSeconds) {
        this(telemetryMapper, deviceMapper, validator, latestCache, alertService, anomalyDetectionService,
                Clock.system(DateTimeParser.DEFAULT_ZONE), offlineThresholdSeconds);
    }

    /**
     * 兼容第 1 阶段单元测试的构造函数（无需缓存、告警与异常检测依赖）。
     */
    TelemetryService(TelemetryMapper telemetryMapper,
                     DeviceMapper deviceMapper,
                     TelemetryValidator validator,
                     Clock clock,
                     long offlineThresholdSeconds) {
        this(telemetryMapper, deviceMapper, validator, null, null, null, clock, offlineThresholdSeconds);
    }

    /**
     * 兼容第 2 阶段单元测试的构造函数（无需异常检测依赖）。
     */
    TelemetryService(TelemetryMapper telemetryMapper,
                     DeviceMapper deviceMapper,
                     TelemetryValidator validator,
                     LatestTelemetryCache latestCache,
                     AlertService alertService,
                     Clock clock,
                     long offlineThresholdSeconds) {
        this(telemetryMapper, deviceMapper, validator, latestCache, alertService, null, clock, offlineThresholdSeconds);
    }

    /**
     * 完整依赖构造函数，供单元测试注入 Mock 缓存、告警服务、异常检测服务与可控 Clock。
     */
    TelemetryService(TelemetryMapper telemetryMapper,
                     DeviceMapper deviceMapper,
                     TelemetryValidator validator,
                     LatestTelemetryCache latestCache,
                     AlertService alertService,
                     AnomalyDetectionService anomalyDetectionService,
                     Clock clock,
                     long offlineThresholdSeconds) {
        this.telemetryMapper = telemetryMapper;
        this.deviceMapper = deviceMapper;
        this.validator = validator;
        this.latestCache = latestCache;
        this.alertService = alertService;
        this.anomalyDetectionService = anomalyDetectionService;
        this.clock = clock;
        this.offlineThresholdSeconds = offlineThresholdSeconds;
    }

    /**
     * 核心入库流程（MQTT 与 HTTP 复用）：
     * 校验 -> 毫秒时间戳转换 -> 写入 telemetry（唯一索引幂等去重）-> 更新 device 心跳 -> 写穿 Redis -> 触发告警判定。
     */
    public IngestResult ingest(TelemetryPayload payload, String source) {
        Optional<String> validationError = validator.validate(payload);
        if (validationError.isPresent()) {
            log.warn("[入库丢弃][{}] 校验不通过: reason={}, payload={}", source, validationError.get(), payload);
            return IngestResult.invalid(validationError.get());
        }

        String deviceId = payload.getDeviceId().trim();
        LocalDateTime recordedAt = DateTimeParser.fromEpochMillis(payload.getTimestamp());
        LocalDateTime now = LocalDateTime.now(clock);

        Telemetry entity = new Telemetry();
        entity.setDeviceId(deviceId);
        entity.setTemperature(payload.getTemperature().setScale(2, RoundingMode.HALF_UP));
        entity.setHumidity(payload.getHumidity().setScale(2, RoundingMode.HALF_UP));
        entity.setRecordedAt(recordedAt);
        entity.setCreatedAt(now);

        try {
            telemetryMapper.insert(entity);
        } catch (DuplicateKeyException ex) {
            // 依靠 MySQL 唯一索引 uk_device_recorded(device_id, recorded_at) 兜底去重，
            // 即使 MQTT QoS 1 重发或网络抖动导致 HTTP 重试，也不会产生脏数据或抛出 500。
            log.info("[入库去重][{}] 忽略重复上报: deviceId={}, timestamp={}, recordedAt={}",
                    source, deviceId, payload.getTimestamp(), recordedAt);
            return IngestResult.duplicate("同一设备相同时间戳已存在，已自动去重");
        }

        // 1. 更新设备在线状态与最后上报时间（若为新设备则自动登记）
        deviceMapper.upsertHeartbeat(deviceId, "设备 " + deviceId, "未配置位置", now);

        // 2. 写穿 Redis 最新值缓存（内部已做异常捕获与降级，Redis 宕机不影响主流程）
        if (latestCache != null) {
            latestCache.writeThrough(entity);
        }

        // 3. 执行阈值告警判定（MQTT 与 HTTP 共用同一份防抖+冷却判定逻辑）
        if (alertService != null) {
            alertService.evaluate(entity);
        }

        // 4. 异步执行统计异常检测（固定 3σ + 二维孤立森林；任何异常或线程池拒绝均降级，绝不影响入库主流程）
        if (anomalyDetectionService != null) {
            try {
                anomalyDetectionService.detectAsync(entity);
            } catch (Exception ex) {
                log.warn("[异常检测降级] 提交异步异常检测失败，已忽略并保持入库成功: deviceId={}, err={}",
                        deviceId, ex.getMessage());
            }
        }

        log.info("[入库成功][{}] deviceId={}, temp={}℃, hum={}%, recordedAt={}",
                source, deviceId, entity.getTemperature(), entity.getHumidity(), recordedAt);
        return IngestResult.accepted(entity);
    }

    /**
     * 查询所有设备列表，并按「90 秒未上报即 offline」规则实时计算在线状态。
     */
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

    /**
     * 查询每台设备的最新一条遥测数据，并附带前一条数据用于前端趋势箭头对比。
     * 读策略（Cache-Aside）：
     * 1. 先读 Redis Key device:{deviceId}:latest；命中直接返回，减少热点轮询对 MySQL 的压力；
     * 2. 未命中（或 Redis 故障降级）时查询 MySQL 最近 2 条记录，并尝试回填到 Redis（TTL 60 秒）。
     */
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

            Optional<CachedLatestTelemetry> cachedOpt = (latestCache != null)
                    ? latestCache.get(device.getDeviceId())
                    : Optional.empty();

            if (cachedOpt.isPresent()) {
                CachedLatestTelemetry cached = cachedOpt.get();
                vo.setTemperature(cached.getTemperature());
                vo.setHumidity(cached.getHumidity());
                vo.setRecordedAt(cached.getRecordedAt());
                vo.setPrevTemperature(cached.getPrevTemperature());
                vo.setPrevHumidity(cached.getPrevHumidity());
            } else {
                List<Telemetry> latestTwo = telemetryMapper.selectRecentByDevice(device.getDeviceId(), 2);
                if (!latestTwo.isEmpty()) {
                    Telemetry current = latestTwo.get(0);
                    vo.setTemperature(current.getTemperature());
                    vo.setHumidity(current.getHumidity());
                    vo.setRecordedAt(current.getRecordedAt());

                    Telemetry prev = latestTwo.size() >= 2 ? latestTwo.get(1) : null;
                    if (prev != null) {
                        vo.setPrevTemperature(prev.getTemperature());
                        vo.setPrevHumidity(prev.getHumidity());
                    }

                    // 缓存未命中时自动回填 Redis（Redis 不可用时内部仅记 WARN 不影响返回）
                    if (latestCache != null) {
                        latestCache.put(device.getDeviceId(), new CachedLatestTelemetry(
                                device.getDeviceId(),
                                current.getTemperature(),
                                current.getHumidity(),
                                current.getRecordedAt(),
                                prev != null ? prev.getTemperature() : null,
                                prev != null ? prev.getHumidity() : null
                        ));
                    }
                }
            }
            list.add(vo);
        }
        return list;
    }

    /**
     * 按时间范围查询单台设备的历史曲线数据。
     * 未传 start/end 时默认查询近 1 小时。
     */
    public List<Telemetry> getHistory(String deviceId, LocalDateTime start, LocalDateTime end, Integer limit) {
        LocalDateTime now = LocalDateTime.now(clock);
        LocalDateTime effectiveEnd = (end != null) ? end : now;
        LocalDateTime effectiveStart = (start != null) ? start : effectiveEnd.minusHours(1);
        if (effectiveStart.isAfter(effectiveEnd)) {
            throw new IllegalArgumentException("start 时间不能晚于 end 时间");
        }
        int effectiveLimit = (limit == null || limit <= 0) ? MAX_HISTORY_LIMIT : Math.min(limit, MAX_HISTORY_LIMIT);
        return telemetryMapper.selectHistoryByRange(deviceId, effectiveStart, effectiveEnd, effectiveLimit);
    }

    /**
     * 查询某台设备最新 N 条数据（默认 20 条，供看板「最近数据表」展示）。
     */
    public List<Telemetry> getRecent(String deviceId, Integer limit) {
        int effectiveLimit = (limit == null || limit <= 0)
                ? DEFAULT_RECENT_LIMIT
                : Math.min(limit, MAX_RECENT_LIMIT);
        return telemetryMapper.selectRecentByDevice(deviceId, effectiveLimit);
    }

    /**
     * 查询某台设备当日（00:00:00 ~ 次日 00:00:00）最高/最低/平均温湿度。
     */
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
        if (alertService != null) {
            AlertStatsVO alertStats = alertService.getAlertStats(deviceId);
            stats.setTodayAlertCount(alertStats.getTodayCount());
            stats.setUnresolvedAlertCount(alertStats.getUnresolvedCount());
        }
        return stats;
    }

    /**
     * 判定设备在线/离线状态：
     * 只要 lastSeen 距今不超过 offlineThresholdSeconds（默认 90 秒），即判为 online，否则 offline。
     */
    public String computeStatus(LocalDateTime lastSeen, LocalDateTime now) {
        if (lastSeen == null) {
            return "offline";
        }
        long elapsedSeconds = Duration.between(lastSeen, now).getSeconds();
        return elapsedSeconds <= offlineThresholdSeconds ? "online" : "offline";
    }

    /**
     * 后台定时任务：每 30 秒把数据库中超时未上报的设备刷为 offline，
     * 避免长期无查询时数据库中残留旧的 online 状态。
     */
    @Scheduled(fixedDelay = 30000)
    public void syncOfflineDevices() {
        LocalDateTime threshold = LocalDateTime.now(clock).minusSeconds(offlineThresholdSeconds);
        int updated = deviceMapper.markTimedOutDevicesOffline(threshold);
        if (updated > 0) {
            log.info("[设备状态巡检] 已将 {} 台超过 {} 秒未上报的设备标记为 offline", updated, offlineThresholdSeconds);
        }
    }
}
