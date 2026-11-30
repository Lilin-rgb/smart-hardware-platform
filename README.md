# 智能硬件数据平台（Smart Hardware Platform）

> **一句话简介**：STM32F103 采集 DHT11 温湿度 → ESP-01S WiFi 上云 → Spring Boot 后端存储/查询 → Vue 3 实时监控看板。  
> 当前处于 **第 1 阶段（MVP 骨架跑通）**：无需真实硬件，通过 Python 模拟设备打通 MQTT/HTTP 双链路入库、MySQL 持久化与 Vue 3 实时看板。

---

## 1. 系统架构与数据链路

```text
                        ┌─────────────────────────────┐
                        │  模拟设备（Python DHT11）    │
                        │  simulator/simulator.py     │
                        │  （第 2 阶段替换为 STM32+ESP）│
                        └──────┬──────────────┬───────┘
                   主链路 MQTT │              │ 备用链路 HTTP POST
        device/{id}/telemetry  │              │ /api/telemetry
                               ▼              │
                 ┌────────────────────────┐   │
                 │  MQTT Broker (1883)    │   │
                 │  本机 Mosquitto /      │   │
                 │  Docker 版 EMQX        │   │
                 └─────────────┬──────────┘   │
                               │ Eclipse Paho │
                               ▼              ▼
          ┌─────────────────────────────────────────────────┐
          │         Spring Boot 3.2 后端服务 (:8080)         │
          │  ┌─────────────────┐     ┌───────────────────┐  │
          │  │ MqttSubscriber  │────▶│ TelemetryService  │  │
          │  │ (断线自动重连)   │     │ 1. 范围/空值校验   │  │
          │  └─────────────────┘     │ 2. 唯一索引去重    │  │
          │                          │ 3. 90s 在线判定    │  │
          │  ┌─────────────────┐     └───────┬───────────┘  │
          │  │ REST Controller │◀────────────┤              │
          │  │ 全局异常处理     │             │              │
          │  └────────┬────────┘             │              │
          └───────────┼──────────────────────┼──────────────┘
                      │ REST JSON            │ MyBatis-Plus / JDBC
                      │ (5 秒轮询)            ▼
                      │          ┌───────────────────────┐   ┌─────────────────┐
                      │          │   MySQL 8 (:3306)     │   │ Redis (:6379)   │
                      │          │ device / telemetry /  │   │ 第1阶段仅接通    │
                      │          │ alert(第2阶段启用)     │   │ 连通性检查       │
                      │          └───────────────────────┘   └─────────────────┘
                      ▼
          ┌─────────────────────────────────────────────────┐
          │       Vue 3 + Element Plus + ECharts (:5173)    │
          │  实时指标卡片 · 当日统计条 · 双轴历史曲线 ·       │
          │  最新 20 条记录 · MQTT 状态灯 · 浅色/深色模式    │
          └─────────────────────────────────────────────────┘
```

### 数据链路与可靠性设计

| 环节 | 实现方式 | 设计意图（答辩/面试要点） |
| --- | --- | --- |
| 主上报链路 | MQTT QoS 1，主题 `device/+/telemetry` | 轻量低功耗、支持设备断网重连，天然契合 ESP-01S 等嵌入式设备 |
| 备用上报链路 | `POST /api/telemetry`（与 MQTT 共用 Payload 与 Service） | 当 Broker 维护或网络封禁 1883 端口时，设备可无痛切到 HTTP 上报 |
| 数据清洗校验 | 温度 `[-40, 80]℃`、湿度 `[0, 100]%`、空值丢弃并记日志 | 过滤 DHT11 偶发 CRC 异常/电源毛刺导致的脏数据 |
| 幂等去重 | MySQL 复合唯一索引 `uk_device_recorded(device_id, recorded_at)` + 捕获 `DuplicateKeyException` | 解决 MQTT QoS 1 至少一次投递或 HTTP 重试造成的重复入库，同时加速按设备+时间范围查询 |
| 在线状态判定 | `last_seen` 距今 ≤ 90 秒为 `online`，超时为 `offline` + 定时任务同步 DB | 兼顾查询实时性与数据库状态一致性 |

---

## 2. 技术选型与理由

| 模块 | 技术栈 | 选型理由 |
| --- | --- | --- |
| 后端框架 | Java 17 + Spring Boot 3.2.12 + Maven | 企业校招主流 LTS 栈，生态成熟，与 MyBatis-Plus 3.5.x 完美兼容 |
| 持久层 | MyBatis-Plus 3.5.7 + MySQL 8.0 | 单表 CRUD 零样板代码，同时支持自定义聚合 SQL（当日极值/均值与时间范围扫描） |
| 缓存组件 | Redis 7（Spring Data Redis） | 第 1 阶段完成接入与 `PING` 连通检查；第 2 阶段用于热点最新值缓存与告警去抖 |
| MQTT 客户端 | Eclipse Paho `org.eclipse.paho.client.mqttv3` | 标准轻量、回调模型清晰，配合 `MqttCallbackExtended` 实现断线重连后自动重订阅 |
| MQTT Broker | **本机 Mosquitto + Docker 版 EMQX** | **Mosquitto** 为 C 语言实现、内存占用仅数 MB，最适合 Linux 开发机常驻验证；**EMQX** 带 Web Dashboard（18083 端口），适合 Windows 台式机用 Docker 一键拉起并在毕设答辩中直观展示客户端连接、主题订阅和吞吐统计。两者均严格兼容 MQTT 3.1.1 协议，后端代码零修改即可切换 |
| 前端框架 | Vue 3 + Vite 6 + TypeScript + Element Plus + ECharts + Axios | 组件与图表生态成熟，支持深/浅双主题与双轴时序曲线，开发构建速度快 |
| 模拟设备 | Python 3.12 + `paho-mqtt` | 跨平台零编译，模拟真实温湿度漂移与约每 10 分钟一次小尖峰，支持 MQTT/HTTP 双模式 |

---

## 3. 仓库目录结构

```text
smart-hardware-platform/
├── backend/                  # Spring Boot 3 后端（含建表 SQL、单元测试、一键启动脚本、README）
│   └── src/main/resources/db/schema.sql
├── frontend/                 # Vue 3 + Element Plus + ECharts 看板（含一键启动脚本、README）
├── simulator/                # Python DHT11 模拟设备（含一键启动脚本、README）
├── firmware/                 # 第 2 阶段嵌入式代码预留目录（本阶段留空，仅含说明 README）
├── docs/
│   ├── PHASE1-BRIEF.md       # 第 1 阶段任务书
│   └── phase1-verify.md      # 第 1 阶段真实运行验证报告
├── docker-compose.yml        # Windows 台式机一键拉起 EMQX + MySQL 8 + Redis 7
├── .env.example              # 环境变量模板（仅含占位符，不含真实密码）
├── .gitignore                # 忽略 .env、target/、node_modules/、.venv/、*.log 等
└── README.md                 # 本文件
```

---

## 4. 数据库设计（第 1 阶段）

完整建表语句见 [schema.sql](file:///home/hatch/workspace/smart-hardware-platform/backend/src/main/resources/db/schema.sql)：

| 表名 | 核心字段 | 关键索引与说明 |
| --- | --- | --- |
| `device` | `id`, `device_id`, `name`, `location`, `status`, `last_seen` | `uk_device_id(device_id)`，记录设备元数据与最近心跳，默认预置 `DEV-001` |
| `telemetry` | `id`, `device_id`, `temperature`, `humidity`, `recorded_at`, `created_at` | `uk_device_recorded(device_id, recorded_at)` 去重兼范围索引；`idx_recorded_at(recorded_at)` |
| `alert` | `id`, `device_id`, `metric`, `value`, `threshold`, `level`, `status`, `triggered_at` | 第 1 阶段仅建表，第 2 阶段启用告警规则与推送 |

---

## 5. REST 接口总览

统一返回格式：`{"code":0,"msg":"ok","data":{...}}`

| 接口 | 说明 |
| --- | --- |
| `POST /api/telemetry` | HTTP 备用上报，请求体同 MQTT Payload |
| `GET /api/devices` | 设备列表及实时在线状态（90 秒未上报判 `offline`） |
| `GET /api/devices/latest` | 每台设备最新一条数据及上一条数值（用于前端趋势箭头） |
| `GET /api/devices/{deviceId}/history?start=&end=` | 按时间范围查询历史曲线（默认近 1 小时） |
| `GET /api/devices/{deviceId}/recent?limit=20` | 查询最新 20 条记录 |
| `GET /api/stats?deviceId=` | 当日最高 / 最低 / 平均温湿度与采样数 |
| `GET /api/system/status` | 后端 MQTT 订阅状态与 Redis 连通状态 |

---

## 6. 本地运行步骤

### 准备环境变量（必做）

```bash
cp .env.example .env
# 编辑 .env，将 DB_PASS=<your-password> 替换为你的本地 MySQL 密码（切勿提交 .env）
```

### 方式 A：Linux 本机服务版（apt 安装 MySQL + Redis + Mosquitto）

```bash
# 1. 确认基础服务运行中（3306 / 6379 / 1883）
# 2. 导入建表脚本（首次）
set -a && source .env && set +a
mysql -h "$DB_HOST" -P "$DB_PORT" -u "$DB_USER" -p"$DB_PASS" "$DB_NAME" < backend/src/main/resources/db/schema.sql

# 3. 终端 1：启动 Spring Boot 后端（http://localhost:8080）
cd backend && ./start.sh

# 4. 终端 2：启动 Python 模拟设备（每 5 秒上报 DEV-001）
cd simulator && ./start.sh

# 5. 终端 3：启动 Vue 3 实时看板（http://localhost:5173）
cd frontend && ./start.sh
```

### 方式 B：Windows 台式机 Docker 版（EMQX + MySQL 8 + Redis 7）

```powershell
# 1. 在仓库根目录一键拉起 MySQL 8（自动执行 schema.sql）、Redis 7、EMQX
docker compose up -d

# 可选：浏览器访问 EMQX 控制台 http://localhost:18083 查看 MQTT 连接与主题流量

# 2. 终端 1：启动后端
cd backend
.\start.bat

# 3. 终端 2：启动模拟设备
cd simulator
.\start.bat

# 4. 终端 3：启动前端看板（http://localhost:5173）
cd frontend
.\start.bat
```

### 子服务独立文档

- 后端文档：[backend/README.md](file:///home/hatch/workspace/smart-hardware-platform/backend/README.md)
- 前端文档：[frontend/README.md](file:///home/hatch/workspace/smart-hardware-platform/frontend/README.md)
- 模拟器文档：[simulator/README.md](file:///home/hatch/workspace/smart-hardware-platform/simulator/README.md)
- 固件预留说明：[firmware/README.md](file:///home/hatch/workspace/smart-hardware-platform/firmware/README.md)
- 第 1 阶段实测验证报告：[docs/phase1-verify.md](file:///home/hatch/workspace/smart-hardware-platform/docs/phase1-verify.md)

---

## 7. 阶段规划（边界清晰，不越界）

- **第 1 阶段（已完成）**：模拟设备 → MQTT/HTTP → Spring Boot → MySQL → Vue 3 看板端到端骨架、校验与去重单测、30 分钟零丢包实测验证。
- **第 2 阶段（后续）**：STM32F103 + DHT11 + ESP-01S 真实硬件接入、Redis 缓存优化、基于 `alert` 表的阈值告警引擎、WebSocket 推送评估。
- **第 3 阶段（后续）**：多设备管理、压测量化报告、云端部署与答辩演示材料整理。
