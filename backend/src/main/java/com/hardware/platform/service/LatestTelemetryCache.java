package com.hardware.platform.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hardware.platform.dto.CachedLatestTelemetry;
import com.hardware.platform.entity.Telemetry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.Optional;

/**
 * 设备最新温湿度 Redis 缓存服务：
 * - Key 设计：device:{deviceId}:latest，TTL 默认 60 秒，仅缓存最新一条热点数据（含前一条数值供趋势箭头使用）；
 * - 写策略（Write-Through）：数据入库 MySQL 成功后同步写入缓存；
 * - 读策略（Cache-Aside）：/api/devices/latest 先查缓存，未命中再查 MySQL 并自动回填；
 * - 降级策略：Redis 不可用时只记录 WARN 日志并直接回落 MySQL，绝不向上抛异常、不阻断上报和查询。
 */
@Service
public class LatestTelemetryCache {

    private static final Logger log = LoggerFactory.getLogger(LatestTelemetryCache.class);
    private static final String KEY_PREFIX = "device:";
    private static final String KEY_SUFFIX = ":latest";

    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;
    private final long ttlSeconds;

    @Autowired
    public LatestTelemetryCache(StringRedisTemplate redisTemplate,
                                ObjectMapper objectMapper,
                                @Value("${platform.cache.latest-ttl-seconds:60}") long ttlSeconds) {
        this.redisTemplate = redisTemplate;
        this.objectMapper = objectMapper;
        this.ttlSeconds = ttlSeconds;
    }

    public static String buildKey(String deviceId) {
        return KEY_PREFIX + deviceId + KEY_SUFFIX;
    }

    /**
     * 读取指定设备的最新遥测缓存；未命中或 Redis 异常时返回 Optional.empty() 触发 MySQL 回落。
     */
    public Optional<CachedLatestTelemetry> get(String deviceId) {
        String key = buildKey(deviceId);
        try {
            String json = redisTemplate.opsForValue().get(key);
            if (json == null || json.isBlank()) {
                return Optional.empty();
            }
            return Optional.of(objectMapper.readValue(json, CachedLatestTelemetry.class));
        } catch (Exception ex) {
            log.warn("[Redis 缓存降级] 读取最新值失败，自动回落查询 MySQL: key={}, err={}", key, ex.getMessage());
            return Optional.empty();
        }
    }

    /**
     * 回填或覆盖写入设备最新遥测缓存（TTL 60 秒）。
     */
    public void put(String deviceId, CachedLatestTelemetry cached) {
        String key = buildKey(deviceId);
        try {
            String json = objectMapper.writeValueAsString(cached);
            redisTemplate.opsForValue().set(key, json, Duration.ofSeconds(ttlSeconds));
        } catch (Exception ex) {
            log.warn("[Redis 缓存降级] 写入最新值失败，已忽略并保持 MySQL 主链路正常: key={}, err={}", key, ex.getMessage());
        }
    }

    /**
     * 写穿（Write-Through）：新数据落库后同步更新 Redis 缓存。
     * 若收到的是断网补发的旧时间戳数据（recordedAt 早于缓存中已有记录），则跳过覆盖，避免新值被旧值回退。
     */
    public void writeThrough(Telemetry entity) {
        if (entity == null || entity.getDeviceId() == null) {
            return;
        }
        String deviceId = entity.getDeviceId();
        String key = buildKey(deviceId);
        try {
            BigDecimal prevTemp = null;
            BigDecimal prevHum = null;

            String existingJson = redisTemplate.opsForValue().get(key);
            if (existingJson != null && !existingJson.isBlank()) {
                CachedLatestTelemetry existing = objectMapper.readValue(existingJson, CachedLatestTelemetry.class);
                if (existing.getRecordedAt() != null && entity.getRecordedAt() != null) {
                    if (entity.getRecordedAt().isBefore(existing.getRecordedAt())) {
                        // 断线补发的历史旧点不覆盖最新值缓存
                        log.debug("[Redis 缓存] 跳过旧时间戳覆盖最新缓存: deviceId={}, incoming={}, cached={}",
                                deviceId, entity.getRecordedAt(), existing.getRecordedAt());
                        return;
                    }
                    if (entity.getRecordedAt().isAfter(existing.getRecordedAt())) {
                        prevTemp = existing.getTemperature();
                        prevHum = existing.getHumidity();
                    } else {
                        prevTemp = existing.getPrevTemperature();
                        prevHum = existing.getPrevHumidity();
                    }
                }
            }

            CachedLatestTelemetry updated = new CachedLatestTelemetry(
                    deviceId,
                    entity.getTemperature(),
                    entity.getHumidity(),
                    entity.getRecordedAt(),
                    prevTemp,
                    prevHum
            );
            String json = objectMapper.writeValueAsString(updated);
            redisTemplate.opsForValue().set(key, json, Duration.ofSeconds(ttlSeconds));
        } catch (Exception ex) {
            log.warn("[Redis 缓存降级] 写穿更新失败，已忽略并保持 MySQL 主链路正常: key={}, err={}", key, ex.getMessage());
        }
    }

    /**
     * 删除设备时顺手清理缓存，避免残留脏 Key。
     */
    public void evict(String deviceId) {
        String key = buildKey(deviceId);
        try {
            redisTemplate.delete(key);
        } catch (Exception ex) {
            log.warn("[Redis 缓存降级] 删除缓存 Key 失败（已忽略）: key={}, err={}", key, ex.getMessage());
        }
    }
}
