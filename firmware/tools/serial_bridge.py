#!/usr/bin/env python3
"""
智能硬件数据平台 — STM32 串口直连上云桥接脚本（ESP-01S 未到货时的过渡方案）

数据链路：
  STM32F103 (DHT11) --USART1(115200)--> USB-TTL 串口 --serial_bridge.py--> 后端 HTTP / MQTT

特点：
1. 逐行读取 STM32 USART1 输出，自动跳过 [BOOT] / [DHT11] 等调试日志，只提取合法 JSON 遥测行；
2. 用电脑当前实时 13 位毫秒时间戳覆盖 timestamp（解决 STM32 无外接 RTC/NTP 的对时问题）；
3. 支持 --mode http（默认，直接 POST /api/telemetry）与 --mode mqtt（发布至 device/{id}/telemetry），
   后端校验、Redis 缓存与告警引擎完全复用，链路逻辑零差异。
"""

import argparse
import json
import sys
import time
import urllib.error
import urllib.request
from datetime import datetime

try:
    import serial
except ImportError:
    print("[ERROR] 未安装 pyserial，请先执行: pip install -r firmware/tools/requirements.txt", file=sys.stderr)
    raise SystemExit(1)


def send_http(url: str, payload: dict) -> tuple[bool, str]:
    body = json.dumps(payload, ensure_ascii=False).encode("utf-8")
    req = urllib.request.Request(
        url,
        data=body,
        headers={"Content-Type": "application/json"},
        method="POST",
    )
    try:
        with urllib.request.urlopen(req, timeout=5.0) as resp:
            resp_text = resp.read().decode("utf-8", errors="replace")
            return (200 <= resp.status < 300), f"HTTP_{resp.status} {resp_text[:120]}"
    except urllib.error.HTTPError as exc:
        err_body = exc.read().decode("utf-8", errors="replace")
        return False, f"HTTP_{exc.code} {err_body[:120]}"
    except Exception as exc:
        return False, f"ERR({exc})"


def parse_args() -> argparse.Namespace:
    parser = argparse.ArgumentParser(description="STM32F103 串口直连透传至后端平台")
    parser.add_argument("--port", required=True, help="串口号，例如 Windows 填 COM3，Linux 填 /dev/ttyUSB0")
    parser.add_argument("--baud", type=int, default=115200, help="波特率，默认 115200（需与 STM32 USART1 一致）")
    parser.add_argument("--mode", choices=["http", "mqtt"], default="http", help="转发模式：http（默认）或 mqtt")
    parser.add_argument("--http-url", default="http://localhost:8080/api/telemetry", help="后端 HTTP 上报接口地址")
    parser.add_argument("--mqtt-host", default="localhost", help="MQTT Broker 地址（mode=mqtt 时生效）")
    parser.add_argument("--mqtt-port", type=int, default=1883, help="MQTT Broker 端口（mode=mqtt 时生效）")
    return parser.parse_args()


def main():
    args = parse_args()
    mqtt_client = None

    if args.mode == "mqtt":
        import paho.mqtt.client as mqtt

        mqtt_client = mqtt.Client(callback_api_version=mqtt.CallbackAPIVersion.VERSION2, client_id="stm32-serial-bridge")
        mqtt_client.connect(args.mqtt_host, args.mqtt_port, keepalive=30)
        mqtt_client.loop_start()

    print(
        f"[{datetime.now().strftime('%Y-%m-%d %H:%M:%S')}] [BRIDGE] 打开串口 {args.port} @ {args.baud}bps，转发模式={args.mode.upper()}",
        flush=True,
    )

    try:
        with serial.Serial(args.port, args.baud, timeout=2.0) as ser:
            while True:
                raw_line = ser.readline().decode("utf-8", errors="replace").strip()
                if not raw_line:
                    continue
                if not raw_line.startswith("{"):
                    print(f"[STM32 LOG] {raw_line}", flush=True)
                    continue

                try:
                    payload = json.loads(raw_line)
                except json.JSONDecodeError:
                    print(f"[WARN] 跳过非法 JSON 行: {raw_line}", flush=True)
                    continue

                if not all(k in payload for k in ("deviceId", "temperature", "humidity")):
                    print(f"[WARN] JSON 缺少必要字段: {raw_line}", flush=True)
                    continue

                # 用电脑实时 13 位毫秒时间戳补齐，确保看板曲线与告警时间准确
                payload["timestamp"] = int(time.time() * 1000)

                if args.mode == "http":
                    ok, msg = send_http(args.http_url, payload)
                else:
                    topic = f"device/{payload['deviceId']}/telemetry"
                    info = mqtt_client.publish(topic, json.dumps(payload, ensure_ascii=False), qos=1)
                    info.wait_for_publish(timeout=3.0)
                    ok = info.is_published()
                    msg = f"MQTT topic={topic} ok={ok}"

                ts = datetime.now().strftime("%Y-%m-%d %H:%M:%S")
                print(
                    f"[{ts}] [FORWARD] device={payload['deviceId']} temp={payload['temperature']}°C "
                    f"hum={payload['humidity']}% -> {msg}",
                    flush=True,
                )
    except KeyboardInterrupt:
        print("\n[BRIDGE] 已手动停止串口透传。")
    finally:
        if mqtt_client is not None:
            mqtt_client.loop_stop()
            mqtt_client.disconnect()


if __name__ == "__main__":
    main()
