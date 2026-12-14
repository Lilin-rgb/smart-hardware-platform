# Phase 3 任务书：系统侧收尾（异常检测 + 受限问答 + 部署准备）

你在仓库 ~/workspace/smart-hardware-platform 工作。先读 docs/phase2-verify.md、backend 代码结构、frontend/src，再动手。
现状：Spring Boot 3.2/Java17 + MyBatis-Plus + MySQL/Redis + MQTT；Vue3+Vite+TS+ElementPlus+ECharts；告警/缓存/设备管理已完成，单测 23 个。启动后端必须用 backend/start.sh（带 -Djava.net.preferIPv4Stack=true）。
预研结论（~/workspace/anomaly-compare/）：固定 3σ 主方法、孤立森林加分、滑动窗口不接。

## 任务（全部完成，不要半途停）

### 1. 异常检测接入后端
- 固定 3σ：对每台设备，用最近 N 条历史遥测（N 可配置，默认如 100，样本不足时不判定并说明）计算温度、湿度各自均值与标准差，新数据超出 μ±3σ 判定异常。
- 孤立森林加分项：纯 Java 轻量实现（随机隔离树，温湿度二维），不要引入 Python 服务；写清与 3σ 的关系（两者任一命中即记录，标注来源方法）。
- 异常结果落库：新建 anomaly_record 表（或复用告警表加类型字段，二选一并在 verify 文档说明理由）；schema.sql 同步更新。
- 触发时机：遥测入库后异步/同步检测均可，不能拖慢入库主流程出问题时要降级（检测异常不影响入库）。
- 查询接口：GET 异常列表（分页、按设备筛选）、异常统计。沿用现有 ApiResponse 格式与 controller 风格。
- 前端：看板加异常展示——历史曲线上标记异常点，和/或异常列表卡片；保持 Liquid Glass 风格（中性配色、磨砂玻璃、苹果蓝 #0071e3、无渐变）。

### 2. 受限问答
- 模板化规则解析，不接大模型 API。至少支持：「<设备>现在温度/湿度多少」「今天最高/最低温」「最近告警」「哪些设备在线/离线」「<设备>最近一次上报时间」。
- 只答数据库里真实有的数据；解析不了或没数据就明说答不出，不编造。
- 接口 POST /api/qa（或类似），前端加简单问答入口（输入框+回答展示），风格一致。

### 3. 修前端旧问题
- 历史曲线图例「湿度 (%RH)」与右 Y 轴轴名重叠，修复之（调 legend/axisName 位置或留白）。

### 4. 部署准备
- docker-compose 一键起全套（MySQL、Redis、MQTT、后端、前端），含健康检查与依赖顺序；.env.example 齐全（所有密码走环境变量，无硬编码）；README 写清启动步骤。免卡原则：不实际部署公网。

### 5. 测试与验收文档
- 新增功能补单元测试（3σ 判定、孤立森林、问答解析至少各有覆盖），mvn test 全部通过（原 23 个不能挂）。
- 前端 npm run build 通过。
- 写 docs/phase3-verify.md：做了什么、设计选择与理由、实测结果（测试数量、构建结果，数字必须真实，不编造性能数据）。
- 本地 git commit（不要 push）。

## 纪律
- 不动 firmware/；不做 Android App；不碰 ESP-01S 真机。
- 不编造数据和性能数字；密码密钥走环境变量。
- Maven 本地仓库可能有 _remote.repositories 坑，离线构建失败时先删 ~/.m2/repository 下的 _remote.repositories 再试。
- 完成后输出：改动文件清单、测试结果、commit 号、遗留问题。
