package com.hardware.platform.service;

import com.hardware.platform.common.BizException;
import com.hardware.platform.common.DateTimeParser;
import com.hardware.platform.dto.AlertStatsVO;
import com.hardware.platform.dto.AnomalyStatsVO;
import com.hardware.platform.dto.DailyStatsVO;
import com.hardware.platform.dto.DeviceVO;
import com.hardware.platform.dto.PageResult;
import com.hardware.platform.dto.QaRequest;
import com.hardware.platform.dto.QaResponse;
import com.hardware.platform.entity.Alert;
import com.hardware.platform.entity.AnomalyRecord;
import com.hardware.platform.entity.Telemetry;
import com.hardware.platform.mapper.TelemetryMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 受限模板规则问答服务（不接入外部大模型 API）：
 * <p>
 * 仅通过确定性规则解析平台预设问题，并严格基于 MySQL 真实查询结果作答；
 * 当问题无法解析、目标设备不存在或数据库暂无数据时，明确说明答不出，绝不编造任何数值。
 * <p>
 * 支持意图：
 * 1. LAST_REPORT_TIME：某设备最近一次上报时间；
 * 2. RECENT_ALERTS：最近告警 / 未处理告警查询；
 * 3. RECENT_ANOMALIES：最近异常检测记录与统计；
 * 4. DEVICE_STATUS：哪些设备在线 / 离线；
 * 5. TODAY_EXTREMES：今天最高 / 最低 / 平均温湿度；
 * 6. CURRENT_READING：某设备现在温度 / 湿度多少。
 */
@Service
public class QaService {

    public static final String INTENT_CURRENT_READING = "CURRENT_READING";
    public static final String INTENT_TODAY_EXTREMES = "TODAY_EXTREMES";
    public static final String INTENT_RECENT_ALERTS = "RECENT_ALERTS";
    public static final String INTENT_DEVICE_STATUS = "DEVICE_STATUS";
    public static final String INTENT_LAST_REPORT_TIME = "LAST_REPORT_TIME";
    public static final String INTENT_RECENT_ANOMALIES = "RECENT_ANOMALIES";
    public static final String INTENT_UNSUPPORTED = "UNSUPPORTED";

    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    /**
     * 匹配显式设备编号样式（如 DEV-001、STM32-LAB-01、NODE_02）。
     */
    private static final Pattern EXPLICIT_DEVICE_ID_PATTERN =
            Pattern.compile("(?i)(?<![A-Za-z0-9])([A-Za-z]{2,16}[_-][A-Za-z0-9_-]*\\d[A-Za-z0-9_-]*)(?![A-Za-z0-9])");

    private static final Pattern LAST_REPORT_PATTERN = Pattern.compile(
            "(最近|最后|上次|最新).*(上报|采集|更新|心跳|传数据|发数据).*(时间|什么时候|几点|何时)"
                    + "|(什么时候|何时|几点).*(上报|采集|更新|心跳)"
                    + "|(上次|最近|最后)上报时间"
    );

    private static final Pattern RECENT_ALERT_PATTERN = Pattern.compile(
            "(最近|最新|近期|当前|未处理|待确认|已确认|今日|今天|有哪些|查看|查一下|列出|多少).*(告警|报警|预警)"
                    + "|(告警|报警|预警).*(记录|列表|情况|统计|有哪些|多少|最新|最近)"
    );

    private static final Pattern RECENT_ANOMALY_PATTERN = Pattern.compile(
            "(最近|最新|近期|今日|今天|有哪些|查看|查一下|列出|多少|统计).*(异常|离群|3σ|3sigma|孤立森林)"
                    + "|(异常|离群).*(记录|列表|情况|统计|有哪些|多少|检测)"
    );

    private static final Pattern DEVICE_STATUS_PATTERN = Pattern.compile(
            "(哪些|什么|有哪|有几台|多少|查看|列出|全部|所有|当前|现在)?.{0,6}设备.{0,6}(在线|离线|状态|情况)"
                    + "|(在线|离线).{0,6}(设备|有哪些|有哪|有几台|多少|列表)"
    );

    private static final Pattern TODAY_EXTREMES_PATTERN = Pattern.compile(
            "(今天|今日|当天).*(最高|最低|最大|最小|平均|极值|统计).*(温|湿)?"
                    + "|(最高温|最低温|最高温度|最低温度|最高湿|最低湿|最高湿度|最低湿度|平均温|平均湿)"
    );

    private static final Pattern CURRENT_READING_PATTERN = Pattern.compile(
            "(现在|当前|最新|实时|目前|此刻).*(温度|湿度|温湿度|数值|数据|多少度|几度|怎么样)"
                    + "|(温度|湿度|温湿度).*(现在|当前|最新|实时|多少|是多少|几度|怎么样)"
                    + "|^(?:请)?(?:帮我)?(?:查|查询|看看|问一下).*(温度|湿度|温湿度)"
    );

    private static final List<String> SUPPORTED_EXAMPLES = List.of(
            "DEV-001现在温度多少",
            "DEV-001现在湿度多少",
            "今天最高温和最低温",
            "最近告警",
            "哪些设备在线/离线",
            "DEV-001最近一次上报时间",
            "最近异常检测情况"
    );

    private final TelemetryService telemetryService;
    private final TelemetryMapper telemetryMapper;
    private final AlertService alertService;
    private final AnomalyDetectionService anomalyDetectionService;
    private final Clock clock;

    @Autowired
    public QaService(TelemetryService telemetryService,
                     TelemetryMapper telemetryMapper,
                     AlertService alertService,
                     AnomalyDetectionService anomalyDetectionService) {
        this(telemetryService, telemetryMapper, alertService, anomalyDetectionService,
                Clock.system(DateTimeParser.DEFAULT_ZONE));
    }

    QaService(TelemetryService telemetryService,
              TelemetryMapper telemetryMapper,
              AlertService alertService,
              AnomalyDetectionService anomalyDetectionService,
              Clock clock) {
        this.telemetryService = telemetryService;
        this.telemetryMapper = telemetryMapper;
        this.alertService = alertService;
        this.anomalyDetectionService = anomalyDetectionService;
        this.clock = clock;
    }

    public QaResponse answer(QaRequest request) {
        if (request == null || request.getQuestion() == null || request.getQuestion().isBlank()) {
            throw new BizException(40041, "问题内容 question 不能为空");
        }

        String rawQuestion = request.getQuestion().trim();
        String normalized = rawQuestion.replaceAll("\\s+", "");
        String defaultDeviceId = (request.getDeviceId() == null || request.getDeviceId().isBlank())
                ? null : request.getDeviceId().trim();

        List<DeviceVO> devices = telemetryService.listDevices();
        DeviceResolution deviceRes = resolveDevice(rawQuestion, defaultDeviceId, devices);

        // 严格按语义特异性从高到低匹配意图模板
        if (LAST_REPORT_PATTERN.matcher(normalized).find()) {
            return handleLastReportTime(rawQuestion, deviceRes, devices);
        }
        if (RECENT_ALERT_PATTERN.matcher(normalized).find()) {
            return handleRecentAlerts(rawQuestion, normalized, deviceRes);
        }
        if (RECENT_ANOMALY_PATTERN.matcher(normalized).find()) {
            return handleRecentAnomalies(rawQuestion, deviceRes);
        }
        if (DEVICE_STATUS_PATTERN.matcher(normalized).find()) {
            return handleDeviceStatus(rawQuestion, normalized, devices);
        }
        if (TODAY_EXTREMES_PATTERN.matcher(normalized).find()) {
            return handleTodayExtremes(rawQuestion, normalized, deviceRes, devices);
        }
        if (CURRENT_READING_PATTERN.matcher(normalized).find()) {
            return handleCurrentReading(rawQuestion, normalized, deviceRes, devices);
        }

        String fallback = "抱歉，当前受限问答仅支持查询平台数据库中的真实设备、温湿度、告警与异常信息，暂时无法解析您的问题。"
                + "请尝试如下提问方式：" + String.join("、", SUPPORTED_EXAMPLES) + "。";
        return QaResponse.unsupported(rawQuestion, fallback, SUPPORTED_EXAMPLES);
    }

    private QaResponse handleCurrentReading(String question, String normalized,
                                            DeviceResolution deviceRes, List<DeviceVO> devices) {
        if (deviceRes.unknownExplicitId != null) {
            return QaResponse.answered(question, INTENT_CURRENT_READING, false,
                    "数据库中未找到设备 " + deviceRes.unknownExplicitId + "，无法查询当前温湿度。",
                    null, SUPPORTED_EXAMPLES);
        }
        DeviceVO target = deviceRes.device;
        if (target == null) {
            return QaResponse.answered(question, INTENT_CURRENT_READING, false,
                    buildMissingDeviceHint(devices, "现在温度多少"), null, SUPPORTED_EXAMPLES);
        }

        List<Telemetry> latestList = telemetryMapper.selectRecentByDevice(target.getDeviceId(), 1);
        if (latestList == null || latestList.isEmpty()) {
            return QaResponse.answered(question, INTENT_CURRENT_READING, false,
                    String.format("设备 %s 暂无任何遥测上报数据，无法获取当前温湿度。", formatDeviceName(target)),
                    Map.of("deviceId", target.getDeviceId()), SUPPORTED_EXAMPLES);
        }

        Telemetry latest = latestList.get(0);
        boolean askTemp = normalized.contains("温度") || normalized.contains("多少度") || normalized.contains("几度")
                || normalized.contains("温湿度");
        boolean askHum = normalized.contains("湿度") || normalized.contains("温湿度");
        if (!askTemp && !askHum) {
            askTemp = true;
            askHum = true;
        }

        String timeStr = formatTime(latest.getRecordedAt());
        String statusText = "online".equalsIgnoreCase(target.getStatus()) ? "在线" : "离线";
        String answer;
        if (askTemp && !askHum) {
            answer = String.format("设备 %s（%s）最新采集时间为 %s，当前温度为 %s℃（同时测得湿度 %s%%）。",
                    formatDeviceName(target), statusText, timeStr,
                    fmtDecimal(latest.getTemperature()), fmtDecimal(latest.getHumidity()));
        } else if (askHum && !askTemp) {
            answer = String.format("设备 %s（%s）最新采集时间为 %s，当前湿度为 %s%%（同时测得温度 %s℃）。",
                    formatDeviceName(target), statusText, timeStr,
                    fmtDecimal(latest.getHumidity()), fmtDecimal(latest.getTemperature()));
        } else {
            answer = String.format("设备 %s（%s）最新采集时间为 %s，当前温度 %s℃，湿度 %s%%。",
                    formatDeviceName(target), statusText, timeStr,
                    fmtDecimal(latest.getTemperature()), fmtDecimal(latest.getHumidity()));
        }

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("deviceId", target.getDeviceId());
        data.put("deviceName", target.getName());
        data.put("status", target.getStatus());
        data.put("temperature", latest.getTemperature());
        data.put("humidity", latest.getHumidity());
        data.put("recordedAt", timeStr);
        return QaResponse.answered(question, INTENT_CURRENT_READING, true, answer, data, SUPPORTED_EXAMPLES);
    }

    private QaResponse handleTodayExtremes(String question, String normalized,
                                           DeviceResolution deviceRes, List<DeviceVO> devices) {
        if (deviceRes.unknownExplicitId != null) {
            return QaResponse.answered(question, INTENT_TODAY_EXTREMES, false,
                    "数据库中未找到设备 " + deviceRes.unknownExplicitId + "，无法统计今日温湿度极值。",
                    null, SUPPORTED_EXAMPLES);
        }

        LocalDate today = LocalDate.now(clock);
        LocalDateTime startOfDay = today.atStartOfDay();
        LocalDateTime startOfNextDay = today.plusDays(1).atStartOfDay();

        boolean askGlobal = normalized.contains("全部") || normalized.contains("所有") || normalized.contains("全平台");
        DeviceVO target = askGlobal ? null : deviceRes.device;

        DailyStatsVO stats;
        String scopeLabel;
        if (target != null) {
            stats = telemetryMapper.selectStatsByRange(target.getDeviceId(), startOfDay, startOfNextDay);
            scopeLabel = "设备 " + formatDeviceName(target);
        } else if (devices.size() == 1 && !askGlobal) {
            target = devices.get(0);
            stats = telemetryMapper.selectStatsByRange(target.getDeviceId(), startOfDay, startOfNextDay);
            scopeLabel = "设备 " + formatDeviceName(target);
        } else {
            stats = telemetryMapper.selectGlobalStatsByRange(startOfDay, startOfNextDay);
            scopeLabel = "全平台设备";
        }

        if (stats == null || stats.getSampleCount() <= 0 || stats.getMaxTemperature() == null) {
            return QaResponse.answered(question, INTENT_TODAY_EXTREMES, false,
                    String.format("%s 今日（%s）暂无遥测数据，无法统计最高/最低温湿度。", scopeLabel, today),
                    Map.of("date", today.toString(), "sampleCount", 0), SUPPORTED_EXAMPLES);
        }

        boolean askHumOnly = normalized.contains("湿") && !normalized.contains("温");
        StringBuilder sb = new StringBuilder();
        sb.append(String.format("%s 今日（%s，共 %d 条采样）", scopeLabel, today, stats.getSampleCount()));
        if (askHumOnly) {
            sb.append(String.format("最高湿度 %s%%，最低湿度 %s%%，平均湿度 %s%%。",
                    fmtDecimal(stats.getMaxHumidity()),
                    fmtDecimal(stats.getMinHumidity()),
                    fmtDecimal(stats.getAvgHumidity())));
        } else if (normalized.contains("湿")) {
            sb.append(String.format("最高温 %s℃，最低温 %s℃（平均 %s℃）；最高湿 %s%%，最低湿 %s%%（平均 %s%%）。",
                    fmtDecimal(stats.getMaxTemperature()),
                    fmtDecimal(stats.getMinTemperature()),
                    fmtDecimal(stats.getAvgTemperature()),
                    fmtDecimal(stats.getMaxHumidity()),
                    fmtDecimal(stats.getMinHumidity()),
                    fmtDecimal(stats.getAvgHumidity())));
        } else {
            sb.append(String.format("最高温度 %s℃，最低温度 %s℃，平均温度 %s℃。",
                    fmtDecimal(stats.getMaxTemperature()),
                    fmtDecimal(stats.getMinTemperature()),
                    fmtDecimal(stats.getAvgTemperature())));
        }

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("date", today.toString());
        data.put("deviceId", target != null ? target.getDeviceId() : null);
        data.put("sampleCount", stats.getSampleCount());
        data.put("maxTemperature", stats.getMaxTemperature());
        data.put("minTemperature", stats.getMinTemperature());
        data.put("avgTemperature", stats.getAvgTemperature());
        data.put("maxHumidity", stats.getMaxHumidity());
        data.put("minHumidity", stats.getMinHumidity());
        data.put("avgHumidity", stats.getAvgHumidity());
        return QaResponse.answered(question, INTENT_TODAY_EXTREMES, true, sb.toString(), data, SUPPORTED_EXAMPLES);
    }

    private QaResponse handleRecentAlerts(String question, String normalized, DeviceResolution deviceRes) {
        if (deviceRes.unknownExplicitId != null) {
            return QaResponse.answered(question, INTENT_RECENT_ALERTS, false,
                    "数据库中未找到设备 " + deviceRes.unknownExplicitId + "，无法查询其告警记录。",
                    null, SUPPORTED_EXAMPLES);
        }

        // 仅当问题显式提及了具体设备时按该设备过滤；若未提及设备则查全平台最新告警
        String filterDeviceId = deviceRes.explicitlyMentioned && deviceRes.device != null
                ? deviceRes.device.getDeviceId() : null;
        String statusFilter = null;
        boolean unresolvedOnly = normalized.contains("未处理");
        if (normalized.contains("待确认")) {
            statusFilter = Alert.STATUS_TRIGGERED;
            unresolvedOnly = false;
        } else if (normalized.contains("已确认")) {
            statusFilter = Alert.STATUS_ACKED;
            unresolvedOnly = false;
        } else if (normalized.contains("已解决")) {
            statusFilter = Alert.STATUS_RESOLVED;
            unresolvedOnly = false;
        }

        List<Alert> rawAlerts = alertService.listAlerts(filterDeviceId, statusFilter, unresolvedOnly ? 50 : 5);
        List<Alert> alerts = unresolvedOnly && rawAlerts != null
                ? rawAlerts.stream().filter(a -> !Alert.STATUS_RESOLVED.equals(a.getStatus())).limit(5).toList()
                : rawAlerts;
        AlertStatsVO stats = alertService.getAlertStats(filterDeviceId);
        String scope = filterDeviceId != null ? "设备 " + filterDeviceId : "全平台";

        if (alerts == null || alerts.isEmpty()) {
            String filterText = unresolvedOnly ? "未处理" : (statusFilter != null ? statusLabel(statusFilter) : "");
            String msg = String.format("%s当前数据库中暂无%s告警记录（今日告警 %d 条，未处理 %d 条）。",
                    scope, filterText,
                    stats != null ? stats.getTodayCount() : 0,
                    stats != null ? stats.getUnresolvedCount() : 0);
            return QaResponse.answered(question, INTENT_RECENT_ALERTS, false, msg,
                    Map.of("stats", stats, "alerts", List.of()), SUPPORTED_EXAMPLES);
        }

        StringBuilder sb = new StringBuilder();
        sb.append(String.format("%s今日告警 %d 条、未处理 %d 条。最近 %d 条告警：",
                scope,
                stats != null ? stats.getTodayCount() : 0,
                stats != null ? stats.getUnresolvedCount() : 0,
                alerts.size()));
        for (int i = 0; i < alerts.size(); i++) {
            Alert a = alerts.get(i);
            String unit = Alert.METRIC_TEMPERATURE.equals(a.getMetric()) ? "℃" : "%";
            String metricZh = Alert.METRIC_TEMPERATURE.equals(a.getMetric()) ? "温度" : "湿度";
            sb.append(String.format(" [%d] %s %s %s %s%s（阈值 %s%s，%s，%s）",
                    i + 1,
                    formatTime(a.getTriggeredAt()),
                    a.getDeviceId(),
                    metricZh,
                    fmtDecimal(a.getValue()), unit,
                    fmtDecimal(a.getThreshold()), unit,
                    Alert.LEVEL_CRITICAL.equals(a.getLevel()) ? "严重" : "警告",
                    statusLabel(a.getStatus())));
            if (i < alerts.size() - 1) {
                sb.append("；");
            }
        }
        sb.append("。");

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("stats", stats);
        data.put("alerts", alerts);
        return QaResponse.answered(question, INTENT_RECENT_ALERTS, true, sb.toString(), data, SUPPORTED_EXAMPLES);
    }

    private QaResponse handleRecentAnomalies(String question, DeviceResolution deviceRes) {
        if (deviceRes.unknownExplicitId != null) {
            return QaResponse.answered(question, INTENT_RECENT_ANOMALIES, false,
                    "数据库中未找到设备 " + deviceRes.unknownExplicitId + "，无法查询其异常检测记录。",
                    null, SUPPORTED_EXAMPLES);
        }
        if (anomalyDetectionService == null) {
            return QaResponse.answered(question, INTENT_RECENT_ANOMALIES, false,
                    "当前异常检测服务未启用，暂无异常记录。", null, SUPPORTED_EXAMPLES);
        }

        String filterDeviceId = deviceRes.explicitlyMentioned && deviceRes.device != null
                ? deviceRes.device.getDeviceId() : null;
        AnomalyStatsVO stats = anomalyDetectionService.getAnomalyStats(filterDeviceId);
        PageResult<AnomalyRecord> page = anomalyDetectionService.listAnomalies(filterDeviceId, null, null, null, 1, 5);
        List<AnomalyRecord> list = page.getRecords();
        String scope = filterDeviceId != null ? "设备 " + filterDeviceId : "全平台";

        if (list == null || list.isEmpty()) {
            return QaResponse.answered(question, INTENT_RECENT_ANOMALIES, false,
                    String.format("%s当前暂无统计异常检测记录（今日 0 条，累计 0 条）。", scope),
                    Map.of("stats", stats, "records", List.of()), SUPPORTED_EXAMPLES);
        }

        StringBuilder sb = new StringBuilder();
        sb.append(String.format("%s今日检出异常 %d 条，累计 %d 条（仅 3σ：%d，仅孤立森林：%d，双法命中：%d）。最近 %d 条：",
                scope, stats.getTodayCount(), stats.getTotalCount(),
                stats.getThreeSigmaCount(), stats.getIsolationForestCount(), stats.getBothCount(),
                list.size()));
        for (int i = 0; i < list.size(); i++) {
            AnomalyRecord r = list.get(i);
            sb.append(String.format(" [%d] %s %s 温度 %s℃ / 湿度 %s%%（%s）",
                    i + 1,
                    formatTime(r.getRecordedAt()),
                    r.getDeviceId(),
                    fmtDecimal(r.getTemperature()),
                    fmtDecimal(r.getHumidity()),
                    methodLabel(r.getMethod())));
            if (i < list.size() - 1) {
                sb.append("；");
            }
        }
        sb.append("。");

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("stats", stats);
        data.put("records", list);
        return QaResponse.answered(question, INTENT_RECENT_ANOMALIES, true, sb.toString(), data, SUPPORTED_EXAMPLES);
    }

    private QaResponse handleDeviceStatus(String question, String normalized, List<DeviceVO> devices) {
        if (devices == null || devices.isEmpty()) {
            return QaResponse.answered(question, INTENT_DEVICE_STATUS, false,
                    "数据库中暂无已登记设备。", Map.of("online", List.of(), "offline", List.of()), SUPPORTED_EXAMPLES);
        }

        List<DeviceVO> online = new ArrayList<>();
        List<DeviceVO> offline = new ArrayList<>();
        for (DeviceVO d : devices) {
            if ("online".equalsIgnoreCase(d.getStatus())) {
                online.add(d);
            } else {
                offline.add(d);
            }
        }

        boolean askOnline = normalized.contains("在线");
        boolean askOffline = normalized.contains("离线");

        String answer;
        if (askOnline && !askOffline) {
            if (online.isEmpty()) {
                answer = String.format("当前共有 %d 台已登记设备，暂无在线设备（全部离线）。", devices.size());
            } else {
                answer = String.format("当前在线设备共 %d 台（总计 %d 台）：%s。",
                        online.size(), devices.size(), joinDeviceList(online));
            }
        } else if (askOffline && !askOnline) {
            if (offline.isEmpty()) {
                answer = String.format("当前共有 %d 台已登记设备，暂无离线设备（全部在线）。", devices.size());
            } else {
                answer = String.format("当前离线设备共 %d 台（总计 %d 台）：%s。",
                        offline.size(), devices.size(), joinDeviceList(offline));
            }
        } else {
            String onlinePart = online.isEmpty() ? "无" : joinDeviceList(online);
            String offlinePart = offline.isEmpty() ? "无" : joinDeviceList(offline);
            answer = String.format("当前共登记 %d 台设备：在线 %d 台（%s）；离线 %d 台（%s）。",
                    devices.size(), online.size(), onlinePart, offline.size(), offlinePart);
        }

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("total", devices.size());
        data.put("onlineCount", online.size());
        data.put("offlineCount", offline.size());
        data.put("onlineDevices", online);
        data.put("offlineDevices", offline);
        return QaResponse.answered(question, INTENT_DEVICE_STATUS, true, answer, data, SUPPORTED_EXAMPLES);
    }

    private QaResponse handleLastReportTime(String question, DeviceResolution deviceRes, List<DeviceVO> devices) {
        if (deviceRes.unknownExplicitId != null) {
            return QaResponse.answered(question, INTENT_LAST_REPORT_TIME, false,
                    "数据库中未找到设备 " + deviceRes.unknownExplicitId + "，无法查询其最近上报时间。",
                    null, SUPPORTED_EXAMPLES);
        }
        DeviceVO target = deviceRes.device;
        if (target == null) {
            return QaResponse.answered(question, INTENT_LAST_REPORT_TIME, false,
                    buildMissingDeviceHint(devices, "最近一次上报时间"), null, SUPPORTED_EXAMPLES);
        }

        List<Telemetry> latestList = telemetryMapper.selectRecentByDevice(target.getDeviceId(), 1);
        Telemetry latest = (latestList != null && !latestList.isEmpty()) ? latestList.get(0) : null;
        LocalDateTime lastSeen = target.getLastSeen();

        if (lastSeen == null && latest == null) {
            return QaResponse.answered(question, INTENT_LAST_REPORT_TIME, false,
                    String.format("设备 %s 从未上报过数据，暂无最近一次上报时间。", formatDeviceName(target)),
                    Map.of("deviceId", target.getDeviceId()), SUPPORTED_EXAMPLES);
        }

        String statusText = "online".equalsIgnoreCase(target.getStatus()) ? "在线" : "离线";
        LocalDateTime primaryTime = lastSeen != null ? lastSeen : latest.getRecordedAt();
        StringBuilder sb = new StringBuilder();
        sb.append(String.format("设备 %s 最近一次服务端接收上报时间为 %s（当前状态：%s）",
                formatDeviceName(target), formatTime(primaryTime), statusText));
        if (latest != null && latest.getRecordedAt() != null) {
            sb.append(String.format("，最新遥测采集时间 %s（温度 %s℃，湿度 %s%%）",
                    formatTime(latest.getRecordedAt()),
                    fmtDecimal(latest.getTemperature()),
                    fmtDecimal(latest.getHumidity())));
        }
        sb.append("。");

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("deviceId", target.getDeviceId());
        data.put("deviceName", target.getName());
        data.put("status", target.getStatus());
        data.put("lastSeen", lastSeen != null ? formatTime(lastSeen) : null);
        data.put("latestRecordedAt", latest != null ? formatTime(latest.getRecordedAt()) : null);
        return QaResponse.answered(question, INTENT_LAST_REPORT_TIME, true, sb.toString(), data, SUPPORTED_EXAMPLES);
    }

    /**
     * 从用户问题中解析目标设备：
     * 1. 优先按最长匹配从已登记设备的 deviceId 或 name 中识别；
     * 2. 若问题中显式出现形如 DEV-999 的编号但数据库不存在，则记录 unknownExplicitId，绝不静默回退到其他设备；
     * 3. 未显式提及设备时，优先采用前端上下文 defaultDeviceId，其次单设备库自动选用唯一设备。
     */
    private DeviceResolution resolveDevice(String rawQuestion, String defaultDeviceId, List<DeviceVO> devices) {
        if (devices == null) {
            devices = List.of();
        }
        String lowerQuestion = rawQuestion.toLowerCase(Locale.ROOT);

        // 按 deviceId 长度倒序，避免 DEV-01 误截断 DEV-010
        List<DeviceVO> sortedById = new ArrayList<>(devices);
        sortedById.sort(Comparator.comparingInt((DeviceVO d) -> d.getDeviceId() == null ? 0 : d.getDeviceId().length()).reversed());

        for (DeviceVO d : sortedById) {
            if (d.getDeviceId() != null && !d.getDeviceId().isBlank()
                    && lowerQuestion.contains(d.getDeviceId().toLowerCase(Locale.ROOT))) {
                return new DeviceResolution(d, true, null);
            }
        }

        // 尝试按设备名称匹配
        for (DeviceVO d : devices) {
            if (d.getName() != null && d.getName().trim().length() >= 2
                    && lowerQuestion.contains(d.getName().trim().toLowerCase(Locale.ROOT))) {
                return new DeviceResolution(d, true, null);
            }
        }

        // 若问题里写了类似 DEV-999 的设备编号但库里没有，明确标出未知设备，绝不张冠李戴
        Matcher matcher = EXPLICIT_DEVICE_ID_PATTERN.matcher(rawQuestion);
        if (matcher.find()) {
            String candidate = matcher.group(1).toUpperCase(Locale.ROOT);
            return new DeviceResolution(null, true, candidate);
        }

        // 未显式指定设备：先用前端传入的当前选中设备，再退化到唯一设备
        if (defaultDeviceId != null) {
            for (DeviceVO d : devices) {
                if (defaultDeviceId.equalsIgnoreCase(d.getDeviceId())) {
                    return new DeviceResolution(d, false, null);
                }
            }
        }
        if (devices.size() == 1) {
            return new DeviceResolution(devices.get(0), false, null);
        }
        return new DeviceResolution(null, false, null);
    }

    private String buildMissingDeviceHint(List<DeviceVO> devices, String sampleSuffix) {
        if (devices == null || devices.isEmpty()) {
            return "数据库中暂无已登记设备，无法回答该问题。";
        }
        String ids = joinDeviceList(devices);
        String exampleId = devices.get(0).getDeviceId();
        return String.format("当前系统共有 %d 台设备（%s），请在问题中指明设备编号，例如「%s%s」。",
                devices.size(), ids, exampleId, sampleSuffix);
    }

    private String formatDeviceName(DeviceVO d) {
        if (d.getName() == null || d.getName().isBlank() || d.getName().equals(d.getDeviceId())) {
            return d.getDeviceId();
        }
        return d.getDeviceId() + "（" + d.getName() + "）";
    }

    private String joinDeviceList(List<DeviceVO> list) {
        List<String> parts = new ArrayList<>(list.size());
        for (DeviceVO d : list) {
            parts.add(formatDeviceName(d));
        }
        return String.join("、", parts);
    }

    private String fmtDecimal(BigDecimal val) {
        return val == null ? "--" : val.setScale(2, RoundingMode.HALF_UP).toPlainString();
    }

    private String formatTime(LocalDateTime dt) {
        return dt == null ? "--" : dt.format(TIME_FMT);
    }

    private String statusLabel(String status) {
        if (Alert.STATUS_TRIGGERED.equals(status)) return "待确认";
        if (Alert.STATUS_ACKED.equals(status)) return "已确认";
        if (Alert.STATUS_RESOLVED.equals(status)) return "已解决";
        return status == null ? "" : status;
    }

    private String methodLabel(String method) {
        if (AnomalyRecord.METHOD_BOTH.equals(method)) return "固定 3σ + 孤立森林";
        if (AnomalyRecord.METHOD_ISOLATION_FOREST.equals(method)) return "孤立森林";
        return "固定 3σ";
    }

    private record DeviceResolution(DeviceVO device, boolean explicitlyMentioned, String unknownExplicitId) {
    }
}
