# Simulator（Python 模拟硬件设备）

在真实硬件（STM32F103 + DHT11 + ESP-01S）接入前，模拟一台室内温湿度传感器节点，以每 5 秒一次的频率向平台持续上报数据。

## 模拟与可靠性策略

- **温度漂移**：在 `22.0 ~ 28.0 ℃` 之间平滑随机游走（带均值回归）。
- **湿度漂移**：在 `45.0 ~ 65.0 %` 之间平滑随机游走（带均值回归）。
- **周期小尖峰**：默认每 10 分钟（600 秒，±5% 抖动）出现一次单点温湿度小尖峰（日志带 `[SPIKE]` 标记），配合后端「连续 3 次超限」防抖规则可验证单点毛刺不会误报。
- **断线自动重连**：内置指数退避重连（`1s ~ 10s`），Broker 重启后无需重启模拟器即可恢复上报。
- **断线本地缓存与按序补发（第 2 阶段新增）**：
  - 当 MQTT Broker 不可达或发布超时失败时，未上报的数据自动写入内存 FIFO 队列并同步落盘至 `simulator/buffer_{deviceId}.jsonl`（默认上限 `10000` 条，可通过 `--buffer-file` / `--max-buffer` 调整）；
  - 网络恢复、重连成功后，严格按原采集时间顺序（FIFO）逐条补发（日志打印 `[RESEND_OK]`），全部补发完毕自动清理落盘文件；
  - 后端依靠 MySQL 唯一索引 `uk_device_recorded(device_id, recorded_at)` 幂等去重，保证断网期间 **零丢数、零重复**。
- **双链路支持**：默认走 MQTT（`device/{deviceId}/telemetry`），可通过 `--mode http` 切换至后端 HTTP 备用接口 `POST /api/telemetry`（HTTP 模式下同样支持断线缓存补发）。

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

## 如何验证断网缓存与按序补发（30 秒断网测试）

1. 确保后端服务与 Mosquitto（1883）正常运行，启动模拟器（例如采集 18 条，约 85 秒）：
   ```bash
   cd simulator
   ./start.sh --device-id DEV-001 --host 127.0.0.1 --port 1883 --interval 5 --count 18
   ```
2. 观察前 3~4 条正常打印 `status=OK` 后，模拟断网——停止 Mosquitto 服务 30 秒：
   ```bash
   sudo service mosquitto stop
   sleep 30
   sudo service mosquitto start
   ```
3. 断网期间观察模拟器日志：每 5 秒采集的数据均打印 `status=BUFFERED(queue=1..6, ...)`，同时可在 `simulator/buffer_DEV-001.jsonl` 看到落盘的原始 JSON。
4. Mosquitto 恢复后，模拟器约 1~4 秒内自动重连，紧接着按原始时间戳先后顺序打印 `[RESEND_OK] ... remaining=5 -> ... -> remaining=0`，并自动删除缓存文件。
5. 查询 MySQL `telemetry` 表核验：`SELECT COUNT(*) FROM telemetry WHERE device_id = 'DEV-001'` 应严格增加 `18` 条，且相邻记录时间间隔最大为 `5` 秒、无任何断档与重复。

## 停止方法

前台运行时按 `Ctrl + C`，模拟器会先尝试补发剩余队列，再优雅断开 MQTT 连接并打印本次统计摘要（`total / direct_ok / buffered_total / resent_ok / pending_buffer / elapsed`）。
