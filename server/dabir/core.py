"""Shared server context: config, database access, errors, the signed-in user."""
import json
import os
import sqlite3
import threading
import uuid
from contextlib import contextmanager
from dataclasses import dataclass, field
from datetime import datetime, timezone
from pathlib import Path

from fastapi import Depends, Request
from fastapi.responses import JSONResponse

from . import db, i18n, security


def now_iso() -> str:
    return datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")


def new_id() -> str:
    return str(uuid.uuid4())


@dataclass
class Config:
    data_dir: Path
    mode: str = "lan"  # "lan" (plain HTTP) or "public" (HTTPS behind Caddy)
    public_url: str = ""  # e.g. http://dabir.lan or https://dabir.example.com; used in pairing links
    trust_proxy: bool = True  # take the client IP from X-Forwarded-For when the peer is local (Caddy)
    web_dir: Path | None = None
    rate_limit_scale: int = 1  # only the dev/test harness (python -m dabir.dev) raises it; never set in production

    @classmethod
    def from_env(cls, data_dir: Path | str | None = None) -> "Config":
        web = os.environ.get("DABIR_WEB_DIR")
        return cls(
            data_dir=Path(data_dir or os.environ.get("DABIR_DATA_DIR", "data")),
            mode=os.environ.get("DABIR_MODE", "lan"),
            public_url=os.environ.get("DABIR_PUBLIC_URL", ""),
            trust_proxy=os.environ.get("DABIR_TRUST_PROXY", "1") == "1",
            web_dir=Path(web) if web else None,
        )

    @property
    def public(self) -> bool:
        return self.mode == "public"


class ApiError(Exception):
    def __init__(self, status: int, code: str, **extra):
        self.status, self.code, self.extra = status, code, extra


@dataclass
class Ctx:
    config: Config
    conn: sqlite3.Connection
    vault: security.Vault
    lock: threading.RLock = field(default_factory=threading.RLock)
    login_limiter: security.RateLimiter | None = None
    pair_limiter: security.RateLimiter | None = None
    failed_logins: security.RateLimiter | None = None
    schema: int = 0
    extra: dict = field(default_factory=dict)  # provider, scheduler, … set by their modules

    def __post_init__(self):
        strict = self.config.public
        k = self.config.rate_limit_scale
        self.login_limiter = security.RateLimiter((5 if strict else 10) * k, 60)
        self.pair_limiter = security.RateLimiter((5 if strict else 10) * k, 60)
        # Public mode locks an account for 15 minutes after 10 failures.
        self.failed_logins = security.RateLimiter(10, 15 * 60)

    def one(self, sql: str, args=()) -> sqlite3.Row | None:
        with self.lock:
            return self.conn.execute(sql, args).fetchone()

    def all(self, sql: str, args=()) -> list[sqlite3.Row]:
        with self.lock:
            return self.conn.execute(sql, args).fetchall()

    @contextmanager
    def tx(self):
        """One write transaction at a time (SQLite allows only one writer anyway)."""
        with self.lock:
            self.conn.execute("BEGIN IMMEDIATE")
            try:
                yield self.conn
                self.conn.execute("COMMIT")
            except BaseException:
                self.conn.execute("ROLLBACK")
                raise

    def next_rev(self, conn: sqlite3.Connection) -> int:
        """Global change counter for sync; call inside tx()."""
        row = conn.execute("SELECT value FROM meta WHERE key = 'rev'").fetchone()
        rev = (int(row[0]) if row else 0) + 1
        conn.execute("INSERT INTO meta(key, value) VALUES ('rev', ?) ON CONFLICT(key) DO UPDATE SET value = excluded.value", (str(rev),))
        return rev


def open_ctx(config: Config) -> Ctx:
    config.data_dir.mkdir(parents=True, exist_ok=True)
    conn = db.connect(config.data_dir / "dabir.sqlite3")
    schema = db.migrate(conn)
    return Ctx(config=config, conn=conn, vault=security.Vault(config.data_dir / "secret.key"), schema=schema)


def ctx(request: Request) -> Ctx:
    return request.app.state.ctx


def request_lang(request: Request) -> str:
    user = getattr(request.state, "user", None)
    if user is not None:
        return user["lang"]
    return "en" if request.headers.get("accept-language", "").lower().startswith("en") else "fa"


def error_response(request: Request, exc: ApiError) -> JSONResponse:
    return JSONResponse(
        {"code": exc.code, "message": i18n.t(exc.code, request_lang(request)), **exc.extra},
        status_code=exc.status,
    )


def client_ip(request: Request, config: Config) -> str:
    peer = request.client.host if request.client else ""
    fwd = request.headers.get("x-forwarded-for")
    if fwd and config.trust_proxy and security.is_private_ip(peer):
        return fwd.split(",")[-1].strip()
    return peer


def user_dict(row: sqlite3.Row) -> dict:
    return {
        "id": row["id"], "username": row["username"], "display_name": row["display_name"],
        "is_admin": bool(row["is_admin"]), "must_change_password": bool(row["must_change_password"]),
        "lang": row["lang"], "calendar": row["calendar"], "theme": row["theme"], "tone": row["tone"],
        "timezone": row["timezone"], "vocabulary": json.loads(row["vocabulary"]),
        "morning_time": row["morning_time"], "evening_time": row["evening_time"], "disabled": bool(row["disabled"]),
    }


def _auth(request: Request, c: Ctx, allow_must_change: bool) -> sqlite3.Row:
    header = request.headers.get("authorization", "")
    token = header[7:] if header.lower().startswith("bearer ") else request.cookies.get("dabir_token", "")
    if not token:
        raise ApiError(401, "unauthorized")
    row = c.one(
        "SELECT u.*, d.id AS device_id FROM devices d JOIN users u ON u.id = d.user_id "
        "WHERE d.token_hash = ? AND d.revoked_at IS NULL AND u.disabled = 0",
        (security.token_hash(token),),
    )
    if row is None:
        raise ApiError(401, "unauthorized")
    request.state.user = row
    with c.lock:
        c.conn.execute("UPDATE devices SET last_seen = ? WHERE id = ?", (now_iso(), row["device_id"]))
    if row["must_change_password"] and not allow_must_change:
        raise ApiError(403, "must_change_password")
    return row


def current_user(request: Request, c: Ctx = Depends(ctx)) -> sqlite3.Row:
    return _auth(request, c, allow_must_change=False)


def current_user_any(request: Request, c: Ctx = Depends(ctx)) -> sqlite3.Row:
    """Also lets through a user who still has to change the first-run password."""
    return _auth(request, c, allow_must_change=True)


def current_admin(request: Request, c: Ctx = Depends(ctx), user=Depends(current_user)) -> sqlite3.Row:
    if not user["is_admin"]:
        raise ApiError(403, "forbidden")
    if c.config.public and get_setting(c, "admin_lan_only", "1") == "1" and not security.is_private_ip(client_ip(request, c.config)):
        raise ApiError(403, "admin_lan_only")
    return user


def get_setting(c: Ctx, key: str, default: str | None = None) -> str | None:
    row = c.one("SELECT value, secret FROM settings WHERE key = ?", (key,))
    if row is None:
        return default
    return c.vault.decrypt(row["value"]) if row["secret"] else row["value"]


def set_setting(c: Ctx, key: str, value: str, secret: bool = False) -> None:
    stored = c.vault.encrypt(value) if secret else value
    with c.lock:
        c.conn.execute(
            "INSERT INTO settings(key, value, secret) VALUES (?, ?, ?) "
            "ON CONFLICT(key) DO UPDATE SET value = excluded.value, secret = excluded.secret",
            (key, stored, int(secret)),
        )
