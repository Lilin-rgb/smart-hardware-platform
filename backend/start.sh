#!/usr/bin/env bash
set -euo pipefail

# 一键启动脚本（Linux / Git Bash）：自动加载仓库根目录的 .env 后启动 Spring Boot
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT_DIR="$(cd "${SCRIPT_DIR}/.." && pwd)"

if [[ -f "${ROOT_DIR}/.env" ]]; then
  set -a
  # shellcheck disable=SC1091
  source "${ROOT_DIR}/.env"
  set +a
else
  echo "[WARN] 未找到 ${ROOT_DIR}/.env，将使用 application.yml 默认值启动"
fi

cd "${SCRIPT_DIR}"
JAR_FILE="$(ls target/smart-hardware-backend-*.jar 2>/dev/null | head -n 1 || true)"

if [[ -z "${JAR_FILE}" ]]; then
  echo "[INFO] 首次启动，正在打包..."
  mvn -q clean package -DskipTests
  JAR_FILE="$(ls target/smart-hardware-backend-*.jar | head -n 1)"
fi

echo "[INFO] 正在启动后端服务：${JAR_FILE} (端口 ${SERVER_PORT:-8080})"
exec java -Dfile.encoding=UTF-8 -Djava.net.preferIPv4Stack=true -jar "${JAR_FILE}"
