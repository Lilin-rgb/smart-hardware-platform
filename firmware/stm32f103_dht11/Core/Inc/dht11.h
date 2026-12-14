#ifndef DHT11_H
#define DHT11_H

#include <stdint.h>
#include "stm32f1xx_hal.h"

/**
 * DHT11 单次采集结果。
 * DHT11 物理精度为：湿度整数部分 20~90%RH（±5%），温度整数部分 0~50℃（±2℃），
 * 40bit 数据帧包含小数位字节，这里转换为 float 方便统一格式化为两位小数 JSON。
 */
typedef struct {
    float temperature;     /* 温度（℃） */
    float humidity;        /* 相对湿度（%RH） */
    uint8_t raw[5];        /* 原始 5 字节：湿高、湿低、温高、温低、校验和 */
} DHT11_Data_t;

typedef enum {
    DHT11_OK = 0,
    DHT11_ERR_NO_RESPONSE = -1,   /* 主机拉低后未检测到传感器应答低电平 */
    DHT11_ERR_TIMEOUT = -2,       /* 位读取过程中等待电平翻转超时 */
    DHT11_ERR_CHECKSUM = -3       /* 第 5 字节校验和不匹配，丢弃脏数据 */
} DHT11_Status_t;

/**
 * 初始化 DHT11 微秒级延时定时器（基于 Cortex-M3 内核 DWT->CYCCNT，无需额外占用 TIM 外设）。
 * 需在 SystemClock_Config() 之后调用一次。
 */
void DHT11_Init(void);

/**
 * 读取一次 DHT11 温湿度数据。
 * 注意：DHT11 两次采样间隔建议 >= 2 秒（本平台固定每 5 秒采集一次，完全满足要求）。
 */
DHT11_Status_t DHT11_Read(GPIO_TypeDef *port, uint16_t pin, DHT11_Data_t *out);

#endif /* DHT11_H */
