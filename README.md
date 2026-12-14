# 智能硬件数据平台（Smart Hardware Platform）

> **一句话简介**：STM32F103 采集 DHT11 温湿度 → ESP-01S WiFi / 模拟器 MQTT 上云 → Spring Boot 后端存储/缓存/告警/统计异常检测/受限问答 → Vue 3 Liquid Glass 实时监控看板 → Docker Compose 全套一键编排。  
> 当前已完成 **第 3 阶段（固定 3σ + 纯 Java 孤立森林异常检测、受限模板问答、历史曲线图例修复、Docker 全栈部署准备）**。

---

## 1. 系统架构与数据链路

```text
           ┌───────────────────────────────────────────────────────────┐
           │ 数据采集端（二选一 / 共用统一 JSON Payload 与主题）         │
           │  1) Python 模拟设备：simulator/simulator.py（断网落盘补发） │
           │  2) STM32F103 + DHT11：firmware/（ESP-01S 或串口直连桥接） │
           └───────────────────┬──────────────────────────┬────────────┘
                  主链路 MQTT  │                          │ 备用链路 HTTP POST
       device/{id}/telemetry   │                          │ /api/telemetry
                               ▼                          │
                 ┌────────────────────────┐               │
                 │  MQTT Broker (1883)    │               │
                 │  本机 Mosquitto /      │               │
                 │  Docker 版 EMQX 5.8    │               │
                 └─────────────┬──────────┘               │
                               │ Eclipse Paho             │
                               ▼                          ▼
          ┌─────────────────────────────────────────────────────────────┐
          │            Spring Boot 3.2 后端服务 (:8080)                  │
          │  ┌─────────────────┐     ┌───────────────────────────────┐  │
          │  │ MqttSubscriber  │────▶│ TelemetryService.ingest()     │  │
          │  │ (断线自动重连)   │     │ 1. 合法范围与空值校验          │  │
          │  └─────────────────┘     │ 2. MySQL 唯一索引幂等去重      │  │
          │                          │ 3. 更新心跳 / 90s 在线判定     │  │
          │  ┌─────────────────┐     │ 4. Write-Through 写穿 Redis   │  │
          │  │ REST Controller │     │ 5. AlertService 阈值告警判定   │  │
          │  │ 设备/告警/异常   │     │ 6. 异步异常检测（3σ+孤立森林） │  │
          │  │ /受限问答(/qa)  │     └───────────┬────────────┬──────┘  │
          │  └────────┬────────┘                 │            │         │
          └───────────┼──────────────────────────┼────────────┼─────────┘
                      │ REST JSON                ▼            ▼
                      │ (5 秒轮询)    ┌──────────────────┐ ┌────────────────────┐
                      │              │ MySQL 8 (:3306)  │ │ Redis 7 (:6379)    │
                      │              │ device/telemetry │ │ device:{id}:latest │
                      │              │ alert/           │ │ TTL 60s（故障降级） │
                      │              │ anomaly_record   │ └────────────────────┘
                      ▼              └──────────────────┘
          ┌─────────────────────────────────────────────────────────────┐
          │    Vue 3 + Element Plus + ECharts Liquid Glass 看板 (:5173) │
          │  实时指标 · 当日统计 · 双轴曲线(异常打点) · 受限智能问答 ·    │
          │  统计异常检测面板 · 阈值告警中心 · 设备管理 · 深/浅双主题     │
          └─────────────────────────────────────────────────────────────┘
```

### 数据链路与可靠性设计

| 环节 | 实现方式 | 设计意图（答辩/面试要点） |
| --- | --- | --- |
| 主上报链路 | MQTT QoS 1，主题 `device/+/telemetry` | 轻量低功耗、支持设备断网重连，天然契合 ESP-01S 等嵌入式设备 |
| 备用上报链路 | `POST /api/telemetry`（与 MQTT 共用 `TelemetryService.ingest()`） | Broker 维护、端口受限或 STM32 串口直连桥接时，校验、缓存、告警与异常检测零重复 |
| 数据清洗校验 | 温度 `[-40, 80]℃`、湿度 `[0, 100]%`、空值丢弃并记日志 | 过滤 DHT11 偶发 CRC 异常/电源毛刺导致的脏数据 |
| 幂等去重 | MySQL 复合唯一索引 `uk_device_recorded(device_id, recorded_at)` + 捕获 `DuplicateKeyException` | 解决 MQTT QoS 1 重发、HTTP 重试或断网补发造成的重复入库 |
| 断网缓存补发 | 模拟器 `OfflineBufferQueue` 内存 FIFO + JSONL 落盘（`buffer_{deviceId}.jsonl`），恢复后按序补发 | 模拟边缘端弱网/断网 30 秒以上不丢数，配合后端唯一索引保证零丢包、零重复 |
| 在线状态判定 | `last_seen` 距今 ≤ 90 秒为 `online`，超时为 `offline` + 定时任务同步 DB | 兼顾查询实时性与数据库状态一致性 |

---

## 2. 核心功能设计

### 2.1 统计异常检测（第 3 阶段：`AnomalyDetectionService`）

依据预研对比实验结论（固定 3σ 与孤立森林零误报命中全部尖峰，滑动窗口 Z-score 在安静窗口易误报故不接入）：

- **主方法：固定 3σ（`ThreeSigmaDetector`）**：按设备取当前采样点之前的最近 `N` 条历史遥测（`ANOMALY_WINDOW_SIZE`，默认 `100`；少于 `ANOMALY_MIN_SAMPLES` 默认 `20` 条时不判定并记录样本不足说明），分别计算温度、湿度的均值 `μ` 与样本标准差 `σ`，超出 `μ ± 3σ` 即判为异常。
- **加分方法：纯 Java 二维孤立森林（`IsolationForestDetector`）**：零 Python 服务、零外部机器学习依赖，基于温度与湿度二维特征构建随机隔离树（默认 `64` 棵树、子样本 `128`、分数阈值 `0.65`），计算标准化孤立分数 `s(x, ψ) = 2^(-E(h(x))/c(ψ))`，可识别单维超界与温湿度二维联合离群点。
- **双方法融合策略**：两者**任一命中即落库** `anomaly_record` 表，并在 `method` 字段明确标注来源：`THREE_SIGMA`（仅 3σ）、`ISOLATION_FOREST`（仅孤立森林）或 `BOTH`（双法共同命中）。
- **异步非阻塞与降级保护**：遥测入库后通过独立有界线程池 `anomalyExecutor`（`@Async`）异步执行检测；线程池队列满或检测内部任何故障均捕获并记 `WARN` 降级，**绝不拖慢或影响遥测入库主流程**。

### 2.2 受限模板问答（第 3 阶段：`QaService` / `POST /api/qa`）

- 纯规则模板解析，**不接入任何大模型 API**，所有回答均严格取自 MySQL 真实查询结果。
- 支持意图：
  - `「<设备>现在温度/湿度多少」`
  - `「今天最高/最低温」`（及湿度/均值）
  - `「最近告警」`（含未处理告警筛选）
  - `「哪些设备在线/离线」`
  - `「<设备>最近一次上报时间」`
  - `「最近异常检测情况」`
- **不编造原则**：目标设备不存在、数据库无记录或超出模板范围的问题，一律明确说明无法回答并给出支持的提问示例。

### 2.3 阈值告警引擎（第 2 阶段：`AlertService`）

- 阈值全部外部化配置（默认温度 `0~35℃`、湿度 `20~85%RH`），边界值不算超限。
- 连续 `3` 次超限触发告警，触发后 `10` 分钟冷却期内不重复落库；超限幅度 `≤ 5` 为 `warning`，`> 5` 为 `critical`；状态流转 `TRIGGERED → ACKED → RESOLVED`。

### 2.4 Redis 热点缓存与降级（第 2 阶段：`LatestTelemetryCache`）

- Key：`device:{deviceId}:latest`（TTL `60s`），采用 Write-Through 写穿 + Cache-Aside 读取回填；Redis 宕机时仅记 `WARN` 自动回落 MySQL，恢复后自动回填。

### 2.5 设备管理与固件（第 2 阶段）

- 支持设备增删改查；`deviceId` 全局唯一，存在历史遥测数据的设备禁止删除（`code=40902`）。
- 嵌入式固件源码与接线文档见 [firmware/README.md](file:///home/hatch/workspace/smart-hardware-platform/firmware/README.md)（仅做交叉编译检查，尚未真机烧录）。

---

## 3. 技术栈

| 模块 | 技术栈 | 说明 |
| --- | --- | --- |
| 后端框架 | Java 17 + Spring Boot 3.2.12 + Maven | 企业校招主流 LTS 栈，与 MyBatis-Plus 3.5.x 兼容 |
| 持久层 | MyBatis-Plus 3.5.7 + MySQL 8.0 | 单表 CRUD + 历史范围、分页与聚合统计查询 |
| 缓存组件 | Redis 7（Spring Data Redis） | 热点最新值缓存（TTL 60s），支持无感降级 MySQL 与恢复回填 |
| MQTT 客户端/Broker | Eclipse Paho v3 + 本机 Mosquitto / Docker 版 EMQX 5.8 | 严格兼容 MQTT 3.1.1，代码零修改切换 |
| 异常检测与问答 | 纯 Java 3σ + 纯 Java 二维孤立森林 + 规则模板问答 | 轻量内嵌后端，无额外 Python 推理服务依赖 |
| 前端框架 | Vue 3 + Vite 6 + TypeScript + Element Plus + ECharts + Axios | Apple Liquid Glass 磨砂玻璃视觉，支持深/浅双主题 |
| 容器编排 | Docker Compose + Multi-stage Dockerfile + Nginx | MySQL / Redis / EMQX / 后端 / 前端全套一键编排与健康检查 |

---

## 4. 仓库目录结构

```text
smart-hardware-platform/
├── backend/                  # Spring Boot 3 后端（含 Dockerfile、异常检测、受限问答、单元测试）
│   ├── Dockerfile
│   └── src/main/resources/db/schema.sql
├── frontend/                 # Vue 3 Liquid Glass 看板（含 Dockerfile、nginx.conf、异常/问答组件）
│   ├── Dockerfile
│   └── nginx.conf
├── simulator/                # Python DHT11 模拟设备（含断网 JSONL 缓存按序补发）
├── firmware/                 # STM32F103 + DHT11 + ESP-01S 固件 C 源码与编译检查脚本
├── docs/
│   ├── PHASE1-BRIEF.md / phase1-verify.md
│   ├── PHASE2-BRIEF.md / phase2-verify.md
│   └── PHASE3-BRIEF.md / phase3-verify.md
├── docker-compose.yml        # 一键编排 MySQL 8 + Redis 7 + EMQX 5.8 + 后端 + 前端
├── .env.example              # 完整环境变量模板（无任何硬编码密码）
├── .gitignore
└── README.md
```

---

## 5. 数据库设计

完整建表语句见 [schema.sql](file:///home/hatch/workspace/smart-hardware-platform/backend/src/main/resources/db/schema.sql)：

| 表名 | 核心字段 | 关键索引与说明 |
| --- | --- | --- |
| `device` | `id`, `device_id`, `name`, `location`, `status`, `last_seen` | `uk_device_id(device_id)`，预置默认设备 `DEV-001` |
| `telemetry` | `id`, `device_id`, `temperature`, `humidity`, `recorded_at`, `created_at` | `uk_device_recorded(device_id, recorded_at)` 去重兼范围索引；`idx_recorded_at` |
| `alert` | `id`, `device_id`, `metric`, `value`, `threshold`, `level`, `message`, `status`, `triggered_at`, `resolved_at` | `idx_alert_device_time`、`idx_alert_status`，记录人工阈值告警与处理状态 |
| `anomaly_record` | `id`, `telemetry_id`, `device_id`, `metric`, `method`, `temperature`, `humidity`, `z_score`, `iforest_score`, `reason`, `recorded_at`, `detected_at` | `uk_anomaly_device_recorded`、`idx_anomaly_device_time`、`idx_anomaly_method`，记录 3σ / 孤立森林统计异常 |

---

## 6. REST 接口总览

统一返回格式：`{"code":0,"msg":"ok","data":{...}}`

| 接口 | 说明 |
| --- | --- |
| `POST /api/telemetry` | HTTP 备用上报（与 MQTT 共用校验、去重、缓存、告警与异步异常检测） |
| `GET /api/devices` | 设备列表及实时在线状态（90 秒未上报判 `offline`） |
| `POST /api/devices` | 新增设备（`deviceId` 唯一，重复返回 `code=40901`） |
| `PUT /api/devices/{deviceId}` | 编辑设备名称与部署位置 |
| `DELETE /api/devices/{deviceId}` | 删除设备（有遥测历史数据时拒绝删除，返回 `code=40902`） |
| `GET /api/devices/latest` | 每台设备最新一条数据及上一条数值（优先走 Redis，故障降级 MySQL 并回填） |
| `GET /api/devices/{deviceId}/history?start=&end=` | 按时间范围查询历史曲线（默认近 1 小时） |
| `GET /api/devices/{deviceId}/recent?limit=20` | 查询最新 20 条记录 |
| `GET /api/stats?deviceId=` | 当日最高 / 最低 / 平均温湿度、采样数及当日/未处理告警数 |
| `GET /api/alerts?deviceId=&status=&limit=20` | 阈值告警列表查询（支持按设备与状态过滤） |
| `POST /api/alerts/{id}/ack` | 确认告警（`TRIGGERED → ACKED`） |
| `POST /api/alerts/{id}/resolve` | 解决告警（`TRIGGERED / ACKED → RESOLVED`） |
| `GET /api/alerts/stats?deviceId=` | 当日告警数、未处理数、待确认数与已确认数 |
| `GET /api/anomalies?deviceId=&method=&start=&end=&page=1&size=20` | 分页查询统计异常检测记录（支持按设备、检出方法与时间筛选） |
| `GET /api/anomalies/stats?deviceId=` | 统计异常总数、今日异常数及 `THREE_SIGMA` / `ISOLATION_FOREST` / `BOTH` 分布 |
| `POST /api/qa` | 受限模板问答（请求体 `{"question":"...","deviceId":"可选"}`） |
| `GET /api/system/status` | 后端 MQTT 订阅状态与 Redis 连通状态 |

---

## 7. 启动步骤

### 7.1 准备环境变量（必做）

```bash
cp .env.example .env
# 编辑 .env，将所有 <your-...-password> 占位符替换为你的本地密码：
#   - DB_PASS（MySQL 应用账号密码）
#   - DB_ROOT_PASS（MySQL root 密码）
#   - REDIS_PASS（Redis 密码，本地无密码服务可留空）
#   - EMQX_DASHBOARD_PASS（EMQX 控制台登录密码）
# 切勿将 .env 提交到 Git！
```

### 7.2 方式 A：Docker Compose 一键启动全套服务（推荐）

`docker-compose.yml` 已包含 **MySQL 8、Redis 7、EMQX 5.8（MQTT Broker）、Spring Boot 后端、Vue 3 + Nginx 前端** 全套 5 个服务，配置了逐级健康检查（`mysql / redis / emqx` 健康 → 启动 `backend` → `backend` 健康 → 启动 `frontend`）：

```bash
# 1. 确认已完成 7.1 步骤并填写根目录 .env
# 2. 一键构建并后台拉起全套服务
docker compose up -d --build

# 3. 查看各容器健康状态（等待 5 个服务均为 healthy）
docker compose ps

# 4. 访问系统
#   - 实时监控看板：http://localhost:5173  （可通过 .env 中 FRONTEND_PORT 修改）
#   - 后端状态接口：http://localhost:8080/api/system/status
#   - EMQX 控制台： http://localhost:18083

# 5. （可选）启动 Python 模拟设备向 1883 端口灌入仿真温湿度数据
cd simulator && ./start.sh

# 6. 停止并清理容器（保留数据卷；如需清库可加 -v）
docker compose down
```

### 7.3 方式 B：本机原生开发模式（Linux / Windows）

```bash
# 1. 确保本机 MySQL 8 (:3306)、Redis 7 (:6379)、Mosquitto/EMQX (:1883) 已启动
#    （也可只拉起基础设施：docker compose up -d mysql redis emqx）

# 2. 导入建表脚本（首次）
set -a && source .env && set +a
MYSQL_PWD="$DB_PASS" mysql --default-character-set=utf8mb4 -h "$DB_HOST" -P "$DB_PORT" -u "$DB_USER" "$DB_NAME" < backend/src/main/resources/db/schema.sql

# 3. 终端 1：启动 Spring Boot 后端（注意：Linux 下务必通过 ./start.sh 启动，内置 -Djava.net.preferIPv4Stack=true）
cd backend && ./start.sh       # Windows 使用 .\start.bat

# 4. 终端 2：启动 Python 模拟设备
cd simulator && ./start.sh     # Windows 使用 .\start.bat

# 5. 终端 3：启动 Vue 3 前端开发服务器（http://localhost:5173）
cd frontend && ./start.sh      # Windows 使用 .\start.bat
```

### 子服务与验证文档

- 后端文档：[backend/README.md](file:///home/hatch/workspace/smart-hardware-platform/backend/README.md)
- 前端文档：[frontend/README.md](file:///home/hatch/workspace/smart-hardware-platform/frontend/README.md)
- 模拟器文档：[simulator/README.md](file:///home/hatch/workspace/smart-hardware-platform/simulator/README.md)
- 固件与硬件接线文档：[firmware/README.md](file:///home/hatch/workspace/smart-hardware-platform/firmware/README.md)
- 第 1 阶段实测验证报告：[docs/phase1-verify.md](file:///home/hatch/workspace/smart-hardware-platform/docs/phase1-verify.md)
- 第 2 阶段实测验证报告：[docs/phase2-verify.md](file:///home/hatch/workspace/smart-hardware-platform/docs/phase2-verify.md)
- 第 3 阶段实测验证报告：[docs/phase3-verify.md](file:///home/hatch/workspace/smart-hardware-platform/docs/phase3-verify.md)

---

## 8. 阶段规划

- **第 1 阶段（已完成）**：模拟设备 → MQTT/HTTP → Spring Boot → MySQL → Vue 3 看板端到端骨架、校验与去重单测。
- **第 2 阶段（已完成）**：阈值告警引擎、Redis 热点最新值缓存与降级回填、设备增删改查与删除保护、模拟器断网补发、STM32 固件代码交付。
- **第 3 阶段（已完成）**：固定 3σ + 纯 Java 二维孤立森林异常检测、受限模板问答、历史曲线图例重叠修复与异常打点、Docker Compose 全套一键编排与部署文档准备。
