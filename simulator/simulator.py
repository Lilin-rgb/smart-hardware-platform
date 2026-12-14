#!/usr/bin/env python3
"""
智能硬件数据平台 — DHT11 模拟设备上报程序（第 2 阶段：断线本地缓存 + 按序补发）

功能说明：
1. 默认通过 MQTT 向主题 device/{deviceId}/telemetry 发送 JSON 温湿度数据；
   当 MQTT Broker 不可用时，支持通过 --mode http 切换至后端 HTTP 备用上报接口。
2. 模拟真实室内 DHT11 温湿度变化：
   - 温度在 22.0~28.0℃ 之间缓慢随机漂移（带均值回归，避免贴边）；
   - 湿度在 45.0~65.0% 之间缓慢随机漂移；
   - 约每 10 分钟（默认 600 秒）制造一次可控小尖峰，便于验证告警防抖能力。
3. 断线缓存与重发（第 2 阶段新增）：
   - 当 MQTT 断开或发送失败时，未上报数据自动写入本地 FIFO 队列并同步落盘到 JSONL 文件；
   - 网络恢复后，按采集时间先后顺序（FIFO）自动补发，确保断网期间零丢数；
   - 即使出现偶发重发，后端通过 MySQL 唯一索引 (device_id, recorded_at) 幂等去重，零重复入库。
"""

import argparse
from collections import deque
import json
import os
import random
import signal
import threading
import time
import urllib.error
import urllib.request
from datetime import datetime

import paho.mqtt.client as mqtt


class OfflineBufferQueue:
    """
    本地断线缓存队列（内存 deque + JSONL 文件落盘）：
    - 兼顾读写性能与进程重启不丢数据；
    - 严格按 FIFO（采集时间先后）出队补发；
    - 通过 max_size 限制最大条数，防止极端长期断网撑爆磁盘。
    """

    def __init__(self, file_path: str, max_size: int = 10000):
        self.file_path = file_path
        self.max_size = max(1, max_size)
        self._items: deque[dict] = deque()
        self._load_from_disk()

    def _load_from_disk(self) -> None:
        if not self.file_path or not os.path.exists(self.file_path):
            return
        loaded = 0
        try:
            with open(self.file_path, "r", encoding="utf-8") as f:
                for line in f:
                    line = line.strip()
                    if not line:
                        continue
                    try:
                        self._items.append(json.loads(line))
                        loaded += 1
                    except json.JSONDecodeError:
                        continue
            while len(self._items) > self.max_size:
                self._items.popleft()
            if loaded > 0:
                ts = datetime.now().strftime("%Y-%m-%d %H:%M:%S")
                print(
                    f"[{ts}] [BUFFER] 从落盘文件恢复 {len(self._items)} 条历史待补发记录: {self.file_path}",
                    flush=True,
                )
        except OSError as exc:
            ts = datetime.now().strftime("%Y-%m-%d %H:%M:%S")
            print(f"[{ts}] [BUFFER] 读取落盘缓存失败（忽略并继续）: {exc}", flush=True)

    def _persist_all(self) -> None:
        if not self.file_path:
            return
        tmp_path = f"{self.file_path}.tmp"
        try:
            if not self._items:
                if os.path.exists(self.file_path):
                    os.remove(self.file_path)
                return
            with open(tmp_path, "w", encoding="utf-8") as f:
                for item in self._items:
                    f.write(json.dumps(item, ensure_ascii=False) + "\n")
            os.replace(tmp_path, self.file_path)
        except OSError as exc:
            ts = datetime.now().strftime("%Y-%m-%d %H:%M:%S")
            print(f"[{ts}] [BUFFER] 写入落盘缓存失败: {exc}", flush=True)

    def enqueue(self, payload: dict) -> int:
        if len(self._items) >= self.max_size:
            self._items.popleft()
        self._items.append(payload)
        self._persist_all()
        return len(self._items)

    def peek(self) -> dict | None:
        return self._items[0] if self._items else None

    def pop_left(self) -> dict | None:
        if not self._items:
            return None
        item = self._items.popleft()
        self._persist_all()
        return item

    def __len__(self) -> int:
        return len(self._items)


class Dht11SensorModel:
    """DHT11 温湿度漂移 + 周期小尖峰模拟模型。"""

    def __init__(self, spike_interval_sec: int = 600, seed: int | None = None):
        self.rng = random.Random(seed)
        self.temp = 25.0
        self.hum = 55.0
        self.spike_interval_sec = max(0, spike_interval_sec)
        self.next_spike_at = time.monotonic() + self._next_spike_delay() if self.spike_interval_sec > 0 else None

    def _next_spike_delay(self) -> float:
        # 在目标间隔基础上加 ±5% 轻微抖动，使尖峰更贴近真实环境波动
        jitter = self.rng.uniform(0.95, 1.05)
        return self.spike_interval_sec * jitter

    def sample(self) -> tuple[float, float, bool]:
        """生成下一组 (温度, 湿度, 是否尖峰) 读数。"""
        # 1. 均值回归随机游走：每次变化幅度小，呈现平滑曲线
        temp_pull = (25.0 - self.temp) * 0.08
        self.temp = max(22.0, min(28.0, self.temp + temp_pull + self.rng.uniform(-0.25, 0.25)))

        hum_pull = (55.0 - self.hum) * 0.08
        self.hum = max(45.0, min(65.0, self.hum + hum_pull + self.rng.uniform(-0.6, 0.6)))

        # 2. 约每 10 分钟触发一次单点小尖峰（不影响基线状态）
        now = time.monotonic()
        if self.next_spike_at is not None and now >= self.next_spike_at:
            self.next_spike_at = now + self._next_spike_delay()
            spike_temp = round(min(42.0, self.temp + self.rng.uniform(6.5, 9.5)), 2)
            spike_hum = round(min(88.0, self.hum + self.rng.uniform(14.0, 20.0)), 2)
            return spike_temp, spike_hum, True

        return round(self.temp, 2), round(self.hum, 2), False


class MqttPublisher:
    """带断线自动重连能力的 MQTT 发布客户端。"""

    def __init__(self, host: str, port: int, device_id: str, username: str = "", password: str = ""):
        self.host = host
        self.port = port
        self.device_id = device_id
        self.connected_event = threading.Event()

        client_id = f"sim-{device_id}-{int(time.time()) % 10000}"
        self.client = mqtt.Client(
            callback_api_version=mqtt.CallbackAPIVersion.VERSION2,
            client_id=client_id,
            clean_session=True,
        )
        if username:
            self.client.username_pw_set(username, password)

        # 指数退避自动重连（1s ~ 10s），兼顾省资源与断网恢复后的快速补发
        self.client.reconnect_delay_set(min_delay=1, max_delay=10)
        self.client.on_connect = self._on_connect
        self.client.on_disconnect = self._on_disconnect

    def _on_connect(self, client, userdata, flags, reason_code, properties):
        ts = datetime.now().strftime("%Y-%m-%d %H:%M:%S")
        if reason_code == 0:
            self.connected_event.set()
            print(f"[{ts}] [MQTT] 已连接 Broker {self.host}:{self.port}", flush=True)
        else:
            print(f"[{ts}] [MQTT] 连接失败，reason_code={reason_code}", flush=True)

    def _on_disconnect(self, client, userdata, disconnect_flags, reason_code, properties):
        self.connected_event.clear()
        ts = datetime.now().strftime("%Y-%m-%d %H:%M:%S")
        if reason_code != 0:
            print(f"[{ts}] [MQTT] 连接异常断开（reason_code={reason_code}），等待自动重连...", flush=True)

    def start(self):
        self.client.connect_async(self.host, self.port, keepalive=15)
        self.client.loop_start()
        # 启动阶段最多等待 5 秒建立首次连接，超时不退出，继续依赖后台自动重连
        self.connected_event.wait(timeout=5.0)

    def is_connected(self) -> bool:
        return self.connected_event.is_set()

    def publish(self, topic: str, payload_json: str) -> tuple[bool, str]:
        if not self.connected_event.is_set():
            return False, "DISCONNECTED(等待重连)"
        info = self.client.publish(topic, payload_json, qos=1)
        try:
            info.wait_for_publish(timeout=3.0)
        except (RuntimeError, ValueError) as exc:
            return False, f"ERR({exc})"
        if info.rc == mqtt.MQTT_ERR_SUCCESS and info.is_published():
            return True, "OK"
        return False, f"RC={info.rc}"

    def close(self):
        self.client.loop_stop()
        try:
            self.client.disconnect()
        except Exception:
            pass


def publish_http(url: str, payload_json: str) -> tuple[bool, str]:
    """HTTP 备用上报链路：使用 Python 标准库 urllib，无额外三方依赖。"""
    req = urllib.request.Request(
        url,
        data=payload_json.encode("utf-8"),
        headers={"Content-Type": "application/json"},
        method="POST",
    )
    try:
        with urllib.request.urlopen(req, timeout=5.0) as resp:
            _ = resp.read().decode("utf-8", errors="replace")
            return (200 <= resp.status < 300), f"HTTP_{resp.status}"
    except urllib.error.HTTPError as exc:
        return False, f"HTTP_{exc.code}"
    except Exception as exc:
        return False, f"ERR({exc})"


def flush_buffer(
    buffer: OfflineBufferQueue,
    send_fn,
    mode_label: str,
) -> tuple[int, str | None]:
    """
    按时间顺序（FIFO）将本地缓存中的积压数据逐条补发。
    任意一条发送失败即刻中止本次补发，保持队列严格有序并等待下次重连。
    """
    resent = 0
    while len(buffer) > 0:
        oldest = buffer.peek()
        if oldest is None:
            break
        payload_json = json.dumps(oldest, ensure_ascii=False)
        ok, status_text = send_fn(payload_json)
        if not ok:
            return resent, status_text
        buffer.pop_left()
        resent += 1
        now_str = datetime.now().strftime("%Y-%m-%d %H:%M:%S")
        print(
            f"[{now_str}] [{mode_label}] [RESEND_OK] device={oldest['deviceId']} "
            f"temp={oldest['temperature']:.2f}°C hum={oldest['humidity']:.2f}% "
            f"ts={oldest['timestamp']} remaining={len(buffer)}",
            flush=True,
        )
    return resent, None


def parse_args() -> argparse.Namespace:
    parser = argparse.ArgumentParser(description="智能硬件数据平台 — DHT11 模拟设备上报程序")
    parser.add_argument("--device-id", default=os.getenv("DEVICE_ID", "DEV-001"), help="设备编号，默认 DEV-001")
    parser.add_argument("--host", default=os.getenv("MQTT_HOST", "localhost"), help="MQTT Broker 地址，默认 localhost")
    parser.add_argument("--port", type=int, default=int(os.getenv("MQTT_PORT", "1883")), help="MQTT Broker 端口，默认 1883")
    parser.add_argument("--username", default=os.getenv("MQTT_USER", ""), help="MQTT 用户名（可选）")
    parser.add_argument("--password", default=os.getenv("MQTT_PASS", ""), help="MQTT 密码（可选）")
    parser.add_argument("--interval", type=float, default=float(os.getenv("SIM_INTERVAL", "5")), help="上报间隔（秒），默认 5")
    parser.add_argument("--spike-interval", type=int, default=int(os.getenv("SIM_SPIKE_INTERVAL", "600")), help="小尖峰触发周期（秒），默认 600（10 分钟）")
    parser.add_argument("--mode", choices=["mqtt", "http"], default="mqtt", help="上报模式：mqtt（默认）或 http（备用链路）")
    parser.add_argument("--http-url", default=os.getenv("HTTP_TELEMETRY_URL", "http://localhost:8080/api/telemetry"), help="HTTP 备用上报 URL")
    parser.add_argument("--buffer-file", default="", help="断线缓存落盘文件路径（默认 simulator/buffer_{deviceId}.jsonl）")
    parser.add_argument("--max-buffer", type=int, default=10000, help="本地缓存队列最大条数，默认 10000")
    parser.add_argument("--count", type=int, default=0, help="总采样条数（0 表示持续运行）")
    parser.add_argument("--duration", type=int, default=0, help="持续运行时长（秒，0 表示不限时长）")
    return parser.parse_args()


def main():
    args = parse_args()
    stop_flag = threading.Event()

    def handle_signal(signum, frame):
        stop_flag.set()

    signal.signal(signal.SIGINT, handle_signal)
    signal.signal(signal.SIGTERM, handle_signal)

    topic = f"device/{args.device_id}/telemetry"
    mode_label = args.mode.upper()
    script_dir = os.path.dirname(os.path.abspath(__file__))
    buffer_path = args.buffer_file or os.path.join(script_dir, f"buffer_{args.device_id}.jsonl")

    sensor = Dht11SensorModel(spike_interval_sec=args.spike_interval)
    buffer = OfflineBufferQueue(buffer_path, max_size=args.max_buffer)
    publisher = None

    if args.mode == "mqtt":
        publisher = MqttPublisher(args.host, args.port, args.device_id, args.username, args.password)
        publisher.start()

    def send_once(payload_json: str) -> tuple[bool, str]:
        if args.mode == "mqtt":
            return publisher.publish(topic, payload_json)
        return publish_http(args.http_url, payload_json)

    start_mono = time.monotonic()
    sent_ok = 0
    buffered_total = 0
    resent_ok = 0
    seq = 0

    print(
        f"[{datetime.now().strftime('%Y-%m-%d %H:%M:%S')}] [INIT] 模拟设备启动 "
        f"mode={mode_label} device={args.device_id} "
        f"target={(args.host + ':' + str(args.port) + ' topic=' + topic) if args.mode == 'mqtt' else args.http_url} "
        f"interval={args.interval}s spike_interval={args.spike_interval}s buffer_file={buffer_path}",
        flush=True,
    )

    try:
        while not stop_flag.is_set():
            tick_start = time.monotonic()
            if args.duration > 0 and (tick_start - start_mono) >= args.duration:
                break
            if args.count > 0 and seq >= args.count:
                break

            seq += 1
            temp, hum, is_spike = sensor.sample()
            timestamp_ms = int(time.time() * 1000)
            payload = {
                "deviceId": args.device_id,
                "temperature": temp,
                "humidity": hum,
                "timestamp": timestamp_ms,
            }
            now_str = datetime.now().strftime("%Y-%m-%d %H:%M:%S")
            spike_tag = " [SPIKE]" if is_spike else ""

            # 若队列中已有历史积压数据，先把新点追加到队尾，再统一按 FIFO 顺序补发，保证严格时间序
            if len(buffer) > 0:
                qsize = buffer.enqueue(payload)
                buffered_total += 1
                resent_now, err_text = flush_buffer(buffer, send_once, mode_label)
                resent_ok += resent_now
                if len(buffer) == 0:
                    status_text = f"FLUSHED_ALL(补发 {resent_now} 条)"
                else:
                    status_text = f"BUFFERED(queue={len(buffer)}, err={err_text})"
                print(
                    f"[{now_str}] [{mode_label}] #{seq} device={args.device_id} "
                    f"temp={temp:.2f}°C hum={hum:.2f}% ts={timestamp_ms} status={status_text}{spike_tag}",
                    flush=True,
                )
            else:
                payload_json = json.dumps(payload, ensure_ascii=False)
                ok, status_text = send_once(payload_json)
                if ok:
                    sent_ok += 1
                else:
                    qsize = buffer.enqueue(payload)
                    buffered_total += 1
                    status_text = f"BUFFERED(queue={qsize}, reason={status_text})"
                print(
                    f"[{now_str}] [{mode_label}] #{seq} device={args.device_id} "
                    f"temp={temp:.2f}°C hum={hum:.2f}% ts={timestamp_ms} status={status_text}{spike_tag}",
                    flush=True,
                )

            if args.count > 0 and seq >= args.count:
                break

            # 按固定节奏扣除本次发送耗时，避免长时间运行后产生显著时间漂移
            elapsed = time.monotonic() - tick_start
            sleep_sec = max(0.0, args.interval - elapsed)
            stop_flag.wait(timeout=sleep_sec)

        # 退出前若连接正常且还有积压，再尝试清空一次队列
        if len(buffer) > 0:
            resent_now, _ = flush_buffer(buffer, send_once, mode_label)
            resent_ok += resent_now
    finally:
        if publisher is not None:
            publisher.close()
        total_elapsed = time.monotonic() - start_mono
        print(
            f"[{datetime.now().strftime('%Y-%m-%d %H:%M:%S')}] [STOP] 模拟设备已停止 "
            f"total={seq} direct_ok={sent_ok} buffered_total={buffered_total} "
            f"resent_ok={resent_ok} pending_buffer={len(buffer)} elapsed={total_elapsed:.1f}s",
            flush=True,
        )


if __name__ == "__main__":
    main()
