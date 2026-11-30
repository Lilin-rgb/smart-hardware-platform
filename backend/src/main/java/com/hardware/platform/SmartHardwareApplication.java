package com.hardware.platform;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * 智能硬件数据平台后端启动类。
 * <p>
 * 启用定时任务（@EnableScheduling）用于两件事：
 * 1. 定期刷新数据库中超时未上报设备的 offline 状态；
 * 2. 若启动时 MQTT Broker 暂时不可用，后台自动重连（期间仍可通过 HTTP 接口备用上报）。
 */
@SpringBootApplication
@MapperScan("com.hardware.platform.mapper")
@EnableScheduling
public class SmartHardwareApplication {

    public static void main(String[] args) {
        SpringApplication.run(SmartHardwareApplication.class, args);
    }
}
