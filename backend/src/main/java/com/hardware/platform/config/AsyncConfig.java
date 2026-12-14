package com.hardware.platform.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.concurrent.Executor;

/**
 * 异步执行器配置：为异常检测分配独立有界线程池。
 * <p>
 * 降级策略：当检测队列已满时，记录 WARN 并丢弃本次异步检测任务，绝不反向阻塞或拖慢 MQTT/HTTP 遥测入库主链路。
 */
@Configuration
public class AsyncConfig {

    private static final Logger log = LoggerFactory.getLogger(AsyncConfig.class);

    @Bean(name = "anomalyExecutor")
    public Executor anomalyExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(4);
        executor.setQueueCapacity(200);
        executor.setThreadNamePrefix("anomaly-detect-");
        executor.setRejectedExecutionHandler((runnable, pool) ->
                log.warn("[异常检测降级] 异步检测线程池队列已满（active={}, queue={}），已跳过本次检测以保护入库主流程",
                        pool.getActiveCount(), pool.getQueue().size())
        );
        executor.initialize();
        return executor;
    }
}
