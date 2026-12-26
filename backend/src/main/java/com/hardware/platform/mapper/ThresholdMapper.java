package com.hardware.platform.mapper;

import com.hardware.platform.dto.ThresholdRequest;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

public interface ThresholdMapper {

    @Select("SELECT temp_min, temp_max, hum_min, hum_max FROM device_threshold WHERE device_id = #{deviceId}")
    ThresholdRequest find(@Param("deviceId") String deviceId);

    @Insert("""
            INSERT INTO device_threshold (device_id, temp_min, temp_max, hum_min, hum_max)
            VALUES (#{deviceId}, #{limits.tempMin}, #{limits.tempMax}, #{limits.humMin}, #{limits.humMax})
            ON DUPLICATE KEY UPDATE temp_min = #{limits.tempMin}, temp_max = #{limits.tempMax},
                                    hum_min = #{limits.humMin}, hum_max = #{limits.humMax}
            """)
    void save(@Param("deviceId") String deviceId, @Param("limits") ThresholdRequest limits);

    @Delete("DELETE FROM device_threshold WHERE device_id = #{deviceId}")
    void delete(@Param("deviceId") String deviceId);
}
