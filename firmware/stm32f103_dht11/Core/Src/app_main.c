#include "app_main.h"
#include "app_config.h"
#include "dht11.h"
#include "esp01s_mqtt.h"

#include <stdio.h>
#include <string.h>

static UART_HandleTypeDef *g_uart_dbg = NULL;
static UART_HandleTypeDef *g_uart_esp = NULL;
static uint32_t g_last_sample_tick = 0;
static uint32_t g_last_ping_tick = 0;
static uint8_t g_esp_connected = 0;

static void uart_send_line(UART_HandleTypeDef *huart, const char *text) {
    if (huart == NULL || text == NULL) {
        return;
    }
    HAL_UART_Transmit(huart, (const uint8_t *)text, (uint16_t)strlen(text), 300);
}

/**
 * 构造与 Python 模拟器完全一致的 JSON Payload：
 * {"deviceId":"STM32-001","temperature":25.30,"humidity":58.20,"timestamp":1796044805000}
 * 注意：部分 STM32 工具链默认关闭 printf %f 支持，这里使用整数拆分（temp_x100 / hum_x100）
 *       避免 Keil/GCC 未勾选 "Use float with printf" 时输出空白。
 */
static void format_telemetry_json(char *buf,
                                  size_t buf_size,
                                  const char *device_id,
                                  float temp,
                                  float hum,
                                  uint64_t timestamp_ms) {
    int temp_x100 = (int)(temp * 100.0f + (temp >= 0.0f ? 0.5f : -0.5f));
    int hum_x100 = (int)(hum * 100.0f + 0.5f);

    int temp_int = temp_x100 / 100;
    int temp_frac = temp_x100 % 100;
    if (temp_frac < 0) {
        temp_frac = -temp_frac;
    }
    int hum_int = hum_x100 / 100;
    int hum_frac = hum_x100 % 100;

    /* 将 64 位毫秒时间戳拆为高/低十进制段，规避新lib-nano 不支持 %llu 的兼容坑 */
    unsigned long ts_high = (unsigned long)(timestamp_ms / 1000000000ULL);
    unsigned long ts_low = (unsigned long)(timestamp_ms % 1000000000ULL);

    snprintf(
        buf,
        buf_size,
        "{\"deviceId\":\"%s\",\"temperature\":%d.%02d,\"humidity\":%d.%02d,\"timestamp\":%lu%09lu}",
        device_id,
        temp_int,
        temp_frac,
        hum_int,
        hum_frac,
        ts_high,
        ts_low
    );
}

void App_Init(UART_HandleTypeDef *huart_debug, UART_HandleTypeDef *huart_esp) {
    g_uart_dbg = huart_debug;
    g_uart_esp = huart_esp;

    DHT11_Init();
    uart_send_line(g_uart_dbg, "[BOOT] Smart Hardware STM32F103 + DHT11 starting...\r\n");

#if (APP_UPLOAD_MODE == APP_UPLOAD_MODE_ESP01S)
    char client_id[48];
    snprintf(client_id, sizeof(client_id), "stm32-%s", APP_DEVICE_ID);
    if (ESP01S_ConnectBroker(
            g_uart_esp,
            g_uart_dbg,
            APP_WIFI_SSID,
            APP_WIFI_PASSWORD,
            APP_MQTT_BROKER_HOST,
            APP_MQTT_BROKER_PORT,
            client_id) == ESP_OK) {
        g_esp_connected = 1;
        uart_send_line(g_uart_dbg, "[ESP01S] WiFi & MQTT Broker connected.\r\n");
    } else {
        g_esp_connected = 0;
        uart_send_line(g_uart_dbg, "[ESP01S] Connect failed, will retry in loop.\r\n");
    }
#else
    uart_send_line(g_uart_dbg, "[MODE] Serial direct upload mode enabled (USART1 JSON lines).\r\n");
#endif

    g_last_sample_tick = HAL_GetTick();
    g_last_ping_tick = g_last_sample_tick;
}

void App_LoopTick(void) {
    uint32_t now = HAL_GetTick();

    /* 非阻塞 5 秒周期调度（uint32_t 无符号减法天然免疫 49 天 tick 溢出） */
    if ((now - g_last_sample_tick) < APP_SAMPLE_INTERVAL_MS) {
        return;
    }
    g_last_sample_tick = now;

    DHT11_Data_t data;
    DHT11_Status_t st = DHT11_Read(DHT11_GPIO_PORT, DHT11_GPIO_PIN, &data);
    if (st != DHT11_OK) {
        char err_line[64];
        snprintf(err_line, sizeof(err_line), "[DHT11] read failed, code=%d\r\n", (int)st);
        uart_send_line(g_uart_dbg, err_line);
        return;
    }

    char json_buf[160];
    uint64_t ts_ms = APP_BASE_EPOCH_MS + (uint64_t)now;
    format_telemetry_json(json_buf, sizeof(json_buf), APP_DEVICE_ID, data.temperature, data.humidity, ts_ms);

    /* 无论哪种模式，均通过 USART1 输出一行完整 JSON（串口直连模式直接由 serial_bridge.py 采集入库） */
    uart_send_line(g_uart_dbg, json_buf);
    uart_send_line(g_uart_dbg, "\r\n");

#if (APP_UPLOAD_MODE == APP_UPLOAD_MODE_ESP01S)
    char topic[64];
    snprintf(topic, sizeof(topic), "device/%s/telemetry", APP_DEVICE_ID);

    if (!g_esp_connected) {
        char client_id[48];
        snprintf(client_id, sizeof(client_id), "stm32-%s", APP_DEVICE_ID);
        if (ESP01S_ConnectBroker(
                g_uart_esp,
                g_uart_dbg,
                APP_WIFI_SSID,
                APP_WIFI_PASSWORD,
                APP_MQTT_BROKER_HOST,
                APP_MQTT_BROKER_PORT,
                client_id) == ESP_OK) {
            g_esp_connected = 1;
        }
    }

    if (g_esp_connected) {
        if (ESP01S_MqttPublish(g_uart_esp, g_uart_dbg, topic, json_buf) != ESP_OK) {
            uart_send_line(g_uart_dbg, "[ESP01S] Publish failed, mark disconnected for retry.\r\n");
            g_esp_connected = 0;
        } else if ((now - g_last_ping_tick) >= 30000U) {
            (void)ESP01S_MqttPing(g_uart_esp);
            g_last_ping_tick = now;
        }
    }
#else
    (void)g_last_ping_tick;
    (void)g_esp_connected;
#endif
}
