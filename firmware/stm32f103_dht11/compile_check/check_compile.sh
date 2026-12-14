#!/usr/bin/env bash
set -euo pipefail

# 使用 arm-none-eabi-gcc 对 STM32F103（Cortex-M3）业务源码做严格交叉编译语法与类型检查
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PROJECT_DIR="$(cd "${SCRIPT_DIR}/.." && pwd)"
OUT_DIR="$(mktemp -d)"
trap 'rm -rf "${OUT_DIR}"' EXIT

CFLAGS=(
  -mcpu=cortex-m3
  -mthumb
  -std=c11
  -O2
  -Wall
  -Wextra
  -Werror
  -I"${PROJECT_DIR}/Core/Inc"
  -I"${SCRIPT_DIR}"
)

SOURCES=(
  "${PROJECT_DIR}/Core/Src/dht11.c"
  "${PROJECT_DIR}/Core/Src/mqtt_packet.c"
  "${PROJECT_DIR}/Core/Src/esp01s_mqtt.c"
  "${PROJECT_DIR}/Core/Src/app_main.c"
)

echo "[INFO] Compiler: $(arm-none-eabi-gcc --version | head -n 1)"

echo "[CHECK 1/2] 编译检查（串口直连模式 APP_UPLOAD_MODE=0）..."
for src in "${SOURCES[@]}"; do
  base="$(basename "${src}" .c)"
  arm-none-eabi-gcc "${CFLAGS[@]}" -c "${src}" -o "${OUT_DIR}/${base}_serial.o"
  echo "  OK: ${base}.c"
done

echo "[CHECK 2/2] 编译检查（ESP-01S WiFi+MQTT 模式 APP_UPLOAD_MODE=1）..."
for src in "${SOURCES[@]}"; do
  base="$(basename "${src}" .c)"
  arm-none-eabi-gcc "${CFLAGS[@]}" -DAPP_UPLOAD_MODE=1 -c "${src}" -o "${OUT_DIR}/${base}_esp.o"
  echo "  OK: ${base}.c"
done

echo "[PASS] 全部 4 个 STM32F103 固件源码文件均通过 arm-none-eabi-gcc (Cortex-M3) 严格编译检查（0 warning / 0 error）。"
