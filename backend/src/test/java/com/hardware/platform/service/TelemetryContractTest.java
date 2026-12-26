package com.hardware.platform.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hardware.platform.common.DateTimeParser;
import com.hardware.platform.common.GlobalExceptionHandler;
import com.hardware.platform.config.AccessInterceptor;
import com.hardware.platform.config.MqttProperties;
import com.hardware.platform.config.RedisConnectivityChecker;
import com.hardware.platform.config.RequestValidator;
import com.hardware.platform.controller.TelemetryController;
import com.hardware.platform.entity.Telemetry;
import com.hardware.platform.mapper.DeviceMapper;
import com.hardware.platform.mapper.TelemetryMapper;
import com.hardware.platform.mqtt.MqttSubscriberService;
import org.eclipse.paho.client.mqttv3.MqttCallback;
import org.eclipse.paho.client.mqttv3.MqttClient;
import org.eclipse.paho.client.mqttv3.MqttConnectOptions;
import org.eclipse.paho.client.mqttv3.MqttException;
import org.eclipse.paho.client.mqttv3.MqttMessage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class TelemetryContractTest {

    private static final String SIMULATOR_JSON = """
            {"deviceId":"DEV-001","temperature":25.3,"humidity":58.2,"timestamp":1796044805123}
            """;
    private static final String FIRMWARE_JSON = """
            {"deviceId":"STM32-001","temperature":25.30,"humidity":58.20,"timestamp":1796044805000}
            """;

    @Mock
    private TelemetryMapper records;
    @Mock
    private DeviceMapper devices;
    @Mock
    private AlertService alerts;

    @Mock
    private MqttClient client;

    private final MqttProperties properties = new MqttProperties();
    private MqttSubscriberService subscriber;
    private TelemetryService telemetry;

    @BeforeEach
    void setUp() {
        Clock clock = Clock.fixed(Instant.parse("2026-11-30T13:20:06Z"), DateTimeParser.DEFAULT_ZONE);
        telemetry = new TelemetryService(records, devices, new TelemetryValidator(),
                mock(LatestTelemetryCache.class), alerts, mock(AnomalyDetectionService.class), clock, 90L);
        // 仅替换 Paho 网络边界，保留回调、反序列化、校验和入库逻辑。
        subscriber = new MqttSubscriberService(properties, telemetry, new ObjectMapper()) {
            @Override
            protected MqttClient createClient() {
                return client;
            }
        };
    }

    private MockMvc http() {
        TelemetryController controller = new TelemetryController(
                telemetry, subscriber, properties, mock(RedisConnectivityChecker.class));
        return MockMvcBuilders.standaloneSetup(controller)
                .addInterceptors(new AccessInterceptor(mock(OperationService.class)))
                .setValidator(new RequestValidator()).setControllerAdvice(new GlobalExceptionHandler()).build();
    }

    @Test
    void shouldAcceptSimulatorPostAndDeduplicateRetryWithoutAdvancingDebounce() throws Exception {
        when(records.insert(any(Telemetry.class)))
                .thenReturn(1).thenThrow(new DuplicateKeyException("uk_device_recorded"));
        MockMvc api = http();

        api.perform(post("/api/telemetry").contentType(MediaType.APPLICATION_JSON).content(SIMULATOR_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.status").value("ACCEPTED"))
                .andExpect(jsonPath("$.data.deviceId").value("DEV-001"))
                .andExpect(jsonPath("$.data.duplicate").value(false));
        api.perform(post("/api/telemetry").contentType(MediaType.APPLICATION_JSON).content(SIMULATOR_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.status").value("DUPLICATE"))
                .andExpect(jsonPath("$.data.duplicate").value(true));

        ArgumentCaptor<Telemetry> accepted = ArgumentCaptor.forClass(Telemetry.class);
        verify(alerts).evaluate(accepted.capture());
        assertThat(accepted.getValue().getRecordedAt()).isEqualTo("2026-11-30T21:20:05.123");
        assertThat(accepted.getValue().getTemperature()).isEqualTo(new BigDecimal("25.30"));
        assertThat(accepted.getValue().getHumidity()).isEqualTo(new BigDecimal("58.20"));
    }

    @Test
    void shouldRejectInvalidHumidityInHttpBody() throws Exception {
        http().perform(post("/api/telemetry").contentType(MediaType.APPLICATION_JSON)
                        .content(SIMULATOR_JSON.replace("58.2", "101")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").isNumber());
        verifyNoInteractions(records, devices, alerts);
    }

    @Test
    void shouldSubscribeAtQosOneAndProcessValidPacketsAfterCorruptedPacket() throws Exception {
        when(client.isConnected()).thenReturn(false, true);
        subscriber.ensureConnected();
        ArgumentCaptor<MqttCallback> callback = ArgumentCaptor.forClass(MqttCallback.class);
        verify(client).setCallback(callback.capture());
        verify(client).subscribe("device/+/telemetry", 1);
        assertThat(subscriber.isConnected()).isTrue();
        subscriber.ensureConnected();
        verify(client).connect(any(MqttConnectOptions.class));

        callback.getValue().messageArrived("device/DEV-001/telemetry", packet("{"));
        callback.getValue().messageArrived("device/DEV-001/telemetry", packet(SIMULATOR_JSON));
        callback.getValue().messageArrived("device/STM32-001/telemetry", packet(FIRMWARE_JSON));

        ArgumentCaptor<Telemetry> inserted = ArgumentCaptor.forClass(Telemetry.class);
        verify(records, times(2)).insert(inserted.capture());
        assertThat(inserted.getAllValues()).extracting(Telemetry::getDeviceId)
                .containsExactly("DEV-001", "STM32-001");
        assertThat(inserted.getValue().getRecordedAt()).isEqualTo(LocalDateTime.of(2026, 11, 30, 21, 20, 5));
        subscriber.shutdown();
        verify(client).disconnect();
        verify(client).close();
    }

    @Test
    void shouldRetryAfterSubscriptionFailsWithoutReportingReady() throws Exception {
        when(client.isConnected()).thenReturn(false, true);
        doThrow(new MqttException(MqttException.REASON_CODE_CLIENT_EXCEPTION))
                .doNothing().when(client).subscribe("device/+/telemetry", 1);
        subscriber.ensureConnected();
        assertThat(subscriber.isConnected()).isFalse();
        subscriber.ensureConnected();
        assertThat(subscriber.isConnected()).isTrue();
        verify(client, times(2)).subscribe("device/+/telemetry", 1);
    }

    @Test
    void shouldResubscribeAfterConnectionLoss() throws Exception {
        when(client.isConnected()).thenReturn(false, false, true);
        subscriber.ensureConnected();
        ArgumentCaptor<MqttCallback> callback = ArgumentCaptor.forClass(MqttCallback.class);
        verify(client).setCallback(callback.capture());
        callback.getValue().connectionLost(new IllegalStateException("网络断开"));
        assertThat(subscriber.isConnected()).isFalse();
        subscriber.ensureConnected();
        verify(client, times(2)).connect(any(MqttConnectOptions.class));
        verify(client, times(2)).subscribe("device/+/telemetry", 1);
        assertThat(subscriber.isConnected()).isTrue();
    }

    @Test
    void shouldSkipConnectionWhenDisabled() {
        properties.setEnabled(false);
        subscriber.ensureConnected();
        subscriber.shutdown();
        assertThat(subscriber.isConnected()).isFalse();
        verifyNoInteractions(client);
    }

    private MqttMessage packet(String json) {
        return new MqttMessage(json.getBytes(StandardCharsets.UTF_8));
    }
}
