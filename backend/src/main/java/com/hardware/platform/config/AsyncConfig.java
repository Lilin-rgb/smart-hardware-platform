package com.hardware.platform.config;

import com.hardware.platform.common.DateTimeParser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.time.Clock;

@Configuration
public class AsyncConfig {

    private static final Logger log = LoggerFactory.getLogger(AsyncConfig.class);

    private static final int CORE_THREADS = 2;
    private static final int MAX_THREADS = 4;
    private static final int QUEUE_CAPACITY = 200;

    @Bean
    public Clock platformClock() {
        return Clock.system(DateTimeParser.DEFAULT_ZONE);
    }

    // 检测任务使用独立有界队列，过载时保留上报能力。
    @Bean
    public ThreadPoolTaskExecutor anomalyExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(CORE_THREADS);
        executor.setMaxPoolSize(MAX_THREADS);
        executor.setQueueCapacity(QUEUE_CAPACITY);
        executor.setThreadNamePrefix("anomaly-detect-");
        executor.setRejectedExecutionHandler((runnable, pool) ->
                log.warn("[异常检测降级] 异步检测线程池队列已满（active={}, queue={}），已跳过本次检测以保护入库主流程",
                        pool.getActiveCount(), pool.getQueue().size())
        );
        return executor;
    }
}
