"""Passwords, tokens, rate limits and encryption at rest."""
import base64
import hashlib
import hmac
import ipaddress
import os
import secrets
import threading
import time
from collections import defaultdict, deque
from pathlib import Path

from cryptography.fernet import Fernet

# Pairing/manual codes avoid look-alike characters (0/O, 1/I/L).
CODE_ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"
CODE_LENGTH = 10


def hash_password(password: str) -> str:
    salt = os.urandom(16)
    dk = hashlib.scrypt(password.encode(), salt=salt, n=2**14, r=8, p=1, dklen=32)
    return f"scrypt${base64.b64encode(salt).decode()}${base64.b64encode(dk).decode()}"


def verify_password(password: str, stored: str | None) -> bool:
    if not stored or not stored.startswith("scrypt$"):
        return False
    _, salt, dk = stored.split("$")
    test = hashlib.scrypt(password.encode(), salt=base64.b64decode(salt), n=2**14, r=8, p=1, dklen=32)
    return hmac.compare_digest(test, base64.b64decode(dk))


def password_problem(password: str, strong: bool) -> str | None:
    """None if acceptable. Strong (public mode): 12+ chars with letters and digits."""
    if len(password) < (12 if strong else 8):
        return "password_too_short"
    if strong and not (any(c.isalpha() for c in password) and any(c.isdigit() for c in password)):
        return "password_too_weak"
    return None


def random_password(length: int = 16) -> str:
    alphabet = "abcdefghijkmnpqrstuvwxyzABCDEFGHJKLMNPQRSTUVWXYZ23456789"
    return "".join(secrets.choice(alphabet) for _ in range(length))


def new_token() -> str:
    return secrets.token_urlsafe(32)


def token_hash(token: str) -> str:
    return hashlib.sha256(token.encode()).hexdigest()


def new_code() -> str:
    return "".join(secrets.choice(CODE_ALPHABET) for _ in range(CODE_LENGTH))


def normalize_code(text: str) -> str:
    """Upper case, alphabet only; Persian/Arabic digits count as Latin digits."""
    out = []
    for ch in text:
        if ch.isdigit():
            ch = str(int(ch))
        ch = ch.upper()
        if ch in CODE_ALPHABET:
            out.append(ch)
    return "".join(out)


def is_private_ip(ip: str) -> bool:
    try:
        a = ipaddress.ip_address(ip)
    except ValueError:
        return False
    return a.is_private or a.is_loopback or a.is_link_local


class RateLimiter:
    """Sliding window: at most `limit` hits per `window` seconds per key. Thread-safe, in memory."""

    def __init__(self, limit: int, window: float):
        self.limit, self.window = limit, window
        self.hits: dict[str, deque] = defaultdict(deque)
        self.lock = threading.Lock()

    def hit(self, key: str) -> bool:
        now = time.monotonic()
        with self.lock:
            q = self.hits[key]
            while q and q[0] <= now - self.window:
                q.popleft()
            if len(q) >= self.limit:
                return False
            q.append(now)
            return True

    def count(self, key: str) -> int:
        now = time.monotonic()
        with self.lock:
            q = self.hits.get(key)
            while q and q[0] <= now - self.window:
                q.popleft()
            return len(q) if q else 0

    def reset(self, key: str) -> None:
        with self.lock:
            self.hits.pop(key, None)


class Vault:
    """Encrypts secrets at rest with a key kept in a root-only file next to the database."""

    def __init__(self, key_file: Path):
        if not key_file.exists():
            key_file.write_bytes(Fernet.generate_key())
            try:
                key_file.chmod(0o600)
            except OSError:
                pass
        self.fernet = Fernet(key_file.read_bytes().strip())

    def encrypt(self, text: str) -> str:
        return self.fernet.encrypt(text.encode()).decode()

    def decrypt(self, token: str) -> str:
        return self.fernet.decrypt(token.encode()).decode()
