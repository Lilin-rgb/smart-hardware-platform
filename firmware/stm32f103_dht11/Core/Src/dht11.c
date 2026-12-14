#include "dht11.h"
#include <stddef.h>

/**
 * Cortex-M3 DWT（Data Watchpoint and Trace）微秒级延时寄存器定义。
 * 相比软件空循环，DWT->CYCCNT 按 CPU 主频（72MHz）精确计数，不受编译器优化等级影响。
 */
#define DEMCR_ADDR            (*(volatile uint32_t *)0xE000EDFCUL)
#define DWT_CTRL_ADDR         (*(volatile uint32_t *)0xE0001000UL)
#define DWT_CYCCNT_ADDR       (*(volatile uint32_t *)0xE0001004UL)
#define DEMCR_TRCENA_BIT      (1UL << 24)
#define DWT_CTRL_CYCCNTENA    (1UL << 0)

static void delay_us(uint32_t us) {
    uint32_t ticks = (SystemCoreClock / 1000000UL) * us;
    uint32_t start = DWT_CYCCNT_ADDR;
    while ((DWT_CYCCNT_ADDR - start) < ticks) {
        /* 忙等微秒级时序，DHT11 单总线读取总时长约 23ms */
    }
}

static void dht11_set_pin_output(GPIO_TypeDef *port, uint16_t pin) {
    GPIO_InitTypeDef init = {0};
    init.Pin = pin;
    init.Mode = GPIO_MODE_OUTPUT_PP;
    init.Pull = GPIO_NOPULL;
    init.Speed = GPIO_SPEED_FREQ_LOW;
    HAL_GPIO_Init(port, &init);
}

static void dht11_set_pin_input(GPIO_TypeDef *port, uint16_t pin) {
    GPIO_InitTypeDef init = {0};
    init.Pin = pin;
    init.Mode = GPIO_MODE_INPUT;
    /* DHT11 模块板载上拉电阻；若用裸芯片请外接 4.7K~10K 上拉，并开启内部上拉兜底 */
    init.Pull = GPIO_PULLUP;
    HAL_GPIO_Init(port, &init);
}

/**
 * 等待引脚变为目标电平，带微秒级超时保护，防止传感器掉线导致 MCU 死循环卡死。
 */
static int wait_for_level(GPIO_TypeDef *port, uint16_t pin, GPIO_PinState expected, uint32_t timeout_us) {
    uint32_t max_ticks = (SystemCoreClock / 1000000UL) * timeout_us;
    uint32_t start = DWT_CYCCNT_ADDR;
    while (HAL_GPIO_ReadPin(port, pin) != expected) {
        if ((DWT_CYCCNT_ADDR - start) > max_ticks) {
            return -1;
        }
    }
    return 0;
}

void DHT11_Init(void) {
    /* 开启 DWT 周期计数器，供 delay_us 使用 */
    DEMCR_ADDR |= DEMCR_TRCENA_BIT;
    DWT_CYCCNT_ADDR = 0;
    DWT_CTRL_ADDR |= DWT_CTRL_CYCCNTENA;
}

DHT11_Status_t DHT11_Read(GPIO_TypeDef *port, uint16_t pin, DHT11_Data_t *out) {
    uint8_t bytes[5] = {0};
    int bit_idx;

    if (out == NULL) {
        return DHT11_ERR_NO_RESPONSE;
    }

    /* 1. 主机发送起始信号：拉低总线至少 18ms（这里取 20ms），再拉高释放总线 30us */
    dht11_set_pin_output(port, pin);
    HAL_GPIO_WritePin(port, pin, GPIO_PIN_RESET);
    HAL_Delay(20);
    HAL_GPIO_WritePin(port, pin, GPIO_PIN_SET);
    delay_us(30);

    /* 2. 切换为输入模式，等待 DHT11 响应：约 80us 低电平 + 80us 高电平 */
    dht11_set_pin_input(port, pin);
    if (wait_for_level(port, pin, GPIO_PIN_RESET, 100) != 0) {
        return DHT11_ERR_NO_RESPONSE;
    }
    if (wait_for_level(port, pin, GPIO_PIN_SET, 120) != 0) {
        return DHT11_ERR_TIMEOUT;
    }
    if (wait_for_level(port, pin, GPIO_PIN_RESET, 120) != 0) {
        return DHT11_ERR_TIMEOUT;
    }

    /*
     * 3. 连续读取 40bit 数据：
     *    每一位均以约 50us 低电平开头，随后高电平持续 26~28us 表示 '0'，持续 ~70us 表示 '1'。
     *    在检测到上升沿后延时 40us 采样：若仍为高电平则为 '1'，已回落为低电平则为 '0'。
     */
    for (bit_idx = 0; bit_idx < 40; bit_idx++) {
        if (wait_for_level(port, pin, GPIO_PIN_SET, 80) != 0) {
            return DHT11_ERR_TIMEOUT;
        }
        delay_us(40);

        bytes[bit_idx / 8] <<= 1;
        if (HAL_GPIO_ReadPin(port, pin) == GPIO_PIN_SET) {
            bytes[bit_idx / 8] |= 1U;
            /* 等待本位剩余高电平结束 */
            if (wait_for_level(port, pin, GPIO_PIN_RESET, 80) != 0) {
                return DHT11_ERR_TIMEOUT;
            }
        }
    }

    /* 4. 校验第 5 字节：前 4 字节之和的低 8 位必须等于 bytes[4] */
    uint8_t checksum = (uint8_t)(bytes[0] + bytes[1] + bytes[2] + bytes[3]);
    if (checksum != bytes[4]) {
        return DHT11_ERR_CHECKSUM;
    }

    for (int i = 0; i < 5; i++) {
        out->raw[i] = bytes[i];
    }
    out->humidity = (float)bytes[0] + ((float)bytes[1] * 0.1f);
    out->temperature = (float)bytes[2] + ((float)bytes[3] * 0.1f);
    return DHT11_OK;
}
