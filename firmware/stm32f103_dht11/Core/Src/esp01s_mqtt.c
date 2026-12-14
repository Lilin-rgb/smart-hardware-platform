#include "esp01s_mqtt.h"
#include "app_config.h"
#include "mqtt_packet.h"

#include <stdio.h>
#include <string.h>

static void dbg_print(UART_HandleTypeDef *huart_dbg, const char *msg) {
    if (huart_dbg != NULL && msg != NULL) {
        HAL_UART_Transmit(huart_dbg, (const uint8_t *)msg, (uint16_t)strlen(msg), 200);
    }
}

/**
 * 向 ESP-01S 发送一条 AT 指令，并在 timeout_ms 内阻塞轮询接收响应，检查是否包含期望关键字（如 "OK" / ">"）。
 */
static int esp_send_at_and_wait(UART_HandleTypeDef *huart_esp,
                                UART_HandleTypeDef *huart_dbg,
                                const char *cmd,
                                const char *expected,
                                uint32_t timeout_ms) {
    char rx_buf[256];
    size_t rx_pos = 0;
    uint32_t start = HAL_GetTick();

    memset(rx_buf, 0, sizeof(rx_buf));

    if (cmd != NULL && cmd[0] != '\0') {
        dbg_print(huart_dbg, "[ESP TX] ");
        dbg_print(huart_dbg, cmd);
        HAL_UART_Transmit(huart_esp, (const uint8_t *)cmd, (uint16_t)strlen(cmd), 500);
    }

    while ((HAL_GetTick() - start) < timeout_ms) {
        uint8_t ch = 0;
        if (HAL_UART_Receive(huart_esp, &ch, 1, 20) == HAL_OK) {
            if (rx_pos < sizeof(rx_buf) - 1U) {
                rx_buf[rx_pos++] = (char)ch;
                rx_buf[rx_pos] = '\0';
            }
            if (expected != NULL && strstr(rx_buf, expected) != NULL) {
                return 0;
            }
            if (strstr(rx_buf, "ERROR") != NULL || strstr(rx_buf, "FAIL") != NULL) {
                break;
            }
        }
    }

    dbg_print(huart_dbg, "[ESP WARN] unexpected resp: ");
    dbg_print(huart_dbg, rx_buf);
    dbg_print(huart_dbg, "\r\n");
    return -1;
}

/**
 * 通过 AT+CIPSEND=<len> 发送二进制 MQTT 报文帧。
 */
static ESP_Status_t esp_send_raw_packet(UART_HandleTypeDef *huart_esp,
                                        UART_HandleTypeDef *huart_dbg,
                                        const uint8_t *packet,
                                        size_t packet_len) {
    char cmd[48];
    snprintf(cmd, sizeof(cmd), "AT+CIPSEND=%u\r\n", (unsigned int)packet_len);

    /* 第一步：等待 ESP-01S 返回 '>' 提示符，表示准备接收指定字节数的原始数据 */
    if (esp_send_at_and_wait(huart_esp, huart_dbg, cmd, ">", 2000) != 0) {
        return ESP_ERR_SEND_FAIL;
    }

    /* 第二步：发送完整二进制 MQTT 帧，并等待 SEND OK */
    if (HAL_UART_Transmit(huart_esp, packet, (uint16_t)packet_len, 1000) != HAL_OK) {
        return ESP_ERR_SEND_FAIL;
    }
    if (esp_send_at_and_wait(huart_esp, huart_dbg, NULL, "SEND OK", 3000) != 0) {
        return ESP_ERR_SEND_FAIL;
    }
    return ESP_OK;
}

ESP_Status_t ESP01S_ConnectBroker(UART_HandleTypeDef *huart_esp,
                                  UART_HandleTypeDef *huart_dbg,
                                  const char *ssid,
                                  const char *password,
                                  const char *broker_host,
                                  uint16_t broker_port,
                                  const char *client_id) {
    char cmd[192];
    uint8_t mqtt_buf[128];

    /* 1. 基础握手：确认 ESP-01S 供电（3.3V）与串口交叉接线正常 */
    if (esp_send_at_and_wait(huart_esp, huart_dbg, "AT\r\n", "OK", 1500) != 0) {
        return ESP_ERR_AT_CHECK;
    }

    /* 2. 复位并关闭回显，避免后续解析响应时被回显干扰 */
    (void)esp_send_at_and_wait(huart_esp, huart_dbg, "AT+RST\r\n", "ready", 3500);
    HAL_Delay(500);
    (void)esp_send_at_and_wait(huart_esp, huart_dbg, "ATE0\r\n", "OK", 1000);

    /* 3. 设置为 Station（客户端）模式 */
    if (esp_send_at_and_wait(huart_esp, huart_dbg, "AT+CWMODE=1\r\n", "OK", 1500) != 0) {
        return ESP_ERR_WIFI_JOIN;
    }

    /* 4. 连接无线路由器（仅支持 2.4GHz WiFi，ESP-01S 不支持 5GHz） */
    snprintf(cmd, sizeof(cmd), "AT+CWJAP=\"%s\",\"%s\"\r\n", ssid, password);
    if (esp_send_at_and_wait(huart_esp, huart_dbg, cmd, "OK", 15000) != 0) {
        return ESP_ERR_WIFI_JOIN;
    }

    /* 5. 建立到 MQTT Broker 的 TCP 连接（Mosquitto / EMQX 1883 端口） */
    snprintf(cmd, sizeof(cmd), "AT+CIPSTART=\"TCP\",\"%s\",%u\r\n", broker_host, (unsigned int)broker_port);
    if (esp_send_at_and_wait(huart_esp, huart_dbg, cmd, "OK", 6000) != 0) {
        return ESP_ERR_TCP_CONNECT;
    }

    /* 6. 在 TCP 通道上发送 MQTT 3.1.1 CONNECT 报文完成协议握手 */
    size_t len = MQTT_BuildConnectPacket(mqtt_buf, sizeof(mqtt_buf), client_id, APP_MQTT_KEEPALIVE_SEC);
    if (len == 0U) {
        return ESP_ERR_SEND_FAIL;
    }
    return esp_send_raw_packet(huart_esp, huart_dbg, mqtt_buf, len);
}

ESP_Status_t ESP01S_MqttPublish(UART_HandleTypeDef *huart_esp,
                                UART_HandleTypeDef *huart_dbg,
                                const char *topic,
                                const char *payload_json) {
    uint8_t mqtt_buf[256];
    size_t len = MQTT_BuildPublishPacket(mqtt_buf, sizeof(mqtt_buf), topic, payload_json);
    if (len == 0U) {
        return ESP_ERR_SEND_FAIL;
    }
    return esp_send_raw_packet(huart_esp, huart_dbg, mqtt_buf, len);
}

ESP_Status_t ESP01S_MqttPing(UART_HandleTypeDef *huart_esp) {
    uint8_t ping_buf[4];
    size_t len = MQTT_BuildPingReqPacket(ping_buf, sizeof(ping_buf));
    if (len == 0U) {
        return ESP_ERR_SEND_FAIL;
    }
    return esp_send_raw_packet(huart_esp, NULL, ping_buf, len);
}
