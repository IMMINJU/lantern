"""Prints KLAP v2 reference values so the Kotlin port can be checked against python-kasa.

Run with the project venv:
    .venv\\Scripts\\python.exe tools\\klap_vectors.py
"""

from kasa.credentials import Credentials
from kasa.transports.klaptransport import KlapEncryptionSession, KlapTransportV2

USERNAME = "user@example.com"
PASSWORD = "hunter2"
LOCAL_SEED = bytes(range(16))
REMOTE_SEED = bytes(range(16, 32))
REQUEST = b'{"method":"get_device_info"}'

auth_hash = KlapTransportV2.generate_auth_hash(Credentials(USERNAME, PASSWORD))
handshake1 = KlapTransportV2.handshake1_seed_auth_hash(LOCAL_SEED, REMOTE_SEED, auth_hash)
handshake2 = KlapTransportV2.handshake2_seed_auth_hash(LOCAL_SEED, REMOTE_SEED, auth_hash)

session = KlapEncryptionSession(LOCAL_SEED, REMOTE_SEED, auth_hash)
payload, seq = session.encrypt(REQUEST)

print("authHash    ", auth_hash.hex())
print("handshake1  ", handshake1.hex())
print("handshake2  ", handshake2.hex())
print("key         ", session._key.hex())
print("ivPrefix    ", session._iv.hex())
print("firstSeq    ", seq)
print("sig         ", session._sig.hex())
print("encrypted   ", payload.hex())
