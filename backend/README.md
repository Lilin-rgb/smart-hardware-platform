# Backend（Spring Boot 后端服务）

智能硬件数据平台的 Java 后端服务（第 1 阶段 MVP），负责：

1. 通过 Eclipse Paho 订阅 MQTT 主题 `device/+/telemetry`，接收设备上报的温湿度 JSON 并持久化到 MySQL；
2. 提供 `POST /api/telemetry` HTTP 备用上报接口（与 MQTT 复用同一套校验与去重入库逻辑）；
3. 校验数据合法性（温度 `-40~80℃`、湿度 `0~100%`、空值丢弃）并依托唯一索引 `(device_id, recorded_at)` 自动去重；
4. 按「90 秒未上报即判 offline」实时维护设备在线状态，并向 Vue 看板提供最新值、历史曲线、最近记录和当日统计接口；
5. 启动时验证 Redis 连通性（第 1 阶段不引入缓存逻辑，第 2 阶段扩展）。

## 环境依赖

- JDK 17+
- Maven 3.8+
- MySQL 8.0+（已执行 `src/main/resources/db/schema.sql` 建表）
- Redis 6/7+
- MQTT Broker：本机 Mosquitto 或 Docker 版 EMQX（1883 端口）

## 环境变量

所有连接信息均在仓库根目录 `.env` 中配置（参考 `.env.example`，切勿将 `.env` 提交到 Git）：

| 变量名 | 默认值 | 说明 |
| --- | --- | --- |
| `DB_HOST` | `localhost` | MySQL 主机 |
| `DB_PORT` | `3306` | MySQL 端口 |
| `DB_NAME` | `smart_hardware` | 数据库名 |
| `DB_USER` | `iot` | 数据库用户名 |
| `DB_PASS` | （空） | 数据库密码 |
| `MQTT_HOST` | `localhost` | MQTT Broker 主机 |
| `MQTT_PORT` | `1883` | MQTT Broker 端口 |
| `REDIS_HOST` | `localhost` | Redis 主机 |
| `REDIS_PORT` | `6379` | Redis 端口 |

## 一键启动

### Linux / Ubuntu

```bash
# 1. 初始化数据库表结构（首次）
set -a && source ../.env && set +a
mysql -h "$DB_HOST" -P "$DB_PORT" -u "$DB_USER" -p"$DB_PASS" "$DB_NAME" < src/main/resources/db/schema.sql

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

```bash
cd backend
mvn test
```

## REST 接口一览

所有接口统一返回 `{"code":0,"msg":"ok","data":{...}}`：

| 方法与路径 | 说明 |
| --- | --- |
| `POST /api/telemetry` | HTTP 备用上报（字段与 MQTT Payload 一致） |
| `GET /api/devices` | 设备列表与实时在线状态（90 秒规则） |
| `GET /api/devices/latest` | 每台设备最新一条数据及前一条数值（用于趋势箭头） |
| `GET /api/devices/{deviceId}/history?start=&end=` | 按时间范围查询历史曲线（支持 ISO-8601 / 毫秒时间戳 / `yyyy-MM-dd HH:mm:ss`） |
| `GET /api/devices/{deviceId}/recent?limit=20` | 查询指定设备最新 N 条记录 |
| `GET /api/stats?deviceId=` | 查询当日最高/最低/平均温湿度及采样条数 |
| `GET /api/system/status` | 查询后端 MQTT 订阅状态与 Redis 连通状态 |
