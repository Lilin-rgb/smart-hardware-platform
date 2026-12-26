package com.hardware.platform.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hardware.platform.common.GlobalExceptionHandler;
import com.hardware.platform.config.AccessInterceptor;
import com.hardware.platform.config.RequestValidator;
import com.hardware.platform.dto.IngestResultVO;
import com.hardware.platform.dto.LoginRequest;
import com.hardware.platform.service.DeviceService;
import com.hardware.platform.service.ExportService;
import com.hardware.platform.service.OperationService;
import com.hardware.platform.service.QaService;
import com.hardware.platform.service.SessionService;
import com.hardware.platform.service.TelemetryService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class SessionAccessTest {

    private final String admin = UUID.randomUUID().toString();
    private final String viewer = UUID.randomUUID().toString();
    private final OperationService operations = mock(OperationService.class);
    private final DeviceService devices = mock(DeviceService.class);
    private final TelemetryService telemetry = mock(TelemetryService.class);
    private MockMvc api;

    @BeforeEach
    void setUp() {
        api = MockMvcBuilders.standaloneSetup(
                        new SessionController(new SessionService(admin, viewer)),
                        new DeviceController(telemetry, devices),
                        new TelemetryController(telemetry, null, null, null),
                        new QaController(mock(QaService.class)),
                        new ExportController(mock(ExportService.class)),
                        new OperationController(operations))
                .addInterceptors(new AccessInterceptor(operations))
                .setControllerAdvice(new GlobalExceptionHandler())
                .setValidator(new RequestValidator())
                .build();
    }

    @Test
    void rejectsMissingShortOrIdenticalPasswordsAtStartup() {
        for (String invalid : new String[]{"", "短", admin}) {
            assertThatThrownBy(() -> new SessionService(admin, invalid)).isInstanceOf(IllegalStateException.class);
        }
    }

    @Test
    void adminCanWriteReadAuditAndLogout() throws Exception {
        MockHttpSession session = login("admin", admin);
        api.perform(xhr(delete("/api/devices/dev1")).session(session)).andExpect(status().isOk());
        verify(devices).deleteDevice("dev1");
        verify(operations).record("admin", "删除设备", "/api/devices/dev1", 200);
        api.perform(get("/api/audit").session(session)).andExpect(status().isOk());
        verify(operations).latest();
        api.perform(xhr(post("/api/logout")).session(session)).andExpect(status().isOk());
        assertThat(session.isInvalid()).isTrue();
        verify(operations).record("admin", "退出登录", "/api/logout", 200);
    }

    @Test
    void viewerCanAskReadAndExportButCannotWriteOrReadAudit() throws Exception {
        MockHttpSession session = login("viewer", viewer);
        api.perform(get("/api/session").session(session)).andExpect(jsonPath("$.data.admin").value(false));
        api.perform(get("/api/devices").session(session)).andExpect(status().isOk());
        api.perform(xhr(post("/api/qa")).session(session).content("{\"question\":\"当前温度\"}"))
                .andExpect(status().isOk());
        api.perform(get("/api/devices/dev1/export.xlsx").session(session)).andExpect(status().isOk());
        verify(operations).record("viewer", "导出数据", "/api/devices/dev1/export.xlsx", 200);
        api.perform(xhr(delete("/api/devices/dev1")).session(session)).andExpect(status().isForbidden());
        verify(operations).record("viewer", "删除设备", "/api/devices/dev1", 403);
        api.perform(get("/api/audit").session(session)).andExpect(status().isForbidden());
        api.perform(get("/api/audit;test").session(session)).andExpect(status().isForbidden());
        verifyNoInteractions(devices);
    }

    @Test
    void missingSessionAlwaysReceives401BeforeCheckingRequestHeader() throws Exception {
        api.perform(delete("/api/devices/dev1")).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(40102));
        api.perform(get("/api/session")).andExpect(status().isUnauthorized());
        api.perform(get("/api/devices/dev1/export.xlsx")).andExpect(status().isUnauthorized());
        api.perform(delete("/api/devices/dev1").session(login("admin", admin)))
                .andExpect(status().isForbidden());
        verifyNoInteractions(devices);
    }

    @Test
    void rejectsBlankAndIncorrectCredentialsWithoutEchoingThem() throws Exception {
        api.perform(xhr(post("/api/login")).content("{}")).andExpect(status().isBadRequest());
        String body = api.perform(xhr(post("/api/login")).content(credentials("admin", viewer)))
                .andExpect(status().isUnauthorized()).andReturn().getResponse().getContentAsString();
        assertThat(body).doesNotContain(viewer);
        api.perform(post("/api/login").contentType(MediaType.APPLICATION_JSON).content(credentials("admin", admin)))
                .andExpect(status().isForbidden());
    }

    @Test
    void legacyIngestAndHealthDoNotRequireLogin() throws Exception {
        when(telemetry.ingest(any(), eq("HTTP"))).thenReturn(IngestResultVO.accepted(null));
        api.perform(post("/api/telemetry").contentType(MediaType.APPLICATION_JSON).content("""
                {"deviceId":"STM32-001","temperature":25.30,"humidity":58.20,"timestamp":1796044805000}
                """)).andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("ACCEPTED"));
        api.perform(get("/api/health")).andExpect(status().isOk());
        verify(operations).checkSchema();
    }

    private MockHttpSession login(String user, String password) throws Exception {
        MockHttpSession anonymous = new MockHttpSession();
        var result = api.perform(xhr(post("/api/login")).content(credentials(user, password)).session(anonymous))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.user").value(user))
                .andReturn();
        assertThat(anonymous.isInvalid()).isTrue();
        verify(operations).record(user, "登录", "/api/login", 200);
        return (MockHttpSession) result.getRequest().getSession(false);
    }

    private String credentials(String user, String password) throws Exception {
        return new ObjectMapper().writeValueAsString(new LoginRequest(user, password));
    }

    private MockHttpServletRequestBuilder xhr(MockHttpServletRequestBuilder request) {
        return request.header("X-Requested-With", "XMLHttpRequest").contentType(MediaType.APPLICATION_JSON);
    }
}
