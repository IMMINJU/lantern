"""Lists LAN addresses answering a KLAP handshake1, to locate the bulb after a DHCP change.

Usage:
    .venv\\Scripts\\python.exe tools\\sweep.py 192.168.0
"""

import concurrent.futures
import secrets
import socket
import sys
import urllib.request

prefix = sys.argv[1] if len(sys.argv) > 1 else "192.168.0"


def port_open(host: str) -> bool:
    with socket.socket() as sock:
        sock.settimeout(0.4)
        return sock.connect_ex((host, 80)) == 0


def is_klap(host: str) -> bool:
    """A KLAP endpoint answers handshake1 with exactly 48 bytes."""
    try:
        request = urllib.request.Request(
            f"http://{host}:80/app/handshake1",
            data=secrets.token_bytes(16),
            headers={"Content-Type": "application/octet-stream"},
        )
        with urllib.request.urlopen(request, timeout=3) as response:
            return len(response.read()) == 48
    except Exception:
        return False


hosts = [f"{prefix}.{i}" for i in range(1, 255)]
with concurrent.futures.ThreadPoolExecutor(max_workers=64) as pool:
    listening = [h for h, ok in zip(hosts, pool.map(port_open, hosts)) if ok]

print(f"80번 포트 열린 기기 {len(listening)}대: {', '.join(listening) or '없음'}")
for host in listening:
    if is_klap(host):
        print(f"  KLAP 응답: {host}   <-- 전구")
