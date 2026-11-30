package com.hardware.platform.dto;

import java.time.LocalDateTime;

/**
 * 系统运行状态视图对象，供前端顶部导航栏展示 MQTT 连接状态灯与基础诊断信息。
 */
public class SystemStatusVO {

    private boolean mqttConnected;
    private String mqttBroker;
    private String mqttTopic;
    private boolean redisConnected;
    private LocalDateTime serverTime;

    public boolean isMqttConnected() {
        return mqttConnected;
    }

    public void setMqttConnected(boolean mqttConnected) {
        this.mqttConnected = mqttConnected;
    }

    public String getMqttBroker() {
        return mqttBroker;
    }

    public void setMqttBroker(String mqttBroker) {
        this.mqttBroker = mqttBroker;
    }

    public String getMqttTopic() {
        return mqttTopic;
    }

    public void setMqttTopic(String mqttTopic) {
        this.mqttTopic = mqttTopic;
    }

    public boolean isRedisConnected() {
        return redisConnected;
    }

    public void setRedisConnected(boolean redisConnected) {
        this.redisConnected = redisConnected;
    }

    public LocalDateTime getServerTime() {
        return serverTime;
    }

    public void setServerTime(LocalDateTime serverTime) {
        this.serverTime = serverTime;
    }
}
