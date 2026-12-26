#!/usr/bin/env bash
set -euo pipefail

cd "$(dirname "${BASH_SOURCE[0]}")"
if [[ -f ../.env ]]; then
  set -a
  # shellcheck disable=SC1091
  source ../.env
  set +a
fi

: "${ADMIN_PASSWORD:?请在根目录 .env 中设置 ADMIN_PASSWORD}"
: "${VIEWER_PASSWORD:?请在根目录 .env 中设置 VIEWER_PASSWORD}"

# 旧版和新版共享构件名，每次增量打包避免误启动旧代码。
mvn -q package -DskipTests
exec java -Dfile.encoding=UTF-8 -Djava.net.preferIPv4Stack=true -jar target/smart-hardware-backend-*.jar
