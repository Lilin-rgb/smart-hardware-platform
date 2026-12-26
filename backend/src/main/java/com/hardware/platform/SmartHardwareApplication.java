package com.hardware.platform;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@MapperScan("com.hardware.platform.mapper")
@EnableScheduling
@EnableAsync
public class SmartHardwareApplication {

    public static void main(String[] args) {
        SpringApplication.run(SmartHardwareApplication.class, args);
    }
}
