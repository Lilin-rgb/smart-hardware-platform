# Frontend（Vue 3 实时监控看板）

智能硬件数据平台的单页监控看板（第 1 阶段 MVP），基于 Vue 3 + Vite + TypeScript + Element Plus + ECharts + Axios 构建。

## 核心功能

- **顶部导航栏**：项目标题、设备选择器、浅色/深色主题切换（联动 Element Plus 与 ECharts 主题）、MQTT 连接状态指示灯（点击/悬停可查看 Broker 地址、订阅主题与 Redis 连通诊断）。
- **实时指标卡片**：温度卡片（数值 + 单位 + 相对上一条趋势箭头/差值 + 舒适度标签）、湿度卡片、设备在线状态卡片（90 秒在线判定 + 上次上报时间 + 手动刷新）。
- **当日统计条**：展示所选设备当日最高/最低/平均温湿度与采样条数。
- **历史曲线（ECharts 双轴折线图）**：左轴温度（℃）、右轴湿度（%RH），支持「近 1 小时 / 近 6 小时 / 近 24 小时 / 自定义时间范围」查询与缩放。
- **最近数据表**：展示最新 20 条上报记录，对高温/高湿尖峰数据高亮标注。
- **自动轮询**：每 5 秒自动刷新最新数据、设备状态、统计条与历史曲线。

## 环境依赖

- Node.js 20+（本机已验证 Node 24）
- 后端服务已运行在 `http://localhost:8080`（Vite 默认将 `/api` 代理至 8080）

## 一键启动

### Linux / Ubuntu

```bash
cd frontend
chmod +x start.sh
./start.sh
```

### Windows（PowerShell / CMD）

```bat
cd frontend
start.bat
```

启动后浏览器访问：`http://localhost:5173`

## 生产构建与类型检查

```bash
cd frontend
npm install
npm run build
```
