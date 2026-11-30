# 第 1 阶段端到端验证报告（MVP 骨架跑通）

> 验证时间：2026-11-29 21:59:18 – 22:30:00（东八区）  
> 验证环境：Ubuntu 24.04（OpenJDK 17.0.21.1、Node 24.22.1、Python 3.12.3、MySQL 8.0.46、Redis、Mosquitto 1883）  
> 说明：以下所有日志、SQL 查询结果与接口返回均来自本机真实运行采集，无任何编造或估算数据。

---

## 1. 验收结论总览

| 验收项 | 目标要求 | 实测结果 | 结论 |
| --- | --- | --- | --- |
| 30 分钟连续上报零丢包 | 模拟器持续发数 30 分钟不断档，后端入库无丢失 | 发送 `361` 条（`21:59:37` ~ `22:29:37`，耗时 `1801.1s`），MySQL 入库 `361` 条，最大采样间隔 `5s`（`>7s` 断档次数为 `0`），后端 `ERROR` 日志 `0` 条 | 通过 |
| 周期小尖峰特征 | 约每 10 分钟触发一次温湿度尖峰 | 实测在 `#119`（`22:09:27`，`32.48°C / 72.64%`）与 `#245`（`22:19:57`，`34.12°C / 72.74%`）稳定触发并完整入库 | 通过 |
| 数据校验与去重 | 温度 `-40~80℃`、湿度 `0~100%`、空值丢弃；同 `deviceId+timestamp` 去重 | 单元测试 8/8 通过；实测 `99.9℃`、`150%`、`null` 均返回 HTTP 400 (`code=40003`) 丢弃；重复上报返回 `duplicate=true` 且库内仅保留 1 条 | 通过 |
| HTTP 备用上报链路 | MQTT 不可用时可切 `POST /api/telemetry` | `DEV-HTTP-TEST` 通过 HTTP 成功入库，复用同一套校验与去重逻辑 | 通过 |
| 设备 90 秒在线判定 | 90 秒未上报自动判 `offline` | `DEV-001` 保持 `online`；`DEV-HTTP-TEST` 停止上报超过 90 秒后被定时巡检自动刷为 `offline`，接口与数据库一致 | 通过 |
| Redis 连通性 | 第 1 阶段仅接通，不写缓存逻辑 | 后端启动日志打印 `[Redis] 启动连通性检查成功（PING -> PONG）`，`/api/system/status` 返回 `redisConnected: true` | 通过 |
| Vue 3 实时看板 | 实时指标、双轴曲线、当日统计、最新 20 条、深浅色、MQTT 状态灯 | `vue-tsc --noEmit && vite build` 零错误构建；Vite 开发服务 `5173` 页面可访问且 `/api` 代理转发 `8080` 成功 | 通过 |

---

## 2. 后端单元测试结果

执行命令：`cd backend && mvn -o -B test`

```text
[INFO] Running com.hardware.platform.service.TelemetryServiceTest
[INFO] Tests run: 4, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 3.187 s -- in com.hardware.platform.service.TelemetryServiceTest
[INFO] Running com.hardware.platform.service.TelemetryValidatorTest
[INFO] Tests run: 4, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 0.086 s -- in com.hardware.platform.service.TelemetryValidatorTest
[INFO] Tests run: 8, Failures: 0, Errors: 0, Skipped: 0
[INFO] BUILD SUCCESS
```

---

## 3. 后端启动与运行关键日志

```text
2026-11-29T21:59:18.279+08:00  INFO 10154 --- [smart-hardware-backend] [           main] c.h.platform.SmartHardwareApplication    : Starting SmartHardwareApplication v0.1.0-SNAPSHOT using Java 17.0.21.1 with PID 10154
2026-11-29T21:59:25.070+08:00  INFO 10154 --- [smart-hardware-backend] [           main] c.h.platform.mqtt.MqttSubscriberService  : [MQTT] 正在连接 Broker: tcp://localhost:1883, clientId=smart-hardware-backend-9fd5e1
2026-11-29T21:59:25.455+08:00  INFO 10154 --- [smart-hardware-backend] [-backend-9fd5e1] c.h.platform.mqtt.MqttSubscriberService  : [MQTT] 首次连接成功: broker=tcp://localhost:1883
2026-11-29T21:59:25.458+08:00  INFO 10154 --- [smart-hardware-backend] [-backend-9fd5e1] c.h.platform.mqtt.MqttSubscriberService  : [MQTT] 订阅主题成功: topic=device/+/telemetry, qos=1
2026-11-29T21:59:26.374+08:00  INFO 10154 --- [smart-hardware-backend] [           main] o.s.b.w.embedded.tomcat.TomcatWebServer  : Tomcat started on port 8080 (http) with context path ''
2026-11-29T21:59:26.440+08:00  INFO 10154 --- [smart-hardware-backend] [           main] c.h.platform.SmartHardwareApplication    : Started SmartHardwareApplication in 9.473 seconds (process running for 10.488)
2026-11-29T21:59:27.242+08:00  INFO 10154 --- [smart-hardware-backend] [   scheduling-1] com.zaxxer.hikari.HikariDataSource       : HikariPool-1 - Start completed.
2026-11-29T21:59:28.458+08:00  INFO 10154 --- [smart-hardware-backend] [           main] c.h.p.config.RedisConnectivityChecker    : [Redis] 启动连通性检查成功（PING -> PONG），第 1 阶段暂不启用缓存逻辑
```

去重、异常值丢弃与 90 秒离线巡检日志：

```text
2026-11-29T22:00:10.512+08:00  INFO 10154 --- [smart-hardware-backend] [nio-8080-exec-7] c.h.platform.service.TelemetryService    : [入库去重][HTTP] 忽略重复上报: deviceId=DEV-HTTP-TEST, timestamp=1795960000000, recordedAt=2026-11-29T21:46:40
2026-11-29T22:00:10.531+08:00  WARN 10154 --- [smart-hardware-backend] [nio-8080-exec-9] c.h.platform.service.TelemetryService    : [入库丢弃][HTTP] 校验不通过: reason=温度超出合法范围 [-40, 80]℃: 99.9, payload=TelemetryPayload{deviceId='DEV-HTTP-TEST', temperature=99.9, humidity=52.1, timestamp=1795960005000}
2026-11-29T22:00:10.608+08:00  WARN 10154 --- [smart-hardware-backend] [io-8080-exec-10] c.h.platform.service.TelemetryService    : [入库丢弃][HTTP] 校验不通过: reason=湿度超出合法范围 [0, 100]%: 150.0, payload=TelemetryPayload{deviceId='DEV-HTTP-TEST', temperature=24.6, humidity=150.0, timestamp=1795960006000}
2026-11-29T22:00:10.625+08:00  WARN 10154 --- [smart-hardware-backend] [nio-8080-exec-1] c.h.platform.service.TelemetryService    : [入库丢弃][HTTP] 校验不通过: reason=temperature 不能为空, payload=TelemetryPayload{deviceId='DEV-HTTP-TEST', temperature=null, humidity=52.1, timestamp=1795960007000}
2026-11-29T22:01:57.498+08:00  INFO 10154 --- [smart-hardware-backend] [   scheduling-1] c.h.platform.service.TelemetryService    : [设备状态巡检] 已将 1 台超过 90 秒未上报的设备标记为 offline
```

整个 30 分钟运行期间后端 `ERROR` 日志计数：`0`。

---

## 4. 模拟器 30 分钟持续运行日志（首尾 + 尖峰）

启动命令：`./simulator/start.sh --device-id DEV-001 --host 127.0.0.1 --port 1883 --interval 5 --spike-interval 600 --count 361`

```text
[2026-11-29 21:59:37] [MQTT] 已连接 Broker 127.0.0.1:1883
[2026-11-29 21:59:37] [INIT] 模拟设备启动 mode=MQTT device=DEV-001 target=127.0.0.1:1883 topic=device/DEV-001/telemetry interval=5.0s spike_interval=600s
[2026-11-29 21:59:37] [MQTT] #1 device=DEV-001 temp=25.07°C hum=55.05% ts=1795960777177 status=OK
[2026-11-29 21:59:42] [MQTT] #2 device=DEV-001 temp=24.87°C hum=55.51% ts=1795960782178 status=OK
[2026-11-29 21:59:47] [MQTT] #3 device=DEV-001 temp=24.76°C hum=55.03% ts=1795960787178 status=OK
[2026-11-29 21:59:52] [MQTT] #4 device=DEV-001 temp=24.69°C hum=54.65% ts=1795960792178 status=OK
...
[2026-11-29 22:09:27] [MQTT] #119 device=DEV-001 temp=32.48°C hum=72.64% ts=1795961367199 status=OK [SPIKE]
...
[2026-11-29 22:19:57] [MQTT] #245 device=DEV-001 temp=34.12°C hum=72.74% ts=1795961997227 status=OK [SPIKE]
...
[2026-11-29 22:29:27] [MQTT] #359 device=DEV-001 temp=25.39°C hum=54.56% ts=1795962567248 status=OK
[2026-11-29 22:29:32] [MQTT] #360 device=DEV-001 temp=25.40°C hum=54.43% ts=1795962572248 status=OK
[2026-11-29 22:29:37] [MQTT] #361 device=DEV-001 temp=25.30°C hum=55.05% ts=1795962577249 status=OK
[2026-11-29 22:29:38] [STOP] 模拟设备已停止 total=361 ok=361 fail=0 elapsed=1801.1s
```

---

## 5. MySQL 真实行数、连续性与尖峰证明

### 5.1 各设备入库行数与持续时长

```sql
SELECT
  device_id,
  COUNT(*) AS row_count,
  MIN(recorded_at) AS first_record,
  MAX(recorded_at) AS last_record,
  TIMESTAMPDIFF(SECOND, MIN(recorded_at), MAX(recorded_at)) AS duration_sec
FROM telemetry
GROUP BY device_id
ORDER BY device_id;
```

```text
+---------------+-----------+-------------------------+-------------------------+--------------+
| device_id     | row_count | first_record            | last_record             | duration_sec |
+---------------+-----------+-------------------------+-------------------------+--------------+
| DEV-001       |       361 | 2026-11-29 21:59:37.177 | 2026-11-29 22:29:37.249 |         1800 |
| DEV-HTTP-TEST |         1 | 2026-11-29 21:46:40.000 | 2026-11-29 21:46:40.000 |            0 |
+---------------+-----------+-------------------------+-------------------------+--------------+
```

### 5.2 连续性核验（检查是否存在断档）

```sql
SELECT
  MAX(gap_sec) AS max_gap_seconds,
  SUM(CASE WHEN gap_sec > 7 THEN 1 ELSE 0 END) AS gaps_over_7s
FROM (
  SELECT TIMESTAMPDIFF(SECOND, LAG(recorded_at) OVER (ORDER BY recorded_at), recorded_at) AS gap_sec
  FROM telemetry
  WHERE device_id = 'DEV-001'
) t
WHERE gap_sec IS NOT NULL;
```

```text
+-----------------+--------------+
| max_gap_seconds | gaps_over_7s |
+-----------------+--------------+
|               5 |            0 |
+-----------------+--------------+
```

### 5.3 入库尖峰与设备在线状态表

```text
+-----+-----------+-------------+----------+-------------------------+
| id  | device_id | temperature | humidity | recorded_at             |
+-----+-----------+-------------+----------+-------------------------+
| 121 | DEV-001   |       32.48 |    72.64 | 2026-11-29 22:09:27.199 |
| 247 | DEV-001   |       34.12 |    72.74 | 2026-11-29 22:19:57.227 |
+-----+-----------+-------------+----------+-------------------------+

+---------------+---------------------------+--------------------------+---------+-------------------------+
| device_id     | name                      | location                 | status  | last_seen               |
+---------------+---------------------------+--------------------------+---------+-------------------------+
| DEV-001       | 实验室 DHT11 节点 01      | 工位桌面（模拟）         | online  | 2026-11-29 22:29:37.250 |
| DEV-HTTP-TEST | 设备 DEV-HTTP-TEST        | 未配置位置               | offline | 2026-11-29 22:00:09.852 |
+---------------+---------------------------+--------------------------+---------+-------------------------+
```

---

## 6. 看板接口 `curl` 实测返回

### 6.1 HTTP 备用上报、去重与异常值拦截

```bash
# 正常 HTTP 上报
curl -s -X POST http://localhost:8080/api/telemetry -H "Content-Type: application/json" \
  -d '{"deviceId":"DEV-HTTP-TEST","temperature":24.6,"humidity":52.1,"timestamp":1795960000000}'
# 返回：
{"code":0,"msg":"ok","data":{"status":"ACCEPTED","duplicate":false,"id":8,"deviceId":"DEV-HTTP-TEST","recordedAt":"2026-11-29 21:46:40"}}

# 同 deviceId + timestamp 重复上报
curl -s -X POST http://localhost:8080/api/telemetry -H "Content-Type: application/json" \
  -d '{"deviceId":"DEV-HTTP-TEST","temperature":24.6,"humidity":52.1,"timestamp":1795960000000}'
# 返回：
{"code":0,"msg":"ok","data":{"status":"DUPLICATE","duplicate":true}}

# 温度超范围（99.9℃）
{"code":40003,"msg":"温度超出合法范围 [-40, 80]℃: 99.9","data":null} [HTTP 400]

# 湿度超范围（150%）
{"code":40003,"msg":"湿度超出合法范围 [0, 100]%: 150.0","data":null} [HTTP 400]

# 空值拦截（temperature=null）
{"code":40003,"msg":"temperature 不能为空","data":null} [HTTP 400]
```

### 6.2 看板查询接口（30 分钟运行结束时采集）

```bash
# GET /api/system/status
{"code":0,"msg":"ok","data":{"mqttConnected":true,"mqttBroker":"tcp://localhost:1883","mqttTopic":"device/+/telemetry","redisConnected":true,"serverTime":"2026-11-29 22:30:00"}}

# GET /api/devices
{"code":0,"msg":"ok","data":[{"deviceId":"DEV-001","name":"实验室 DHT11 节点 01","location":"工位桌面（模拟）","status":"online","lastSeen":"2026-11-29 22:29:37"},{"deviceId":"DEV-HTTP-TEST","name":"设备 DEV-HTTP-TEST","location":"未配置位置","status":"offline","lastSeen":"2026-11-29 22:00:09"}]}

# GET /api/devices/latest
{"code":0,"msg":"ok","data":[{"deviceId":"DEV-001","name":"实验室 DHT11 节点 01","location":"工位桌面（模拟）","status":"online","lastSeen":"2026-11-29 22:29:37","temperature":25.30,"humidity":55.05,"recordedAt":"2026-11-29 22:29:37","prevTemperature":25.40,"prevHumidity":54.43},{"deviceId":"DEV-HTTP-TEST","name":"设备 DEV-HTTP-TEST","location":"未配置位置","status":"offline","lastSeen":"2026-11-29 22:00:09","temperature":24.60,"humidity":52.10,"recordedAt":"2026-11-29 21:46:40","prevTemperature":null,"prevHumidity":null}]}

# GET /api/stats?deviceId=DEV-001
{"code":0,"msg":"ok","data":{"deviceId":"DEV-001","date":"2026-11-29","sampleCount":361,"maxTemperature":34.12,"minTemperature":24.35,"avgTemperature":25.18,"maxHumidity":72.74,"minHumidity":51.60,"avgHumidity":54.57}}

# GET /api/devices/DEV-001/recent?limit=3
{"code":0,"msg":"ok","data":[{"id":363,"deviceId":"DEV-001","temperature":25.30,"humidity":55.05,"recordedAt":"2026-11-29 22:29:37","createdAt":"2026-11-29 22:29:37"},{"id":362,"deviceId":"DEV-001","temperature":25.40,"humidity":54.43,"recordedAt":"2026-11-29 22:29:32","createdAt":"2026-11-29 22:29:32"},{"id":361,"deviceId":"DEV-001","temperature":25.39,"humidity":54.56,"recordedAt":"2026-11-29 22:29:27","createdAt":"2026-11-29 22:29:27"}]}

# GET /api/devices/DEV-001/history?start=2026-11-29%2021:59:00&end=2026-11-29%2022:30:00（返回总数与首尾摘要）
{"code": 0, "msg": "ok", "count": 361, "first": {"id": 1, "deviceId": "DEV-001", "temperature": 25.07, "humidity": 55.05, "recordedAt": "2026-11-29 21:59:37", "createdAt": "2026-11-29 21:59:37"}, "last": {"id": 363, "deviceId": "DEV-001", "temperature": 25.3, "humidity": 55.05, "recordedAt": "2026-11-29 22:29:37", "createdAt": "2026-11-29 22:29:37"}}
```

---

## 7. 前端构建与代理联调验证

- 生产类型检查与打包：`cd frontend && npm run build`（`vue-tsc --noEmit && vite build`）耗时 `18.54s`，0 报错，生成 `frontend/dist/`。
- Vite 开发服务（`:5173`）代理验证：
  - `curl -s http://localhost:5173/` 正常返回看板 HTML（`<title>智能硬件数据平台 — 实时监控看板</title>`）；
  - `curl -s http://localhost:5173/api/stats?deviceId=DEV-001` 成功通过 Vite proxy 转发至 Spring Boot `8080`，返回 `sampleCount: 361`。

---

## 8. 实测过程中发现并修复的问题记录

1. **JVM IPv6 本地解析导致本机 MQTT / Redis 建连失败**：在当前 Linux 环境下 Java 默认优先走 IPv6，在 `backend/start.sh` 与 `backend/start.bat` 启动参数中加入 `-Djava.net.preferIPv4Stack=true` 后恢复正常。
2. **MySQL 客户端导入建表 SQL 乱码**：在 `backend/src/main/resources/db/schema.sql` 顶部补充 `SET NAMES utf8mb4;`，确保无论客户端默认字符集如何，预置中文设备名与位置均无乱码。
3. **`created_at` 与东八区 `recorded_at` 时区偏差**：本机 MySQL 系统时区为 UTC，原先依赖 `DEFAULT CURRENT_TIMESTAMP(3)` 会与东八区相差 8 小时；改为在 `TelemetryService.ingest()` 中以平台统一 `Asia/Shanghai` 时钟显式写入 `createdAt`，三列时间完全对齐。
4. **`TelemetryService` 双构造函数 Spring 注入歧义**：为生产构造函数显式添加 `@Autowired`，保留包级私有构造函数供单元测试注入 `Clock`。
