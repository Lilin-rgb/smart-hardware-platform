package com.hardware.platform.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.stereotype.Component;

/**
 * Redis 连通性检查器：
 * 按第 1 阶段任务书要求，本阶段仅接通 Redis 并确认可用，不引入缓存读写逻辑（缓存在第 2 阶段实现）。
 * 若 Redis 暂不可用，仅记告警日志，不阻断主业务链路启动。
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
            log.info("[Redis] 启动连通性检查成功（PING -> PONG），第 1 阶段暂不启用缓存逻辑");
        } else {
            log.warn("[Redis] 启动连通性检查失败，请检查 Redis 服务是否运行");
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
