package com.hardware.platform.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.hardware.platform.dto.DailyStatsVO;
import com.hardware.platform.entity.Telemetry;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 遥测数据表 Mapper。
 */
public interface TelemetryMapper extends BaseMapper<Telemetry> {

    /**
     * 查询某台设备最近 N 条遥测记录（按采集时间倒序）。
     * 借助唯一复合索引 uk_device_recorded(device_id, recorded_at) 可直接走索引倒序扫描。
     */
    @Select("""
            SELECT id, device_id, temperature, humidity, recorded_at, created_at
            FROM telemetry
            WHERE device_id = #{deviceId}
            ORDER BY recorded_at DESC
            LIMIT #{limit}
            """)
    List<Telemetry> selectRecentByDevice(@Param("deviceId") String deviceId,
                                         @Param("limit") int limit);

    /**
     * 按时间范围查询指定设备的历史曲线数据（按采集时间正序，便于 ECharts 绘图）。
     */
    @Select("""
            SELECT id, device_id, temperature, humidity, recorded_at, created_at
            FROM telemetry
            WHERE device_id = #{deviceId}
              AND recorded_at >= #{start}
              AND recorded_at <= #{end}
            ORDER BY recorded_at ASC
            LIMIT #{limit}
            """)
    List<Telemetry> selectHistoryByRange(@Param("deviceId") String deviceId,
                                         @Param("start") LocalDateTime start,
                                         @Param("end") LocalDateTime end,
                                         @Param("limit") int limit);

    /**
     * 聚合查询指定设备在某时间段（通常为当日 00:00:00 ~ 23:59:59.999）内的极值与均值。
     */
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
}
