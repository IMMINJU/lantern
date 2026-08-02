"""Tries every plausible credential against the bulb, locally.

Only handshake1 is needed to tell whether credentials are right: the device replies with
sha256(local_seed + remote_seed + auth_hash), so a matching hash proves the credentials
without opening a session or touching the cloud.

Besides the account you type, this also tries blank and TP-Link's built-in setup
credentials, because a device that has been through the cloud sometimes falls back to
those. The password is read with getpass, so it is not echoed and leaves no shell history.

Usage (run in your own terminal):
    .venv\\Scripts\\python.exe tools\\try_login.py
"""

import base64
import getpass
import hashlib
import re
import secrets
import sys
import urllib.request

HOST = sys.argv[1] if len(sys.argv) > 1 else "192.168.0.12"
URL = f"http://{HOST}:80/app/handshake1"

# Same table python-kasa checks against during handshake1.
DEFAULT_CREDENTIALS = {
    "KASA": ("a2FzYUB0cC1saW5rLm5ldA==", "a2FzYVNldHVw"),
    "KASACAMERA": ("YWRtaW4=", "MjEyMzJmMjk3YTU3YTVhNzQzODk0YTBlNGE4MDFmYzM="),
    "TAPO": ("dGVzdEB0cC1saW5rLm5ldA==", "dGVzdA=="),
    "TAPOCAMERA": ("YWRtaW4=", "YWRtaW4="),
}


def sha256(*parts: bytes) -> bytes:
    digest = hashlib.sha256()
    for part in parts:
        digest.update(part)
    return digest.digest()


def auth_hash_v2(user: str, password: str) -> bytes:
    return sha256(hashlib.sha1(user.encode()).digest(), hashlib.sha1(password.encode()).digest())


def auth_hash_v1(user: str, password: str) -> bytes:
    md5 = lambda b: hashlib.md5(b).digest()  # noqa: E731
    return md5(md5(user.encode()) + md5(password.encode()))


def username_forms(raw: str) -> dict[str, str]:
    out: dict[str, str] = {}

    def add(label: str, value: str) -> None:
        if value and value not in out.values():
            out[label] = value

    raw = raw.strip()
    add("입력 그대로", raw)
    add("소문자", raw.lower())
    digits = re.sub(r"\D", "", raw)
    if digits:
        add("숫자만", digits)
        if digits.startswith("0"):
            add("+82 형식", "+82" + digits[1:])
            add("82 형식", "82" + digits[1:])
        if digits.startswith("82"):
            add("앞 82를 0으로", "0" + digits[2:])
            add("+ 붙이기", "+" + digits)
    return out


def accepts(auth_hash: bytes, version: str) -> bool:
    """True when the device confirms this auth hash.

    v1 and v2 differ in the handshake formula as well as the auth hash, so the two must
    be kept together: v1 hashes local_seed + auth_hash, v2 hashes both seeds.
    """
    local_seed = secrets.token_bytes(16)
    request = urllib.request.Request(
        URL, data=local_seed, headers={"Content-Type": "application/octet-stream"}
    )
    with urllib.request.urlopen(request, timeout=5) as response:
        body = response.read()
    if len(body) != 48:
        raise SystemExit(f"기기가 48바이트가 아닌 {len(body)}바이트를 보냈습니다.")
    remote_seed, device_hash = body[:16], body[16:]
    if version == "v2":
        expected = sha256(local_seed, remote_seed, auth_hash)
    else:
        expected = sha256(local_seed, auth_hash)
    return expected == device_hash


def check(label: str, user: str, password: str) -> bool:
    hit = False
    for version, hasher in (("v2", auth_hash_v2), ("v1", auth_hash_v1)):
        ok = accepts(hasher(user, password), version)
        print(f"  {'맞음' if ok else '다름'}  {version}  {label}")
        hit = hit or ok
    return hit


print(f"대상: {URL}\n")

print("계정 없이 먼저 확인합니다.")
found: str | None = None
if check("빈 자격증명", "", ""):
    found = "빈 자격증명"
for name, (user_b64, pass_b64) in DEFAULT_CREDENTIALS.items():
    user = base64.b64decode(user_b64).decode()
    password = base64.b64decode(pass_b64).decode()
    if check(f"기본 자격증명 {name}", user, password) and not found:
        found = f"기본 자격증명 {name}"

print("\n계정으로 확인합니다.")
account = input("계정 (Tapo에 보이는 그대로): ").strip()
secret = getpass.getpass("비밀번호 (화면에 표시되지 않습니다): ")

for user_label, user in username_forms(account).items():
    for pass_label, pw in {"그대로": secret, "공백 제거": secret.strip()}.items():
        if pass_label == "공백 제거" and pw == secret:
            continue
        if check(f"{user_label} / 비번 {pass_label}  ({user})", user, pw) and not found:
            found = user

print()
if found:
    print(f"성공: {found}")
else:
    print("전부 실패했습니다.")
    print("전구가 아직 예전 비밀번호 해시를 들고 있을 수 있습니다.")
    print("전구 전원을 완전히 껐다가 1분 뒤 켜고 다시 실행해보세요.")
