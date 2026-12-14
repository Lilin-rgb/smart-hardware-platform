# 第 2 阶段实测验证报告（告警 + Redis 缓存 + 设备管理 + 断网补发 + 固件编译检查）

> 验证时间：2026-11-30 21:45 – 22:05（东八区）  
> 验证环境：Ubuntu 24.04（OpenJDK 17.0.21.1、Apache Maven 3.8.7、MySQL 8.0.46、Redis 7.0.15、Mosquitto 2.0.18、`arm-none-eabi-gcc` 13.2.1、Node 24 / Vite 6.4.6、Python 3.12）  
> 说明：本文所有日志、SQL 行数、Redis 返回与 HTTP 接口响应均来自本机真实运行采集，无任何编造数字；**未执行/未覆盖的项目均在第 9 节如实列出**。数据库密码仅从 `.env` 读取，未写入本文或任何代码文件。

---

## 1. 验收结论总览

| 验收项 | 任务书要求 | 实测结果 | 结论 |
| --- | --- | --- | --- |
| 第 0 节环境重建与链路复核 | 装回 JDK 17/Maven/MySQL/Redis/Mosquitto，建 `smart_hardware` 库与表，跑模拟器复核入库 | 3 个基础服务已启动，`device/telemetry/alert` 表重建成功；基线跑模拟器 `25` 条（`121.0s`），MySQL `DEV-001` 入库 `25` 条，Redis 同步写入 `device:DEV-001:latest` | 通过 |
| 后端离线构建与单元测试 | `mvn -o -B test package` 全过（23 个测试） | 5 个测试类共 `23` 个单测全部通过（`Failures: 0, Errors: 0, Skipped: 0`），离线打包耗时 `16.300 s` | 通过 |
| 前端类型检查与生产构建 | `npm run build` 通过；看板与 `/api` 代理可用 | `vue-tsc --noEmit && vite build` 零错误完成（`19.56s`，2241 modules）；Vite `:5173` 页面与 `/api/alerts/stats`、`/api/devices`、`/api/system/status` 代理均返回 `HTTP 200` | 通过 |
| 阈值告警引擎 | 临时调低阈值触发告警入库；防抖 3 次、冷却 10 分钟；支持确认与解决流转 | 以 `ALERT_TEMP_MAX=22` 启动后，MQTT 6 条样本在 `#3` 触发 `warning` 告警 `id=1`（`#4~#6` 被 10 分钟冷却拦截）；停 Redis 期间 HTTP 连发 3 条高湿样本在 `#3` 触发 `critical` 告警 `id=2`；`ack/resolve` 流转 `TRIGGERED -> ACKED -> RESOLVED` 落库 | 通过 |
| Redis 缓存与降级回填 | 正常读缓存（TTL 60s）；停 Redis 后写入/查询/告警照常；恢复后自动回填 | 正常期 `device:DEV-001:latest` 命中且有 TTL；停 Redis 后 `POST /api/telemetry` 与 `GET /api/devices/latest` 均返回 `HTTP 200` 并记 `WARN` 降级日志，告警照常写库；重启 Redis 初始 `EXISTS=0`，调用一次 `/api/devices/latest` 后自动回填 `EXISTS=1, TTL=60` | 通过 |
| 设备管理与删除保护 | 增删改查接口可用；重复 ID / 空名称拒绝；有遥测数据拒绝删除 | 新增 `DEV-TEST-02` 成功、重复创建拒（`code=40901`）、空名拒（`code=40022`）、编辑成功；删除已有 6 条数据的 `DEV-001` 被拒（`code=40902`）；删除无数据的 `DEV-TEST-02` 成功 | 通过 |
| 模拟器断网 30 秒补发 | 断网 30 秒不丢数、不重复、按序补发 | 初测暴露后端 10s 重连周期与补发竞态（已修复为 1s 快连）；复测停 Mosquitto `31s` 期间 `buffer_DEV-001.jsonl` 正常落盘，恢复后按序补发 `8` 条并清理文件，MySQL 增量严格 `18/18`（`36 -> 54`），最大间隔 `5s`、`>7s` 断档 `0` | 通过 |
| STM32F103 固件编译检查 | 能装 `gcc-arm-none-eabi` 则做交叉编译检查，不编造真机烧录结果 | 修复 `dht11.c` 缺 `<stddef.h>` 与 `app_config.h` 宏保护后，4 个 C 源文件在 `APP_UPLOAD_MODE=0` 和 `1` 双模式下均通过 `arm-none-eabi-gcc`（`-Wall -Wextra -Werror`）检查（0 warning / 0 error）；`serial_bridge.py` 语法检查通过。**未真机烧录** | 通过（仅编译检查） |

---

## 2. 环境重建与基线链路验证（第 0 节）

### 2.1 数据库与基础服务状态

执行建表脚本 `backend/src/main/resources/db/schema.sql` 后核验：

```text
+--------------------------+
| Tables_in_smart_hardware |
+--------------------------+
| alert                    |
| device                   |
| telemetry                |
+--------------------------+
+-----------+---------------------------+--------------------------+
| device_id | name                      | location                 |
+-----------+---------------------------+--------------------------+
| DEV-001   | 实验室 DHT11 节点 01      | 工位桌面（模拟）         |
+-----------+---------------------------+--------------------------+
```

- Redis `PING` 返回 `PONG`（监听 `127.0.0.1:6379`）；
- Mosquitto 2.0.18 监听 `127.0.0.1:1883`；
- MySQL 8.0.46 监听 `127.0.0.1:3306`。

### 2.2 后端启动日志与基线 2 分钟模拟器链路

后端关键启动日志：

```text
2026-11-30T21:54:59.188+08:00  INFO 10052 --- [smart-hardware-backend] [-backend-a71a53] c.h.platform.mqtt.MqttSubscriberService  : [MQTT] 首次连接成功: broker=tcp://localhost:1883
2026-11-30T21:54:59.193+08:00  INFO 10052 --- [smart-hardware-backend] [-backend-a71a53] c.h.platform.mqtt.MqttSubscriberService  : [MQTT] 订阅主题成功: topic=device/+/telemetry, qos=1
2026-11-30T21:55:00.072+08:00  INFO 10052 --- [smart-hardware-backend] [           main] c.h.platform.SmartHardwareApplication    : Started SmartHardwareApplication in 8.127 seconds (process running for 9.621)
2026-11-30T21:55:00.838+08:00  INFO 10052 --- [smart-hardware-backend] [   scheduling-1] com.zaxxer.hikari.HikariDataSource       : HikariPool-1 - Start completed.
2026-11-30T21:55:01.535+08:00  INFO 10052 --- [smart-hardware-backend] [           main] c.h.p.config.RedisConnectivityChecker    : [Redis] 启动连通性检查成功（PING -> PONG），热点最新值缓存已启用（TTL 60s，故障自动降级 MySQL）
```

基线模拟器命令：`./start.sh --device-id DEV-001 --host 127.0.0.1 --port 1883 --interval 5 --count 25`

```text
[2026-11-30 21:55:11] [MQTT] #1 device=DEV-001 temp=24.81°C hum=54.52% ts=1796046911686 status=OK
...
[2026-11-30 21:57:11] [MQTT] #25 device=DEV-001 temp=26.01°C hum=56.08% ts=1796047031690 status=OK
[2026-11-30 21:57:12] [STOP] 模拟设备已停止 total=25 direct_ok=25 buffered_total=0 resent_ok=0 pending_buffer=0 elapsed=121.0s
```

基线 SQL 核验：

```text
+-----------+-----------+-------------------------+-------------------------+
| device_id | row_count | first_ts                | last_ts                 |
+-----------+-----------+-------------------------+-------------------------+
| DEV-001   |        25 | 2026-11-30 21:55:11.686 | 2026-11-30 21:57:11.690 |
+-----------+-----------+-------------------------+-------------------------+
```

---

## 3. 后端单元测试与离线打包结果

执行命令：`cd backend && mvn -o -B test package`（完全离线模式，使用本地仓库）

```text
[INFO] Running com.hardware.platform.service.TelemetryServiceTest
[INFO] Tests run: 4, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 2.806 s -- in com.hardware.platform.service.TelemetryServiceTest
[INFO] Running com.hardware.platform.service.LatestTelemetryCacheTest
[INFO] Tests run: 4, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 1.619 s -- in com.hardware.platform.service.LatestTelemetryCacheTest
[INFO] Running com.hardware.platform.service.TelemetryValidatorTest
[INFO] Tests run: 4, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 0.007 s -- in com.hardware.platform.service.TelemetryValidatorTest
[INFO] Running com.hardware.platform.service.DeviceServiceTest
[INFO] Tests run: 6, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 0.291 s -- in com.hardware.platform.service.DeviceServiceTest
[INFO] Running com.hardware.platform.service.AlertServiceTest
[INFO] Tests run: 5, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 0.292 s -- in com.hardware.platform.service.AlertServiceTest
[INFO] Tests run: 23, Failures: 0, Errors: 0, Skipped: 0
[INFO] BUILD SUCCESS
[INFO] Total time:  16.300 s
```

---

## 4. Redis 缓存、宕机降级与恢复回填验证

### 4.1 正常期缓存命中

```text
$ redis-cli GET device:DEV-001:latest
"{\"deviceId\":\"DEV-001\",\"temperature\":26.01,\"humidity\":56.08,\"recordedAt\":\"2026-11-30 21:57:11\",\"prevTemperature\":25.92,\"prevHumidity\":55.79}"
$ redis-cli TTL device:DEV-001:latest
39
```

### 4.2 停止 Redis 后写入与查询降级

停止 Redis（`redis-cli SHUTDOWN NOSAVE`）后实测：

1. 状态接口准确反映 Redis 离线：
   ```json
   {"code":0,"msg":"ok","data":{"mqttConnected":true,"mqttBroker":"tcp://localhost:1883","mqttTopic":"device/+/telemetry","redisConnected":false,"serverTime":"2026-11-30 21:57:35"}}
   ```
2. 停 Redis 期间通过 `POST /api/telemetry` 上报新数据（`27.77℃ / 58.88%`），正常返回 `HTTP 200` 并落库 MySQL（`id=26`）：
   ```json
   {"code":0,"msg":"ok","data":{"status":"ACCEPTED","duplicate":false,"id":26,"deviceId":"DEV-001","recordedAt":"2026-11-30 21:57:35"}}
   ```
3. 停 Redis 期间查询 `GET /api/devices/latest`，自动回落 MySQL 返回 `HTTP 200` 及最新值 `27.77℃ / 58.88%`：
   ```json
   {"code":0,"msg":"ok","data":[{"deviceId":"DEV-001","name":"实验室 DHT11 节点 01","location":"工位桌面（模拟）","status":"online","lastSeen":"2026-11-30 21:57:35","temperature":27.77,"humidity":58.88,"recordedAt":"2026-11-30 21:57:35","prevTemperature":26.01,"prevHumidity":56.08}]}
   ```
4. 后端仅打印 `WARN` 降级日志，无 `ERROR`：
   ```text
   2026-11-30T21:57:37.295+08:00  WARN 10052 --- [smart-hardware-backend] [nio-8080-exec-9] c.h.p.service.LatestTelemetryCache       : [Redis 缓存降级] 写穿更新失败，已忽略并保持 MySQL 主链路正常: key=device:DEV-001:latest, err=Redis command timed out
   2026-11-30T21:57:38.836+08:00  WARN 10052 --- [smart-hardware-backend] [nio-8080-exec-1] c.h.p.service.LatestTelemetryCache       : [Redis 缓存降级] 读取最新值失败，自动回落查询 MySQL: key=device:DEV-001:latest, err=Redis command timed out
   2026-11-30T21:57:40.340+08:00  WARN 10052 --- [smart-hardware-backend] [nio-8080-exec-1] c.h.p.service.LatestTelemetryCache       : [Redis 缓存降级] 写入最新值失败，已忽略并保持 MySQL 主链路正常: key=device:DEV-001:latest, err=Redis command timed out
   ```

### 4.3 重启 Redis 后自动回填

```text
PING=PONG
EXISTS_BEFORE_QUERY=0
# 调用一次 GET /api/devices/latest 后：
EXISTS_AFTER_QUERY=1
BACKFILLED_VALUE={"deviceId":"DEV-001","temperature":27.77,"humidity":58.88,"recordedAt":"2026-11-30 21:57:35","prevTemperature":26.01,"prevHumidity":56.08}
BACKFILLED_TTL=60
```

---

## 5. 设备增删改查与删除保护验证

实测 `curl` 序列及返回：

| 操作 | 请求 | HTTP 状态 | 接口返回 |
| --- | --- | --- | --- |
| 新增设备 | `POST /api/devices` (`DEV-TEST-02`) | `200` | `{"code":0,"msg":"ok","data":{"deviceId":"DEV-TEST-02","name":"实验室二号节点","location":"实验台 B 区","status":"offline","lastSeen":null}}` |
| 重复 ID 拦截 | `POST /api/devices` (`DEV-TEST-02`) | `400` | `{"code":40901,"msg":"设备编号已存在，不能重复创建: DEV-TEST-02","data":null}` |
| 空名称校验 | `POST /api/devices` (`name=""`) | `400` | `{"code":40022,"msg":"设备名称 name 不能为空","data":null}` |
| 编辑设备 | `PUT /api/devices/DEV-TEST-02` | `200` | `{"code":0,"msg":"ok","data":{"deviceId":"DEV-TEST-02","name":"实验室二号节点（已校准）","location":"恒温箱 2 层","status":"offline","lastSeen":null}}` |
| 删除有数据设备 | `DELETE /api/devices/DEV-001` | `400` | `{"code":40902,"msg":"无法删除设备 DEV-001：该设备已有 6 条遥测历史数据，受数据完整性保护不允许删除","data":null}` |
| 删除无数据设备 | `DELETE /api/devices/DEV-TEST-02` | `200` | `{"code":0,"msg":"ok","data":{"deletedDeviceId":"DEV-TEST-02"}}` |

---

## 6. 模拟器断网 30 秒落盘与按序补发验证

### 6.1 实测中发现并修复的真实竞态问题

首次以「停 Mosquitto 30 秒再重启」复测时（`21:58:04 ~ 21:59:30`），模拟器于 `21:58:57` 重连并于 `21:58:59` 补发 8 条消息，而后端 `MqttSubscriberService` 原先定时重连周期为 `10000ms`，晚 1 秒于 `21:59:00.394` 才重新订阅，导致该 8 条补发在 Broker 端无人消费（当次增量仅 `10/18`）。  
修复方案：将 `MqttSubscriberService.ensureConnected()` 调整为 `@Scheduled(fixedDelay = 1000, initialDelay = 2000)` 并设置 Paho `options.setMaxReconnectDelay(2000)`，重新执行 `mvn -o -B test package`（23/23 全过）后复测。

### 6.2 修复后 30 秒断网复测证据

- 测试前 MySQL `DEV-001` 行数：`36`（`max_id=36`）。
- 启动模拟器：`./start.sh --device-id DEV-001 --host 127.0.0.1 --port 1883 --interval 5 --count 18`。
- `22:01:39` 停止 Mosquitto，`22:02:07` 断网期间查看落盘文件 `simulator/buffer_DEV-001.jsonl`（556 字节，实时写入原始 JSONL）：
  ```json
  {"deviceId": "DEV-001", "temperature": 24.5, "humidity": 54.22, "timestamp": 1796047301654}
  {"deviceId": "DEV-001", "temperature": 24.61, "humidity": 53.99, "timestamp": 1796047306654}
  {"deviceId": "DEV-001", "temperature": 24.49, "humidity": 53.68, "timestamp": 1796047311654}
  {"deviceId": "DEV-001", "temperature": 24.69, "humidity": 53.27, "timestamp": 1796047316655}
  {"deviceId": "DEV-001", "temperature": 24.73, "humidity": 53.78, "timestamp": 1796047321655}
  {"deviceId": "DEV-001", "temperature": 24.6, "humidity": 54.39, "timestamp": 1796047326655}
  ```
- `22:02:10` 重启 Mosquitto（实际断网 `31` 秒），模拟器 `22:02:14` 自动重连并在 `22:02:16` 按时间先后顺序补发全部 8 条：
  ```text
  [2026-11-30 22:02:14] [MQTT] 已连接 Broker 127.0.0.1:1883
  [2026-11-30 22:02:16] [MQTT] [RESEND_OK] device=DEV-001 temp=24.50°C hum=54.22% ts=1796047301654 remaining=7
  ...
  [2026-11-30 22:02:16] [MQTT] [RESEND_OK] device=DEV-001 temp=24.65°C hum=54.48% ts=1796047336655 remaining=0
  [2026-11-30 22:02:16] [MQTT] #12 device=DEV-001 temp=24.65°C hum=54.48% ts=1796047336655 status=FLUSHED_ALL(补发 8 条)
  [2026-11-30 22:02:47] [STOP] 模拟设备已停止 total=18 direct_ok=10 buffered_total=8 resent_ok=8 pending_buffer=0 elapsed=86.0s
  ```
- 恢复后 `simulator/buffer_DEV-001.jsonl` 已被自动删除。
- MySQL 核验（`BEFORE_COUNT=36, AFTER_COUNT=54, DELTA=18`）：
  ```text
  +----------+-------------------------+-------------------------+
  | new_rows | first_ts                | last_ts                 |
  +----------+-------------------------+-------------------------+
  |       18 | 2026-11-30 22:01:21.653 | 2026-11-30 22:02:46.656 |
  +----------+-------------------------+-------------------------+
  +-----------------+--------------+
  | max_gap_seconds | gaps_over_7s |
  +-----------------+--------------+
  |               5 |            0 |
  +-----------------+--------------+
  ```
  结论：**31 秒断网期间 18 条全量按序入库、零丢包、零重复、最大时间间隔 5 秒**。

---

## 7. 阈值告警引擎（降阈值触发 + 停 Redis 告警 + 确认/解决流转）

临时以 `ALERT_TEMP_MAX=22` 启动后端（保持默认连续 3 次防抖、10 分钟冷却、温度/湿度 `criticalDelta=5`）：

1. **MQTT 链路连续超限与防抖/冷却**：模拟器上报 6 条温度约 `25℃`（超过 `22℃` 阈值 `3℃ ≤ 5℃`，属 `warning`），日志记录：
   ```text
   2026-11-30T22:03:25.066+08:00  INFO 11131 --- [smart-hardware-backend] [-backend-a08677] c.h.platform.service.AlertService        : [告警防抖] 检测到超限（第 1/3 次，暂不告警）: deviceId=DEV-001, metric=temperature, value=25.01℃, range=[0, 22]
   2026-11-30T22:03:29.113+08:00  INFO 11131 --- [smart-hardware-backend] [-backend-a08677] c.h.platform.service.AlertService        : [告警防抖] 检测到超限（第 2/3 次，暂不告警）: deviceId=DEV-001, metric=temperature, value=25.19℃, range=[0, 22]
   2026-11-30T22:03:34.140+08:00  WARN 11131 --- [smart-hardware-backend] [-backend-a08677] c.h.platform.service.AlertService        : [告警触发] id=1, deviceId=DEV-001, metric=temperature, level=warning, value=25.01℃, threshold=22.00℃, msg=温度连续 3 次超上限：当前 25.01℃（阈值 22.00℃，偏差 3.01℃）
   2026-11-30T22:03:39.117+08:00  INFO 11131 --- [smart-hardware-backend] [-backend-a08677] c.h.platform.service.AlertService        : [告警防抖] 检测到超限（第 1/3 次，暂不告警）: deviceId=DEV-001, metric=temperature, value=25.14℃, range=[0, 22]
   2026-11-30T22:03:44.114+08:00  INFO 11131 --- [smart-hardware-backend] [-backend-a08677] c.h.platform.service.AlertService        : [告警防抖] 检测到超限（第 2/3 次，暂不告警）: deviceId=DEV-001, metric=temperature, value=24.89℃, range=[0, 22]
   2026-11-30T22:03:49.116+08:00  INFO 11131 --- [smart-hardware-backend] [-backend-a08677] c.h.platform.service.AlertService        : [告警冷却] 处于 10 分钟冷却期内，跳过重复告警并重置本次防抖计数: deviceId=DEV-001, metric=temperature, value=25.14℃, lastAlertAt=2026-11-30T22:03:34.121680993
   ```
2. **停 Redis 期间 HTTP 链路触发 `critical` 告警**：再次停止 Redis 后通过 `POST /api/telemetry` 连续上报 3 条高湿数据（`92.5%`、`93.0%`、`93.5%`，超过 `85%` 阈值 `8.5% > 5%`），3 条均成功入库（`id=61/62/63`），第 3 条在 Redis 宕机状态下照常触发 `critical` 告警并落库（`id=2`）：
   ```text
   2026-11-30T22:03:58.329+08:00  WARN 11131 --- [smart-hardware-backend] [nio-8080-exec-5] c.h.p.service.LatestTelemetryCache       : [Redis 缓存降级] 写穿更新失败，已忽略并保持 MySQL 主链路正常: key=device:DEV-001:latest, err=Redis command timed out
   2026-11-30T22:03:58.334+08:00  WARN 11131 --- [smart-hardware-backend] [nio-8080-exec-5] c.h.platform.service.AlertService        : [告警触发] id=2, deviceId=DEV-001, metric=humidity, level=critical, value=93.50%, threshold=85.00%, msg=湿度连续 3 次超上限：当前 93.50%（阈值 85.00%，偏差 8.50%）
   ```
3. **确认（ACK）与解决（RESOLVE）接口实测**：
   - `POST /api/alerts/1/ack`：`status` 变为 `ACKED`；
   - `POST /api/alerts/1/resolve`：`status` 变为 `RESOLVED`，`resolvedAt` 为 `2026-11-30 22:04:01`；
   - `GET /api/alerts/stats`：`{"todayCount":2,"unresolvedCount":1,"triggeredCount":1,"ackedCount":0}`；
   - `GET /api/stats?deviceId=DEV-001` 同步返回 `todayAlertCount: 2, unresolvedAlertCount: 2`（在解决 `id=1` 前采集）。
4. **MySQL `alert` 表实测行数与记录**：
   ```text
   +----+-----------+-------------+-------+-----------+----------+-----------+-------------------------+-------------------------+
   | id | device_id | metric      | value | threshold | level    | status    | triggered_at            | resolved_at             |
   +----+-----------+-------------+-------+-----------+----------+-----------+-------------------------+-------------------------+
   |  1 | DEV-001   | temperature | 25.01 |     22.00 | warning  | RESOLVED  | 2026-11-30 22:03:34.122 | 2026-11-30 22:04:01.713 |
   |  2 | DEV-001   | humidity    | 93.50 |     85.00 | critical | TRIGGERED | 2026-11-30 22:03:58.330 | NULL                    |
   +----+-----------+-------------+-------+-----------+----------+-----------+-------------------------+-------------------------+
   ```

全套验收结束后 MySQL 三表最终行数：`device = 1`、`telemetry = 63`、`alert = 2`；全部 3 次后端运行日志中的 `ERROR` 计数均为 `0`。

---

## 8. 前端构建与固件交叉编译检查

### 8.1 前端构建与代理核验

执行 `cd frontend && npm run build`：

```text
> smart-hardware-frontend@0.1.0 build
> vue-tsc --noEmit && vite build

vite v6.4.6 building for production...
✓ 2241 modules transformed.
dist/index.html                     0.43 kB │ gzip:   0.34 kB
dist/assets/index-7WhipCXe.css    385.55 kB │ gzip:  52.92 kB
dist/assets/index-ex5GPT7b.js   2,178.59 kB │ gzip: 722.28 kB
✓ built in 19.56s
```

本地启动 Vite 开发服务器（`127.0.0.1:5173`）连通性实测：
- `GET http://127.0.0.1:5173/` → `HTTP 200`
- `GET http://127.0.0.1:5173/api/alerts/stats` → `HTTP 200`（成功代理到后端 8080 返回真实告警统计 JSON）
- `GET http://127.0.0.1:5173/api/devices` → `HTTP 200`
- `GET http://127.0.0.1:5173/api/system/status` → `HTTP 200`

### 8.2 STM32F103 固件交叉编译检查

执行 `bash firmware/stm32f103_dht11/compile_check/check_compile.sh`（首次检查发现 `dht11.c` 缺少 `#include <stddef.h>` 及 `app_config.h` 缺少 `#ifndef APP_UPLOAD_MODE` 宏保护，修复后重新验证）：

```text
[INFO] Compiler: arm-none-eabi-gcc (15:13.2.rel1-2) 13.2.1 20231009
[CHECK 1/2] 编译检查（串口直连模式 APP_UPLOAD_MODE=0）...
  OK: dht11.c
  OK: mqtt_packet.c
  OK: esp01s_mqtt.c
  OK: app_main.c
[CHECK 2/2] 编译检查（ESP-01S WiFi+MQTT 模式 APP_UPLOAD_MODE=1）...
  OK: dht11.c
  OK: mqtt_packet.c
  OK: esp01s_mqtt.c
  OK: app_main.c
[PASS] 全部 4 个 STM32F103 固件源码文件均通过 arm-none-eabi-gcc (Cortex-M3) 严格编译检查（0 warning / 0 error）。
```

同时执行 `python3 -m py_compile firmware/tools/serial_bridge.py`：语法检查通过。

---

## 9. 未实测项与边界说明（如实披露）

1. **STM32F103 + DHT11 + ESP-01S 真机烧录与硬件联调：未测试**。本机为无物理硬件的 Linux 虚拟机，仅完成了 `arm-none-eabi-gcc`（Cortex-M3，使用最小 HAL 桩头文件）的双模式交叉编译语法/类型检查与 `serial_bridge.py` 语法检查，尚未在真实 STM32F103C8T6 开发板、DHT11 传感器和 ESP-01S 模块上进行 ST-Link 烧录、串口透传实测或 2.4GHz WiFi 联网实测。
2. **有头浏览器交互点击与深/浅色视觉截图验收：未测试**。本机已完成前端 TypeScript 类型检查（`vue-tsc --noEmit`）、Vite 生产构建以及 `:5173` 页面和 `/api` 代理 HTTP 200 验证，未在真实桌面浏览器中人工点击操作页面按钮及肉眼核对浅色/深色主题排版，需用户在 Windows 本机运行 `frontend\start.bat` 打开 `http://localhost:5173` 目视复核。
3. **Windows Docker 版（EMQX + MySQL 8 + Redis 7）：本轮未测**。本轮端到端验证全部在 Linux 本机服务版（Mosquitto + MySQL 8 + Redis 7）上完成；Windows Docker 版与 EMQX 联调需在 Windows 台式机实测。

---

## 10. 独立复核（chris，2026-11-30 22:07–22:15）

反重力交付后，我逐项独立复核（未只转述它的说法）：

- 后端单测：`cd backend && mvn -o -B test`，23/23 通过（`Failures: 0, Errors: 0`），9.239s。
- 数据库核验（`sudo mysql` 直查）：telemetry 63 行、alert 2 行、device 1 行，与第 7 节一致；alert id=1（温度 25.01/阈值 22.00，warning，RESOLVED），id=2（湿度 93.50/阈值 85.00，critical，TRIGGERED）。
- 固件编译：`bash firmware/stm32f103_dht11/compile_check/check_compile.sh`，双模式 0 warning / 0 error；`serial_bridge.py` 语法通过。
- 前端构建：`cd frontend && npm run build`，25.35s 通过，产物哈希与第 8 节一致（index-7WhipCXe.css / index-ex5GPT7b.js）。
- 后端实测接口（经 `./start.sh` 启动）：`/api/system/status` 返回 mqttConnected=true、redisConnected=true；`/api/alerts/stats` 返回 todayCount=2、unresolvedCount=1；`/api/devices/latest` 返回 DEV-001 最新值；Redis `device:DEV-001:latest` 调用后存在且 TTL=60。
- 断网 30 秒独立复测：停 Mosquitto 约 31 秒，模拟器 18 条中直发 10 条、缓存 8 条、重连后补发 8 条、pending=0；MySQL 63→81 行，增量严格 18/18；最新 18 行按 id 排序时间间隔均为 5s，最大间隔 5s，>7s 断档 0；缓存文件自动清理。

注意：复核中发现一个启动方式问题——直接 `java -jar` 启动后端时，MQTT/Redis/MySQL 三路连接全部失败（HikariPool 报 `PacketTooBigException`，`/api/system/status` 显示两路离线）；改用仓库的 `./start.sh`（带 `-Djava.net.preferIPv4Stack=true`）启动后三路全部连通。深层原因未深究，以后启动后端一律用 `./start.sh`，不要直接跑 jar。
