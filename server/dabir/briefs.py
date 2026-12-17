"""Morning brief, evening review, weekly report, Web Push and the scheduler that sends them (Milestone 8).

The texts are built in code (no AI call), so they work when the provider is down and cost nothing.
Web Push is best effort: only browsers on HTTPS can subscribe (docs/DECISIONS.md).
"""
import asyncio
import base64
import json
import logging
from collections import Counter
from datetime import date, datetime, timedelta, timezone

from cryptography.hazmat.primitives import serialization
from cryptography.hazmat.primitives.asymmetric import ec
from fastapi import APIRouter, Depends
from pydantic import BaseModel, Field

from . import dates
from .core import ApiError, Ctx, ctx, current_user, get_setting, new_id, now_iso, set_setting
from .tasks import list_view, task_dict, update_task

log = logging.getLogger("dabir.briefs")
router = APIRouter()
PERSISTENT_EVERY = timedelta(minutes=10)
MISSED_WINDOW = timedelta(hours=12)


def _digits(s, lang):
    return str(s).translate(str.maketrans("0123456789", "۰۱۲۳۴۵۶۷۸۹")) if lang == "fa" else str(s)


def _names(rows, lang, limit=5):
    titles = [r["title"] for r in rows[:limit]]
    more = len(rows) - limit
    sep = "، " if lang == "fa" else ", "
    text = sep.join(titles)
    if more > 0:
        text += (f" و {_digits(more, lang)} کار دیگر" if lang == "fa" else f" and {more} more")
    return text


def morning(c: Ctx, user) -> dict:
    lang, uid, tz = user["lang"], user["id"], user["timezone"]
    today, overdue = list_view(c, uid, "today", tz), list_view(c, uid, "overdue", tz)
    follow = [t for t in today + overdue if t["kind"] == "followup"]
    name = user["display_name"] or user["username"]
    if lang == "fa":
        title = f"صبح بخیر {name}"
        if not today and not overdue:
            body = "امروز کار ثبت‌شده‌ای نداری."
        else:
            body = f"امروز {_digits(len(today), lang)} کار داری" + (f": {_names(today, lang)}." if today else ".")
            if overdue:
                body += f" {_digits(len(overdue), lang)} کار عقب‌افتاده هم مانده."
            if follow:
                body += f" پیگیری: {_names(follow, lang, 3)}."
    else:
        title = f"Good morning, {name}"
        if not today and not overdue:
            body = "Nothing is planned for today."
        else:
            body = f"{len(today)} task{'s' if len(today) != 1 else ''} today" + (f": {_names(today, lang)}." if today else ".")
            if overdue:
                body += f" {len(overdue)} overdue."
            if follow:
                body += f" Follow up: {_names(follow, lang, 3)}."
    return {"kind": "morning", "title": title, "body": body, "today": today, "overdue": overdue}


def evening(c: Ctx, user) -> dict:
    lang, uid, tz = user["lang"], user["id"], user["timezone"]
    left = list_view(c, uid, "today", tz) + list_view(c, uid, "overdue", tz)
    since = (datetime.now(timezone.utc) - timedelta(hours=18)).strftime("%Y-%m-%dT%H:%M:%SZ")
    done = c.all("SELECT * FROM tasks WHERE user_id = ? AND deleted_at IS NULL AND done_at >= ?", (uid, since))
    if lang == "fa":
        title = "مرور شب"
        body = f"امروز {_digits(len(done), lang)} کار انجام دادی."
        body += (f" {_digits(len(left), lang)} کار مانده: {_names(left, lang)}. به فردا منتقلشان کنم؟" if left else " کاری نمانده؛ شب خوش!")
    else:
        title = "Evening review"
        body = f"You finished {len(done)} today."
        body += (f" {len(left)} left: {_names(left, lang)}. Move them to tomorrow?" if left else " Nothing left. Good night!")
    return {"kind": "evening", "title": title, "body": body, "left": left, "done_count": len(done)}


def move_to_tomorrow(c: Ctx, user, ids: list[str] | None) -> dict:
    """Moves unfinished tasks of today (and overdue) to tomorrow, keeping their time and reminder. Undoable."""
    tz, uid = user["timezone"], user["id"]
    tomorrow = (dates.today_local(tz) + timedelta(days=1)).isoformat()
    candidates = list_view(c, uid, "today", tz) + list_view(c, uid, "overdue", tz)
    chosen = [t for t in candidates if ids is None or t["id"] in ids]
    batch = new_id()
    with c.tx() as conn:
        for t in chosen:
            f = {"due_date": tomorrow}
            if t["remind_at"] and t["due_time"]:
                f["remind_at"] = dates.local_to_utc_iso(tomorrow, t["due_time"], tz)
            update_task(c, conn, uid, t["id"], f, batch)
    return {"moved": len(chosen), "batch_id": batch if chosen else None}


def weekly(c: Ctx, user, today: date | None = None) -> dict:
    tz, uid = user["timezone"], user["id"]
    today = today or dates.today_local(tz)
    start = today - timedelta(days=6)
    since = dates.local_to_utc_iso(start.isoformat(), "00:00", tz)
    done = [task_dict(r) for r in c.all("SELECT * FROM tasks WHERE user_id = ? AND deleted_at IS NULL AND done_at >= ? ORDER BY done_at",
                                         (uid, since))]
    created = c.one("SELECT COUNT(*) n FROM tasks WHERE user_id = ? AND deleted_at IS NULL AND created_at >= ?", (uid, since))["n"]
    cats = {r["id"]: r["name"] for r in c.all("SELECT id, name FROM categories WHERE user_id = ?", (uid,))}
    zone = dates.ZoneInfo(tz)
    per_day = Counter(datetime.fromisoformat(t["done_at"].replace("Z", "+00:00")).astimezone(zone).date().isoformat() for t in done)
    days = [(start + timedelta(days=i)).isoformat() for i in range(7)]
    return {
        "from": start.isoformat(), "to": today.isoformat(),
        "done_count": len(done), "created_count": created,
        "per_day": [{"date": d, "done": per_day.get(d, 0)} for d in days],
        "by_category": [{"category": cats.get(k) if k else None, "done": n}
                        for k, n in Counter(t["category_id"] for t in done).most_common()],
        "done": [{"id": t["id"], "title": t["title"], "done_at": t["done_at"]} for t in done][-50:],
        "overdue": list_view(c, uid, "overdue", tz),
        "followups_open": len(list_view(c, uid, "followups", tz)),
    }


# --- Web Push ----------------------------------------------------------------------------------------------

def vapid_keys(c: Ctx) -> tuple[str, str]:
    """(private key PEM, public key for the browser, base64url). Made once, the private key kept encrypted."""
    pem = get_setting(c, "vapid_private")
    if pem is None:
        key = ec.generate_private_key(ec.SECP256R1())
        pem = key.private_bytes(serialization.Encoding.PEM, serialization.PrivateFormat.PKCS8, serialization.NoEncryption()).decode()
        set_setting(c, "vapid_private", pem, secret=True)
    key = serialization.load_pem_private_key(pem.encode(), None)
    raw = key.public_key().public_bytes(serialization.Encoding.X962, serialization.PublicFormat.UncompressedPoint)
    return pem, base64.urlsafe_b64encode(raw).rstrip(b"=").decode()


def _send_webpush(c: Ctx, sub: dict, payload: dict) -> int:
    from pywebpush import WebPushException, webpush
    pem, _ = vapid_keys(c)
    contact = c.config.public_url if c.config.public_url.startswith("https://") else "mailto:dabir@localhost"
    try:
        webpush(sub, json.dumps(payload, ensure_ascii=False), vapid_private_key=pem, vapid_claims={"sub": contact}, ttl=3600)
        return 201
    except WebPushException as e:
        return e.response.status_code if e.response is not None else 0


async def push(c: Ctx, user_id: int, payload: dict) -> int:
    """Sends to every subscription of the user; drops the ones the push service says are gone. Returns sent count."""
    send = c.extra.get("push_sender") or (lambda sub, p: _send_webpush(c, sub, p))
    sent = 0
    for row in c.all("SELECT * FROM push_subscriptions WHERE user_id = ?", (user_id,)):
        sub = {"endpoint": row["endpoint"], "keys": json.loads(row["keys"])}
        status = await asyncio.to_thread(send, sub, payload)
        if status in (404, 410):
            with c.lock:
                c.conn.execute("DELETE FROM push_subscriptions WHERE id = ?", (row["id"],))
        elif 200 <= status < 300:
            sent += 1
    return sent


def _mark(c: Ctx, key: str) -> bool:
    """True the first time a key is seen: each brief and reminder is sent once."""
    with c.lock:
        cur = c.conn.execute("INSERT OR IGNORE INTO sent_marks(key, created_at) VALUES (?, ?)", (key, now_iso()))
        return cur.rowcount == 1


async def tick(c: Ctx, now: datetime | None = None) -> list[tuple[int, str]]:
    """One scheduler pass. Only users with a push subscription get anything (Android schedules its own)."""
    now = now or datetime.now(timezone.utc)
    sent: list[tuple[int, str]] = []
    users = c.all("SELECT u.* FROM users u WHERE u.disabled = 0 AND EXISTS (SELECT 1 FROM push_subscriptions p WHERE p.user_id = u.id)")
    for user in users:
        local = now.astimezone(dates.ZoneInfo(user["timezone"]))
        day = local.date().isoformat()
        for kind, at in (("morning", user["morning_time"]), ("evening", user["evening_time"])):
            if not at or local.strftime("%H:%M") < at or local.strftime("%H:%M") > _plus(at, 60):
                continue
            if not _mark(c, f"brief:{user['id']}:{kind}:{day}"):
                continue
            b = (morning if kind == "morning" else evening)(c, user)
            if kind == "evening" and not b["left"]:
                continue
            await push(c, user["id"], {"kind": kind, "title": b["title"], "body": b["body"], "url": f"/?brief={kind}"})
            sent.append((user["id"], kind))
        stamp = now.strftime("%Y-%m-%dT%H:%M:%SZ")
        oldest = (now - MISSED_WINDOW).strftime("%Y-%m-%dT%H:%M:%SZ")
        due = c.all("SELECT * FROM tasks WHERE user_id = ? AND deleted_at IS NULL AND done_at IS NULL AND remind_at IS NOT NULL "
                    "AND remind_at <= ? AND remind_at >= ?", (user["id"], stamp, oldest))
        for t in due:
            at = datetime.fromisoformat(t["remind_at"].replace("Z", "+00:00"))
            slot = int((now - at) / PERSISTENT_EVERY) if t["persistent"] else 0
            if not _mark(c, f"rem:{t['id']}:{t['remind_at']}:{slot}"):
                continue
            title = ("پیگیری" if t["kind"] == "followup" else "یادآوری") if user["lang"] == "fa" else ("Follow-up" if t["kind"] == "followup" else "Reminder")
            body = t["title"] + (f" · {_digits(t['due_time'], user['lang'])}" if t["due_time"] else "")
            await push(c, user["id"], {"kind": "reminder", "title": title, "body": body, "task_id": t["id"], "url": "/"})
            sent.append((user["id"], f"reminder:{t['id']}"))
    return sent


def _plus(hhmm: str, minutes: int) -> str:
    h, m = map(int, hhmm.split(":"))
    total = min(h * 60 + m + minutes, 23 * 60 + 59)
    return f"{total // 60:02d}:{total % 60:02d}"


async def _loop(c: Ctx):
    while True:
        try:
            await tick(c)
        except Exception:  # keep the scheduler alive; the next pass retries
            log.exception("scheduler pass failed")
        await asyncio.sleep(30)


def install(c: Ctx) -> None:
    async def start(app):
        if c.extra.get("scheduler") is not False:  # tests drive tick() themselves
            c.extra["scheduler_task"] = asyncio.create_task(_loop(c))

    async def stop(app):
        task = c.extra.get("scheduler_task")
        if task:
            task.cancel()
    c.extra.setdefault("on_start", []).append(start)
    c.extra.setdefault("on_stop", []).append(stop)


# --- API ---------------------------------------------------------------------------------------------------

@router.get("/api/briefs/{kind}")
def brief(kind: str, user=Depends(current_user), c: Ctx = Depends(ctx)):
    if kind not in ("morning", "evening"):
        raise ApiError(404, "not_found")
    return (morning if kind == "morning" else evening)(c, user)


class MoveIn(BaseModel):
    ids: list[str] | None = Field(default=None, max_length=500)


@router.post("/api/review/move-to-tomorrow")
def review_move(body: MoveIn, user=Depends(current_user), c: Ctx = Depends(ctx)):
    return move_to_tomorrow(c, user, body.ids)


@router.get("/api/report/weekly")
def report(user=Depends(current_user), c: Ctx = Depends(ctx)):
    return weekly(c, user)


@router.get("/api/push/key")
def push_key(user=Depends(current_user), c: Ctx = Depends(ctx)):
    return {"key": vapid_keys(c)[1]}


class SubIn(BaseModel):
    endpoint: str = Field(max_length=1000, pattern="^https://")
    keys: dict[str, str]


@router.post("/api/push/subscribe")
def push_subscribe(body: SubIn, user=Depends(current_user), c: Ctx = Depends(ctx)):
    if set(body.keys) != {"p256dh", "auth"}:
        raise ApiError(400, "invalid", field="keys")
    with c.lock:
        c.conn.execute("DELETE FROM push_subscriptions WHERE endpoint = ?", (body.endpoint,))
        c.conn.execute("INSERT INTO push_subscriptions(user_id, device_id, endpoint, keys, created_at) VALUES (?, ?, ?, ?, ?)",
                       (user["id"], user["device_id"], body.endpoint, json.dumps(body.keys), now_iso()))
    return {"ok": True}


class UnsubIn(BaseModel):
    endpoint: str = Field(max_length=1000)


@router.post("/api/push/unsubscribe")
def push_unsubscribe(body: UnsubIn, user=Depends(current_user), c: Ctx = Depends(ctx)):
    with c.lock:
        c.conn.execute("DELETE FROM push_subscriptions WHERE endpoint = ? AND user_id = ?", (body.endpoint, user["id"]))
    return {"ok": True}


@router.post("/api/push/test")
async def push_test(user=Depends(current_user), c: Ctx = Depends(ctx)):
    title = "دبیر" if user["lang"] == "fa" else "Dabir"
    body = "اعلان‌ها روی این مرورگر کار می‌کنند." if user["lang"] == "fa" else "Notifications work on this browser."
    return {"sent": await push(c, user["id"], {"kind": "test", "title": title, "body": body, "url": "/"})}
