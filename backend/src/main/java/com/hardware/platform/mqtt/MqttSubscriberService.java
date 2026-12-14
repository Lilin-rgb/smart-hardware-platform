package com.hardware.platform.mqtt;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hardware.platform.config.MqttProperties;
import com.hardware.platform.dto.TelemetryPayload;
import com.hardware.platform.service.TelemetryService;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.eclipse.paho.client.mqttv3.IMqttDeliveryToken;
import org.eclipse.paho.client.mqttv3.MqttCallbackExtended;
import org.eclipse.paho.client.mqttv3.MqttClient;
import org.eclipse.paho.client.mqttv3.MqttConnectOptions;
import org.eclipse.paho.client.mqttv3.MqttException;
import org.eclipse.paho.client.mqttv3.MqttMessage;
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

/**
 * Eclipse Paho MQTT 订阅服务：
 * - 订阅主题 device/+/telemetry，接收硬件/模拟器上报的 JSON 温湿度数据；
 * - 使用 MqttCallbackExtended 的 connectComplete 回调，确保断线自动重连后重新订阅主题；
 * - 若服务启动时 Broker 暂不可用，不阻塞 Spring Boot 启动（HTTP 备用链路立即可用），
 *   而是由定时任务每 10 秒尝试重连，Broker 恢复后自动接入。
 */
@Service
public class MqttSubscriberService {

    private static final Logger log = LoggerFactory.getLogger(MqttSubscriberService.class);

    private final MqttProperties properties;
    private final TelemetryService telemetryService;
    private final ObjectMapper objectMapper;

    private volatile MqttClient client;

    public MqttSubscriberService(MqttProperties properties,
                                 TelemetryService telemetryService,
                                 ObjectMapper objectMapper) {
        this.properties = properties;
        this.telemetryService = telemetryService;
        this.objectMapper = objectMapper;
    }

    @PostConstruct
    public void init() {
        if (!properties.isEnabled()) {
            log.info("[MQTT] mqtt.enabled=false，跳过 MQTT 订阅客户端初始化");
            return;
        }
        connectAndSubscribe();
    }

    /**
     * 定时保活/补连：当启动初期 Broker 未就绪或 Broker 重启断开时，每 1 秒快速检测并重连，
     * 尽量确保后端先于边缘设备补发完成重新订阅，降低 Broker 闪断期间的消息竞态窗口。
     */
    @Scheduled(fixedDelay = 1000, initialDelay = 2000)
    public void ensureConnected() {
        if (!properties.isEnabled()) {
            return;
        }
        if (isConnected()) {
            return;
        }
        log.info("[MQTT] 检测到尚未连接到 Broker（{}），尝试重连...", properties.getBrokerUrl());
        connectAndSubscribe();
    }

    private synchronized void connectAndSubscribe() {
        if (isConnected()) {
            return;
        }
        try {
            if (client == null) {
                // 在 clientId 后附加短随机后缀，防止多实例或热重启时被 Broker 踢下线
                String uniqueClientId = properties.getClientId() + "-" + UUID.randomUUID().toString().substring(0, 6);
                client = new MqttClient(properties.getBrokerUrl(), uniqueClientId, new MemoryPersistence());
                client.setCallback(new TelemetryMqttCallback());
            }

            MqttConnectOptions options = new MqttConnectOptions();
            options.setCleanSession(true);
            options.setAutomaticReconnect(true);
            options.setMaxReconnectDelay(2000);
            options.setKeepAliveInterval(properties.getKeepAliveSeconds());
            options.setConnectionTimeout(properties.getConnectionTimeoutSeconds());
            if (properties.getUsername() != null && !properties.getUsername().isBlank()) {
                options.setUserName(properties.getUsername());
            }
            if (properties.getPassword() != null && !properties.getPassword().isBlank()) {
                options.setPassword(properties.getPassword().toCharArray());
            }

            log.info("[MQTT] 正在连接 Broker: {}, clientId={}", properties.getBrokerUrl(), client.getClientId());
            client.connect(options);
        } catch (MqttException ex) {
            log.warn("[MQTT] 连接 Broker 失败（将在后台自动重试，HTTP 备用上报接口仍可正常使用）: {}", ex.getMessage());
        }
    }

    private void subscribeTopic() {
        if (client == null || !client.isConnected()) {
            return;
        }
        try {
            client.subscribe(properties.getTopic(), 1);
            log.info("[MQTT] 订阅主题成功: topic={}, qos=1", properties.getTopic());
        } catch (MqttException ex) {
            log.error("[MQTT] 订阅主题失败: topic={}, err={}", properties.getTopic(), ex.getMessage());
        }
    }

    public boolean isConnected() {
        return client != null && client.isConnected();
    }

    @PreDestroy
    public void shutdown() {
        if (client != null) {
            try {
                if (client.isConnected()) {
                    client.disconnect();
                }
                client.close();
                log.info("[MQTT] 客户端已优雅关闭");
            } catch (MqttException ex) {
                log.warn("[MQTT] 关闭客户端时发生异常: {}", ex.getMessage());
            }
        }
    }

    /**
     * Paho 回调实现：处理首次连接/断线重连后的重新订阅，以及消息解析与入库。
     */
    private class TelemetryMqttCallback implements MqttCallbackExtended {

        @Override
        public void connectComplete(boolean reconnect, String serverURI) {
            log.info("[MQTT] {}连接成功: broker={}", reconnect ? "自动重连后" : "首次", serverURI);
            subscribeTopic();
        }

        @Override
        public void connectionLost(Throwable cause) {
            log.warn("[MQTT] 与 Broker 连接断开，等待自动重连: reason={}",
                    cause != null ? cause.getMessage() : "unknown");
        }

        @Override
        public void messageArrived(String topic, MqttMessage message) {
            String rawPayload = new String(message.getPayload(), StandardCharsets.UTF_8);
            try {
                TelemetryPayload payload = objectMapper.readValue(rawPayload, TelemetryPayload.class);
                telemetryService.ingest(payload, "MQTT");
            } catch (Exception ex) {
                // 捕获单条异常消息，防止回调抛异常导致 Paho 主动断开连接
                log.warn("[MQTT] 消息解析或处理失败，已丢弃: topic={}, payload={}, err={}",
                        topic, rawPayload, ex.getMessage());
            }
        }

        @Override
        public void deliveryComplete(IMqttDeliveryToken token) {
            // 本服务当前仅作为订阅方，不发布消息
        }
    }
}
