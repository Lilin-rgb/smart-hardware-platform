package com.hardware.platform.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.hardware.platform.common.DateTimeParser;
import com.hardware.platform.dto.CachedLatestTelemetry;
import com.hardware.platform.dto.DeviceLatestVO;
import com.hardware.platform.entity.Device;
import com.hardware.platform.entity.Telemetry;
import com.hardware.platform.mapper.DeviceMapper;
import com.hardware.platform.mapper.TelemetryMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Redis 最新值缓存与降级单元测试（使用 Mockito 替身，不依赖真实 Redis 服务）：
 * 1. Redis 正常命中时，/api/devices/latest 直接读缓存，不回查 telemetry 表；
 * 2. Redis 挂掉抛异常时，自动降级查询 MySQL 并正常返回数据；
 * 3. Redis 恢复或冷启动未命中时，查 MySQL 后自动按 60 秒 TTL 回填缓存。
 */
@ExtendWith(MockitoExtension.class)
class LatestTelemetryCacheTest {

    @Mock
    private StringRedisTemplate redisTemplate;

    @Mock
    private ValueOperations<String, String> valueOperations;

    @Mock
    private TelemetryMapper telemetryMapper;

    @Mock
    private DeviceMapper deviceMapper;

    private ObjectMapper objectMapper;
    private LatestTelemetryCache cache;
    private TelemetryService telemetryService;
    private Clock fixedClock;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper();
        objectMapper.registerModule(new JavaTimeModule());
        cache = new LatestTelemetryCache(redisTemplate, objectMapper, 60L);
        fixedClock = Clock.fixed(Instant.parse("2026-11-30T13:30:00Z"), DateTimeParser.DEFAULT_ZONE);
        telemetryService = new TelemetryService(
                telemetryMapper, deviceMapper, new TelemetryValidator(), cache, null, fixedClock, 90L
        );
    }

    private Device makeDevice(String deviceId, LocalDateTime lastSeen) {
        Device d = new Device();
        d.setDeviceId(deviceId);
        d.setName("节点 " + deviceId);
        d.setLocation("实验室");
        d.setStatus("online");
        d.setLastSeen(lastSeen);
        return d;
    }

    @Test
    @DisplayName("Redis 正常命中缓存时应直接返回缓存值，不回查 MySQL telemetry 表")
    void shouldReadFromRedisWhenCacheHit() throws Exception {
        LocalDateTime now = LocalDateTime.now(fixedClock);
        when(deviceMapper.selectList(any())).thenReturn(List.of(makeDevice("DEV-001", now.minusSeconds(5))));

        CachedLatestTelemetry cached = new CachedLatestTelemetry(
                "DEV-001",
                new BigDecimal("26.40"),
                new BigDecimal("54.10"),
                now.minusSeconds(5),
                new BigDecimal("26.10"),
                new BigDecimal("53.80")
        );
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get("device:DEV-001:latest")).thenReturn(objectMapper.writeValueAsString(cached));

        List<DeviceLatestVO> result = telemetryService.getLatestForAllDevices();

        assertEquals(1, result.size());
        assertEquals(new BigDecimal("26.40"), result.get(0).getTemperature());
        assertEquals(new BigDecimal("26.10"), result.get(0).getPrevTemperature());
        verify(telemetryMapper, never()).selectRecentByDevice(anyString(), anyInt());
    }

    @Test
    @DisplayName("Redis 连接异常时应自动降级查询 MySQL，不报错且正常返回最新数据")
    void shouldFallbackToMysqlWhenRedisIsDown() {
        LocalDateTime now = LocalDateTime.now(fixedClock);
        when(deviceMapper.selectList(any())).thenReturn(List.of(makeDevice("DEV-001", now.minusSeconds(5))));
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get("device:DEV-001:latest"))
                .thenThrow(new RedisConnectionFailureException("Unable to connect to Redis"));
        doThrow(new RedisConnectionFailureException("Unable to connect to Redis"))
                .when(valueOperations).set(anyString(), anyString(), any(Duration.class));

        Telemetry latest = new Telemetry();
        latest.setDeviceId("DEV-001");
        latest.setTemperature(new BigDecimal("25.88"));
        latest.setHumidity(new BigDecimal("57.20"));
        latest.setRecordedAt(now.minusSeconds(5));
        when(telemetryMapper.selectRecentByDevice("DEV-001", 2)).thenReturn(List.of(latest));

        List<DeviceLatestVO> result = telemetryService.getLatestForAllDevices();

        assertEquals(1, result.size());
        assertEquals(new BigDecimal("25.88"), result.get(0).getTemperature());
        assertEquals(new BigDecimal("57.20"), result.get(0).getHumidity());
        verify(telemetryMapper).selectRecentByDevice("DEV-001", 2);
    }

    @Test
    @DisplayName("缓存未命中时应查询 MySQL 并以 60 秒 TTL 自动回填 Redis")
    void shouldBackfillRedisOnCacheMiss() {
        LocalDateTime now = LocalDateTime.now(fixedClock);
        when(deviceMapper.selectList(any())).thenReturn(List.of(makeDevice("DEV-001", now.minusSeconds(5))));
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get("device:DEV-001:latest")).thenReturn(null);

        Telemetry latest = new Telemetry();
        latest.setDeviceId("DEV-001");
        latest.setTemperature(new BigDecimal("24.50"));
        latest.setHumidity(new BigDecimal("51.00"));
        latest.setRecordedAt(now.minusSeconds(5));
        when(telemetryMapper.selectRecentByDevice("DEV-001", 2)).thenReturn(List.of(latest));

        List<DeviceLatestVO> result = telemetryService.getLatestForAllDevices();

        assertEquals(1, result.size());
        assertEquals(new BigDecimal("24.50"), result.get(0).getTemperature());
        verify(valueOperations).set(eq("device:DEV-001:latest"), anyString(), eq(Duration.ofSeconds(60)));
    }

    @Test
    @DisplayName("直接调用 cache.get 在 Redis 宕机时应吞掉异常返回 Optional.empty()")
    void cacheGetShouldReturnEmptyOnRedisError() {
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get("device:DEV-001:latest"))
                .thenThrow(new RedisConnectionFailureException("Connection refused"));

        Optional<CachedLatestTelemetry> res = cache.get("DEV-001");
        assertTrue(res.isEmpty());
    }
}
