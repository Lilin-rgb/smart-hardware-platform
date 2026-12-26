package com.hardware.platform.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hardware.platform.dto.CachedLatestVO;
import com.hardware.platform.entity.Telemetry;
import com.hardware.platform.mapper.TelemetryMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.stream.IntStream;

@Service
public class LatestTelemetryCache {

    private static final Logger log = LoggerFactory.getLogger(LatestTelemetryCache.class);
    private static final int TREND_SAMPLES = 2;
    private static final int LOCK_STRIPES = 64;
    private static final long RETRY_DELAY_NANOS = Duration.ofSeconds(5).toNanos();

    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;
    private final Duration ttl;
    private final TelemetryMapper telemetryMapper;
    private volatile long retryAt = System.nanoTime();
    // 同一设备的回填与上报互斥，锁数不随设备数量无限增长。
    private final Object[] locks = IntStream.range(0, LOCK_STRIPES).mapToObj(i -> new Object()).toArray();

    public LatestTelemetryCache(StringRedisTemplate redisTemplate, ObjectMapper objectMapper,
                                @Value("${platform.cache.latest-ttl-seconds}") long ttlSeconds,
                                TelemetryMapper telemetryMapper) {
        this.redisTemplate = redisTemplate;
        this.objectMapper = objectMapper;
        this.ttl = Duration.ofSeconds(ttlSeconds);
        this.telemetryMapper = telemetryMapper;
    }

    public static String buildKey(String deviceId) {
        return "device:" + deviceId.toUpperCase(Locale.ROOT) + ":latest";
    }

    public Optional<CachedLatestVO> get(String deviceId) {
        if (backingOff()) {
            return Optional.empty();
        }
        try {
            return read(deviceId);
        } catch (DataAccessException ex) {
            pauseRetries(ex);
            return Optional.empty();
        } catch (IOException ex) {
            log.warn("[缓存降级] 最新值格式无效，改查数据库，deviceId={}", deviceId);
            return Optional.empty();
        }
    }

    private Optional<CachedLatestVO> read(String deviceId) throws IOException {
        String json = redisTemplate.opsForValue().get(buildKey(deviceId));
        if (json == null || json.isBlank()) {
            return Optional.empty();
        }
        CachedLatestVO cached = objectMapper.readValue(json, CachedLatestVO.class);
        return Optional.ofNullable(cached).filter(value -> value.getRecordedAt() != null
                && value.getTemperature() != null && value.getHumidity() != null);
    }

    public Optional<CachedLatestVO> getOrLoad(String deviceId) {
        synchronized (lockFor(deviceId)) {
            return get(deviceId).or(() -> reload(deviceId));
        }
    }

    private Optional<CachedLatestVO> reload(String deviceId) {
        List<Telemetry> samples = telemetryMapper.selectRecentByDevice(deviceId, TREND_SAMPLES);
        if (samples.isEmpty()) {
            return Optional.empty();
        }
        Telemetry current = samples.get(0);
        Telemetry prev = samples.size() >= TREND_SAMPLES ? samples.get(1) : null;
        CachedLatestVO cached = new CachedLatestVO(deviceId, current.getTemperature(), current.getHumidity(),
                current.getRecordedAt(), prev == null ? null : prev.getTemperature(), prev == null ? null : prev.getHumidity());
        put(deviceId, cached);
        return Optional.of(cached);
    }

    private void put(String deviceId, CachedLatestVO cached) {
        if (backingOff()) {
            return;
        }
        try {
            redisTemplate.opsForValue().set(buildKey(deviceId), objectMapper.writeValueAsString(cached), ttl);
        } catch (DataAccessException ex) {
            pauseRetries(ex);
        } catch (IOException ex) {
            log.warn("[缓存降级] 回填失败，deviceId={}, error={}", deviceId, ex.getMessage());
        }
    }

    public void writeThrough(Telemetry entity) {
        if (entity == null || entity.getDeviceId() == null || backingOff()) {
            return;
        }
        String deviceId = entity.getDeviceId();
        synchronized (lockFor(deviceId)) {
            try {
                Optional<CachedLatestVO> existing = read(deviceId);
                if (existing.isEmpty()) {
                    // 过期后的首条消息可能是断网补发，必须以数据库的采集时间排序为准。
                    reload(deviceId);
                } else if (entity.getRecordedAt().isAfter(existing.get().getRecordedAt())) {
                    CachedLatestVO previous = existing.get();
                    put(deviceId, new CachedLatestVO(deviceId, entity.getTemperature(), entity.getHumidity(),
                            entity.getRecordedAt(), previous.getTemperature(), previous.getHumidity()));
                }
            } catch (DataAccessException ex) {
                pauseRetries(ex);
            } catch (IOException ex) {
                log.warn("[缓存降级] 写入失败，deviceId={}, error={}", deviceId, ex.getMessage());
            }
        }
    }

    public void evict(String deviceId) {
        if (backingOff()) {
            return;
        }
        try {
            redisTemplate.delete(buildKey(deviceId));
        } catch (DataAccessException ex) {
            pauseRetries(ex);
        }
    }

    private boolean backingOff() {
        return System.nanoTime() - retryAt < 0;
    }

    // 多设备轮询共用退避窗口，避免断网时每台设备依次等待连接超时。
    private void pauseRetries(DataAccessException ex) {
        retryAt = System.nanoTime() + RETRY_DELAY_NANOS;
        log.warn("[缓存降级] 暂停缓存访问，改查数据库，error={}", ex.getClass().getSimpleName());
    }

    private Object lockFor(String deviceId) {
        return locks[Math.floorMod(buildKey(deviceId).hashCode(), locks.length)];
    }
}
