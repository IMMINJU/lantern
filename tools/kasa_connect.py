"""Connects to the bulb with python-kasa, using credentials typed at the prompt.

This removes any doubt about whether environment variables were set, and it exercises
python-kasa's full transport selection and credential fallback rather than our own
handshake. It is the tiebreaker: if this fails with credentials known to be correct,
the problem is not in the Kotlin port.

Usage (run in your own terminal):
    .venv\\Scripts\\python.exe tools\\kasa_connect.py
"""

import asyncio
import getpass
import logging
import sys

from kasa import Credentials, Discover

HOST = sys.argv[1] if len(sys.argv) > 1 else "192.168.0.12"


async def main() -> None:
    account = input("계정 (Tapo에 보이는 그대로): ").strip()
    password = getpass.getpass("비밀번호 (화면에 표시되지 않습니다): ")

    forms = [account]
    digits = "".join(c for c in account if c.isdigit())
    if digits:
        forms.append(digits)
        if digits.startswith("82"):
            forms.append("0" + digits[2:])
            forms.append("+" + digits)
        elif digits.startswith("0"):
            forms.append("+82" + digits[1:])
    seen: set[str] = set()

    for form in forms:
        if form in seen:
            continue
        seen.add(form)
        print(f"\n시도: {form}")
        try:
            device = await Discover.discover_single(
                HOST, credentials=Credentials(form, password), timeout=8
            )
            await device.update()
        except Exception as e:
            print(f"  실패: {type(e).__name__}: {e}")
            continue
        print(f"  성공. {device.model} / {device.alias}")
        print(f"  켜짐: {device.is_on}")
        brightness = getattr(device, "brightness", None)
        if brightness is not None:
            print(f"  밝기: {brightness}")
        print(f"\n앱에 넣을 계정 형식: {form}")
        await device.disconnect()
        return

    print("\n전부 실패했습니다. python-kasa로도 붙지 못합니다.")
    print("자세한 원인을 보려면 아래를 실행하세요:")
    print(f"  .venv\\Scripts\\kasa.exe --host {HOST} --username <계정> --password <비번> --debug state")


logging.getLogger("asyncio").setLevel(logging.CRITICAL)
asyncio.run(main())
