@echo off
chcp 65001 >nul
setlocal

REM 一键启动脚本（Windows）：自动创建虚拟环境并启动模拟设备
cd /d "%~dp0"
if not exist ".venv\Scripts\python.exe" (
    echo [INFO] 首次运行，正在创建虚拟环境并安装依赖...
    python -m venv .venv
    .venv\Scripts\pip install -r requirements.txt
)

.venv\Scripts\python simulator.py %*
