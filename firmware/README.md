# Firmware（STM32F103 + DHT11 + ESP-01S 嵌入式固件与上云指南）

> **⚠️ 安全红线（动手接线前必读）**
> 1. **ESP-01S 绝对只能接 3.3V，严禁接 5V！** 接 5V 会瞬间烧毁 ESP8266 芯片；且 ESP-01S 发射 WiFi 时瞬时电流可达 200~300mA，**不要直接从 USB-TTL 模块的 3.3V 引脚取电**，请使用独立 3.3V 稳压电源（如 AMS1117-3.3 / 外部 3.3V 电源模块）并与 STM32 **共地（GND 相连）**。
> 2. **串口必须交叉接线：`TXD → RXD`、`RXD → TXD`，且两边 GND 必须共地**（接反收不到任何数据，不共地会出现乱码）。
> 3. **ESP-01S 到货后务必先单独做 AT 单测**：用 USB-TTL（拨到 3.3V 电平）直接连 ESP-01S，串口助手（115200 波特率、勾选「发送新行 `\r\n`」）发送 `AT`，确认返回 `OK` 后，再接入 STM32 联调。
> 4. **ESP-01S 仅支持 2.4GHz WiFi**，不支持 5GHz 路由器热点（如果使用手机热点，请确认开启 2.4GHz 频段）。
> 5. **验证边界声明**：本机开发机已通过 `arm-none-eabi-gcc`（Cortex-M3，`-Wall -Wextra -Werror`）对本目录全部 C 源码完成 `APP_UPLOAD_MODE=0/1` 双模式交叉编译检查（0 warning / 0 error），**尚未在真实 STM32F103 / DHT11 / ESP-01S 硬件上烧录实测**；接线、烧录与真机联调需由开发者按下方步骤手动完成。

---

## 1. 目录结构

```text
firmware/
├── README.md                              # 本说明文档（安全红线、接线、烧录、AT 流程、串口直连、FAQ）
├── stm32f103_dht11/
│   ├── Core/
│   │   ├── Inc/
│   │   │   ├── app_config.h               # 设备 ID、采集周期(5000ms)、上云模式、WiFi/MQTT 占位配置
│   │   │   ├── app_main.h                 # 应用初始化与主循环调度入口
│   │   │   ├── dht11.h                    # DHT11 单总线温湿度驱动接口
│   │   │   ├── mqtt_packet.h              # MQTT 3.1.1 轻量组包接口（CONNECT / PUBLISH / PINGREQ）
│   │   │   └── esp01s_mqtt.h              # ESP-01S AT 指令联网与 MQTT 发布接口
│   │   └── Src/
│   │       ├── app_main.c                 # 每 5 秒定时采集、格式化标准 JSON、按模式串口输出或 ESP-01S 发布
│   │       ├── dht11.c                    # 基于 Cortex-M3 DWT->CYCCNT 微秒延时的 DHT11 40bit 采集与校验
│   │       ├── mqtt_packet.c              # MQTT 3.1.1 二进制报文编码（不依赖重型第三方库）
│   │       └── esp01s_mqtt.c              # AT 握手、连 WiFi、建 TCP、AT+CIPSEND 发送 MQTT 帧与断线重连
│   └── compile_check/
│       ├── stm32f1xx_hal.h                # 仅用于 Linux 本机交叉编译检查的最小 HAL 桩头文件
│       └── check_compile.sh               # arm-none-eabi-gcc 严格交叉编译检查脚本
└── tools/
    ├── requirements.txt                   # 串口直连桥接脚本依赖（pyserial、paho-mqtt）
    └── serial_bridge.py                   # 过渡方案：笔记本读 STM32 USART1 JSON 转发进后端 HTTP/MQTT
```

上报 JSON Payload 格式与 `simulator/simulator.py`、Spring Boot 后端完全一致：

```json
{"deviceId":"STM32-001","temperature":25.30,"humidity":58.20,"timestamp":1796044805000}
```

---

## 2. Windows 工具链准备

> **这一步需要你做什么**：在 Windows 台式机或笔记本上提前装好以下免费工具（无需 Mac、无需付费），并确认电脑设备管理器中能识别 ST-Link 和 USB-TTL 串口驱动。

1. **STM32CubeMX**（ST 官方免费，生成 STM32F103C8T6 的 HAL 基础工程与时钟/外设初始化代码）。
2. **IDE 二选一**：
   - **STM32CubeIDE**（ST 官方免费，内置 `arm-none-eabi-gcc` 与 ST-Link 烧录调试，推荐）；或
   - **Keil MDK-ARM（uVision5）** + STM32F1xx DFP 设备支持包。
3. **烧录器与驱动**：ST-Link V2（安装 ST-Link 驱动，可用 STM32CubeProgrammer 单独擦除/烧录）。
4. **串口调试工具**：CH340 / CP2102 USB-TTL 驱动 + 串口助手（如 SSCOM、XCOM 或 MobaXterm，波特率设为 `115200 8N1`）。
5. **Python 3.10+**（仅使用「路线 A：串口直连路」时需要，用于运行 `firmware/tools/serial_bridge.py`）。

---

## 3. 硬件接线图（文字说明）

> **这一步需要你做什么**：**断电状态下**按下方对照表接好杜邦线，接完用肉眼逐根复核电源正负极（特别是 ESP-01S 的 3.3V）后再上电。

### 3.1 STM32F103C8T6 ↔ DHT11 温湿度传感器

| DHT11 引脚 | STM32F103 引脚 | 说明 |
| --- | --- | --- |
| `VCC` | `3.3V` | 建议接 3.3V（兼容 STM32 逻辑电平） |
| `DATA`（OUT） | `PA1` | 对应 `app_config.h` 中的 `DHT11_GPIO_PORT / DHT11_GPIO_PIN`；若为裸芯片需在 DATA 与 VCC 间外接 `4.7kΩ~10kΩ` 上拉电阻（3 脚模块通常已板载） |
| `GND` | `GND` | 共地 |

### 3.2 STM32F103C8T6 ↔ USB-TTL（调试日志 & 串口直连上云）

| STM32F103 引脚 | USB-TTL 引脚 | 说明 |
| --- | --- | --- |
| `PA9`（USART1_TX） | `RXD` | **交叉接线** |
| `PA10`（USART1_RX） | `TXD` | **交叉接线** |
| `GND` | `GND` | **必须共地** |

> USB-TTL 仅用于通信时，不需要把 USB-TTL 的 5V/3.3V 接到已经由 ST-Link 供电的 STM32 电源脚上，避免双电源冲突。

### 3.3 STM32F103C8T6 ↔ ESP-01S（仅「路线 B：WiFi + MQTT」时连接）

| ESP-01S 引脚 | 连接目标 | 说明 |
| --- | --- | --- |
| `3V3`（VCC） | **独立 3.3V 稳压电源正极** | **严禁接 5V！** 电流裕量 ≥ 500mA |
| `GND` | **电源负极 + STM32 `GND`** | **三方共地** |
| `EN` / `CH_PD` | `3.3V`（可串 10kΩ 上拉） | 芯片使能脚，悬空无法启动 |
| `RXD` | STM32 `PA2`（USART2_TX） | **交叉接线**（STM32 发 → ESP 收） |
| `TXD` | STM32 `PA3`（USART2_RX） | **交叉接线**（ESP 发 → STM32 收） |
| `GPIO0` / `GPIO2` / `RST` | 悬空或上拉至 3.3V | 正常工作模式（不要接地，否则进入烧录模式） |

---

## 4. STM32CubeMX 工程建立与代码集成、烧录步骤

> **这一步需要你做什么**：在电脑上用 STM32CubeMX 生成基础工程，把本仓库的 C 源码加入工程，按自己的上云模式修改 `app_config.h`，然后编译并用 ST-Link 烧录到 STM32F103C8T6。

### 步骤 4.1：CubeMX 外设配置

1. 新建工程，选择芯片 `STM32F103C8Tx`。
2. **SYS**：`Debug` 选择 `Serial Wire`（必须勾选，否则烧录一次后 ST-Link 会锁死无法二次烧录）。
3. **RCC**：`High Speed Clock (HSE)` 选择 `Crystal/Ceramic Resonator`，在 `Clock Configuration` 中将 `HCLK` 设为 `72 MHz`（`dht11.c` 使用 `SystemCoreClock` 与 Cortex-M3 `DWT->CYCCNT` 实现精确微秒延时）。
4. **GPIO**：将 `PA1` 设为 `GPIO_Output`（初始电平 High，代码运行时会在推挽输出/上拉输入之间自动切换）。
5. **USART1**（调试输出 / 串口直连）：`Asynchronous`，波特率 `115200`，`8 Bits`，`None`，`1 Stop Bit`。
6. **USART2**（连接 ESP-01S）：`Asynchronous`，波特率 `115200`，`8 Bits`，`None`，`1 Stop Bit`。
7. 在 `Project Manager` 中选择你的 IDE（`STM32CubeIDE` 或 `MDK-ARM V5`），生成工程代码。

### 步骤 4.2：复制业务源码并接入 `main.c`

1. 将本目录下 `stm32f103_dht11/Core/Inc/*.h` 复制到 CubeMX 工程的 `Core/Inc/`。
2. 将本目录下 `stm32f103_dht11/Core/Src/*.c` 复制到 CubeMX 工程的 `Core/Src/`，并在 IDE 工程树中确认这 4 个 `.c` 文件均已加入编译列表。
3. 打开 `Core/Inc/app_config.h` 按需修改配置（**切勿把真实 WiFi 密码提交到 Git**）：
   - `APP_DEVICE_ID`：默认 `"STM32-001"`（建议先在平台前端「设备管理」中新增该设备，或在首次上报时由后端自动登记）；
   - `APP_UPLOAD_MODE`：先用串口直连设为 `APP_UPLOAD_MODE_SERIAL (0)`，切换 ESP-01S 时改为 `APP_UPLOAD_MODE_ESP01S (1)`；
   - 若为 ESP-01S 模式，填写 `APP_WIFI_SSID`、`APP_WIFI_PASSWORD`、`APP_MQTT_BROKER_HOST`（电脑局域网 IP，如 `192.168.1.100`，**不要填 `127.0.0.1` 或 `localhost`**）。
4. 在 CubeMX 生成的 `Core/Src/main.c` 的用户代码区加入调用：

```c
/* USER CODE BEGIN Includes */
#include "app_main.h"
/* USER CODE END Includes */

  /* USER CODE BEGIN 2 */
  App_Init(&huart1, &huart2);
  /* USER CODE END 2 */

  /* Infinite loop */
  /* USER CODE BEGIN WHILE */
  while (1)
  {
    App_LoopTick();
    /* USER CODE END WHILE */
  }
```

### 步骤 4.3：编译与 ST-Link 烧录

1. **接好 ST-Link**：将 ST-Link 的 `SWDIO`、`SWCLK`、`GND`、`3.3V` 分别连到 STM32F103C8T6 最小系统板对应调试引脚，插入电脑 USB。
2. 在 STM32CubeIDE 点击 `Build`（锤子图标）编译，确认 0 error 后点击 `Run` 烧录；或在 Keil MDK-ARM 中点击 `Rebuild (F7)` 后点击 `Download (F8)` 烧录。
3. 按一下 STM32 板上的 `RESET` 键，打开串口助手连接 USB-TTL 串口（115200），应看到：
   ```text
   [BOOT] Smart Hardware STM32F103 + DHT11 starting...
   [MODE] Serial direct upload mode enabled (USART1 JSON lines).
   {"deviceId":"STM32-001","temperature":24.60,"humidity":55.00,"timestamp":1796044805000}
   ```
   每 5 秒打印一行标准 JSON，说明 STM32 + DHT11 采集链路已经跑通。

---

## 5. 上云路线 A：串口直连路（ESP-01S 未到货时先用）

> **这一步需要你做什么**：确认后端（`localhost:8080`）、MySQL、Redis、Mosquitto 都在本机运行；**先关闭串口助手**（防止串口被占用）；再在电脑终端运行 `serial_bridge.py` 将 STM32 的串口数据透传进后端。

### 数据链路

`STM32F103 (DHT11) --USART1(115200)--> USB-TTL 串口 --serial_bridge.py--> Spring Boot 后端 (HTTP / MQTT) -> MySQL + Redis + 告警引擎 -> Vue 看板`

### 启动命令（Windows PowerShell / CMD）

```powershell
cd firmware\tools
python -m venv .venv
.\.venv\Scripts\activate
pip install -r requirements.txt

# 方式 1（默认）：透传到后端 HTTP 接口 POST /api/telemetry（将 COM3 替换为设备管理器中的实际串口号）
python serial_bridge.py --port COM3 --baud 115200 --mode http --http-url http://localhost:8080/api/telemetry

# 方式 2：透传到本机 MQTT Broker（device/STM32-001/telemetry）
python serial_bridge.py --port COM3 --baud 115200 --mode mqtt --mqtt-host 127.0.0.1 --mqtt-port 1883
```

`serial_bridge.py` 会自动过滤 `[BOOT]` / `[DHT11]` 等调试行，仅转发合法 JSON 行，并用电脑实时 13 位毫秒时间戳补齐 `timestamp`；后端的校验、唯一索引去重、Redis 缓存写穿与阈值告警判定全部原样复用。

---

## 6. 上云路线 B：ESP-01S WiFi + MQTT 路

### 步骤 6.1：ESP-01S 到货独立 AT 单测（必做）

> **这一步需要你做什么**：先不要接 STM32。把 ESP-01S 接到 **独立 3.3V 电源** 和 **USB-TTL（3.3V 电平，TX/RX 交叉、GND 共地）**，打开串口助手（`115200`，勾选发送新行 `\r\n`），按顺序手工发送以下 AT 指令验证模块与网络：

| 序号 | 发送指令（以 `\r\n` 结尾） | 期望返回 | 作用说明 |
| --- | --- | --- | --- |
| 1 | `AT` | `OK` | 验证供电与串口接线正常（不到这一步不要往下走） |
| 2 | `AT+RST` | `OK` ... `ready` | 复位模块 |
| 3 | `ATE0` | `OK` | 关闭回显，方便后续解析 |
| 4 | `AT+CWMODE=1` | `OK` | 设为 Station（WiFi 客户端）模式 |
| 5 | `AT+CWJAP="<你的2.4G_SSID>","<WiFi密码>"` | `WIFI CONNECTED` / `WIFI GOT IP` / `OK` | 连接 2.4GHz 局域网 WiFi（最长约 10~15 秒） |
| 6 | `AT+CIFSR` | 打印局域网 IP（如 `192.168.1.xxx`） | 确认已拿到与后端服务器同网段的 IP |
| 7 | `AT+CIPSTART="TCP","<后端电脑局域网IP>",1883` | `CONNECT` / `OK` | 与 Mosquitto / EMQX 1883 端口建立 TCP 连接 |
| 8 | `AT+CIPSEND=<字节数>` | `>` | 进入指定长度数据发送模式（固件会自动在此后发送 MQTT 二进制帧并等待 `SEND OK`） |

> **防火墙提醒**：如果后端跑在 Windows 台式机上，请确认 Windows 防火墙已放行 TCP `1883` 入站端口（Mosquitto 需在配置中允许外部连接：`listener 1883 0.0.0.0` + `allow_anonymous true`；Docker 版 EMQX 默认已映射 `0.0.0.0:1883`）。

### 步骤 6.2：切换 STM32 固件为 ESP-01S 自动上云

> **这一步需要你做什么**：断电后按第 3.3 节把 ESP-01S 接到 STM32 的 `USART2 (PA2/PA3)`，修改 `app_config.h` 重新编译烧录，通过 `USART1` 串口助手观察联网与发布日志。

1. 在 `Core/Inc/app_config.h` 中将 `APP_UPLOAD_MODE` 改为 `APP_UPLOAD_MODE_ESP01S`，并填入真实的 `APP_WIFI_SSID`、`APP_WIFI_PASSWORD`、`APP_MQTT_BROKER_HOST`。
2. 重新编译并烧录到 STM32F103。
3. 上电复位后，固件在 `App_Init()` 中自动执行 `AT` → `AT+RST` → `ATE0` → `AT+CWMODE=1` → `AT+CWJAP` → `AT+CIPSTART` → MQTT 3.1.1 `CONNECT`，随后在 `App_LoopTick()` 中每 5 秒通过 `AT+CIPSEND` 向主题 `device/STM32-001/telemetry` 发布与模拟器完全一致的 JSON Payload，每 30 秒发送 `PINGREQ` 保活，发布失败时自动重连。
4. 打开 Vue 看板（`http://localhost:5173`），切换到设备 `STM32-001`，即可看到真实传感器实时温湿度、历史曲线与阈值告警。

---

## 7. 本机交叉编译检查方法（Linux 开发机）

本仓库在 `stm32f103_dht11/compile_check/` 中提供了不依赖完整 CubeMX 工程的最小 HAL 桩头文件和编译检查脚本，可在安装 `gcc-arm-none-eabi` 后执行严格编译检查（`-mcpu=cortex-m3 -mthumb -std=c11 -O2 -Wall -Wextra -Werror`）：

```bash
bash firmware/stm32f103_dht11/compile_check/check_compile.sh
```

脚本会分别验证 `APP_UPLOAD_MODE=0`（串口直连）和 `APP_UPLOAD_MODE=1`（ESP-01S WiFi+MQTT）两种条件编译分支下的全部 4 个 C 源文件。

> **再次声明**：该检查仅验证 Cortex-M3 交叉编译语法、类型与接口一致性，**不等同于真机烧录验证**。真机运行结果需在硬件到齐烧录后实测补充。

---

## 8. 常见问题排查（FAQ）

| 现象 | 常见原因 | 排查与解决办法 |
| --- | --- | --- |
| 串口打印 `[DHT11] read failed, code=-1` | 未收到传感器响应（接线松动、接错引脚或缺少上拉电阻） | 检查 `PA1` 接线、`VCC`/`GND` 供电；裸芯片 DATA 脚加接 4.7kΩ~10kΩ 上拉电阻至 3.3V |
| 串口打印 `[DHT11] read failed, code=-3` | 40bit 校验和错误 | 检查 CubeMX 系统时钟是否确实配置为 72MHz（`SystemCoreClock == 72000000`），避免杜邦线过长干扰 |
| 发送 `AT` 无任何回复或全是乱码 | 串口未交叉、未共地、波特率不对或 ESP-01S `EN/CH_PD` 未拉高 | 核对 `TX→RX` / `RX→TX` 与共地；将 `EN/CH_PD` 接 3.3V；部分出厂 ESP-01S 默认波特率可能是 `9600` 或 `74880`（上电启动日志），可在串口助手切换排查 |
| `AT+CWJAP` 阶段 ESP-01S 反复重启（打印 `rst cause`） | **3.3V 电源电流不足**（最常见坑） | 更换独立 3.3V 电源（≥500mA）并在 3.3V 与 GND 间并联一颗 100uF~470uF 电解电容滤波 |
| `AT+CWJAP` 返回 `FAIL` | 连接了 5GHz WiFi 或密码填错 | 确认路由器/手机热点为 **2.4GHz**，SSID 不含中文或特殊引号 |
| `AT+CIPSTART` 失败 | Broker IP 填成 `localhost`、不在同一局域网或防火墙拦截 1883 | 填后端电脑真实局域网 IP（`ipconfig` 查看），放行 TCP `1883` 防火墙端口 |
| Keil 编译时 `printf` 打印浮点数为空白 | Keil 默认未启用浮点格式化 | 本固件 `app_main.c` 已采用整数拆分（`temp_x100 / hum_x100`）与时间戳高低段拆分，**无需勾选 float printf 也能正常输出** |
