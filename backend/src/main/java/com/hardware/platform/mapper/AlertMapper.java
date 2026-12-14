package com.hardware.platform.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.hardware.platform.entity.Alert;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 告警记录表 Mapper。
 */
public interface AlertMapper extends BaseMapper<Alert> {

    /**
     * 按条件查询最新告警列表（最新触发在前）。
     */
    @Select("""
            <script>
            SELECT id, device_id, metric, value, threshold, level, message, status, triggered_at, resolved_at, created_at
            FROM alert
            <where>
              <if test="deviceId != null and deviceId != ''">
                AND device_id = #{deviceId}
              </if>
              <if test="status != null and status != ''">
                AND status = #{status}
              </if>
            </where>
            ORDER BY triggered_at DESC, id DESC
            LIMIT #{limit}
            </script>
            """)
    List<Alert> selectLatestAlerts(@Param("deviceId") String deviceId,
                                   @Param("status") String status,
                                   @Param("limit") int limit);

    /**
     * 统计指定时间范围内（通常为当日）的告警总数（可选按设备过滤）。
     */
    @Select("""
            <script>
            SELECT COUNT(*)
            FROM alert
            WHERE triggered_at &gt;= #{start}
              AND triggered_at &lt; #{end}
              <if test="deviceId != null and deviceId != ''">
                AND device_id = #{deviceId}
              </if>
            </script>
            """)
    long countByTimeRange(@Param("deviceId") String deviceId,
                          @Param("start") LocalDateTime start,
                          @Param("end") LocalDateTime end);

    /**
     * 统计未解决（status != 'RESOLVED'）的告警数（可选按设备过滤）。
     */
    @Select("""
            <script>
            SELECT COUNT(*)
            FROM alert
            WHERE status != 'RESOLVED'
              <if test="deviceId != null and deviceId != ''">
                AND device_id = #{deviceId}
              </if>
            </script>
            """)
    long countUnresolved(@Param("deviceId") String deviceId);

    /**
     * 按指定状态统计告警数（可选按设备过滤）。
     */
    @Select("""
            <script>
            SELECT COUNT(*)
            FROM alert
            WHERE status = #{status}
              <if test="deviceId != null and deviceId != ''">
                AND device_id = #{deviceId}
              </if>
            </script>
            """)
    long countByStatus(@Param("deviceId") String deviceId, @Param("status") String status);
}
