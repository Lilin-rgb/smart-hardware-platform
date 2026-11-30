# 智能硬件数据平台 — 第 1 阶段任务书（MVP 骨架跑通）

> 执行者：Antigravity CLI（agy）。一次只做本阶段，不要超前做第 2、3 阶段。
> 工作目录：本仓库根目录。先读根目录的 `README.md`（如有）和本文件，做完再总结验证结果。
> 遇到不确定的常规选择自己定，并在总结里说明理由；涉及花钱、绑卡、改硬件接线的事一律停下，不要擅自做。

## 1. 项目一句话

STM32F103 采集 DHT11 温湿度 → ESP-01S WiFi 上云 → Spring Boot 后端存储/查询 → Vue 看板实时展示。
本项目同时是**校招 Java 后端求职项目**和**2027 届本科毕业设计**，代码与文档都要达到毕设标准：能跑通、能量化、能在答辩和面试里讲清。

## 2. 本阶段目标（只做这些）

一条不需要真实硬件也能跑通的端到端链路：

```
模拟设备（Python）→ MQTT → Spring Boot 后端 → MySQL → Vue 看板（实时数据 + 历史曲线）
```

验收标准：
- 模拟器持续发数 30 分钟不断档，后端入库无丢失（用 SQL 行数证明）。
- 看板能看到实时温湿度、历史曲线（可按时间范围查）、设备在线状态。
- 后端提供 HTTP 上报接口作为备用链路（MQTT 不可用时可切 HTTP）。
- 前后端、模拟器各有独立 README 和一键启动说明；根 README 写清架构、链路和本地运行步骤。

## 3. 技术栈（已定，不要换）

- 后端：Java 17 + Spring Boot 3.2.x + Maven + MyBatis-Plus；MySQL 8；Redis（本阶段只接通，不用做缓存逻辑，那是第 2 阶段）。
- MQTT Broker：本机验证用 Mosquitto（已装）；另给一份 `docker-compose.yml`（EMQX + MySQL + Redis），供 Windows 台式机用 Docker 时一键拉起。两种 Broker 都要能工作，说明选型理由。
- 前端：Vue 3 + Vite + TypeScript + Element Plus + ECharts + Axios。Node 24 可用。
- 模拟器：Python 3.12 标准库 + `paho-mqtt`，模拟一台 DHT11 设备，每 5 秒发一次数据，温度在 22–28°C 之间缓慢漂移、湿度在 45–65% 之间缓慢漂移，偶尔（约每 10 分钟一次）来一个小尖峰，用于后面验证告警链路是否灵敏。
- 嵌入式代码（`firmware/`）本阶段不做，留空目录 + 一句 README 说明（硬件代码是第 2 阶段，且接线烧录由用户手动做）。

## 4. 目录结构

```
smart-hardware-platform/
├── backend/            Spring Boot（Maven 多模块不用，单模块即可）
├── frontend/           Vue 3 + Vite
├── simulator/          Python 模拟设备
├── firmware/           本阶段留空（README 说明即可）
├── docs/               本文件与后续设计文档
├── docker-compose.yml  EMQX + MySQL + Redis（Windows 用）
├── .env.example        所有密码/密钥只放占位符
├── .gitignore          覆盖 .env、target/、node_modules/、*.log
└── README.md           总 README（架构图用文字/表格画，不要贴假图）
```

## 5. 后端详细要求

- 表（MySQL，建表 SQL 放 `backend/src/main/resources/db/`，并写进文档）：
  - `device`：id、device_id（唯一，如 `DEV-001`）、name、location、status（online/offline）、last_seen。
  - `telemetry`：id、device_id、temperature、humidity、recorded_at（设备时间戳）、created_at。
  - `alert`：本阶段只建表，不写告警逻辑（第 2 阶段）。
- MQTT 订阅：主题 `device/+/telemetry`，Payload 为 JSON `{"deviceId":"DEV-001","temperature":25.3,"humidity":58.2,"timestamp":1732900000000}`；用 Eclipse Paho（`org.eclipse.paho.client.mqttv3`）接入。
- 数据校验（写单元测试覆盖）：温度 −40–80°C、湿度 0–100%，超范围丢弃并记日志；空值丢弃；同一 deviceId + timestamp 重复上报去重（唯一索引 + 捕获异常）。
- REST 接口（统一返回 `{"code":0,"msg":"ok","data":{...}}`，全局异常处理）：
  - `POST /api/telemetry`（HTTP 备用上报，字段同 MQTT Payload）
  - `GET /api/devices/latest`（每台设备最新一条）
  - `GET /api/devices/{deviceId}/history?start=&end=`（时间范围查历史）
  - `GET /api/devices`（设备列表 + 在线状态；90 秒未上报即判 offline）
  - `GET /api/stats?deviceId=`（当日最大/最小/平均温湿度）
- 配置：数据库、MQTT、Redis 连接信息全部走 `application.yml` + 环境变量占位符，**不要把真实密码写进代码**；本地开发默认连本机 Mosquitto（1883）、MySQL（3306）、Redis（6379）。

## 6. 前端详细要求（界面要好看，这是明确要求）

参考对象（设计语言照着学，不要照搬代码）：
- Daymychen/art-design-pro（Vue 3 + Vite + TS + Element Plus，6k star，注重体验与视觉设计）。
- ashutoshswamy/nodemcu-dht11（DHT11+MQTT 实时看板：实时指标卡片、30 分钟滚动曲线、min/max/mean 统计、数据包日志、连接诊断、浅色/深色切换）。

页面（单页看板 + 顶部导航，先做这一个页面，做好）：
- 顶部：项目名「智能硬件数据平台」、设备选择器、浅色/深色切换、MQTT 连接状态灯。
- 实时指标卡片：温度、湿度两张大卡片，带数值、单位、趋势箭头（相对上一条是升是降）、更新时间；另加一张「设备状态」卡（在线/离线、上次上报时间）。
- 历史曲线：ECharts 折线图，温度湿度双轴，可按时间范围查（近 1 小时 / 6 小时 / 24 小时 / 自定义）。
- 统计条：当日最高/最低/平均温湿度。
- 最近数据表：最新 20 条记录。
- 设计要求：Element Plus 基础上做一套统一视觉（主色、圆角、间距、卡片阴影），深色模式要真正可用，不要只换背景色；移动端能看，不要求完美适配。
- 数据刷新：每 5 秒轮询最新接口；曲线按所选范围刷新。先轮询，不用 WebSocket（第 2 阶段再评估）。

## 7. 模拟器要求

- `simulator/simulator.py`：可配置 deviceId、Broker 地址、上报间隔；断线自动重连；每次上报打印一行日志。
- `simulator/requirements.txt`、`simulator/README.md`（怎么装、怎么跑、怎么停）。

## 8. 硬性要求（违反即返工）

1. 分阶段交付，只做第 1 阶段；不要一次性把三个阶段全写完。
2. 代码写中文注释，关键逻辑讲清为什么这么写；不要用用户看不懂的炫技写法（他要在面试和答辩里讲清每一行核心代码）。
3. **不要编造测试数据、运行结果和性能数字**；所有数字必须来自真实运行，或明确标注为“估算”。
4. 不要把任何密码、密钥、Token 写进代码或文档，用环境变量或 `.env`（并加入 `.gitignore`）。
5. 部署和运行优先用免费/免卡方案；任何需要绑卡、付费的操作先停下。
6. 每一步先说明要做什么、改哪些文件、预期结果是什么，做完再总结验证结果；交付时附一张“本次改了什么 + 怎么验证”的清单。
7. 不要推荐任何需要 Mac 的工具链（用户只有 Windows 台式机 + 笔记本）。

## 9. 本阶段结束时必须交付

1. 能运行的代码（后端 + 前端 + 模拟器），每个服务有独立 README 和一键启动说明。
2. 根 README：系统架构、数据链路、技术选型及理由、如何本地运行（本机 apt 服务版 + Windows Docker 版）。
3. 验证报告（写进根 README 末尾或 `docs/phase1-verify.md`）：真实运行证据——后端启动日志关键行、模拟器日志、MySQL 行数查询结果、看板接口 curl 结果。不要只写“完成了”。
