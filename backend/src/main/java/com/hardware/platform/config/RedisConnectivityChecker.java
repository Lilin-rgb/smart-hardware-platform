package com.hardware.platform.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.stereotype.Component;

/**
 * Redis 连通性检查器：
 * 启动时探测 Redis 是否可达，并在 /api/system/status 接口中反馈实时状态。
 * 若 Redis 暂不可用，仅记告警日志，业务读/写缓存会自动降级至 MySQL，不阻断主链路启动。
 */
@Component
public class RedisConnectivityChecker implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(RedisConnectivityChecker.class);

    private final RedisConnectionFactory connectionFactory;

    public RedisConnectivityChecker(RedisConnectionFactory connectionFactory) {
        this.connectionFactory = connectionFactory;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (isConnected()) {
            log.info("[Redis] 启动连通性检查成功（PING -> PONG），热点最新值缓存已启用（TTL 60s，故障自动降级 MySQL）");
        } else {
            log.warn("[Redis] 启动连通性检查失败，最新值查询将自动降级走 MySQL，待 Redis 恢复后自动回填");
        }
    }

    /**
     * 实时探测 Redis 是否可达，供 /api/system/status 接口展示诊断信息。
     */
    public boolean isConnected() {
        try (var connection = connectionFactory.getConnection()) {
            String pong = connection.ping();
            return "PONG".equalsIgnoreCase(pong);
        } catch (Exception ex) {
            log.debug("Redis PING 失败: {}", ex.getMessage());
            return false;
        }
    }
}
