package com.hardware.platform.controller;

import com.hardware.platform.common.GlobalExceptionHandler;
import com.hardware.platform.config.RequestValidator;
import com.hardware.platform.service.DeviceService;
import com.hardware.platform.service.QaService;
import com.hardware.platform.service.TelemetryService;
import com.hardware.platform.service.ThresholdService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.hamcrest.Matchers.not;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class RequestValidationTest {

    @Mock
    private DeviceService devices;
    @Mock
    private TelemetryService telemetry;
    @Mock
    private ThresholdService thresholds;
    @Mock
    private QaService qa;
    private MockMvc api;

    @BeforeEach
    void setUp() {
        api = MockMvcBuilders.standaloneSetup(new DeviceController(telemetry, devices),
                        new ThresholdController(thresholds), new QaController(qa))
                .setControllerAdvice(new GlobalExceptionHandler())
                .setValidator(new RequestValidator())
                .build();
    }

    @Test
    void shouldRejectEmptyDeviceIdAndLongLocation() throws Exception {
        reject(post("/api/devices"), """
                {"deviceId":" ","name":"机房"}
                """);
        reject(put("/api/devices/DEV-001"), """
                {"name":"机房","location":"%s"}
                """.formatted("长".repeat(129)));
    }

    @Test
    void shouldRejectReversedThresholdRange() throws Exception {
        reject(put("/api/devices/DEV-001/thresholds"), """
                {"tempMin":40,"tempMax":30,"humMin":20,"humMax":85}
                """);
    }

    @Test
    void shouldRejectBlankQuestion() throws Exception {
        reject(post("/api/qa"), """
                {"question":"   "}
                """);
    }

    private void reject(MockHttpServletRequestBuilder request, String payload) throws Exception {
        api.perform(request.contentType(MediaType.APPLICATION_JSON).content(payload))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code", not(0)))
                .andExpect(jsonPath("$.msg").isNotEmpty());
        verifyNoInteractions(devices, telemetry, thresholds, qa);
    }
}
