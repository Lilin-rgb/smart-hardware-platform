package com.hardware.platform.mqtt;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hardware.platform.config.MqttProperties;
import com.hardware.platform.dto.TelemetryRequest;
import com.hardware.platform.service.TelemetryService;
import jakarta.annotation.PreDestroy;
import org.eclipse.paho.client.mqttv3.IMqttDeliveryToken;
import org.eclipse.paho.client.mqttv3.MqttCallback;
import org.eclipse.paho.client.mqttv3.MqttClient;
import org.eclipse.paho.client.mqttv3.MqttConnectOptions;
import org.eclipse.paho.client.mqttv3.MqttException;
import org.eclipse.paho.client.mqttv3.MqttMessage;
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.util.UUID;

@Service
public class MqttSubscriberService {

    private static final Logger log = LoggerFactory.getLogger(MqttSubscriberService.class);
    private static final int SUBSCRIPTION_QOS = 1;
    private static final int CLIENT_SUFFIX_LENGTH = 6;
    private static final long RETRY_DELAY_MS = 1_000;

    private final MqttProperties properties;
    private final TelemetryService telemetryService;
    private final ObjectMapper objectMapper;

    private volatile MqttClient client;
    private volatile boolean subscribed;
    private boolean closed;

    public MqttSubscriberService(MqttProperties properties, TelemetryService telemetryService,
                                 ObjectMapper objectMapper) {
        this.properties = properties;
        this.telemetryService = telemetryService;
        this.objectMapper = objectMapper;
    }

    // 仅由调度线程重试连接和订阅，避免阻塞启动或与 Paho 自动重连竞争。
    @Scheduled(fixedDelay = RETRY_DELAY_MS)
    public synchronized void ensureConnected() {
        if (closed || !properties.isEnabled() || isConnected()) {
            return;
        }
        try {
            if (client == null) {
                client = createClient();
                client.setCallback(new TelemetryMqttCallback());
            }
            if (!client.isConnected()) {
                subscribed = false;
                client.connect(options());
            }
            client.subscribe(properties.getTopic(), SUBSCRIPTION_QOS);
            subscribed = true;
            log.info("[MQTT] 已订阅主题 {}", properties.getTopic());
        } catch (MqttException ex) {
            log.warn("[MQTT] 连接或订阅失败，将自动重试，错误码 {}", ex.getReasonCode());
        }
    }

    protected MqttClient createClient() throws MqttException {
        String suffix = UUID.randomUUID().toString().substring(0, CLIENT_SUFFIX_LENGTH);
        return new MqttClient(properties.getBrokerUrl(), properties.getClientId() + "-" + suffix,
                new MemoryPersistence());
    }

    private MqttConnectOptions options() {
        MqttConnectOptions options = new MqttConnectOptions();
        options.setCleanSession(true);
        options.setKeepAliveInterval(properties.getKeepAliveSeconds());
        options.setConnectionTimeout(properties.getConnectionTimeoutSeconds());
        if (properties.getUsername() != null && !properties.getUsername().isBlank()) {
            options.setUserName(properties.getUsername());
        }
        if (properties.getPassword() != null && !properties.getPassword().isBlank()) {
            options.setPassword(properties.getPassword().toCharArray());
        }
        return options;
    }

    public boolean isConnected() {
        return subscribed && client != null && client.isConnected();
    }

    @PreDestroy
    public synchronized void shutdown() {
        closed = true;
        subscribed = false;
        if (client != null) {
            try {
                if (client.isConnected()) {
                    client.disconnect();
                }
                client.close();
            } catch (MqttException ex) {
                log.warn("[MQTT] 关闭客户端失败，错误码 {}", ex.getReasonCode());
            }
        }
    }

    private class TelemetryMqttCallback implements MqttCallback {

        @Override
        public void connectionLost(Throwable cause) {
            subscribed = false;
            log.warn("[MQTT] 连接断开，等待重新订阅");
        }

        @Override
        public void messageArrived(String topic, MqttMessage message) {
            try {
                TelemetryRequest payload = objectMapper.readValue(message.getPayload(), TelemetryRequest.class);
                telemetryService.ingest(payload, "MQTT");
            } catch (Exception ex) {
                // 单条坏消息不能中断订阅，也不要把原始报文写进日志。
                log.warn("[MQTT] 消息处理失败，topic={}, error={}", topic, ex.getClass().getSimpleName());
            }
        }

        @Override
        public void deliveryComplete(IMqttDeliveryToken token) {
            // 仅订阅，不发布消息。
        }
    }
}
