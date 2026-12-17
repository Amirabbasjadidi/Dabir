"""Sign-in, users, devices and pairing."""
import json
import logging
import re
import urllib.parse
from datetime import datetime, timedelta, timezone

import segno
from fastapi import APIRouter, Depends, Request
from pydantic import BaseModel, Field

from . import security
from .core import (ApiError, Ctx, client_ip, ctx, current_admin, current_user, current_user_any, new_id, now_iso,
                   user_dict)

log = logging.getLogger("dabir")
router = APIRouter()

DEFAULT_CATEGORIES = ["کارخونه", "ماهگون", "شخصی"]
PAIR_MINUTES = 10
TONES = {"formal", "casual", "short", "friendly"}
HHMM = re.compile(r"^([01]\d|2[0-3]):[0-5]\d$")


def create_user(c: Ctx, username: str, password: str | None, *, is_admin=False, must_change=False,
                lang="fa", display_name="") -> int:
    if not re.fullmatch(r"[A-Za-z0-9_.-]{2,32}", username):
        raise ApiError(400, "invalid", field="username")
    now = now_iso()
    with c.tx() as conn:
        if conn.execute("SELECT 1 FROM users WHERE username = ?", (username,)).fetchone():
            raise ApiError(409, "username_taken")
        cur = conn.execute(
            "INSERT INTO users(username, display_name, password_hash, is_admin, must_change_password, lang, calendar, created_at) "
            "VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
            (username, display_name or username, security.hash_password(password) if password else None,
             int(is_admin), int(must_change), lang, "jalali" if lang == "fa" else "gregorian", now),
        )
        uid = cur.lastrowid
        for i, name in enumerate(DEFAULT_CATEGORIES):
            conn.execute("INSERT INTO categories(id, user_id, name, position, updated_at, rev) VALUES (?, ?, ?, ?, ?, ?)",
                         (new_id(), uid, name, i, now, c.next_rev(conn)))
    return uid


def bootstrap_admin(c: Ctx) -> str | None:
    """First run: an admin with a random password that must be changed. Written to a root-only file."""
    if c.one("SELECT 1 FROM users LIMIT 1"):
        return None
    import os
    username = os.environ.get("DABIR_ADMIN_USER", "admin")
    password = security.random_password()
    create_user(c, username, password, is_admin=True, must_change=True)
    path = c.config.data_dir / "initial-admin.txt"
    path.write_text(f"username={username}\npassword={password}\n", encoding="utf-8")
    try:
        path.chmod(0o600)
    except OSError:
        pass
    log.warning("Created admin '%s'. The first password is in %s (change it on first sign-in).", username, path)
    return password


def issue_device(c: Ctx, user_id: int, name: str, platform: str) -> str:
    token = security.new_token()
    with c.lock:
        c.conn.execute("INSERT INTO devices(user_id, name, platform, token_hash, created_at, last_seen) VALUES (?, ?, ?, ?, ?, ?)",
                       (user_id, name[:64] or "device", platform[:16], security.token_hash(token), now_iso(), now_iso()))
    return token


# --- sign-in -----------------------------------------------------------------------------------------------

class Login(BaseModel):
    username: str = Field(max_length=64)
    password: str = Field(max_length=256)
    device_name: str = Field(default="Web", max_length=64)
    platform: str = Field(default="web", max_length=16)


@router.post("/api/auth/login")
def login(body: Login, request: Request, c: Ctx = Depends(ctx)):
    ip = client_ip(request, c.config)
    key = body.username.lower()
    if not c.login_limiter.hit(f"ip:{ip}") or not c.login_limiter.hit(f"user:{key}"):
        raise ApiError(429, "rate_limited")
    if c.config.public and c.failed_logins.count(key) >= c.failed_logins.limit:
        raise ApiError(429, "locked_out")
    row = c.one("SELECT * FROM users WHERE username = ? AND disabled = 0", (body.username,))
    if row is None or not security.verify_password(body.password, row["password_hash"]):
        c.failed_logins.hit(key)
        raise ApiError(401, "bad_credentials")
    c.failed_logins.reset(key)
    token = issue_device(c, row["id"], body.device_name, body.platform)
    return {"token": token, "user": user_dict(row)}


@router.post("/api/auth/logout")
def logout(user=Depends(current_user_any), c: Ctx = Depends(ctx)):
    with c.lock:
        c.conn.execute("UPDATE devices SET revoked_at = ? WHERE id = ?", (now_iso(), user["device_id"]))
    return {"ok": True}


class PasswordChange(BaseModel):
    current: str = Field(max_length=256)
    new: str = Field(max_length=256)


@router.post("/api/auth/password")
def change_password(body: PasswordChange, user=Depends(current_user_any), c: Ctx = Depends(ctx)):
    if user["password_hash"] and not security.verify_password(body.current, user["password_hash"]):
        raise ApiError(401, "bad_credentials")
    if body.new == body.current:
        raise ApiError(400, "same_password")
    problem = security.password_problem(body.new, strong=c.config.public or bool(user["is_admin"]))
    if problem:
        raise ApiError(400, problem)
    with c.lock:
        c.conn.execute("UPDATE users SET password_hash = ?, must_change_password = 0 WHERE id = ?",
                       (security.hash_password(body.new), user["id"]))
    return {"ok": True}


@router.get("/api/me")
def me(user=Depends(current_user_any)):
    return user_dict(user)


class Profile(BaseModel):
    display_name: str | None = Field(default=None, max_length=64)
    lang: str | None = Field(default=None, pattern="^(fa|en)$")
    calendar: str | None = Field(default=None, pattern="^(jalali|gregorian)$")
    theme: str | None = Field(default=None, pattern="^(system|light|dark)$")
    tone: str | None = None
    timezone: str | None = Field(default=None, max_length=64)
    vocabulary: list[str] | None = Field(default=None, max_length=200)
    morning_time: str | None = None
    evening_time: str | None = None


def apply_profile(c: Ctx, user_id: int, body: Profile) -> None:
    fields = body.model_dump(exclude_none=True)
    if "tone" in fields and fields["tone"] not in TONES:
        raise ApiError(400, "invalid", field="tone")
    for k in ("morning_time", "evening_time"):
        if k in fields and not HHMM.match(fields[k]):
            raise ApiError(400, "invalid", field=k)
    if "timezone" in fields:
        from zoneinfo import ZoneInfo
        try:
            ZoneInfo(fields["timezone"])
        except Exception:
            raise ApiError(400, "invalid", field="timezone")
    if "vocabulary" in fields:
        fields["vocabulary"] = json.dumps([w.strip()[:64] for w in fields["vocabulary"] if w.strip()], ensure_ascii=False)
    if fields:
        sets = ", ".join(f"{k} = ?" for k in fields)
        with c.lock:
            c.conn.execute(f"UPDATE users SET {sets} WHERE id = ?", (*fields.values(), user_id))


@router.patch("/api/me")
def update_me(body: Profile, user=Depends(current_user), c: Ctx = Depends(ctx)):
    apply_profile(c, user["id"], body)
    return user_dict(c.one("SELECT * FROM users WHERE id = ?", (user["id"],)))


# --- devices and pairing -----------------------------------------------------------------------------------

def device_list(c: Ctx, user_id: int, current: int | None = None) -> list[dict]:
    rows = c.all("SELECT id, name, platform, created_at, last_seen FROM devices WHERE user_id = ? AND revoked_at IS NULL ORDER BY id", (user_id,))
    return [{**dict(r), "current": r["id"] == current} for r in rows]


@router.get("/api/devices")
def devices(user=Depends(current_user), c: Ctx = Depends(ctx)):
    return device_list(c, user["id"], user["device_id"])


@router.delete("/api/devices/{device_id}")
def revoke_device(device_id: int, user=Depends(current_user), c: Ctx = Depends(ctx)):
    with c.lock:
        n = c.conn.execute("UPDATE devices SET revoked_at = ? WHERE id = ? AND user_id = ? AND revoked_at IS NULL",
                           (now_iso(), device_id, user["id"])).rowcount
    if not n:
        raise ApiError(404, "not_found")
    return {"ok": True}


def server_url(request: Request, c: Ctx) -> str:
    if c.config.public_url:
        return c.config.public_url.rstrip("/")
    return str(request.base_url).rstrip("/")


def qr_svg(text: str) -> str:
    """Black on white, 4-module quiet zone, integer scale; the client must not resize it."""
    qr = segno.make(text, error="m", micro=False)
    return qr.svg_inline(scale=6, border=4, dark="#000000", light="#ffffff", svgclass="pair-qr")


def make_pairing(c: Ctx, request: Request, user_id: int) -> dict:
    code = security.new_code()
    now = datetime.now(timezone.utc)
    expires = (now + timedelta(minutes=PAIR_MINUTES)).strftime("%Y-%m-%dT%H:%M:%SZ")
    with c.lock:
        c.conn.execute("INSERT INTO pairing_codes(code_hash, user_id, created_at, expires_at) VALUES (?, ?, ?, ?)",
                       (security.token_hash(code), user_id, now_iso(), expires))
    server = server_url(request, c)
    payload = f"dabir://pair?server={urllib.parse.quote(server, safe='')}&code={code}"
    return {"code": code, "code_display": f"{code[:5]}-{code[5:]}", "server": server, "expires_at": expires,
            "payload": payload, "qr_svg": qr_svg(payload)}


@router.post("/api/pair/codes")
def pair_own(request: Request, user=Depends(current_user), c: Ctx = Depends(ctx)):
    return make_pairing(c, request, user["id"])


class Claim(BaseModel):
    code: str = Field(max_length=64)
    device_name: str = Field(default="Phone", max_length=64)
    platform: str = Field(default="android", max_length=16)


@router.post("/api/pair/claim")
def pair_claim(body: Claim, request: Request, c: Ctx = Depends(ctx)):
    if not c.pair_limiter.hit(client_ip(request, c.config)):
        raise ApiError(429, "rate_limited")
    code_hash = security.token_hash(security.normalize_code(body.code))
    with c.tx() as conn:
        row = conn.execute("SELECT * FROM pairing_codes WHERE code_hash = ? AND used_at IS NULL AND expires_at > ?",
                           (code_hash, now_iso())).fetchone()
        if row is None:
            raise ApiError(400, "code_invalid")
        conn.execute("UPDATE pairing_codes SET used_at = ? WHERE code_hash = ?", (now_iso(), code_hash))
    user = c.one("SELECT * FROM users WHERE id = ? AND disabled = 0", (row["user_id"],))
    if user is None:
        raise ApiError(400, "code_invalid")
    token = issue_device(c, user["id"], body.device_name, body.platform)
    return {"token": token, "user": user_dict(user)}


# --- admin: users ------------------------------------------------------------------------------------------

class NewUser(BaseModel):
    username: str = Field(max_length=32)
    display_name: str = Field(default="", max_length=64)
    password: str | None = Field(default=None, max_length=256)
    is_admin: bool = False
    lang: str = Field(default="fa", pattern="^(fa|en)$")


@router.get("/api/admin/users")
def list_users(admin=Depends(current_admin), c: Ctx = Depends(ctx)):
    rows = c.all("SELECT * FROM users ORDER BY id")
    out = []
    for r in rows:
        d = user_dict(r)
        d["devices"] = device_list(c, r["id"])
        d["open_tasks"] = c.one("SELECT COUNT(*) FROM tasks WHERE user_id = ? AND done_at IS NULL AND deleted_at IS NULL", (r["id"],))[0]
        out.append(d)
    return out


@router.post("/api/admin/users")
def add_user(body: NewUser, admin=Depends(current_admin), c: Ctx = Depends(ctx)):
    password = body.password
    generated = None
    if not password:
        password = generated = security.random_password()
    elif problem := security.password_problem(password, strong=c.config.public):
        raise ApiError(400, problem)
    uid = create_user(c, body.username, password, is_admin=body.is_admin, must_change=generated is not None,
                      lang=body.lang, display_name=body.display_name)
    return {"user": user_dict(c.one("SELECT * FROM users WHERE id = ?", (uid,))), "password": generated}


class UserUpdate(Profile):
    is_admin: bool | None = None
    disabled: bool | None = None
    reset_password: bool = False


@router.patch("/api/admin/users/{user_id}")
def update_user(user_id: int, body: UserUpdate, admin=Depends(current_admin), c: Ctx = Depends(ctx)):
    row = c.one("SELECT * FROM users WHERE id = ?", (user_id,))
    if row is None:
        raise ApiError(404, "not_found")
    demote = (body.is_admin is False or body.disabled) and row["is_admin"]
    if demote and c.one("SELECT COUNT(*) FROM users WHERE is_admin = 1 AND disabled = 0")[0] <= 1:
        raise ApiError(400, "last_admin")
    apply_profile(c, user_id, Profile(**body.model_dump(include=set(Profile.model_fields))))
    password = None
    with c.lock:
        if body.is_admin is not None:
            c.conn.execute("UPDATE users SET is_admin = ? WHERE id = ?", (int(body.is_admin), user_id))
        if body.disabled is not None:
            c.conn.execute("UPDATE users SET disabled = ? WHERE id = ?", (int(body.disabled), user_id))
        if body.reset_password:
            password = security.random_password()
            c.conn.execute("UPDATE users SET password_hash = ?, must_change_password = 1 WHERE id = ?",
                           (security.hash_password(password), user_id))
    return {"user": user_dict(c.one("SELECT * FROM users WHERE id = ?", (user_id,))), "password": password}


@router.delete("/api/admin/users/{user_id}")
def delete_user(user_id: int, admin=Depends(current_admin), c: Ctx = Depends(ctx)):
    row = c.one("SELECT * FROM users WHERE id = ?", (user_id,))
    if row is None:
        raise ApiError(404, "not_found")
    if row["is_admin"] and c.one("SELECT COUNT(*) FROM users WHERE is_admin = 1 AND disabled = 0")[0] <= 1:
        raise ApiError(400, "last_admin")
    with c.lock:
        c.conn.execute("DELETE FROM users WHERE id = ?", (user_id,))
    return {"ok": True}


@router.post("/api/admin/users/{user_id}/pair")
def admin_pair(user_id: int, request: Request, admin=Depends(current_admin), c: Ctx = Depends(ctx)):
    if c.one("SELECT 1 FROM users WHERE id = ?", (user_id,)) is None:
        raise ApiError(404, "not_found")
    return make_pairing(c, request, user_id)


@router.delete("/api/admin/devices/{device_id}")
def admin_revoke(device_id: int, admin=Depends(current_admin), c: Ctx = Depends(ctx)):
    with c.lock:
        n = c.conn.execute("UPDATE devices SET revoked_at = ? WHERE id = ? AND revoked_at IS NULL", (now_iso(), device_id)).rowcount
    if not n:
        raise ApiError(404, "not_found")
    return {"ok": True}


# --- admin: server settings --------------------------------------------------------------------------------

class ServerSettings(BaseModel):
    admin_lan_only: bool | None = None


@router.get("/api/admin/server")
def server_info(admin=Depends(current_admin), c: Ctx = Depends(ctx)):
    from . import __version__
    from .core import get_setting
    return {"version": __version__, "mode": c.config.mode, "public_url": c.config.public_url,
            "admin_lan_only": get_setting(c, "admin_lan_only", "1") == "1", "schema": c.schema,
            "users": c.one("SELECT COUNT(*) FROM users")[0]}


@router.put("/api/admin/server")
def server_update(body: ServerSettings, admin=Depends(current_admin), c: Ctx = Depends(ctx)):
    from .core import set_setting
    if body.admin_lan_only is not None:
        set_setting(c, "admin_lan_only", "1" if body.admin_lan_only else "0")
    return server_info(admin, c)
