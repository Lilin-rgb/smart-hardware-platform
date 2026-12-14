package com.hardware.platform.service;

import com.hardware.platform.common.BizException;
import com.hardware.platform.common.DateTimeParser;
import com.hardware.platform.config.AnomalyProperties;
import com.hardware.platform.dto.AnomalyStatsVO;
import com.hardware.platform.dto.PageResult;
import com.hardware.platform.entity.AnomalyRecord;
import com.hardware.platform.entity.Telemetry;
import com.hardware.platform.mapper.AnomalyRecordMapper;
import com.hardware.platform.mapper.TelemetryMapper;
import com.hardware.platform.service.anomaly.IsolationForestDetector;
import com.hardware.platform.service.anomaly.IsolationForestDetector.IsolationForestResult;
import com.hardware.platform.service.anomaly.ThreeSigmaDetector;
import com.hardware.platform.service.anomaly.ThreeSigmaDetector.ThreeSigmaResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * 统计异常检测编排与查询服务：
 * <p>
 * 1. 双方法融合关系：固定 3σ 为主方法，二维孤立森林（温度+湿度）为加分方法；两者「任一命中即记录」，
 *    并在 anomaly_record.method 字段明确标注来源（THREE_SIGMA / ISOLATION_FOREST / BOTH）；
 * 2. 异步非阻塞与降级策略：遥测入库后经由独立有界线程池（anomalyExecutor）异步检测，
 *    任何异常（数据库抖动、算法异常、线程池队列满）均捕获降级并记 WARN 日志，绝不影响遥测入库主链路；
 * 3. 提供分页查询（支持按设备、检出方法、时间范围筛选）与统计汇总接口。
 */
@Service
public class AnomalyDetectionService {

    private static final Logger log = LoggerFactory.getLogger(AnomalyDetectionService.class);

    private static final int DEFAULT_PAGE = 1;
    private static final int DEFAULT_SIZE = 20;
    private static final int MAX_SIZE = 200;
    private static final Set<String> VALID_METHODS = Set.of(
            AnomalyRecord.METHOD_THREE_SIGMA,
            AnomalyRecord.METHOD_ISOLATION_FOREST,
            AnomalyRecord.METHOD_BOTH
    );

    private final TelemetryMapper telemetryMapper;
    private final AnomalyRecordMapper anomalyRecordMapper;
    private final ThreeSigmaDetector threeSigmaDetector;
    private final IsolationForestDetector isolationForestDetector;
    private final AnomalyProperties properties;
    private final Clock clock;

    @Autowired
    public AnomalyDetectionService(TelemetryMapper telemetryMapper,
                                   AnomalyRecordMapper anomalyRecordMapper,
                                   ThreeSigmaDetector threeSigmaDetector,
                                   IsolationForestDetector isolationForestDetector,
                                   AnomalyProperties properties) {
        this(telemetryMapper, anomalyRecordMapper, threeSigmaDetector, isolationForestDetector,
                properties, Clock.system(DateTimeParser.DEFAULT_ZONE));
    }

    AnomalyDetectionService(TelemetryMapper telemetryMapper,
                            AnomalyRecordMapper anomalyRecordMapper,
                            ThreeSigmaDetector threeSigmaDetector,
                            IsolationForestDetector isolationForestDetector,
                            AnomalyProperties properties,
                            Clock clock) {
        this.telemetryMapper = telemetryMapper;
        this.anomalyRecordMapper = anomalyRecordMapper;
        this.threeSigmaDetector = threeSigmaDetector;
        this.isolationForestDetector = isolationForestDetector;
        this.properties = properties;
        this.clock = clock;
    }

    /**
     * 遥测入库后的异步检测入口（运行于独立线程池 anomalyExecutor）。
     * 捕获所有 Throwable 避免未处理异常影响线程池稳定性或干扰入库主流程。
     */
    @Async("anomalyExecutor")
    public void detectAsync(Telemetry telemetry) {
        try {
            detectAndRecord(telemetry);
        } catch (Throwable ex) {
            log.warn("[异常检测降级] 异步检测执行失败，已忽略并保持遥测入库正常: deviceId={}, err={}",
                    telemetry != null ? telemetry.getDeviceId() : null, ex.getMessage());
        }
    }

    /**
     * 对单条遥测记录执行固定 3σ + 二维孤立森林联合判定，并在命中时落库 anomaly_record。
     *
     * @return 若命中异常并落库则返回对应 AnomalyRecord；若未启用、样本不足或判定正常则返回 Optional.empty()
     */
    public Optional<AnomalyRecord> detectAndRecord(Telemetry telemetry) {
        if (!properties.isEnabled() || telemetry == null || telemetry.getDeviceId() == null
                || telemetry.getRecordedAt() == null) {
            return Optional.empty();
        }

        int windowSize = Math.max(properties.getMinSamples(), properties.getWindowSize());
        int minSamples = Math.max(2, properties.getMinSamples());

        List<Telemetry> history = telemetryMapper.selectRecentBefore(
                telemetry.getDeviceId(),
                telemetry.getRecordedAt(),
                windowSize
        );

        ThreeSigmaResult sigmaRes = threeSigmaDetector.detect(
                history,
                telemetry.getTemperature(),
                telemetry.getHumidity(),
                minSamples,
                properties.getSigmaMultiplier()
        );

        if (!sigmaRes.isSufficientSamples()) {
            log.info("[异常检测跳过] deviceId={}, {}", telemetry.getDeviceId(), sigmaRes.getSummary());
            return Optional.empty();
        }

        AnomalyProperties.IsolationForestConfig ifConfig = properties.getIsolationForest();
        IsolationForestResult ifRes = null;
        if (ifConfig != null && ifConfig.isEnabled()) {
            ifRes = isolationForestDetector.detect(
                    history,
                    telemetry.getTemperature(),
                    telemetry.getHumidity(),
                    minSamples,
                    ifConfig.getNumTrees(),
                    ifConfig.getSubSampleSize(),
                    ifConfig.getScoreThreshold(),
                    ifConfig.getRandomSeed()
            );
        }

        boolean sigmaHit = sigmaRes.isAnomalous();
        boolean ifHit = ifRes != null && ifRes.isSufficientSamples() && ifRes.isAnomalous();
        if (!sigmaHit && !ifHit) {
            return Optional.empty();
        }

        String method;
        String reason;
        if (sigmaHit && ifHit) {
            method = AnomalyRecord.METHOD_BOTH;
            reason = sigmaRes.getSummary() + " | " + ifRes.getSummary();
        } else if (sigmaHit) {
            method = AnomalyRecord.METHOD_THREE_SIGMA;
            reason = sigmaRes.getSummary();
        } else {
            method = AnomalyRecord.METHOD_ISOLATION_FOREST;
            reason = ifRes.getSummary();
        }

        String metric = resolveMetric(sigmaRes, ifHit);
        LocalDateTime now = LocalDateTime.now(clock);

        AnomalyRecord record = new AnomalyRecord();
        record.setTelemetryId(telemetry.getId());
        record.setDeviceId(telemetry.getDeviceId());
        record.setMetric(metric);
        record.setMethod(method);
        record.setTemperature(telemetry.getTemperature().setScale(2, RoundingMode.HALF_UP));
        record.setHumidity(telemetry.getHumidity().setScale(2, RoundingMode.HALF_UP));
        record.setZScore(BigDecimal.valueOf(sigmaRes.getMaxZScore()).setScale(3, RoundingMode.HALF_UP));
        if (ifRes != null && ifRes.isSufficientSamples()) {
            record.setIforestScore(BigDecimal.valueOf(ifRes.getScore()).setScale(4, RoundingMode.HALF_UP));
        }
        record.setReason(truncate(reason, 500));
        record.setRecordedAt(telemetry.getRecordedAt());
        record.setDetectedAt(now);

        try {
            anomalyRecordMapper.insert(record);
            log.warn("[异常检出] id={}, deviceId={}, method={}, metric={}, temp={}℃, hum={}%, zScore={}, iforestScore={}, reason={}",
                    record.getId(), record.getDeviceId(), method, metric,
                    record.getTemperature(), record.getHumidity(),
                    record.getZScore(), record.getIforestScore(), record.getReason());
            return Optional.of(record);
        } catch (DuplicateKeyException ex) {
            log.info("[异常检测去重] 同一设备该时刻异常记录已存在，已忽略: deviceId={}, recordedAt={}",
                    telemetry.getDeviceId(), telemetry.getRecordedAt());
            return Optional.empty();
        }
    }

    /**
     * 分页查询异常检测记录（最新采集时间在前）。
     */
    public PageResult<AnomalyRecord> listAnomalies(String deviceId,
                                                   String method,
                                                   LocalDateTime start,
                                                   LocalDateTime end,
                                                   Integer page,
                                                   Integer size) {
        String cleanDeviceId = (deviceId == null || deviceId.isBlank()) ? null : deviceId.trim();
        String cleanMethod = null;
        if (method != null && !method.isBlank()) {
            cleanMethod = method.trim().toUpperCase();
            if (!VALID_METHODS.contains(cleanMethod)) {
                throw new BizException(40031,
                        "不支持的异常检出方法筛选值: " + method + "（仅支持 THREE_SIGMA / ISOLATION_FOREST / BOTH）");
            }
        }
        if (start != null && end != null && start.isAfter(end)) {
            throw new IllegalArgumentException("start 时间不能晚于 end 时间");
        }

        int effectivePage = (page == null || page < 1) ? DEFAULT_PAGE : page;
        int effectiveSize = (size == null || size < 1) ? DEFAULT_SIZE : Math.min(size, MAX_SIZE);
        int offset = (effectivePage - 1) * effectiveSize;

        long total = anomalyRecordMapper.countByCondition(cleanDeviceId, cleanMethod, start, end);
        List<AnomalyRecord> records = total == 0
                ? List.of()
                : anomalyRecordMapper.selectPageByCondition(cleanDeviceId, cleanMethod, start, end, effectiveSize, offset);

        return new PageResult<>(records, total, effectivePage, effectiveSize);
    }

    /**
     * 汇总异常检测统计信息（总量、今日量、各检出方法分布与配置参数）。
     */
    public AnomalyStatsVO getAnomalyStats(String deviceId) {
        String cleanDeviceId = (deviceId == null || deviceId.isBlank()) ? null : deviceId.trim();
        LocalDate today = LocalDate.now(clock);
        LocalDateTime startOfDay = today.atStartOfDay();
        LocalDateTime startOfNextDay = today.plusDays(1).atStartOfDay();

        AnomalyStatsVO vo = new AnomalyStatsVO();
        vo.setDeviceId(cleanDeviceId);
        vo.setDate(today.toString());
        vo.setTotalCount(anomalyRecordMapper.countByCondition(cleanDeviceId, null, null, null));
        vo.setTodayCount(anomalyRecordMapper.countByTimeRange(cleanDeviceId, startOfDay, startOfNextDay));
        vo.setThreeSigmaCount(anomalyRecordMapper.countByMethod(cleanDeviceId, AnomalyRecord.METHOD_THREE_SIGMA));
        vo.setIsolationForestCount(anomalyRecordMapper.countByMethod(cleanDeviceId, AnomalyRecord.METHOD_ISOLATION_FOREST));
        vo.setBothCount(anomalyRecordMapper.countByMethod(cleanDeviceId, AnomalyRecord.METHOD_BOTH));
        vo.setLatestAnomalyAt(anomalyRecordMapper.selectLatestRecordedAt(cleanDeviceId));
        vo.setWindowSize(properties.getWindowSize());
        vo.setMinSamples(properties.getMinSamples());
        return vo;
    }

    private String resolveMetric(ThreeSigmaResult sigmaRes, boolean ifHit) {
        if (sigmaRes.isTempAnomalous() && sigmaRes.isHumAnomalous()) {
            return AnomalyRecord.METRIC_TEMP_HUMIDITY;
        }
        if (sigmaRes.isTempAnomalous()) {
            return AnomalyRecord.METRIC_TEMPERATURE;
        }
        if (sigmaRes.isHumAnomalous()) {
            return AnomalyRecord.METRIC_HUMIDITY;
        }
        return ifHit ? AnomalyRecord.METRIC_TEMP_HUMIDITY : AnomalyRecord.METRIC_TEMPERATURE;
    }

    private String truncate(String text, int maxLen) {
        if (text == null || text.length() <= maxLen) {
            return text;
        }
        return text.substring(0, maxLen - 3) + "...";
    }
}
