#ifndef APP_MAIN_H
#define APP_MAIN_H

#include "stm32f1xx_hal.h"

/**
 * 在 STM32CubeMX 生成的 main.c 中，完成外设初始化（GPIO / USART1 / USART2）后调用：
 *   App_Init(&huart1, &huart2);
 *   while (1) {
 *       App_LoopTick();
 *   }
 */
void App_Init(UART_HandleTypeDef *huart_debug, UART_HandleTypeDef *huart_esp);
void App_LoopTick(void);

#endif /* APP_MAIN_H */
