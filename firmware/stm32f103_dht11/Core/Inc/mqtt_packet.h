#ifndef MQTT_PACKET_H
#define MQTT_PACKET_H

#include <stddef.h>
#include <stdint.h>

/**
 * 轻量 MQTT 3.1.1 报文打包器（零动态内存 malloc，适合 STM32F103 20KB RAM）：
 * 仅封装设备上报必需的 3 种控制报文：CONNECT、PUBLISH（QoS 0）、PINGREQ。
 */

/**
 * 打包 MQTT 3.1.1 CONNECT 报文（CleanSession=1，匿名连接，如 Broker 需要账号可扩展）。
 *
 * @param buf         输出缓冲区
 * @param buf_size    缓冲区大小
 * @param client_id   客户端 ID（建议唯一，如 "stm32-STM32-001"）
 * @param keep_alive  心跳周期（秒），如 60
 * @return            成功返回打包后的字节长度，缓冲区不足返回 0
 */
size_t MQTT_BuildConnectPacket(uint8_t *buf,
                               size_t buf_size,
                               const char *client_id,
                               uint16_t keep_alive);

/**
 * 打包 MQTT 3.1.1 PUBLISH 报文（QoS 0，直接发往 device/{id}/telemetry）。
 *
 * @param buf         输出缓冲区
 * @param buf_size    缓冲区大小
 * @param topic       主题字符串
 * @param payload     JSON 负载字符串
 * @return            成功返回打包后的字节长度，缓冲区不足返回 0
 */
size_t MQTT_BuildPublishPacket(uint8_t *buf,
                               size_t buf_size,
                               const char *topic,
                               const char *payload);

/**
 * 打包 MQTT PINGREQ 2 字节保活帧（0xC0 0x00）。
 */
size_t MQTT_BuildPingReqPacket(uint8_t *buf, size_t buf_size);

#endif /* MQTT_PACKET_H */
