#ifndef STM32F1XX_HAL_H
#define STM32F1XX_HAL_H

/**
 * 仅用于 Linux 本机执行 arm-none-eabi-gcc 交叉编译语法/类型检查的最小 HAL 接口桩。
 * 在 Windows 上使用 STM32CubeMX + Keil MDK / STM32CubeIDE 创建真实工程时，
 * 请使用 STM32CubeMX 自动生成的官方 Drivers/STM32F1xx_HAL_Driver/Inc/stm32f1xx_hal.h，
 * 不要复制本 compile_check 目录进真实工程。
 */

#include <stdint.h>

typedef struct {
    volatile uint32_t CRL;
    volatile uint32_t CRH;
    volatile uint32_t IDR;
    volatile uint32_t ODR;
} GPIO_TypeDef;

typedef struct {
    uint32_t Pin;
    uint32_t Mode;
    uint32_t Pull;
    uint32_t Speed;
} GPIO_InitTypeDef;

typedef enum {
    GPIO_PIN_RESET = 0U,
    GPIO_PIN_SET
} GPIO_PinState;

typedef enum {
    HAL_OK = 0x00U,
    HAL_ERROR = 0x01U,
    HAL_BUSY = 0x02U,
    HAL_TIMEOUT = 0x03U
} HAL_StatusTypeDef;

typedef struct {
    void *Instance;
} UART_HandleTypeDef;

#define GPIOA                 ((GPIO_TypeDef *)0x40010800UL)
#define GPIO_PIN_1            ((uint16_t)0x0002U)
#define GPIO_MODE_INPUT       0x00000000UL
#define GPIO_MODE_OUTPUT_PP   0x00000001UL
#define GPIO_NOPULL           0x00000000UL
#define GPIO_PULLUP           0x00000001UL
#define GPIO_SPEED_FREQ_LOW   0x00000002UL

extern uint32_t SystemCoreClock;

void HAL_GPIO_Init(GPIO_TypeDef *GPIOx, GPIO_InitTypeDef *GPIO_Init);
void HAL_GPIO_WritePin(GPIO_TypeDef *GPIOx, uint16_t GPIO_Pin, GPIO_PinState PinState);
GPIO_PinState HAL_GPIO_ReadPin(GPIO_TypeDef *GPIOx, uint16_t GPIO_Pin);
void HAL_Delay(uint32_t Delay);
uint32_t HAL_GetTick(void);

HAL_StatusTypeDef HAL_UART_Transmit(UART_HandleTypeDef *huart,
                                    const uint8_t *pData,
                                    uint16_t Size,
                                    uint32_t Timeout);
HAL_StatusTypeDef HAL_UART_Receive(UART_HandleTypeDef *huart,
                                   uint8_t *pData,
                                   uint16_t Size,
                                   uint32_t Timeout);

#endif /* STM32F1XX_HAL_H */
