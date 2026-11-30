#!/usr/bin/env bash
set -euo pipefail

# 一键启动脚本（Linux）：自动安装依赖并启动 Vite 开发服务器（5173）
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "${SCRIPT_DIR}"

if [[ ! -d "node_modules" ]]; then
  echo "[INFO] 首次启动，正在安装前端依赖..."
  npm install
fi

echo "[INFO] 正在启动 Vue 3 监控看板：http://localhost:5173"
exec npm run dev
