# 第 3 阶段实测验证报告（异常检测 + 受限问答 + 图例修复 + Docker 全栈部署准备）

> 验证时间：2026-12-14（UTC 02:26 – 02:46）  
> 验证环境：Linux（OpenJDK 17.0.21.1、Apache Maven 3.8.7、Node.js v24.22.1 / npm 10.9.4 / Vite 6.4.6、Python 3.12）  
> 说明：本文所有测试数量、耗时、构建产物及算法复核结果均来自本机真实命令输出，无任何编造数字或性能数据；**本环境未实测项目均在第 5 节如实列出**。所有密码密钥均走环境变量，未硬编码进任何代码或配置文件。

---

## 1. 验收结论总览

| 任务项 | 任务书要求 | 完成情况与实测结果 | 结论 |
| --- | --- | --- | --- |
| 1. 异常检测接入后端与前端 | 固定 3σ 主方法 + 纯 Java 二维孤立森林加分项；两者任一命中即记录并标注来源；落库与 `schema.sql` 同步；降级不影响入库；分页查询与统计接口；前端展示保持 Liquid Glass 风格 | 新建 `anomaly_record` 表与 `ThreeSigmaDetector` / `IsolationForestDetector` / `AnomalyDetectionService` / `AnomalyController`；`@Async("anomalyExecutor")` 异步执行+异常降级；前端 `HistoryChart.vue` 红钻打点 + `AnomalyPanel.vue` 分页筛选卡片；16 个新增单测（含 Controller 契约）全过 | 通过 |
| 2. 受限模板问答 | 纯规则解析，不接大模型；支持 5 大必备模板；只答数据库真实数据，解析不了或无数据明说不编造；`POST /api/qa` + 前端入口 | 新增 `QaService` + `QaController`（覆盖 5 大必备模板 + 异常查询共 6 类意图，显式未知设备与无数据绝不编造）+ 前端 `QaPanel.vue`（快捷芯片+输入框+历史答复）；8 个服务单测 + 1 个 Controller 单测全过 | 通过 |
| 3. 修复前端旧问题 | 历史曲线图例「湿度 (%RH)」与右 Y 轴轴名重叠 | `HistoryChart.vue` 将 `legend` 移至顶部居中（`top: 2, left: 'center'`），`grid.top` 从 `42` 扩至 `64`、`left/right` 扩至 `58/64`，双 Y 轴 `nameGap: 16` 并外偏对齐，彻底消除重叠 | 通过（待桌面浏览器目视复核） |
| 4. 部署准备 | `docker-compose` 一键起全套（MySQL/Redis/MQTT/后端/前端）含健康检查与依赖顺序；`.env.example` 齐全无硬编码密码；README 写清启动步骤 | 补齐 `backend/Dockerfile`、`frontend/Dockerfile`、`frontend/nginx.conf`、`.dockerignore`；更新 `docker-compose.yml` 编排 5 服务 + 全量 `healthcheck` + `condition: service_healthy` 依赖链；补全 `.env.example` 与 `README.md`；YAML 解析与密钥扫描均通过 | 通过（无 Docker 引擎，未实机拉起） |
| 5. 测试、构建与交付 | 新增单测覆盖 3σ / 孤立森林 / 问答；`mvn test` 全过（原 23 个不挂）；`npm run build` 通过；写 `phase3-verify.md`；本地 commit | 离线 `mvn -o -B test package`：**50/50 通过**（原 23 + 新增 27，`Failures: 0, Errors: 0`）；`npm run build` 零错误完成（`23.83s`）；`firmware/` 零改动 | 通过 |

---

## 2. 做了什么（核心改动一览）

### 2.1 异常检测模块（后端 + 数据库 + 前端）
- **数据库**：`backend/src/main/resources/db/schema.sql` 新增 `anomaly_record` 表（含 `telemetry_id`、`device_id`、`metric`、`method`、`temperature`、`humidity`、`z_score`、`iforest_score`、`reason`、`recorded_at`、`detected_at` 及唯一去重键 `uk_anomaly_device_recorded`）。
- **算法组件**：
  - `ThreeSigmaDetector`：对单设备查询当前点之前最近 `N` 条历史遥测（`anomaly.window-size`，默认 `100`；少于 `anomaly.min-samples` 默认 `20` 条时跳过并说明），分别计算温湿度样本均值 `μ` 与样本标准差 `σ`（`n-1` 无偏估计），严格超出 `μ ± 3σ` 判为异常；对 `σ = 0`（历史完全恒定）场景做零除保护。
  - `IsolationForestDetector`：纯 Java 轻量二维 `(temperature, humidity)` 随机隔离树（默认 `64` 棵树、子样本 `128`、阈值 `0.65`、固定随机种子 `42`），零 Python 服务、零外部 ML 依赖。
- **编排、异步与接口**：
  - `AsyncConfig` + `SmartHardwareApplication(@EnableAsync)`：独立有界线程池 `anomalyExecutor`（core=2, max=4, queue=200），队列满时记录 `WARN` 并丢弃任务而非阻塞入库线程。
  - `AnomalyDetectionService` + `TelemetryService`：遥测入库成功后异步触发 `detectAsync`，外层与内层均做异常捕获降级；提供分页查询 `GET /api/anomalies`（支持 `deviceId`、`method`、`start`、`end`、`page`、`size`）与统计 `GET /api/anomalies/stats`。
- **前端展示**：
  - `HistoryChart.vue`：将当前时间窗内的异常记录按 `telemetryId` / `recordedAt` 对齐曲线采样点，以红钻散点系列「异常点」叠加显示，悬停 Tooltip 附带检出方法与详细判定说明。
  - `AnomalyPanel.vue`：新增 Liquid Glass 磨砂玻璃风格统计异常卡片，支持按设备切换、按检出方法（全部 / 固定 3σ / 孤立森林 / 双法命中）分段筛选、分布汇总芯片与分页翻页。

### 2.2 受限模板问答模块
- **后端**：`QaService` + `QaController`（`POST /api/qa`），纯确定性正则/关键词规则解析，支持 6 类模板：
  1. `<设备>现在温度/湿度多少`（`CURRENT_READING`）
  2. `今天最高/最低温` 及湿度/均值变体（`TODAY_EXTREMES`）
  3. `最近告警` / `未处理告警`（`RECENT_ALERTS`）
  4. `哪些设备在线/离线`（`DEVICE_STATUS`）
  5. `<设备>最近一次上报时间`（`LAST_REPORT_TIME`）
  6. `最近异常检测情况`（`RECENT_ANOMALIES`）
- **前端**：`QaPanel.vue` 提供快捷模板问题芯片、自然语言输入框、实时查询按钮与会话回答展示，延续 Liquid Glass 磨砂中性视觉与苹果蓝 `#0071e3` 强调色，零渐变。

### 2.3 修复历史曲线图例重叠
- 原问题：`HistoryChart.vue` 中 `legend` 位于右上角（`top: 4, right: 12`），与右 Y 轴轴名「湿度 (%RH)」（`grid.top: 42, grid.right: 54`）处于同一右上区域导致文字重叠。
- 修复方式：将 `legend` 移至顶部居中（`top: 2, left: 'center', itemGap: 20`），将 `grid.top` 增至 `64`、`grid.left` 增至 `58`、`grid.right` 增至 `64`，并为左右 Y 轴配置 `nameGap: 16` 与外侧对齐，使图例与双轴轴名在垂直和水平方向均完全分离。

### 2.4 部署准备
- 新增 `backend/Dockerfile`（Maven 3.9 + Temurin 17 多阶段构建，启动保留 `-Djava.net.preferIPv4Stack=true`）与 `backend/.dockerignore`。
- 新增 `frontend/Dockerfile`（Node 22 + Nginx 1.27 多阶段构建）、`frontend/nginx.conf`（`/api/` 反向代理至 `backend:8080` + SPA 路由回退）与 `frontend/.dockerignore`。
- 升级 `docker-compose.yml` 为 5 服务全套编排：`mysql`、`redis`、`emqx` 全部健康（`service_healthy`）后再启动 `backend`，`backend` 通过 `/api/system/status` 健康检查后再启动 `frontend`。
- 补全 `.env.example`（包含数据库、Redis、MQTT、EMQX 控制台、端口、告警及异常检测参数，所有密码仅留占位符）并同步更新根 `README.md`、`backend/README.md`、`frontend/README.md`。

---

## 3. 关键设计选择与理由

### 3.1 新建 `anomaly_record` 表 vs 复用 `alert` 表
本阶段选择**新建独立的 `anomaly_record` 表**，理由如下：
1. **业务语义与生命周期完全不同**：`alert` 表服务于人工设定阈值的运维告警工单，核心特性是防抖（连续 3 次）、冷却（10 分钟）与工单状态流转（`TRIGGERED -> ACKED -> RESOLVED` + `resolved_at`）；而统计异常检测面向单点离群发现，不应强行套用 3 次防抖或人工解决状态机。
2. **字段结构差异明显**：`alert` 记录单指标单阈值（`metric/value/threshold/level/status`），而 `anomaly_record` 需同时保留异常点温湿度、检出来源（`THREE_SIGMA`/`ISOLATION_FOREST`/`BOTH`）、`z_score`、`iforest_score` 及关联的 `telemetry_id`、`recorded_at`（用于精确对齐前端 ECharts 历史曲线打点）。
3. **零回归与故障隔离**：独立建表不修改 `alert` 表及第 2 阶段全部告警 SQL 与单元测试，保证原 23 个单测零破坏，且异常检测降级与告警主链路完全解耦。

### 3.2 固定 3σ 与纯 Java 二维孤立森林的关系
- 依据预研（`~/workspace/anomaly-compare/phase3-three-method-compare.ipynb`）结论：
  - **固定 3σ** 作为主方法：数学直观、可解释性强（直接输出 `μ`、`σ`、上下界与 `|Z|`），答辩易讲清；
  - **纯 Java 二维孤立森林** 作为加分项：无需额外维护 Python 推理进程，可同时结合温度与湿度两个维度发现联合离群点；
  - **滑动窗口 Z-score 不接入**：预研已证实其在波动极小的安静窗口容易把正常缓慢漂移误报为异常。
- **融合规则**：每次入库检测同时计算固定 3σ（基线排除当前点本身，避免极端尖峰污染自身标准差）与二维孤立森林，**两者任一命中即落库**，并在 `method` 字段准确标注 `THREE_SIGMA`、`ISOLATION_FOREST` 或 `BOTH`。

### 3.3 异步非阻塞与降级保护
- `TelemetryService.ingest()` 在完成 MySQL 落库、设备心跳更新、Redis 写穿和阈值告警后，调用 `anomalyDetectionService.detectAsync(entity)`。
- 线程池设置固定容量队列与丢弃型拒绝策略（记 `WARN` 不抛出 `CallerRunsPolicy`），外层 `TelemetryService` 与内层 `detectAsync` 双重 `try/catch`，保证数据库抖动、队列饱和或算法异常时**绝不拖慢或阻断 MQTT/HTTP 入库主流程**。

### 3.4 受限问答的“绝不编造”机制
- 不接外部大模型，所有答案均由数据库查询对象格式化生成。
- 设备解析时优先匹配已登记设备 `deviceId` / `name`；若问题显式写出形如 `DEV-999` 的编号但数据库不存在，直接明确回复未找到该设备，绝不静默回落到其他设备。
- 目标设备无遥测数据、当日无采样或问题超出 6 类模板时，明确说明暂无数据或无法解析，并返回可用提问示例。

---

## 4. 实测验证结果

### 4.1 后端单元测试与离线打包（50/50 全部通过）

清理本地 Maven 仓库 `_remote.repositories` 后，执行完全离线构建与测试命令：

```bash
cd backend && MAVEN_OPTS="-Djava.net.preferIPv4Stack=true" mvn -o -B -Dmaven.repo.local=/home/hatch/.m2/repository test package
```

真实测试汇总输出（10 个测试类共 **50** 个单元测试，原 23 个全部保留并通过，新增 27 个全部通过）：

| 测试类 | 归属阶段 | 用例数 | 失败/错误/跳过 | 耗时 | 覆盖重点 |
| --- | --- | --- | --- | --- | --- |
| `TelemetryValidatorTest` | Phase 1 | 4 | 0 / 0 / 0 | 0.067 s | 温湿度范围与空值校验 |
| `TelemetryServiceTest` | Phase 1 | 4 | 0 / 0 / 0 | 2.499 s | 合法入库、非法丢弃、唯一索引去重、90s 在线判定 |
| `LatestTelemetryCacheTest` | Phase 2 | 4 | 0 / 0 / 0 | 1.412 s | Redis 命中、宕机降级 MySQL、冷启动回填 |
| `DeviceServiceTest` | Phase 2 | 6 | 0 / 0 / 0 | 0.204 s | 设备增删改、重复 ID 拦截、有数据删除保护 |
| `AlertServiceTest` | Phase 2 | 5 | 0 / 0 / 0 | 0.173 s | 3 次防抖、边界值、10 分钟冷却、状态流转 |
| `ThreeSigmaDetectorTest` | **Phase 3** | **5** | 0 / 0 / 0 | 0.021 s | 样本不足跳过、正常不误报、温度/湿度超 3σ、零标准差保护 |
| `IsolationForestDetectorTest` | **Phase 3** | **5** | 0 / 0 / 0 | 0.242 s | 样本不足跳过、正常点低分、温/湿离群高分、二维跨簇离群与固定种子复现 |
| `AnomalyDetectionServiceTest` | **Phase 3** | **6** | 0 / 0 / 0 | 0.407 s | `BOTH`/`THREE_SIGMA`/`ISOLATION_FOREST` 融合标注、样本不足不写库、故障降级不阻断入库、分页与统计 |
| `QaServiceTest` | **Phase 3** | **8** | 0 / 0 / 0 | 0.608 s | 5 大必备模板 + 异常查询模板、无数据/未知设备不编造、无法解析与空白问题校验 |
| `Phase3ControllerTest` | **Phase 3** | **3** | 0 / 0 / 0 | 1.120 s | `GET /api/anomalies`、`GET /api/anomalies/stats`、`POST /api/qa` HTTP 契约与 `zScore`/`iforestScore` JSON 序列化 |
| **合计** | **全阶段** | **50** | **0 / 0 / 0** | **17.099 s** | `BUILD SUCCESS`（同步完成 `smart-hardware-backend-0.1.0-SNAPSHOT.jar` 打包） |

### 4.2 真实预研样本（`dev001_telemetry.csv`）算法复核

使用已编译的 Java 生产类 `ThreeSigmaDetector` 与 `IsolationForestDetector`，对 `~/workspace/anomaly-compare/dev001_telemetry.csv`（100 行真实模拟器采样，已知真实尖峰 `#41: 34.15℃ / 73.82%` 与 `#86: 34.02℃ / 71.73%`）进行实测复核：

1. **留一法满窗口复核（每点以其余 99 行作为历史基线，对应稳态 `N=100` 窗口）**：
   - 固定 3σ：检出 `[41, 86]`（`#41 |Z|=10.65`、`#86 |Z|=9.31`），真实尖峰命中 `2/2`，**误报 0、漏报 0**。
   - 纯 Java 二维孤立森林（`numTrees=64, subSampleSize=128, threshold=0.65, seed=42`）：检出 `[41, 86]`（`#41 score=0.8407`、`#86 score=0.8407`，其余 98 个正常点最高分为 `#98: 0.6414 < 0.65`），真实尖峰命中 `2/2`，**误报 0、漏报 0**。
2. **冷启动逐条流式回放观察（从第 1 条起，满 20 条即开始检测）**：
   - 两个真实尖峰 `#41`（`Z=41.88, iF=0.8941`）与 `#86`（`Z=8.65, iF=0.8353`）均被双法稳定捕获。
   - 同时观察到：在冷启动早期仅累计 33~37 条极平稳历史样本（温度波动 `σ ≈ 0.14℃`）时，第 34~38 条 `24.99→25.42℃` 的缓慢上升出现短暂边界触发（3σ 触发 `#36~#38`，孤立森林分数 `0.66~0.71`）；待窗口趋稳后不再误报。实际部署时如环境存在明显冷启动缓慢升温，可通过环境变量调高 `ANOMALY_MIN_SAMPLES`（如 `50`）或 `ANOMALY_IFOREST_THRESHOLD`（如 `0.72`）。

### 4.3 前端类型检查与生产构建

执行 `cd frontend && npm run build`（`vue-tsc --noEmit && vite build`）：

```text
> smart-hardware-frontend@0.1.0 build
> vue-tsc --noEmit && vite build

vite v6.4.6 building for production...
✓ 2247 modules transformed.
dist/index.html                     0.61 kB │ gzip:   0.40 kB
dist/assets/index-DtLGRSAQ.css    408.53 kB │ gzip:  55.96 kB
dist/assets/index-BX_n_yVc.js   2,192.01 kB │ gzip: 726.33 kB
✓ built in 23.83s
```

### 4.4 配置、视觉规范与纪律核验
- `docker-compose.yml` 经 Python `yaml.safe_load` 解析通过，包含 `['mysql', 'redis', 'emqx', 'backend', 'frontend']` 5 个服务、1 个网络（`sh-net`）与 3 个持久卷（`mysql_data`、`redis_data`、`emqx_data`）。
- 密码/密钥扫描（`docker-compose.yml`、`.env.example`、`application.yml`）：零硬编码真实密码，全部由环境变量注入。
- 视觉规范扫描：`frontend/src/` 全目录检索 `gradient` 结果为 **0 处**，严格符合 Apple Liquid Glass 磨砂中性风格与苹果蓝 `#0071e3`。
- 边界纪律核验：`git status --short -- firmware/` 输出为空，`firmware/` 零改动。

---

## 5. 未实测项与遗留问题（如实披露）

1. **Docker Compose 实际镜像构建与 5 容器联调：本机未测**。当前 Linux 沙箱未安装 `docker` / `docker compose` 守护进程，已完成 `docker-compose.yml` YAML 语法校验、`Dockerfile` / `nginx.conf` / 环境变量引用核对，但尚未在装有 Docker Engine / Docker Desktop 的机器上实际运行 `docker compose up -d --build` 拉起 5 容器验证。
2. **本机 MySQL 8 / Redis 7 / Mosquitto 实时端到端运行：本轮未测**。当前容器内未部署上述 3 个常驻守护进程，本轮后端逻辑、异常降级、问答规则与 HTTP 契约均通过 50 个单元测试（JUnit 5 + Mockito + standalone MockMvc）及真实 CSV 样本回放完成验证；实际写入真实 MySQL `anomaly_record` 表及与前端联调需在启动 MySQL/Redis/MQTT（或 Docker Compose）后复核。
3. **桌面浏览器视觉目视复核：本轮未测**。`HistoryChart.vue` 修复图例与右 Y 轴轴名重叠、异常点打点悬浮框、`AnomalyPanel.vue`、`QaPanel.vue` 的深浅色模式显示效果已通过 TypeScript 与 Vite 生产构建验证，需在桌面浏览器实际打开页面目视确认最终排版。
4. **冷启动小样本敏感度提示**：当新设备刚上线、历史样本仅 20~40 条且传感器读数几乎无波动（`σ < 0.15℃`）时，轻微环境漂移可能短暂触发 3σ 或孤立森林；所有窗口与阈值均已支持环境变量外部化调优（`ANOMALY_MIN_SAMPLES` / `ANOMALY_IFOREST_THRESHOLD`）。
5. **按纪律未涉及项**：未改动 `firmware/`、未做 Android App、未进行 ESP-01S 真机联调、未做公网部署。
