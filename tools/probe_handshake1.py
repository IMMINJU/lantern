"""Posts a raw KLAP handshake1 to the bulb without any credentials.

Answers one question: is the endpoint and transport right? A 200 with a 48 byte body
means the app is talking to the correct place and any failure after this is credentials.
"""

import secrets
import sys
import urllib.error
import urllib.request

host = sys.argv[1] if len(sys.argv) > 1 else "192.168.0.12"

for port, scheme in ((80, "http"), (4433, "https")):
    url = f"{scheme}://{host}:{port}/app/handshake1"
    seed = secrets.token_bytes(16)
    request = urllib.request.Request(
        url, data=seed, headers={"Content-Type": "application/octet-stream"}
    )
    try:
        ctx = None
        if scheme == "https":
            import ssl

            ctx = ssl.SSLContext(ssl.PROTOCOL_TLS_CLIENT)
            ctx.check_hostname = False
            ctx.verify_mode = ssl.CERT_NONE
        with urllib.request.urlopen(request, timeout=5, context=ctx) as response:
            body = response.read()
            cookies = response.headers.get_all("Set-Cookie") or []
            print(f"{url}\n  status  {response.status}")
            print(f"  bytes   {len(body)} (expect 48: 16 remote_seed + 32 hash)")
            print(f"  cookies {cookies}")
    except urllib.error.HTTPError as e:
        print(f"{url}\n  HTTP error {e.code}")
    except Exception as e:
        print(f"{url}\n  {type(e).__name__}: {e}")
