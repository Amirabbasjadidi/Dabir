"""Tasks, categories, offline sync with conflict rules, and the undo log.

Sync conflict rules (docs/SYNC.md):
1. A change is applied at most once: a repeated `change_id` is reported as "duplicate" and ignored.
2. Delete wins: a delete is applied even if the row changed meanwhile, and edits to a deleted row are dropped.
3. Done wins: in a conflict a task stays done if either side completed it (the earliest completion is kept).
4. Otherwise, field by field, the later edit (`updated_at`) wins; fields the client did not touch are kept.
A change whose `base_rev` equals the server's current `rev` is not a conflict and is applied as is.
"""
import json
import re
import sqlite3
from datetime import date, timedelta

from fastapi import APIRouter, Depends
from pydantic import BaseModel, Field

from . import dates
from .core import ApiError, Ctx, ctx, current_user, new_id, now_iso

router = APIRouter()

TASK_FIELDS = ("kind", "title", "notes", "person", "category_id", "due_date", "due_time", "remind_at",
               "important", "persistent", "recurrence", "done_at")
CATEGORY_FIELDS = ("name", "color", "position")
KINDS = {"task", "followup", "idea"}
DATE = re.compile(r"^\d{4}-\d{2}-\d{2}$")
TIME = re.compile(r"^([01]\d|2[0-3]):[0-5]\d$")
STAMP = re.compile(r"^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}(:\d{2}(\.\d+)?)?Z$")
FREQS = {"daily", "weekly", "monthly", "yearly"}


def task_dict(r: sqlite3.Row) -> dict:
    d = dict(r)
    d.pop("user_id", None)
    d["important"] = bool(d["important"])
    d["persistent"] = bool(d["persistent"])
    d["recurrence"] = json.loads(d["recurrence"]) if d["recurrence"] else None
    return d


def category_dict(r: sqlite3.Row) -> dict:
    d = dict(r)
    d.pop("user_id", None)
    return d


def clean_task_fields(fields: dict) -> dict:
    """Validates a (partial) task. Raises ApiError(400) with the bad field."""
    out = {}
    for k, v in fields.items():
        if k not in TASK_FIELDS:
            continue
        bad = False
        if k == "kind":
            bad = v not in KINDS
        elif k == "title":
            v = str(v or "").strip()[:500]
            bad = not v
        elif k in ("notes", "person"):
            v = str(v or "")[:4000]
        elif k == "category_id":
            bad = v is not None and not isinstance(v, str)
        elif k == "due_date":
            bad = v is not None and not (isinstance(v, str) and DATE.match(v))
        elif k == "due_time":
            bad = v is not None and not (isinstance(v, str) and TIME.match(v))
        elif k in ("remind_at", "done_at"):
            bad = v is not None and not (isinstance(v, str) and STAMP.match(v))
        elif k in ("important", "persistent"):
            v = int(bool(v))
        elif k == "recurrence":
            if v is not None:
                bad = not (isinstance(v, dict) and v.get("freq") in FREQS)
                if not bad:
                    v = json.dumps({"freq": v["freq"], "interval": max(1, int(v.get("interval") or 1)),
                                    **({"byweekday": sorted({int(x) % 7 for x in v["byweekday"]})} if v.get("byweekday") else {})})
        if bad:
            raise ApiError(400, "invalid", field=k)
        out[k] = v
    return out


def _log(conn, user_id: int, batch_id: str | None, entity: str, entity_id: str, before, after):
    if batch_id:
        conn.execute("INSERT INTO action_log(user_id, batch_id, entity, entity_id, before, after, created_at) VALUES (?, ?, ?, ?, ?, ?, ?)",
                     (user_id, batch_id, entity, entity_id, json.dumps(before, ensure_ascii=False) if before else None,
                      json.dumps(after, ensure_ascii=False) if after else None, now_iso()))


def get_task(c: Ctx, user_id: int, task_id: str, include_deleted=False) -> dict | None:
    row = c.one("SELECT * FROM tasks WHERE id = ? AND user_id = ?" + ("" if include_deleted else " AND deleted_at IS NULL"),
                (task_id, user_id))
    return task_dict(row) if row else None


def create_task(c: Ctx, conn, user_id: int, fields: dict, batch_id: str | None = None, task_id: str | None = None,
                updated_at: str | None = None) -> dict:
    f = clean_task_fields(fields)
    if "title" not in f:
        raise ApiError(400, "invalid", field="title")
    f.setdefault("kind", "task")
    if f.get("category_id") and not conn.execute("SELECT 1 FROM categories WHERE id = ? AND user_id = ?", (f["category_id"], user_id)).fetchone():
        f["category_id"] = None
    now = now_iso()
    tid = task_id or new_id()
    cols = ["id", "user_id", "created_at", "updated_at", "rev", *f.keys()]
    vals = [tid, user_id, now, updated_at or now, c.next_rev(conn), *f.values()]
    conn.execute(f"INSERT INTO tasks({', '.join(cols)}) VALUES ({', '.join('?' * len(cols))})", vals)
    after = task_dict(conn.execute("SELECT * FROM tasks WHERE id = ?", (tid,)).fetchone())
    _log(conn, user_id, batch_id, "task", tid, None, after)
    return after


def update_task(c: Ctx, conn, user_id: int, task_id: str, fields: dict, batch_id: str | None = None,
                updated_at: str | None = None, clean=True) -> dict:
    row = conn.execute("SELECT * FROM tasks WHERE id = ? AND user_id = ? AND deleted_at IS NULL", (task_id, user_id)).fetchone()
    if row is None:
        raise ApiError(404, "not_found")
    before = task_dict(row)
    f = clean_task_fields(fields) if clean else fields
    if f.get("category_id") and not conn.execute("SELECT 1 FROM categories WHERE id = ? AND user_id = ?", (f["category_id"], user_id)).fetchone():
        f["category_id"] = None
    # A new time without an explicit reminder moves the reminder with it.
    if ("due_date" in f or "due_time" in f) and "remind_at" not in f and row["remind_at"]:
        f["remind_at"] = None
    f["updated_at"] = updated_at or now_iso()
    f["rev"] = c.next_rev(conn)
    conn.execute(f"UPDATE tasks SET {', '.join(f'{k} = ?' for k in f)} WHERE id = ?", (*f.values(), task_id))
    after = task_dict(conn.execute("SELECT * FROM tasks WHERE id = ?", (task_id,)).fetchone())
    _log(conn, user_id, batch_id, "task", task_id, before, after)
    return after


def delete_task(c: Ctx, conn, user_id: int, task_id: str, batch_id: str | None = None) -> dict:
    row = conn.execute("SELECT * FROM tasks WHERE id = ? AND user_id = ? AND deleted_at IS NULL", (task_id, user_id)).fetchone()
    if row is None:
        raise ApiError(404, "not_found")
    now = now_iso()
    conn.execute("UPDATE tasks SET deleted_at = ?, updated_at = ?, rev = ? WHERE id = ?", (now, now, c.next_rev(conn), task_id))
    _log(conn, user_id, batch_id, "task", task_id, task_dict(row), None)
    return task_dict(row)


def next_occurrence(due: date, rec: dict) -> date:
    """The next due date after `due` for a recurrence rule {freq, interval, byweekday?}."""
    n = max(1, int(rec.get("interval") or 1))
    freq = rec["freq"]
    if freq == "daily":
        return due + timedelta(days=n)
    if freq == "weekly":
        days = rec.get("byweekday")
        if days:
            week_start = due - timedelta(days=due.weekday())
            for i in range(1, 7 * n + 1):
                d = due + timedelta(days=i)
                if d.weekday() in days and ((d - week_start).days // 7) % n == 0:
                    return d
        return due + timedelta(weeks=n)
    if freq == "monthly":
        m = due.month - 1 + n
        y, m = due.year + m // 12, m % 12 + 1
        for day in range(due.day, 27, -1):
            try:
                return date(y, m, day)
            except ValueError:
                continue
        return date(y, m, min(due.day, 28))
    try:
        return due.replace(year=due.year + n)
    except ValueError:  # 29 Feb
        return due.replace(year=due.year + n, day=28)


def complete_task(c: Ctx, conn, user_id: int, task_id: str, batch_id: str | None = None, tz: str = "Asia/Tehran") -> dict:
    """Marks a task done. A recurring task also gets its next occurrence (a new task)."""
    task = update_task(c, conn, user_id, task_id, {"done_at": now_iso()}, batch_id)
    rec = task.get("recurrence")
    if rec:
        base = date.fromisoformat(task["due_date"]) if task["due_date"] else dates.today_local(tz)
        nxt = next_occurrence(base, rec)
        today = dates.today_local(tz)
        while nxt < today:  # catching up after a long pause: the next one is in the future
            nxt = next_occurrence(nxt, rec)
        fields = {k: task[k] for k in ("kind", "title", "notes", "person", "category_id", "due_time", "important", "persistent", "recurrence")}
        fields["due_date"] = nxt.isoformat()
        if task["remind_at"] and task["due_time"]:
            fields["remind_at"] = dates.local_to_utc_iso(fields["due_date"], task["due_time"], tz)
        task["next"] = create_task(c, conn, user_id, fields, batch_id)
    return task


def undo(c: Ctx, user_id: int, batch_id: str) -> list[dict]:
    """Reverts every change of a batch (newest first). Each restore is a new revision, so it syncs."""
    with c.tx() as conn:
        rows = conn.execute("SELECT * FROM action_log WHERE user_id = ? AND batch_id = ? AND undone_at IS NULL ORDER BY id DESC",
                            (user_id, batch_id)).fetchall()
        if not rows:
            raise ApiError(404, "nothing_to_undo")
        restored = []
        for r in rows:
            table = "tasks" if r["entity"] == "task" else "categories"
            before = json.loads(r["before"]) if r["before"] else None
            now = now_iso()
            if before is None:
                conn.execute(f"UPDATE {table} SET deleted_at = ?, updated_at = ?, rev = ? WHERE id = ? AND user_id = ?",
                             (now, now, c.next_rev(conn), r["entity_id"], user_id))
            else:
                fields = {k: before[k] for k in (TASK_FIELDS if table == "tasks" else CATEGORY_FIELDS)}
                if table == "tasks":
                    fields["important"] = int(fields["important"])
                    fields["persistent"] = int(fields["persistent"])
                    fields["recurrence"] = json.dumps(fields["recurrence"]) if fields["recurrence"] else None
                fields.update(deleted_at=None, updated_at=now, rev=c.next_rev(conn))
                conn.execute(f"UPDATE {table} SET {', '.join(f'{k} = ?' for k in fields)} WHERE id = ? AND user_id = ?",
                             (*fields.values(), r["entity_id"], user_id))
            restored.append(r["entity_id"])
            conn.execute("UPDATE action_log SET undone_at = ? WHERE id = ?", (now_iso(), r["id"]))
    return restored


# --- views -------------------------------------------------------------------------------------------------

VIEWS = {"today", "tomorrow", "overdue", "someday", "upcoming", "ideas", "followups", "done", "all"}


def list_view(c: Ctx, user_id: int, view: str, tz: str) -> list[dict]:
    today = dates.today_local(tz)
    t, tm = today.isoformat(), (today + timedelta(days=1)).isoformat()
    base = "SELECT * FROM tasks WHERE user_id = ? AND deleted_at IS NULL "
    open_task = "AND done_at IS NULL AND kind != 'idea' "
    order = " ORDER BY due_date IS NULL, due_date, due_time IS NULL, due_time, important DESC, created_at"
    q = {
        "today": (open_task + "AND due_date = ?", (t,)),
        "tomorrow": (open_task + "AND due_date = ?", (tm,)),
        "overdue": (open_task + "AND due_date < ?", (t,)),
        "upcoming": (open_task + "AND due_date > ?", (t,)),
        "someday": (open_task + "AND due_date IS NULL", ()),
        "ideas": ("AND kind = 'idea' AND done_at IS NULL", ()),
        "followups": ("AND kind = 'followup' AND done_at IS NULL", ()),
        "done": ("AND done_at IS NOT NULL", ()),
        "all": ("", ()),
    }[view]
    if view == "done":
        order = " ORDER BY done_at DESC LIMIT 200"
    return [task_dict(r) for r in c.all(base + q[0] + order, (user_id, *q[1]))]


# --- REST --------------------------------------------------------------------------------------------------

class TaskIn(BaseModel):
    id: str | None = Field(default=None, max_length=64)
    kind: str = "task"
    title: str = Field(max_length=500)
    notes: str = ""
    person: str = ""
    category_id: str | None = None
    due_date: str | None = None
    due_time: str | None = None
    remind_at: str | None = None
    important: bool = False
    persistent: bool = False
    recurrence: dict | None = None


@router.get("/api/tasks")
def tasks_list(view: str = "today", user=Depends(current_user), c: Ctx = Depends(ctx)):
    if view not in VIEWS:
        raise ApiError(400, "invalid", field="view")
    return list_view(c, user["id"], view, user["timezone"])


@router.post("/api/tasks")
def tasks_create(body: TaskIn, user=Depends(current_user), c: Ctx = Depends(ctx)):
    batch = new_id()
    with c.tx() as conn:
        fields = body.model_dump(exclude={"id"})
        if body.id and conn.execute("SELECT 1 FROM tasks WHERE id = ?", (body.id,)).fetchone():
            raise ApiError(409, "invalid", field="id")
        task = create_task(c, conn, user["id"], fields, batch, task_id=body.id)
    return {"task": task, "batch_id": batch}


@router.patch("/api/tasks/{task_id}")
def tasks_update(task_id: str, body: dict, user=Depends(current_user), c: Ctx = Depends(ctx)):
    batch = new_id()
    with c.tx() as conn:
        if body.get("done") is True:
            task = complete_task(c, conn, user["id"], task_id, batch, user["timezone"])
        else:
            if body.get("done") is False:
                body["done_at"] = None
            task = update_task(c, conn, user["id"], task_id, body, batch)
    return {"task": task, "batch_id": batch}


@router.delete("/api/tasks/{task_id}")
def tasks_delete(task_id: str, user=Depends(current_user), c: Ctx = Depends(ctx)):
    batch = new_id()
    with c.tx() as conn:
        delete_task(c, conn, user["id"], task_id, batch)
    return {"ok": True, "batch_id": batch}


class UndoIn(BaseModel):
    batch_id: str = Field(max_length=64)


@router.post("/api/undo")
def undo_route(body: UndoIn, user=Depends(current_user), c: Ctx = Depends(ctx)):
    return {"restored": undo(c, user["id"], body.batch_id)}


class CategoryIn(BaseModel):
    name: str = Field(min_length=1, max_length=64)
    color: str = Field(default="", max_length=16)
    position: int = 0


@router.get("/api/categories")
def categories_list(user=Depends(current_user), c: Ctx = Depends(ctx)):
    return [category_dict(r) for r in c.all("SELECT * FROM categories WHERE user_id = ? AND deleted_at IS NULL ORDER BY position, name", (user["id"],))]


@router.post("/api/categories")
def categories_create(body: CategoryIn, user=Depends(current_user), c: Ctx = Depends(ctx)):
    cid = new_id()
    with c.tx() as conn:
        conn.execute("INSERT INTO categories(id, user_id, name, color, position, updated_at, rev) VALUES (?, ?, ?, ?, ?, ?, ?)",
                     (cid, user["id"], body.name.strip(), body.color, body.position, now_iso(), c.next_rev(conn)))
    return category_dict(c.one("SELECT * FROM categories WHERE id = ?", (cid,)))


@router.patch("/api/categories/{cat_id}")
def categories_update(cat_id: str, body: CategoryIn, user=Depends(current_user), c: Ctx = Depends(ctx)):
    with c.tx() as conn:
        n = conn.execute("UPDATE categories SET name = ?, color = ?, position = ?, updated_at = ?, rev = ? WHERE id = ? AND user_id = ? AND deleted_at IS NULL",
                         (body.name.strip(), body.color, body.position, now_iso(), c.next_rev(conn), cat_id, user["id"])).rowcount
    if not n:
        raise ApiError(404, "not_found")
    return category_dict(c.one("SELECT * FROM categories WHERE id = ?", (cat_id,)))


@router.delete("/api/categories/{cat_id}")
def categories_delete(cat_id: str, user=Depends(current_user), c: Ctx = Depends(ctx)):
    with c.tx() as conn:
        now = now_iso()
        n = conn.execute("UPDATE categories SET deleted_at = ?, updated_at = ?, rev = ? WHERE id = ? AND user_id = ? AND deleted_at IS NULL",
                         (now, now, c.next_rev(conn), cat_id, user["id"])).rowcount
        if n:
            for (tid,) in conn.execute("SELECT id FROM tasks WHERE category_id = ? AND user_id = ?", (cat_id, user["id"])).fetchall():
                conn.execute("UPDATE tasks SET category_id = NULL, updated_at = ?, rev = ? WHERE id = ?", (now, c.next_rev(conn), tid))
    if not n:
        raise ApiError(404, "not_found")
    return {"ok": True}


# --- sync --------------------------------------------------------------------------------------------------

class Change(BaseModel):
    change_id: str = Field(max_length=64)
    entity: str = Field(pattern="^(task|category)$")
    id: str = Field(max_length=64)
    op: str = Field(pattern="^(upsert|delete)$")
    fields: dict = {}
    base_rev: int | None = None
    updated_at: str = Field(max_length=32)


class SyncIn(BaseModel):
    cursor: int = 0
    changes: list[Change] = Field(default=[], max_length=1000)


def _apply_task_change(c: Ctx, conn, user_id: int, ch: Change, tz: str) -> str:
    row = conn.execute("SELECT * FROM tasks WHERE id = ?", (ch.id,)).fetchone()
    if row is not None and row["user_id"] != user_id:
        return "rejected"  # another user's id: never touch it
    if row is None:
        if ch.op == "delete":
            return "applied"
        create_task(c, conn, user_id, ch.fields, task_id=ch.id, updated_at=ch.updated_at)
        return "applied"
    if row["deleted_at"]:
        return "merged"  # delete wins
    if ch.op == "delete":
        delete_task(c, conn, user_id, ch.id)
        return "applied"
    # A client that completed a recurring task offline already created the next occurrence itself.
    next_created = bool(ch.fields.get("_next_created"))
    fields = clean_task_fields(ch.fields)
    status = "applied"
    if ch.base_rev is not None and ch.base_rev != row["rev"]:
        status = "merged"
        client_newer = ch.updated_at >= row["updated_at"]
        merged = {}
        for k, v in fields.items():
            if k == "done_at":
                both = [x for x in (v, row["done_at"]) if x]
                merged[k] = min(both) if both else None
            elif client_newer:
                merged[k] = v
        fields = merged
    if fields:
        was_done = row["done_at"]
        if fields.get("done_at") and not was_done and row["recurrence"] and not next_created:
            done_at = fields.pop("done_at")
            complete_task(c, conn, user_id, ch.id, tz=tz)
            conn.execute("UPDATE tasks SET done_at = ? WHERE id = ?", (done_at, ch.id))
            if fields:
                update_task(c, conn, user_id, ch.id, fields, updated_at=max(ch.updated_at, row["updated_at"]), clean=False)
        else:
            update_task(c, conn, user_id, ch.id, fields, updated_at=max(ch.updated_at, row["updated_at"]), clean=False)
    return status


def _apply_category_change(c: Ctx, conn, user_id: int, ch: Change) -> str:
    row = conn.execute("SELECT * FROM categories WHERE id = ?", (ch.id,)).fetchone()
    if row is not None and row["user_id"] != user_id:
        return "rejected"
    now = now_iso()
    f = {k: ch.fields[k] for k in CATEGORY_FIELDS if k in ch.fields}
    if row is None:
        if ch.op == "delete" or not str(f.get("name", "")).strip():
            return "applied"
        conn.execute("INSERT INTO categories(id, user_id, name, color, position, updated_at, rev) VALUES (?, ?, ?, ?, ?, ?, ?)",
                     (ch.id, user_id, str(f["name"])[:64], str(f.get("color", ""))[:16], int(f.get("position", 0)), ch.updated_at, c.next_rev(conn)))
        return "applied"
    if row["deleted_at"]:
        return "merged"
    if ch.op == "delete":
        conn.execute("UPDATE categories SET deleted_at = ?, updated_at = ?, rev = ? WHERE id = ?", (now, now, c.next_rev(conn), ch.id))
        return "applied"
    if ch.base_rev is not None and ch.base_rev != row["rev"] and ch.updated_at < row["updated_at"]:
        return "merged"  # the server's edit is newer
    if f:
        f.update(updated_at=ch.updated_at, rev=c.next_rev(conn))
        conn.execute(f"UPDATE categories SET {', '.join(f'{k} = ?' for k in f)} WHERE id = ?", (*f.values(), ch.id))
    return "applied"


@router.post("/api/sync")
def sync(body: SyncIn, user=Depends(current_user), c: Ctx = Depends(ctx)):
    results = []
    uid = user["id"]
    for ch in body.changes:
        try:
            with c.tx() as conn:
                if conn.execute("SELECT 1 FROM applied_changes WHERE user_id = ? AND change_id = ?", (uid, ch.change_id)).fetchone():
                    results.append({"change_id": ch.change_id, "status": "duplicate"})
                    continue
                if not STAMP.match(ch.updated_at):
                    raise ApiError(400, "invalid", field="updated_at")
                status = (_apply_task_change(c, conn, uid, ch, user["timezone"]) if ch.entity == "task"
                          else _apply_category_change(c, conn, uid, ch))
                conn.execute("INSERT INTO applied_changes(change_id, user_id, applied_at) VALUES (?, ?, ?)", (ch.change_id, uid, now_iso()))
            results.append({"change_id": ch.change_id, "status": status})
        except ApiError as e:
            results.append({"change_id": ch.change_id, "status": "rejected", "error": e.code, **e.extra})
    tasks = [task_dict(r) for r in c.all("SELECT * FROM tasks WHERE user_id = ? AND rev > ? ORDER BY rev", (uid, body.cursor))]
    cats = [category_dict(r) for r in c.all("SELECT * FROM categories WHERE user_id = ? AND rev > ? ORDER BY rev", (uid, body.cursor))]
    cursor = max([body.cursor, *(t["rev"] for t in tasks), *(x["rev"] for x in cats)])
    return {"cursor": cursor, "results": results, "tasks": tasks, "categories": cats}
