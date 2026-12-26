package com.hardware.platform;

import com.hardware.platform.config.RedisConnectivityChecker;
import com.hardware.platform.mapper.DeviceMapper;
import com.hardware.platform.mapper.OperationMapper;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {"mqtt.enabled=false", "spring.task.scheduling.pool.size=3"})
@AutoConfigureMockMvc
class ApplicationWiringTest {

    private final MockMvc api;
    private final ThreadPoolTaskScheduler scheduler;

    @Autowired
    ApplicationWiringTest(MockMvc api, ThreadPoolTaskScheduler scheduler) {
        this.api = api;
        this.scheduler = scheduler;
    }

    // 隔离启动探活、定时巡检与审计，保留真实的 MVC 和调度配置。
    @MockBean
    private DeviceMapper devices;
    @MockBean
    private OperationMapper operations;
    @MockBean
    private RedisConnectivityChecker redis;

    @DynamicPropertySource
    static void settings(DynamicPropertyRegistry registry) {
        registry.add("platform.admin-password", () -> UUID.randomUUID().toString());
        registry.add("platform.viewer-password", () -> UUID.randomUUID().toString());
    }

    @Test
    void startsWithValidationAndSessionProtection() throws Exception {
        assertThat(scheduler.getScheduledThreadPoolExecutor().getCorePoolSize()).isEqualTo(3);
        api.perform(get("/api/devices")).andExpect(status().isUnauthorized());
        api.perform(post("/api/login").header("X-Requested-With", "XMLHttpRequest")
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.msg").value("请输入账号和密码"));
        api.perform(post("/api/telemetry").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value(40002));
    }
}
