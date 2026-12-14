# Backend（Spring Boot 后端服务）

智能硬件数据平台的 Java 后端服务（第 3 阶段），负责：

1. 通过 Eclipse Paho 订阅 MQTT 主题 `device/+/telemetry`，接收设备上报的温湿度 JSON 并持久化到 MySQL；
2. 提供 `POST /api/telemetry` HTTP 备用上报接口（与 MQTT 共用 `TelemetryService.ingest()` 同一套校验、去重、缓存写穿、告警判定与异步异常检测链路）；
3. 校验数据合法性（温度 `-40~80℃`、湿度 `0~100%`、空值丢弃）并依托唯一索引 `(device_id, recorded_at)` 自动去重；
4. **Redis 热点最新值缓存（第 2 阶段）**：Key 为 `device:{deviceId}:latest`（TTL 60 秒），入库后 Write-Through 同步写穿（断网补发旧时间戳不覆盖新值），`/api/devices/latest` 先查缓存、未命中查 MySQL 并回填；Redis 不可用时仅记 `WARN` 日志自动降级走 MySQL，恢复后自动回填；
5. **阈值告警引擎（第 2 阶段）**：所有阈值外部化在 `application.yml`（默认温度 `0~35℃`、湿度 `20~85%`），边界值不算超限；同一设备同一指标**连续 3 次**超限才落库 `alert` 表，**10 分钟**冷却期内不重复记录；超限幅度 `≤5℃ / ≤5%` 记 `warning`，`>5` 记 `critical`；状态流转 `TRIGGERED → ACKED → RESOLVED`；
6. **设备管理（第 2 阶段）**：提供设备新增、编辑、删除及 90 秒在线判定；`deviceId` 唯一，存在历史遥测数据的设备拒绝删除并明确返回原因；
7. **统计异常检测（第 3 阶段）**：遥测入库后通过独立有界线程池异步执行固定 3σ（最近 N=100 条，最小样本 20）与纯 Java 二维孤立森林检测，任一命中即落库 `anomaly_record` 表并标注来源方法（`THREE_SIGMA` / `ISOLATION_FOREST` / `BOTH`），检测异常自动降级不影响入库；
8. **受限模板问答（第 3 阶段）**：提供 `POST /api/qa` 规则模板问答，仅基于数据库真实记录作答，不接大模型、不编造。

## 环境依赖

- JDK 17+
- Maven 3.8+
- MySQL 8.0+（已执行 `src/main/resources/db/schema.sql` 建表）
- Redis 7（可降级运行，推荐常驻）
- MQTT Broker：本机 Mosquitto 或 Docker 版 EMQX（1883 端口）

## 环境变量

数据库连接与 Broker 信息在仓库根目录 `.env` 中配置（参考 `.env.example`，切勿将 `.env` 提交到 Git）：

| 变量名 | 默认值 | 说明 |
| --- | --- | --- |
| `DB_HOST` | `localhost` | MySQL 主机 |
| `DB_PORT` | `3306` | MySQL 端口 |
| `DB_NAME` | `smart_hardware` | 数据库名 |
| `DB_USER` | `iot` | 数据库用户名 |
| `DB_PASS` | （空） | 数据库密码（只放 `.env`） |
| `MQTT_HOST` | `localhost` | MQTT Broker 主机 |
| `MQTT_PORT` | `1883` | MQTT Broker 端口 |
| `REDIS_HOST` | `localhost` | Redis 主机 |
| `REDIS_PORT` | `6379` | Redis 端口 |
| `CACHE_LATEST_TTL_SECONDS` | `60` | Redis 最新值缓存 TTL（秒） |
| `ALERT_TEMP_MIN` / `ALERT_TEMP_MAX` | `0` / `35` | 温度告警下限 / 上限（℃） |
| `ALERT_HUM_MIN` / `ALERT_HUM_MAX` | `20` / `85` | 湿度告警下限 / 上限（%RH） |
| `ALERT_TEMP_CRITICAL_DELTA` / `ALERT_HUM_CRITICAL_DELTA` | `5` / `5` | 判定 `critical` 的超限幅度阈值 |
| `ALERT_CONSECUTIVE_COUNT` | `3` | 连续超限防抖次数 |
| `ALERT_COOLDOWN_MINUTES` | `10` | 同一设备同指标告警冷却时间（分钟） |
| `ANOMALY_ENABLED` | `true` | 是否开启遥测入库后的异步异常检测 |
| `ANOMALY_WINDOW_SIZE` | `100` | 单设备统计基线窗口大小 N |
| `ANOMALY_MIN_SAMPLES` | `20` | 最小样本数（不足时不判定） |
| `ANOMALY_SIGMA_MULTIPLIER` | `3.0` | 固定 3σ 标准差倍数阈值 |
| `ANOMALY_IFOREST_ENABLED` | `true` | 是否启用纯 Java 二维孤立森林 |
| `ANOMALY_IFOREST_TREES` / `SUBSAMPLE` / `THRESHOLD` | `64` / `128` / `0.65` | 孤立森林树数量、子样本大小与异常分数阈值 |

## 一键启动

### Linux / Ubuntu

```bash
# 1. 初始化数据库表结构（首次）
set -a && source ../.env && set +a
MYSQL_PWD="$DB_PASS" mysql --default-character-set=utf8mb4 -h "$DB_HOST" -P "$DB_PORT" -u "$DB_USER" "$DB_NAME" < src/main/resources/db/schema.sql

# 2. 一键打包并启动
chmod +x start.sh
./start.sh
```

### Windows（PowerShell / CMD）

```bat
cd backend
start.bat
```

## 运行单元测试

本地 Maven 仓库已有依赖后，可离线执行全部 23 个单元测试（覆盖校验、去重、告警防抖/冷却/边界、Redis 命中与降级、设备管理与删除保护）：

```bash
cd backend
mvn -o -B test package
```

## REST 接口一览

所有接口统一返回 `{"code":0,"msg":"ok","data":{...}}`，业务异常统一由全局异常处理器返回非零 `code` 与明确 `msg`：

| 方法与路径 | 说明 |
| --- | --- |
| `POST /api/telemetry` | HTTP 备用上报（字段与 MQTT Payload 一致，复用告警与写穿缓存逻辑） |
| `GET /api/devices` | 设备列表与实时在线状态（90 秒规则） |
| `POST /api/devices` | 新增设备（`deviceId` 与 `name` 非空，`deviceId` 唯一） |
| `PUT /api/devices/{deviceId}` | 编辑设备名称与部署位置 |
| `DELETE /api/devices/{deviceId}` | 删除设备（存在遥测历史数据时拒绝删除，返回 `code=40902`） |
| `GET /api/devices/latest` | 每台设备最新一条数据及前一条数值（先查 Redis，未命中/故障降级查 MySQL 并回填） |
| `GET /api/devices/{deviceId}/history?start=&end=` | 按时间范围查询历史曲线（默认近 1 小时） |
| `GET /api/devices/{deviceId}/recent?limit=20` | 查询指定设备最新 N 条记录 |
| `GET /api/stats?deviceId=` | 查询当日最高/最低/平均温湿度、采样条数及当日/未处理告警数 |
| `GET /api/alerts?deviceId=&status=&limit=20` | 告警列表（最新在前，支持按设备与状态过滤） |
| `POST /api/alerts/{id}/ack` | 确认告警（`TRIGGERED → ACKED`） |
| `POST /api/alerts/{id}/resolve` | 解决告警（`TRIGGERED / ACKED → RESOLVED`） |
| `GET /api/alerts/stats?deviceId=` | 当日告警数、未处理数（`TRIGGERED + ACKED`）、待确认数与已确认数 |
| `GET /api/anomalies?deviceId=&method=&start=&end=&page=1&size=20` | 分页查询统计异常检测记录（支持按设备、检出方法与时间筛选） |
| `GET /api/anomalies/stats?deviceId=` | 统计异常总数、今日异常数及各检出方法分布 |
| `POST /api/qa` | 受限模板问答接口（规则解析，仅答数据库真实数据） |
| `GET /api/system/status` | 查询后端 MQTT 订阅状态与 Redis 连通状态 |
