#ifndef ESP01S_MQTT_H
#define ESP01S_MQTT_H

#include <stdint.h>
#include "stm32f1xx_hal.h"

/**
 * ESP-01S WiFi 模块 AT 指令驱动与 MQTT 上报封装。
 * 走标准出厂 AT 固件 TCP 透传发送（AT -> AT+RST -> AT+CWMODE=1 -> AT+CWJAP -> AT+CIPSTART -> AT+CIPSEND），
 * 不依赖特殊定制 MQTT AT 固件，适配市面最常见的 ESP-01S 模块。
 */

typedef enum {
    ESP_OK = 0,
    ESP_ERR_AT_CHECK = -1,
    ESP_ERR_WIFI_JOIN = -2,
    ESP_ERR_TCP_CONNECT = -3,
    ESP_ERR_SEND_FAIL = -4
} ESP_Status_t;

/**
 * 完整执行 ESP-01S 上电初始化 + 连 WiFi + 连 MQTT Broker TCP + 发送 MQTT CONNECT 报文。
 *
 * @param huart_esp   连接 ESP-01S 的串口句柄（默认 USART2，115200 8N1）
 * @param huart_dbg   调试日志串口句柄（默认 USART1，可为 NULL）
 */
ESP_Status_t ESP01S_ConnectBroker(UART_HandleTypeDef *huart_esp,
                                  UART_HandleTypeDef *huart_dbg,
                                  const char *ssid,
                                  const char *password,
                                  const char *broker_host,
                                  uint16_t broker_port,
                                  const char *client_id);

/**
 * 通过已建立的 TCP 通道发送一条 MQTT PUBLISH 报文（AT+CIPSEND）。
 */
ESP_Status_t ESP01S_MqttPublish(UART_HandleTypeDef *huart_esp,
                                UART_HandleTypeDef *huart_dbg,
                                const char *topic,
                                const char *payload_json);

/**
 * 发送 MQTT PINGREQ 保活帧，避免空闲连接被 Broker 踢下线。
 */
ESP_Status_t ESP01S_MqttPing(UART_HandleTypeDef *huart_esp);

#endif /* ESP01S_MQTT_H */
