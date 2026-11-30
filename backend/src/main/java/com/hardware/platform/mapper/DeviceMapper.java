package com.hardware.platform.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.hardware.platform.entity.Device;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;

/**
 * 设备表 Mapper。
 */
public interface DeviceMapper extends BaseMapper<Device> {

    /**
     * 设备心跳自动登记/更新（UPSERT）：
     * - 如果设备编号已存在，仅更新 status='online' 与 last_seen；
     * - 如果是首次上报的新设备编号，自动插入一条默认记录，避免因未提前录入而丢失设备关联。
     */
    @Insert("""
            INSERT INTO device (device_id, name, location, status, last_seen)
            VALUES (#{deviceId}, #{defaultName}, #{defaultLocation}, 'online', #{lastSeen})
            ON DUPLICATE KEY UPDATE
              status = 'online',
              last_seen = VALUES(last_seen)
            """)
    int upsertHeartbeat(@Param("deviceId") String deviceId,
                        @Param("defaultName") String defaultName,
                        @Param("defaultLocation") String defaultLocation,
                        @Param("lastSeen") LocalDateTime lastSeen);

    /**
     * 将超过离线阈值仍未上报的设备状态同步为 offline，保持数据库状态与实时计算一致。
     */
    @Update("""
            UPDATE device
            SET status = 'offline'
            WHERE status = 'online'
              AND (last_seen IS NULL OR last_seen < #{threshold})
            """)
    int markTimedOutDevicesOffline(@Param("threshold") LocalDateTime threshold);
}
