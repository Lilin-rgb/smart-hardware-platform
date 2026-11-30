# Simulator（Python 模拟硬件设备）

在真实硬件（STM32F103 + DHT11 + ESP-01S）接入前，模拟一台室内温湿度传感器节点，以每 5 秒一次的频率向平台持续上报数据。

## 模拟策略

- **温度漂移**：在 `22.0 ~ 28.0 ℃` 之间平滑随机游走（带均值回归）。
- **湿度漂移**：在 `45.0 ~ 65.0 %` 之间平滑随机游走（带均值回归）。
- **周期小尖峰**：默认每 10 分钟（600 秒，±5% 抖动）出现一次单点温湿度小尖峰（日志带 `[SPIKE]` 标记），便于第 2 阶段验证告警触发灵敏度。
- **断线自动重连**：内置指数退避重连（1s ~ 30s），Broker 重启后无需重启模拟器即可恢复上报。
- **双链路支持**：默认走 MQTT（`device/{deviceId}/telemetry`），可通过 `--mode http` 切换至后端 HTTP 备用接口 `POST /api/telemetry`。

## 安装与一键启动

### Linux / Ubuntu

```bash
cd simulator
chmod +x start.sh
./start.sh
```

### Windows（PowerShell / CMD）

```bat
cd simulator
start.bat
```

### 手动安装与自定义参数

```bash
cd simulator
python3 -m venv .venv
# Linux: source .venv/bin/activate
# Windows: .venv\Scripts\activate
pip install -r requirements.txt

# 默认参数（DEV-001，连 localhost:1883，每 5 秒上报一次）
python simulator.py

# 自定义设备 ID、Broker 地址、上报间隔
python simulator.py --device-id DEV-002 --host 127.0.0.1 --port 1883 --interval 5

# 切换 HTTP 备用上报模式（当 MQTT 不可用时）
python simulator.py --mode http --http-url http://localhost:8080/api/telemetry
```

## 停止方法

前台运行时按 `Ctrl + C`，模拟器会优雅断开 MQTT 连接并打印本次统计摘要（总条数、成功数、失败数、运行时长）。
