package com.hardware.platform.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.hardware.platform.entity.AnomalyRecord;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 统计异常检测记录表 Mapper。
 */
public interface AnomalyRecordMapper extends BaseMapper<AnomalyRecord> {

    /**
     * 分页查询异常检测记录（最新采集时间在前），支持按设备、方法与时间范围筛选。
     */
    @Select("""
            <script>
            SELECT id, telemetry_id, device_id, metric, method, temperature, humidity,
                   z_score, iforest_score, reason, recorded_at, detected_at
            FROM anomaly_record
            <where>
              <if test="deviceId != null and deviceId != ''">
                AND device_id = #{deviceId}
              </if>
              <if test="method != null and method != ''">
                AND method = #{method}
              </if>
              <if test="start != null">
                AND recorded_at &gt;= #{start}
              </if>
              <if test="end != null">
                AND recorded_at &lt;= #{end}
              </if>
            </where>
            ORDER BY recorded_at DESC, id DESC
            LIMIT #{limit} OFFSET #{offset}
            </script>
            """)
    List<AnomalyRecord> selectPageByCondition(@Param("deviceId") String deviceId,
                                              @Param("method") String method,
                                              @Param("start") LocalDateTime start,
                                              @Param("end") LocalDateTime end,
                                              @Param("limit") int limit,
                                              @Param("offset") int offset);

    /**
     * 统计符合筛选条件的异常记录总数。
     */
    @Select("""
            <script>
            SELECT COUNT(*)
            FROM anomaly_record
            <where>
              <if test="deviceId != null and deviceId != ''">
                AND device_id = #{deviceId}
              </if>
              <if test="method != null and method != ''">
                AND method = #{method}
              </if>
              <if test="start != null">
                AND recorded_at &gt;= #{start}
              </if>
              <if test="end != null">
                AND recorded_at &lt;= #{end}
              </if>
            </where>
            </script>
            """)
    long countByCondition(@Param("deviceId") String deviceId,
                          @Param("method") String method,
                          @Param("start") LocalDateTime start,
                          @Param("end") LocalDateTime end);

    /**
     * 统计指定时间范围内（如当日）的异常记录数（可选按设备筛选）。
     */
    @Select("""
            <script>
            SELECT COUNT(*)
            FROM anomaly_record
            WHERE recorded_at &gt;= #{start}
              AND recorded_at &lt; #{end}
              <if test="deviceId != null and deviceId != ''">
                AND device_id = #{deviceId}
              </if>
            </script>
            """)
    long countByTimeRange(@Param("deviceId") String deviceId,
                          @Param("start") LocalDateTime start,
                          @Param("end") LocalDateTime end);

    /**
     * 按检出方法统计异常记录数（可选按设备筛选）。
     */
    @Select("""
            <script>
            SELECT COUNT(*)
            FROM anomaly_record
            WHERE method = #{method}
              <if test="deviceId != null and deviceId != ''">
                AND device_id = #{deviceId}
              </if>
            </script>
            """)
    long countByMethod(@Param("deviceId") String deviceId,
                       @Param("method") String method);

    /**
     * 查询最近一次异常记录对应的采集时间（可选按设备筛选）。
     */
    @Select("""
            <script>
            SELECT MAX(recorded_at)
            FROM anomaly_record
            <where>
              <if test="deviceId != null and deviceId != ''">
                AND device_id = #{deviceId}
              </if>
            </where>
            </script>
            """)
    LocalDateTime selectLatestRecordedAt(@Param("deviceId") String deviceId);
}
