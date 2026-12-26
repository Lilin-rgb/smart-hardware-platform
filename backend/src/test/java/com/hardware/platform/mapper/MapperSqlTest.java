package com.hardware.platform.mapper;

import com.hardware.platform.dto.ThresholdRequest;
import com.hardware.platform.service.AlertService;
import org.apache.ibatis.session.Configuration;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class MapperSqlTest {

    @Test
    void shouldRenderComparisonOperatorsOutsideXmlScripts() {
        // 普通注解不会解码 XML 实体，检查真正发送给驱动的 SQL。
        var params = Map.of("deviceId", "DEV-001");
        assertThat(sql(TelemetryMapper.class, "selectRecentBefore", params))
                .contains("recorded_at < ?").doesNotContain("&lt;");
        assertThat(sql(TelemetryMapper.class, "selectGlobalStatsByRange", params))
                .contains("recorded_at >= ?", "recorded_at < ?");
        assertThat(sql(TelemetryMapper.class, "selectHistoryByRange", params))
                .containsSubsequence("ORDER BY recorded_at DESC", "LIMIT ?", "ORDER BY recorded_at ASC");
    }

    @Test
    void shouldFilterUnresolvedAlertsBeforeLimitingResults() {
        assertThat(sql(AlertMapper.class, "selectLatestAlerts",
                Map.of("deviceId", "DEV-001", "status", AlertService.UNRESOLVED)))
                .containsSubsequence("device_id = ?", "status != 'RESOLVED'", "LIMIT ?");
        assertThat(sql(AlertMapper.class, "selectLatestAlerts", Map.of("status", "ACKED")))
                .contains("status = ?").doesNotContain("device_id = ?");
    }

    @Test
    void shouldUseParameterBindingsForDeviceThresholds() {
        String deviceId = "DEV-001";
        var params = Map.of("deviceId", deviceId, "limits", new ThresholdRequest(
                BigDecimal.ZERO, BigDecimal.TEN, BigDecimal.ONE, BigDecimal.TEN));
        assertThat(sql(ThresholdMapper.class, "save", params))
                .contains("VALUES (?, ?, ?, ?, ?)", "ON DUPLICATE KEY UPDATE")
                .doesNotContain(deviceId);
        assertThat(sql(ThresholdMapper.class, "find", params)).contains("WHERE device_id = ?");
        assertThat(sql(ThresholdMapper.class, "delete", params)).contains("WHERE device_id = ?");
    }

    private String sql(Class<?> mapper, String method, Map<String, ?> parameters) {
        Configuration configuration = new Configuration();
        configuration.addMapper(mapper);
        return configuration.getMappedStatement(mapper.getName() + "." + method)
                .getBoundSql(parameters).getSql().replaceAll("\\s+", " ").trim();
    }
}
