@echo off
chcp 65001 >nul
cd /d "%~dp0"

if not exist "node_modules" (
    echo [INFO] 首次启动，正在安装前端依赖...
    call npm install
)

echo [INFO] 正在启动 Vue 3 监控看板：http://localhost:5173
call npm run dev
