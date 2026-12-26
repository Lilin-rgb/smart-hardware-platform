# 智能硬件数据平台 v5

STM32F103 读取 DHT11 温湿度，ESP-01S 通过 MQTT 发布数据。也可用 Python 模拟器演示。后端使用 Java 17、Spring Boot 3、MyBatis-Plus 和 Paho，将采样写入 MySQL 8，用 Redis 7 缓存最新值。Vue 3、TypeScript、Vite 和 ECharts 构成监控看板。

查看[本轮验收报告](REPORT-V5.md)、[登录页](docs/screenshots-v5/login.png)、[桌面看板](docs/screenshots-v5/dashboard.png)和[移动看板](docs/screenshots-v5/dashboard-mobile.png)。截图使用预置演示数据，无真机持续上报，因此显示“数据过期”。新库不会自动装入这些记录。

## 准备账号和环境

以下命令从仓库根目录执行。本机开发和 Docker Compose 两种启动方式任选一种。已有实例在运行时直接访问看板，避免重复占用端口。

首次配置时创建仅自己可读写的文件。已有 `.env` 时直接编辑，保留原值。

```bash
(umask 077 && cp -n .env.example .env)
chmod 600 .env
```

按[环境变量模板](.env.example)填写。启动脚本会在 Bash 中加载该文件，只使用可信内容。密码由环境变量提供，勿提交 `.env`，勿在 `VITE_` 变量中放入凭据。

| 固定账号 | 密码变量 | 权限 |
| --- | --- | --- |
| `admin` | `ADMIN_PASSWORD` | 可管理设备、修改阈值、处理告警、查看操作日志，也可查询、问答和导出 |
| `viewer` | `VIEWER_PASSWORD` | 可查询、问答和导出，不能改动业务数据或查看操作日志 |

两个密码各至少 12 位且互不相同，缺失或不合规时后端拒绝启动。会话默认空闲超时为 30 分钟（`SESSION_TIMEOUT`），过期后下一次受保护请求会返回登录页。

| 配置 | 填写方式 |
| --- | --- |
| MySQL | `DB_HOST=127.0.0.1`、`DB_PORT=3306`、`DB_NAME=smart_hardware`、`DB_USER=iot`，填写 `DB_PASS`。Compose 还需 `DB_ROOT_PASS` |
| Redis | `REDIS_HOST=127.0.0.1`、`REDIS_PORT=6379`，按服务配置填写 `REDIS_PASS`，无认证时留空 |
| MQTT | `MQTT_HOST=127.0.0.1`、`MQTT_PORT=1883`，按代理配置填写 `MQTT_USER`、`MQTT_PASS`。保持 `MQTT_TOPIC=device/+/telemetry` |
| 网络 | 本机后端用 `SERVER_PORT`，默认 8080。Vite 默认将同源 `/api` 转到该端口。若需覆盖，在 `VITE_API_TARGET` 中填含协议和端口的地址，末尾不加 `/api` |
| 容器 | 填写 `EMQX_DASHBOARD_PASS`。控制台密码和 MQTT 客户端认证独立。宿主机端口由 `BACKEND_PORT`、`FRONTEND_PORT` 控制，默认 8080、5173 |

## 本机开发

准备 JDK 17、Maven 3.9、Node.js 24 和 npm，确保 `java`、`mvn`、`node` 在执行路径中。启动本机 MySQL 8、Redis 7 和 Mosquitto 或 EMQX。先创建目标数据库，授权应用账号读写，建表时还需相应建表和外键权限。

首次使用或从 v3 升级前备份数据库，在目标库执行[建表脚本](backend/src/main/resources/db/schema.sql)。脚本保留 v3 的四张表，补建 `device_threshold` 和 `operation_log`。它不会创建或切换数据库。

```bash
(
  set -a
  source .env
  set +a
  MYSQL_PWD="$DB_PASS" mysql --default-character-set=utf8mb4 \
    -h "$DB_HOST" -P "$DB_PORT" -u "$DB_USER" "$DB_NAME" \
    < backend/src/main/resources/db/schema.sql
)
```

在第一个终端运行后端。脚本加载根目录 `.env`，执行 Maven 打包并启动 JAR。打包跳过测试，验收命令见下文。

```bash
./backend/start.sh
```

在第二个终端启动前端。首次缺少依赖目录时脚本会运行 `npm ci`。

```bash
curl -fsS http://127.0.0.1:8080/api/health
./frontend/start.sh
```

打开[本机看板](http://127.0.0.1:5173)，登录后查看 MQTT 和 Redis 状态。健康检查只检查服务和数据库访问，连接状态另见 `GET /api/system/status`。

## Docker Compose

先完成环境配置。新数据卷首次启动时 MySQL 自动执行建表脚本。容器内后端通过服务名 `mysql`、`redis`、`emqx` 连接，前端用 Nginx 代理 `/api`。

已有 v3 数据卷时，请在完整启动前备份并确认卷名与目标库。先单独启动 MySQL，等待健康检查通过后再补表，最后启动整套服务。

```bash
docker compose up -d mysql
docker compose exec -T mysql sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql -u root "$MYSQL_DATABASE"' < backend/src/main/resources/db/schema.sql
```

新库或已补表的旧库均可按以下命令启动。

```bash
docker compose config --quiet
docker compose up -d --build
docker compose ps
```

查看[看板](http://127.0.0.1:5173)和 [EMQX 控制台](http://127.0.0.1:18083)。端口如有修改请相应调整。演示结束可执行 `docker compose down` 保留数据卷。默认 MQTT 只绑定回环地址，实物联调见[报告中的接线和网络步骤](REPORT-V5.md)。

## 接入数据

没有硬件时，另开终端运行以下两条命令中的一条。需 Python 3、venv 和 pip，首次启动会安装模拟器依赖。默认每 5 秒采样一次，按 Ctrl+C 停止。使用独立演示设备编号，便于区分来源。

```bash
./simulator/start.sh --mode mqtt --host 127.0.0.1 --device-id DEMO-001
# 或使用备用链路，按实际后端端口调整地址
./simulator/start.sh --mode http --http-url http://127.0.0.1:8080/api/telemetry --device-id DEMO-001
```

- MQTT 发布到 `device/{deviceId}/telemetry`，后端按 QoS 1 订阅。HTTP 备用入口为 `POST /api/telemetry`。两者都接收 `deviceId`、`temperature`（℃）、`humidity`（%）和 `timestamp`（Unix 毫秒）的 JSON 对象。
- 首次有效上报会登记设备。按设备编号和采集时间去重。默认超过 90 秒未收到新上报显示“设备离线”，采集时间与服务端时间偏差超过 90 秒时标记数据过期。核对设备时钟后再解释曲线和当日统计。
- 浏览器登录、退出、问答和管理写请求需带 `X-Requested-With: XMLHttpRequest`，登录后保留会话 Cookie。设备上报和 `GET /api/health` 免登录。只在可信网络中开放设备入口。详见[后端接口](backend/README.md)和[前端说明](frontend/README.md)。

## 五分钟演示

演示前在独立库中让模拟器持续上报，确认选中 `DEMO-001`。若只展示预置数据，说明数据来源和采集时间，跳过等待新告警的环节。

| 时间 | 操作与讲解 |
| --- | --- |
| 0:00–1:00 | 用 `viewer` 登录，选择设备。对照最近采集时间、今日统计和趋势图，说明温度看左轴、湿度看右轴，红点是统计异常。 |
| 1:00–2:00 | 在“数据问答”选择“最近一次上报时间”，与“最近记录”核对，点击“导出近一小时”。说明只读用户可以导出，随后退出。 |
| 2:00–3:00 | 用 `admin` 登录。在“设备管理”打开演示设备的“告警阈值”，记下原设置。临时把温度上限调到当前读数以下，保持上限高于下限并保存。 |
| 3:00–4:00 | 若连续 3 次同向超限，在“告警中心”确认告警。恢复原阈值，原先使用默认值时点击“恢复默认”，再点击“标记已解决”。说明默认冷却为 10 分钟，修改或恢复阈值会清空该设备的计数与冷却。 |
| 4:00–5:00 | 打开“异常检测”，说明固定 3σ 和孤立森林都命中时优先复核，单法命中时观察。样本不足或无命中时如实展示空态。最后在“操作日志”核对刚才的导出与管理动作。 |

## 相对 v3 和 v4 的变化

- **从 v3 升级**保留双通道上报、Redis 故障时回查 MySQL、告警防抖、双算法检测和模板问答。增加双角色登录、设备独立阈值、操作日志、Excel 导出、异常复核分级和移动端布局。
- **参考 v4**后将调度线程池默认设为 3，统一“固定 3σ”用语，修正改阈值后旧冷却仍生效及会话过期时写请求无法返回登录页的问题。保留前台每 5 秒轮询，趋势范围为 15 分钟、30 分钟或 1 小时。未引入免登录管理员模式、设备令牌要求或固件变更。

## 验收命令

```bash
(cd backend && mvn test)
(cd frontend && npm ci && npm test && npm run build)
```

本工作区已准备离线依赖，后端改用 `cd backend && mvn -o -Dmaven.repo.local=/tmp/m2v5 test`。本轮执行结果和未验证项见 [REPORT-V5.md](REPORT-V5.md)。
