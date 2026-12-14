package com.hardware.platform;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * 智能硬件数据平台后端启动类。
 * <p>
 * 1. 启用定时任务（@EnableScheduling）用于设备超时离线巡检与 MQTT 断线自动重连；
 * 2. 启用异步任务（@EnableAsync）用于遥测入库后的非阻塞异常检测（固定 3σ + 孤立森林）。
 */
@SpringBootApplication
@MapperScan("com.hardware.platform.mapper")
@EnableScheduling
@EnableAsync
public class SmartHardwareApplication {

    public static void main(String[] args) {
        SpringApplication.run(SmartHardwareApplication.class, args);
    }
}
