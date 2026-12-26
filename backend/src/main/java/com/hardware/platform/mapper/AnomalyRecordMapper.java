package com.hardware.platform.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.hardware.platform.entity.AnomalyRecord;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDateTime;
import java.util.List;

public interface AnomalyRecordMapper extends BaseMapper<AnomalyRecord> {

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
