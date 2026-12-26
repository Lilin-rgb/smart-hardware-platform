package com.hardware.platform.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.hardware.platform.entity.Device;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;

public interface DeviceMapper extends BaseMapper<Device> {

    default Device find(String deviceId) {
        return selectOne(new LambdaQueryWrapper<Device>().eq(Device::getDeviceId, deviceId));
    }

    @Insert("""
            INSERT INTO device (device_id, name, location, status, last_seen)
            VALUES (#{deviceId}, #{defaultName}, #{defaultLocation}, 'online', #{lastSeen})
            ON DUPLICATE KEY UPDATE
              status = 'online',
              last_seen = GREATEST(COALESCE(last_seen, #{lastSeen}), #{lastSeen})
            """)
    int upsertHeartbeat(@Param("deviceId") String deviceId,
                        @Param("defaultName") String defaultName,
                        @Param("defaultLocation") String defaultLocation,
                        @Param("lastSeen") LocalDateTime lastSeen);

    @Update("""
            UPDATE device
            SET status = 'offline'
            WHERE status = 'online'
              AND (last_seen IS NULL OR last_seen < #{threshold})
            """)
    int markTimedOutDevicesOffline(@Param("threshold") LocalDateTime threshold);
}
