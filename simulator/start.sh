#!/usr/bin/env bash
set -euo pipefail

# 一键启动脚本（Linux）：自动创建独立虚拟环境、安装依赖并启动模拟设备
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT_DIR="$(cd "${SCRIPT_DIR}/.." && pwd)"

if [[ -f "${ROOT_DIR}/.env" ]]; then
  set -a
  # shellcheck disable=SC1091
  source "${ROOT_DIR}/.env"
  set +a
fi

cd "${SCRIPT_DIR}"
if [[ ! -d ".venv" ]]; then
  echo "[INFO] 首次运行，正在创建 Python 虚拟环境并安装 paho-mqtt..."
  python3 -m venv .venv
  .venv/bin/pip install -q -r requirements.txt
fi

exec .venv/bin/python simulator.py "$@"
