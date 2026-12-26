package com.hardware.platform.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.hardware.platform.entity.Alert;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDateTime;
import java.util.List;

public interface AlertMapper extends BaseMapper<Alert> {

    @Select("""
            <script>
            SELECT id, device_id, metric, value, threshold, level, message, status, triggered_at, resolved_at, created_at
            FROM alert
            <where>
              <if test="deviceId != null and deviceId != ''">
                AND device_id = #{deviceId}
              </if>
              <choose>
                <when test="status == 'UNRESOLVED'">AND status != 'RESOLVED'</when>
                <when test="status != null and status != ''">AND status = #{status}</when>
              </choose>
            </where>
            ORDER BY triggered_at DESC, id DESC
            LIMIT #{limit}
            </script>
            """)
    List<Alert> selectLatestAlerts(@Param("deviceId") String deviceId,
                                   @Param("status") String status,
                                   @Param("limit") int limit);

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
