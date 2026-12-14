#ifndef APP_CONFIG_H
#define APP_CONFIG_H

/**
 * ============================================================================
 * 智能硬件数据平台 — STM32F103 固件全局配置（第 2 阶段）
 *
 * 使用前请按实际环境修改下方占位符，切勿把真实的 WiFi 密码提交到公开 Git 仓库！
 * ============================================================================
 */

/* 设备唯一业务编号（需与平台设备管理保持一致，如 STM32-001） */
#define APP_DEVICE_ID              "STM32-001"

/* 定时采集与上报周期（毫秒），与 Python 模拟器保持一致为 5000ms（每 5 秒一次） */
#define APP_SAMPLE_INTERVAL_MS     5000U

/**
 * 上云模式选择：
 *   0 = 串口直连模式（ESP-01S 未到货时先用：USART1 输出 JSON -> 笔记本 serial_bridge.py 转发进后端）
 *   1 = ESP-01S WiFi + MQTT 模式（USART2 发 AT 指令 -> TCP 连 Broker -> 发布 MQTT 帧）
 */
#define APP_UPLOAD_MODE_SERIAL     0
#define APP_UPLOAD_MODE_ESP01S     1
#ifndef APP_UPLOAD_MODE
#define APP_UPLOAD_MODE            APP_UPLOAD_MODE_SERIAL
#endif

/* ---------- WiFi 与 MQTT Broker 配置（仅 APP_UPLOAD_MODE == 1 时使用） ---------- */
#define APP_WIFI_SSID              "<YOUR_WIFI_SSID>"
#define APP_WIFI_PASSWORD          "<YOUR_WIFI_PASSWORD>"
#define APP_MQTT_BROKER_HOST       "<YOUR_SERVER_IP>"
#define APP_MQTT_BROKER_PORT       1883U
#define APP_MQTT_KEEPALIVE_SEC     60U

/*
 * STM32F103 默认无外接 NTP 对时，这里给出一个基准 Unix 毫秒时间戳（例如烧录当日时间），
 * 运行时叠加 HAL_GetTick() 生成递增 13 位毫秒时间戳，满足后端 > 0 且不重复校验。
 * （在串口直连模式下，serial_bridge.py 会自动用电脑实时时间覆盖 timestamp。）
 */
#define APP_BASE_EPOCH_MS          1796044800000ULL

/* ---------- DHT11 硬件引脚定义（与 STM32CubeMX 配置保持一致） ---------- */
#define DHT11_GPIO_PORT            GPIOA
#define DHT11_GPIO_PIN             GPIO_PIN_1

#endif /* APP_CONFIG_H */
