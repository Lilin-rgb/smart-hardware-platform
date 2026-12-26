# 智能硬件数据平台 v5 后端

后端通过 Paho 订阅 `device/+/telemetry`，同时提供 HTTP 备用上报。两条路径都调用 `TelemetryService.ingest()`。启动、账号和演示步骤见[根目录说明](../README.md)。

- **采集与去重**　温度范围为 −40 至 80 ℃，湿度范围为 0 至 100%。按 `(device_id, recorded_at)` 唯一索引去重。设备超过 90 秒未上报时默认标为离线，有历史采样的设备不能删除。
- **最新值缓存**　事务提交后更新 Redis，键为 `device:{deviceId}:latest`，默认有效期 60 秒。读取未命中或缓存服务不可用时回查 MySQL，补发的旧数据不会覆盖更新的采样。
- **阈值告警**　全局默认范围为 0 至 35 ℃ 和 20 至 85%，可按设备覆盖。边界值不算超限。同一指标连续 3 次同向超限触发告警，默认冷却 10 分钟。默认温度超限幅度大于 5 ℃ 或湿度超限幅度大于 5 个百分点时标记为严重。修改或恢复阈值会清除该设备的计数及冷却。
- **统计异常**　独立线程池异步执行固定 3σ 和二维孤立森林检测。默认历史窗口 100 条，少于 20 条时不判定。单法命中标为“观察”，双法命中标为“优先复核”。
- **数据问答**　通过规则模板查询数据库，超出支持范围的问题会得到提示。

## 环境依赖

- JDK 17+
- Maven 3.8+
- MySQL 8.0+（已执行 `src/main/resources/db/schema.sql` 建表）
- Redis 7（可降级运行，推荐常驻）
- MQTT 代理可选本机 Mosquitto 或 Docker 版 EMQX（1883 端口）

## 环境变量

数据库连接与 Broker 信息在仓库根目录 `.env` 中配置（参考 `.env.example`，切勿将 `.env` 提交到 Git）。

| 变量名 | 默认值 | 说明 |
| --- | --- | --- |
| `ADMIN_PASSWORD` / `VIEWER_PASSWORD` | 无 | 分别用于 admin 和 viewer，必填、至少 12 位、不能相同 |
| `SESSION_TIMEOUT` | `30m` | 会话空闲超时 |
| `SCHEDULER_POOL_SIZE` | `3` | 调度线程数 |
| `MQTT_USER` / `MQTT_PASS` | （空） | MQTT 客户端账号和密码 |
| `REDIS_PASS` | （空） | Redis 密码 |
| `DB_HOST` | `127.0.0.1` | MySQL 主机 |
| `DB_PORT` | `3306` | MySQL 端口 |
| `DB_NAME` | `smart_hardware` | 数据库名 |
| `DB_USER` | `iot` | 数据库用户名 |
| `DB_PASS` | （空） | 数据库密码（只放 `.env`） |
| `MQTT_HOST` | `127.0.0.1` | MQTT Broker 主机 |
| `MQTT_PORT` | `1883` | MQTT Broker 端口 |
| `REDIS_HOST` | `127.0.0.1` | Redis 主机 |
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
| `ANOMALY_IFOREST_TREES` / `ANOMALY_IFOREST_SUBSAMPLE` / `ANOMALY_IFOREST_THRESHOLD` | `64` / `128` / `0.65` | 孤立森林树数量、子样本大小与异常分数阈值 |

## 一键启动

### Linux / Ubuntu

```bash
# 在仓库根目录按主说明准备 .env 和数据库后执行
cd backend
# 首次使用或从 v3 升级时初始化表结构
set -a && source ../.env && set +a
MYSQL_PWD="$DB_PASS" mysql --default-character-set=utf8mb4 -h "$DB_HOST" -P "$DB_PORT" -u "$DB_USER" "$DB_NAME" < src/main/resources/db/schema.sql

# 2. 一键打包并启动
./start.sh
```

### Windows（PowerShell / CMD）

```bat
cd backend
start.bat
```

## 运行单元测试

从仓库根目录执行。离线测试需要已准备好对应的 Maven 仓库，具体路径和本轮结果见[验收报告](../REPORT-V5.md)。

```bash
cd backend
mvn test
```

## REST 接口一览

JSON 接口成功时统一返回 `{"code":0,"msg":"ok","data":{...}}`，业务异常返回非零 `code` 和提示信息。Excel 导出成功时直接返回文件。登录后保留会话 Cookie，除遥测上报外，所有 POST、PUT、DELETE 请求都需带 `X-Requested-With: XMLHttpRequest`。写入设备、阈值或告警需要管理员权限。

| 方法与路径 | 说明 |
| --- | --- |
| `GET /api/health` | 免登录，检查操作日志表是否可查询 |
| `POST /api/login` | 提交 `username` 和 `password` 建立会话 |
| `GET /api/session`、`POST /api/logout` | 查询当前会话、退出登录 |
| `GET /api/audit` | 仅管理员可查看最近 50 条操作日志 |
| `GET /api/devices/{deviceId}/thresholds` | 查询有效阈值，同一路径用 PUT 保存、DELETE 恢复默认 |
| `GET /api/devices/{deviceId}/export.xlsx` | 导出原始采样，默认近一小时，最多 5000 条 |
| `POST /api/telemetry` | 免登录的 HTTP 备用上报（字段与 MQTT Payload 一致，复用告警与写穿缓存逻辑） |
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
