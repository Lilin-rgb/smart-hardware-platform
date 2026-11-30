@echo off
chcp 65001 >nul
setlocal enabledelayedexpansion

REM 一键启动脚本（Windows）：读取仓库根目录 .env 并启动 Spring Boot
set "SCRIPT_DIR=%~dp0"
set "ENV_FILE=%SCRIPT_DIR%..\.env"

if exist "%ENV_FILE%" (
    for /f "usebackq tokens=1,* delims==" %%A in ("%ENV_FILE%") do (
        set "LINE=%%A"
        if not "!LINE!"=="" if not "!LINE:~0,1!"=="#" (
            set "%%A=%%B"
        )
    )
) else (
    echo [WARN] 未找到 %ENV_FILE%，将使用默认配置启动
)

cd /d "%SCRIPT_DIR%"
if not exist "target\smart-hardware-backend-0.1.0-SNAPSHOT.jar" (
    echo [INFO] 首次启动，正在执行 Maven 打包...
    call mvn clean package -DskipTests
)

echo [INFO] 正在启动智能硬件平台后端（端口 8080）...
java -Dfile.encoding=UTF-8 -Djava.net.preferIPv4Stack=true -jar target\smart-hardware-backend-0.1.0-SNAPSHOT.jar
