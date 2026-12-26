@echo off
chcp 65001 >nul
setlocal DisableDelayedExpansion
cd /d "%~dp0"
if exist "..\.env" (
    for /f "usebackq eol=# tokens=1,* delims==" %%A in ("..\.env") do set "%%A=%%B"
)
call mvn -q package -DskipTests
if errorlevel 1 exit /b 1
for %%F in (target\smart-hardware-backend-*.jar) do java -Dfile.encoding=UTF-8 -Djava.net.preferIPv4Stack=true -jar "%%F"
