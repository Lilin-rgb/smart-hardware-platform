package com.hardware.platform.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.hardware.platform.dto.DailyStatsVO;
import com.hardware.platform.entity.Telemetry;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDateTime;
import java.util.List;

public interface TelemetryMapper extends BaseMapper<Telemetry> {

    @Select("""
            SELECT id, device_id, temperature, humidity, recorded_at, created_at
            FROM telemetry
            WHERE device_id = #{deviceId}
            ORDER BY recorded_at DESC
            LIMIT #{limit}
            """)
    List<Telemetry> selectRecentByDevice(@Param("deviceId") String deviceId,
                                         @Param("limit") int limit);

    // 截取最近一段再按时间正序返回，防止长时间窗恰好漏掉最新上报。
    @Select("""
            SELECT * FROM (
                SELECT id, device_id, temperature, humidity, recorded_at, created_at
                FROM telemetry
                WHERE device_id = #{deviceId}
                  AND recorded_at >= #{start}
                  AND recorded_at <= #{end}
                ORDER BY recorded_at DESC
                LIMIT #{limit}
            ) recent ORDER BY recorded_at ASC
            """)
    List<Telemetry> selectHistoryByRange(@Param("deviceId") String deviceId,
                                         @Param("start") LocalDateTime start,
                                         @Param("end") LocalDateTime end,
                                         @Param("limit") int limit);

    @Select("""
            SELECT
              COUNT(*) AS sample_count,
              MAX(temperature) AS max_temperature,
              MIN(temperature) AS min_temperature,
              ROUND(AVG(temperature), 2) AS avg_temperature,
              MAX(humidity) AS max_humidity,
              MIN(humidity) AS min_humidity,
              ROUND(AVG(humidity), 2) AS avg_humidity
            FROM telemetry
            WHERE device_id = #{deviceId}
              AND recorded_at >= #{start}
              AND recorded_at < #{end}
            """)
    DailyStatsVO selectStatsByRange(@Param("deviceId") String deviceId,
                                    @Param("start") LocalDateTime start,
                                    @Param("end") LocalDateTime end);

    @Select("""
            SELECT
              COUNT(*) AS sample_count,
              MAX(temperature) AS max_temperature,
              MIN(temperature) AS min_temperature,
              ROUND(AVG(temperature), 2) AS avg_temperature,
              MAX(humidity) AS max_humidity,
              MIN(humidity) AS min_humidity,
              ROUND(AVG(humidity), 2) AS avg_humidity
            FROM telemetry
            WHERE recorded_at >= #{start}
              AND recorded_at < #{end}
            """)
    DailyStatsVO selectGlobalStatsByRange(@Param("start") LocalDateTime start,
                                          @Param("end") LocalDateTime end);

    @Select("""
            SELECT id, device_id, temperature, humidity, recorded_at, created_at
            FROM telemetry
            WHERE device_id = #{deviceId}
              AND recorded_at < #{beforeRecordedAt}
            ORDER BY recorded_at DESC
            LIMIT #{limit}
            """)
    List<Telemetry> selectRecentBefore(@Param("deviceId") String deviceId,
                                       @Param("beforeRecordedAt") LocalDateTime beforeRecordedAt,
                                       @Param("limit") int limit);

    @Select("SELECT COUNT(*) FROM telemetry WHERE device_id = #{deviceId}")
    long countByDeviceId(@Param("deviceId") String deviceId);
}
