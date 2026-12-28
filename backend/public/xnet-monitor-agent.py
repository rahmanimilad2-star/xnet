#!/usr/bin/env python3
import os
import json
import time
import shutil
import logging
import argparse
import urllib.request
import urllib.error

CONFIG_PATH = "/etc/xnet-monitor/config.json"
INTERVAL = 3
TIMEOUT = 10

logging.basicConfig(
    level=logging.INFO,
    format="%(asctime)s %(levelname)s %(message)s"
)

previous_cpu = None
previous_network = None
previous_sample_time = None


def read_cpu():
    with open("/proc/stat", "r") as f:
        values = list(map(int, f.readline().split()[1:]))
    idle = values[3] + (values[4] if len(values) > 4 else 0)
    return sum(values), idle


def cpu_percent():
    global previous_cpu

    current = read_cpu()
    result = 0.0

    if previous_cpu is not None:
        total_delta = current[0] - previous_cpu[0]
        idle_delta = current[1] - previous_cpu[1]
        if total_delta > 0:
            result = 100.0 * (total_delta - idle_delta) / total_delta

    previous_cpu = current
    return round(max(0.0, min(100.0, result)), 2)


def read_memory():
    values = {}

    with open("/proc/meminfo", "r") as f:
        for line in f:
            parts = line.split()
            if len(parts) >= 2:
                values[parts[0].rstrip(":")] = int(parts[1]) * 1024

    total = values.get("MemTotal", 0)
    available = values.get("MemAvailable", values.get("MemFree", 0))
    used = max(0, total - available)

    swap_total = values.get("SwapTotal", 0)
    swap_free = values.get("SwapFree", 0)
    swap_used = max(0, swap_total - swap_free)

    return {
        "memory": {
            "total_bytes": total,
            "used_bytes": used,
            "percent": round(used * 100 / total, 2) if total else 0
        },
        "swap": {
            "total_bytes": swap_total,
            "used_bytes": swap_used,
            "percent": round(swap_used * 100 / swap_total, 2) if swap_total else 0
        }
    }


def read_disks():
    result = []
    seen = set()

    excluded = (
        "proc", "sysfs", "devtmpfs", "devpts", "tmpfs",
        "cgroup", "cgroup2", "overlay", "squashfs",
        "securityfs", "pstore", "debugfs", "tracefs",
        "mqueue", "hugetlbfs", "autofs", "fusectl"
    )

    try:
        with open("/proc/mounts", "r") as f:
            mounts = [line.split() for line in f if len(line.split()) >= 3]

        for item in mounts:
            device, mount, fs_type = item[0], item[1], item[2]

            if fs_type in excluded or mount in seen:
                continue
            if not mount.startswith("/"):
                continue

            seen.add(mount)

            try:
                usage = shutil.disk_usage(mount)
                if usage.total <= 0:
                    continue
                result.append({
                    "mount": mount,
                    "total_bytes": usage.total,
                    "used_bytes": usage.used,
                    "percent": round(
                        usage.used * 100 / usage.total, 2
                    ) if usage.total else 0
                })
            except (OSError, PermissionError):
                continue

            if len(result) >= 30:
                break
    except OSError:
        pass

    return result


def read_network():
    global previous_network, previous_sample_time

    current = {}
    rx_total = 0
    tx_total = 0

    try:
        with open("/proc/net/dev", "r") as f:
            lines = f.readlines()[2:]

        for line in lines:
            if ":" not in line:
                continue

            interface, data = line.split(":", 1)
            interface = interface.strip()

            if interface == "lo":
                continue

            fields = data.split()
            if len(fields) < 9:
                continue

            rx = int(fields[0])
            tx = int(fields[8])

            current[interface] = (rx, tx)
            rx_total += rx
            tx_total += tx
    except (OSError, ValueError):
        pass

    rx_bps = 0
    tx_bps = 0
    now = time.monotonic()

    if previous_network is not None and previous_sample_time is not None:
        elapsed = now - previous_sample_time

        if elapsed > 0:
            old_rx = sum(x[0] for x in previous_network.values())
            old_tx = sum(x[1] for x in previous_network.values())

            rx_bps = max(0, int((rx_total - old_rx) / elapsed))
            tx_bps = max(0, int((tx_total - old_tx) / elapsed))

    previous_network = current
    previous_sample_time = now

    return {
        "rx_bytes": rx_total,
        "tx_bytes": tx_total,
        "rx_bps": rx_bps,
        "tx_bps": tx_bps
    }


def read_temperatures():
    result = []
    base = "/sys/class/thermal"

    try:
        for name in os.listdir(base):
            path = os.path.join(base, name, "temp")

            try:
                with open(path, "r") as f:
                    value = float(f.read().strip())

                if value > 1000:
                    value /= 1000

                if -100 <= value <= 250:
                    result.append(round(value, 1))
            except (OSError, ValueError):
                continue

            if len(result) >= 20:
                break
    except OSError:
        pass

    return result


def collect_metrics():
    try:
        with open("/proc/uptime", "r") as f:
            uptime = float(f.read().split()[0])
    except (OSError, ValueError, IndexError):
        uptime = 0

    try:
        with open("/proc/loadavg", "r") as f:
            load = [float(x) for x in f.read().split()[:3]]
    except (OSError, ValueError):
        load = []

    memory = read_memory()

    return {
        "cpu_percent": cpu_percent(),
        "memory": memory["memory"],
        "swap": memory["swap"],
        "disks": read_disks(),
        "network": read_network(),
        "uptime_seconds": uptime,
        "load": load,
        "temperatures": read_temperatures()
    }


def send_metrics(config, metrics):
    server_id = int(config["server_id"])
    token = config["token"]
    base_url = config["base_url"].rstrip("/")

    url = f"{base_url}/api/monitoring/ingest/{server_id}"

    payload = json.dumps(metrics).encode("utf-8")

    request = urllib.request.Request(
        url,
        data=payload,
        headers={
            "Content-Type": "application/json",
            "Authorization": f"Bearer {token}",
            "User-Agent": "XNET-Monitor-Agent/1.0"
        },
        method="POST"
    )

    with urllib.request.urlopen(request, timeout=TIMEOUT) as response:
        if response.status != 200:
            raise RuntimeError(f"HTTP status {response.status}")

        result = json.loads(response.read().decode("utf-8"))

        if not result.get("ok"):
            raise RuntimeError("Backend rejected metrics")


def load_config(path):
    with open(path, "r") as f:
        config = json.load(f)

    if not isinstance(config.get("server_id"), int):
        raise ValueError("Invalid server_id")

    token = config.get("token", "")
    if len(token) != 64 or any(c not in "0123456789abcdef" for c in token.lower()):
        raise ValueError("Invalid token")

    base_url = config.get("base_url", "").rstrip("/")
    if not base_url.startswith("https://"):
        raise ValueError("HTTPS base_url is required")

    return config


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--config", default=CONFIG_PATH)
    args = parser.parse_args()

    config = load_config(args.config)

    logging.info("XNET monitoring agent started for server ID %s", config["server_id"])

    while True:
        started = time.monotonic()

        try:
            metrics = collect_metrics()
            send_metrics(config, metrics)
            logging.info(
                "Metrics sent successfully: CPU %.1f%%, RAM %.1f%%",
                metrics["cpu_percent"],
                metrics["memory"]["percent"]
            )
        except urllib.error.HTTPError as e:
            logging.error("Backend HTTP error: %s", e.code)
        except urllib.error.URLError as e:
            logging.error("Network error: %s", e.reason)
        except Exception as e:
            logging.error("Agent error: %s", str(e))

        elapsed = time.monotonic() - started
        time.sleep(max(1, INTERVAL - elapsed))


if __name__ == "__main__":
    main()
