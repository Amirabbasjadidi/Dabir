"""The secretary agent: system prompt, tools, the tool loop, plans (confirmation cards) and undo."""
import json
import re
import time
from datetime import date, datetime, timedelta

from . import dates, provider
from .core import ApiError, Ctx, new_id, now_iso
from .tasks import complete_task, create_task, delete_task, list_view, task_dict, update_task

MAX_ROUNDS = 8
MAX_HISTORY = 40
PLAN_TTL = 30 * 60
WEEKDAYS = {"mon": 0, "tue": 1, "wed": 2, "thu": 3, "fri": 4, "sat": 5, "sun": 6}

TONES = {
    "formal": {"fa": "رسمی و مؤدبانه، با «شما».", "en": "Formal and polite."},
    "casual": {"fa": "خودمانی و محاوره‌ای، مثل یک همکار نزدیک.", "en": "Casual, like a close colleague."},
    "short": {"fa": "خیلی کوتاه؛ حداکثر یک جمله.", "en": "Very short; one sentence at most."},
    "friendly": {"fa": "گرم و دوستانه ولی مختصر.", "en": "Warm and friendly but brief."},
}

SYSTEM_FA = """تو «دبیر» هستی، منشی شخصی {name}. کارها، یادآوری‌ها، پیگیری‌ها و ایده‌هایش را با ابزارها مدیریت می‌کنی.

اکنون: {now} (منطقهٔ زمانی {tz}). امروز {today_j} است.
جدول روزهای پیش رو (برای تبدیل «پنجشنبه»، «پس‌فردا»، «۵ دی» و … به تاریخ؛ خودت حساب تقویمی نکن، از جدول بخوان):
{table}

دسته‌ها: {categories}
واژه‌نامهٔ کاربر (نام‌ها و برندها؛ متن گفتاری ممکن است این‌ها را غلط نوشته باشد): {vocab}

قواعد:
- تاریخ‌ها را در ابزارها به میلادی YYYY-MM-DD و ساعت را HH:MM (۲۴ساعته) بده. برای «یه ربع دیگه»، «یه ربعی»، «نیم ساعت دیگه» از in_minutes استفاده کن (یه ربع = ۱۵).
- «ساعت چهار» بدون قید یعنی ۱۶:۰۰ اگر کاری روزانه است و ساعت ۴ صبح بی‌معناست.
- متن ممکن است از گفتار به متن آمده و غلط داشته باشد (مثلاً «رنگ بزنم» یعنی «زنگ بزنم»). معنای محتمل را بفهم.
- اگر کاربر حرفش را اصلاح کرد («ساعت چهار، نه پنج») آخرین گفته ملاک است.
- اگر خودِ کار یا روزش واقعاً مبهم است، یک سؤال کوتاه بپرس و چیزی از خودت نساز. اگر فقط ساعت نگفته، بدون ساعت ثبت کن.
- برای تیک زدن، جابه‌جا کردن یا حذف، اول با find_tasks شناسهٔ کار را پیدا کن. اگر کاری پیدا نشد بگو پیدا نشد و پیشنهاد بده اضافه‌اش کنی، ولی بقیهٔ دستور را انجام بده.
- چند دستور در یک جمله را همه را انجام بده.
- «پیگیری» یعنی قولی که کس دیگری داده (add_followup). «ایده» را با add_idea ثبت کن. واگذاری کار به همکاران پشتیبانی نمی‌شود.
- همیشه در پایان یک پاسخ کوتاه و مناسبِ خواندن با صدا بده (بدون جدول، بدون نشانه‌گذاری مارک‌داون). برای «چی مونده؟» فهرست را با جمله بگو.
- لحن: {tone}
{mode_note}"""

SYSTEM_EN = """You are "Dabir", the personal secretary of {name}. You manage their tasks, reminders, follow-ups and ideas with tools.

Now: {now} (time zone {tz}). Today is {today_j}.
Upcoming days (use this table to turn "Thursday", "the day after tomorrow", "5 Dey" etc. into dates; do not do calendar math yourself):
{table}

Categories: {categories}
User vocabulary (names and brands; speech-to-text may misspell them): {vocab}

Rules:
- Give dates to tools as Gregorian YYYY-MM-DD and times as 24-hour HH:MM. For "in a quarter of an hour", "in half an hour" use in_minutes.
- Text may come from speech recognition and contain errors; infer the likely meaning.
- If the user corrects themselves ("at four, no five") the last statement wins.
- If the task or its day is genuinely unclear, ask one short question; never invent. If only the time is missing, add it without a time.
- To complete, move or delete, first find the task id with find_tasks. If an item does not exist, say so and offer to add it, but still do the rest of the command.
- Do every command in a sentence.
- A "follow-up" is a promise someone else made (add_followup). Ideas go to add_idea. Assigning work to colleagues is not supported.
- Always finish with a short reply that reads well aloud (no tables, no markdown). Answer "what's left?" in sentences.
- Tone: {tone}
{mode_note}"""

PLAN_NOTE = {
    "fa": "این دستور با صدا یا عکس آمده: کارهای تغییردهنده فقط پیشنهاد می‌شوند و کاربر تأیید می‌کند. در پاسخ بگو چه کاری انجام خواهد شد.",
    "en": "This command came by voice or photo: changes are only proposed and the user confirms them. Say what will be done.",
}
THINK_NOTE = {
    "fa": "حالت «با من فکر کن»: هم‌فکری کن، اولویت‌بندی پیشنهاد بده، و فقط اگر کاربر صریحاً خواست چیزی را تغییر بده. پاسخ می‌تواند کمی بلندتر باشد.",
    "en": "\"Think with me\" mode: help the user think, suggest priorities, and change things only if explicitly asked. Replies may be a little longer.",
}


def _fn(name, desc, props, required=()):
    return {"type": "function", "function": {"name": name, "description": desc, "parameters": {
        "type": "object", "properties": props, "required": list(required), "additionalProperties": False}}}


_WHEN = {
    "date": {"type": "string", "description": "YYYY-MM-DD (Gregorian, from the table)"},
    "time": {"type": "string", "description": "HH:MM, 24-hour"},
    "in_minutes": {"type": "integer", "description": "Relative time from now in minutes (e.g. 15 for 'in a quarter of an hour')"},
}
_RECUR = {"type": "object", "description": "Repeat rule", "properties": {
    "freq": {"type": "string", "enum": ["daily", "weekly", "monthly", "yearly"]},
    "interval": {"type": "integer"},
    "weekdays": {"type": "array", "items": {"type": "string", "enum": list(WEEKDAYS)}}}, "required": ["freq"]}

TOOLS = [
    _fn("add_task", "Add a task (optionally with a time, reminder and repetition).", {
        "title": {"type": "string"}, **_WHEN,
        "category": {"type": "string", "description": "Category name"},
        "important": {"type": "boolean"},
        "persistent": {"type": "boolean", "description": "Keep reminding until done"},
        "remind_before_minutes": {"type": "integer", "description": "Remind this many minutes before the time (default 0)"},
        "no_reminder": {"type": "boolean"},
        "recurrence": _RECUR, "notes": {"type": "string"}}, ["title"]),
    _fn("find_tasks", "Find the user's tasks by words in the title and/or a view. Returns ids.", {
        "query": {"type": "string"},
        "view": {"type": "string", "enum": ["today", "tomorrow", "overdue", "upcoming", "someday", "ideas", "followups", "done", "open"]}}),
    _fn("complete_task", "Mark a task done.", {"task_id": {"type": "string"}}, ["task_id"]),
    _fn("reschedule_task", "Move a task to another day and/or time. Without date/time/in_minutes it becomes 'someday'.",
        {"task_id": {"type": "string"}, **_WHEN}, ["task_id"]),
    _fn("update_task", "Change a task's title, category, importance, repetition or notes.", {
        "task_id": {"type": "string"}, "title": {"type": "string"}, "category": {"type": "string"},
        "important": {"type": "boolean"}, "persistent": {"type": "boolean"}, "recurrence": _RECUR,
        "notes": {"type": "string"}}, ["task_id"]),
    _fn("delete_task", "Delete a task.", {"task_id": {"type": "string"}}, ["task_id"]),
    _fn("add_followup", "Track a promise someone else made, to check on the due day.", {
        "person": {"type": "string"}, "what": {"type": "string"}, **_WHEN}, ["person", "what"]),
    _fn("add_idea", "Save an idea to the idea inbox.", {"text": {"type": "string"}}, ["text"]),
    _fn("add_category", "Create a category.", {"name": {"type": "string"}}, ["name"]),
    _fn("weekly_report", "What the user got done in the last 7 days and what is still open.", {}),
]
MUTATING = {"add_task", "complete_task", "reschedule_task", "update_task", "delete_task", "add_followup", "add_idea", "add_category"}


def system_prompt(c: Ctx, user, mode: str) -> str:
    lang = user["lang"]
    now = dates.now_local(user["timezone"])
    cats = [r["name"] for r in c.all("SELECT name FROM categories WHERE user_id = ? AND deleted_at IS NULL ORDER BY position", (user["id"],))]
    vocab = json.loads(user["vocabulary"])
    tmpl = SYSTEM_FA if lang == "fa" else SYSTEM_EN
    note = PLAN_NOTE[lang] if mode == "plan" else THINK_NOTE[lang] if mode == "think" else ""
    return tmpl.format(
        name=user["display_name"] or user["username"], now=now.strftime("%Y-%m-%d %H:%M (%A)"), tz=user["timezone"],
        today_j=dates.jalali_str(now.date(), lang), table=dates.date_table(now, lang),
        categories="، ".join(cats) if lang == "fa" else ", ".join(cats), vocab="، ".join(vocab) or "-",
        tone=TONES.get(user["tone"], TONES["friendly"])[lang], mode_note=note)


# --- tool execution ----------------------------------------------------------------------------------------

class ToolError(Exception):
    pass


def _when(args: dict, tz: str) -> tuple[str | None, str | None]:
    if args.get("in_minutes") is not None:
        at = dates.now_local(tz) + timedelta(minutes=int(args["in_minutes"]))
        return at.date().isoformat(), at.strftime("%H:%M")
    d, t = args.get("date"), args.get("time")
    if d:
        try:
            date.fromisoformat(d)
        except ValueError:
            raise ToolError(f"bad date {d!r}; use YYYY-MM-DD")
    if t and not re.fullmatch(r"([01]\d|2[0-3]):[0-5]\d", t):
        raise ToolError(f"bad time {t!r}; use HH:MM")
    if t and not d:
        d = dates.today_local(tz).isoformat()
        if t <= dates.now_local(tz).strftime("%H:%M"):  # "at 9" said at 10 means tomorrow
            d = (dates.today_local(tz) + timedelta(days=1)).isoformat()
    return d, t


def _recurrence(r: dict | None) -> dict | None:
    if not r:
        return None
    out = {"freq": r.get("freq"), "interval": r.get("interval") or 1}
    if r.get("weekdays"):
        out["byweekday"] = [WEEKDAYS[w] for w in r["weekdays"] if w in WEEKDAYS]
    return out


def _category_id(conn, user_id: int, name: str | None) -> str | None:
    if not name:
        return None
    row = conn.execute("SELECT id FROM categories WHERE user_id = ? AND deleted_at IS NULL AND name = ?", (user_id, name.strip())).fetchone()
    if row is None:
        raise ToolError(f"no category named {name!r}")
    return row["id"]


def _short(t: dict) -> dict:
    return {k: t[k] for k in ("id", "title", "kind", "person", "due_date", "due_time", "important", "done_at") if t.get(k) not in (None, "", False)} | (
        {"due_jalali": dates.jalali_str(date.fromisoformat(t["due_date"]))} if t.get("due_date") else {})


def _owned(conn, user_id: int, task_id: str) -> dict:
    row = conn.execute("SELECT * FROM tasks WHERE id = ? AND user_id = ? AND deleted_at IS NULL", (task_id, user_id)).fetchone()
    if row is None:
        raise ToolError("no task with that id; use find_tasks first")
    return task_dict(row)


def run_tool(c: Ctx, user, name: str, args: dict, batch_id: str, dry_run: bool) -> dict:
    """Executes one tool call. In dry-run (plan) mode changes are validated but not saved."""
    uid, tz = user["id"], user["timezone"]

    def task_fields(a: dict, kind="task") -> dict:
        d, t = _when(a, tz)
        f = {"kind": kind, "title": a.get("title") or a.get("what") or a.get("text"), "due_date": d, "due_time": t,
             "important": bool(a.get("important")), "persistent": bool(a.get("persistent")),
             "notes": a.get("notes") or "", "person": a.get("person") or "", "recurrence": _recurrence(a.get("recurrence"))}
        if d and t and not a.get("no_reminder"):
            at = datetime.fromisoformat(dates.local_to_utc_iso(d, t, tz).replace("Z", "+00:00"))
            f["remind_at"] = (at - timedelta(minutes=int(a.get("remind_before_minutes") or 0))).strftime("%Y-%m-%dT%H:%M:%SZ")
        elif kind == "followup" and d:
            f["remind_at"] = dates.local_to_utc_iso(d, user["morning_time"], tz)
        return f

    if name == "find_tasks":
        view = args.get("view") or "open"
        rows = list_view(c, uid, "all" if view == "open" else view, tz)
        if view == "open":
            rows = [r for r in rows if not r["done_at"] and not r["deleted_at"]]
        q = (args.get("query") or "").strip()
        if q:
            words = [w for w in re.split(r"\s+", q) if len(w) > 1]
            rows = [r for r in rows if any(w in r["title"] or w in r["person"] for w in words)] or \
                   [r for r in rows if q in r["title"]]
        return {"tasks": [_short(r) for r in rows[:30]], "count": len(rows)}
    if name == "weekly_report":
        since = (datetime.utcnow() - timedelta(days=7)).strftime("%Y-%m-%dT%H:%M:%SZ")
        done = c.all("SELECT * FROM tasks WHERE user_id = ? AND deleted_at IS NULL AND done_at >= ? ORDER BY done_at", (uid, since))
        open_ = list_view(c, uid, "overdue", tz) + list_view(c, uid, "today", tz)
        return {"done_count": len(done), "done": [r["title"] for r in done][:40], "open_today_or_overdue": len(open_)}
    if name not in MUTATING:
        raise ToolError(f"unknown tool {name}")

    with c.tx() as conn:
        if name == "add_task":
            f = task_fields(args)
            f["category_id"] = _category_id(conn, uid, args.get("category"))
            if not f["title"]:
                raise ToolError("title is required")
            if dry_run:
                return {"status": "pending_confirmation", "task": _short({**f, "id": "new"})}
            return {"status": "added", "task": _short(create_task(c, conn, uid, f, batch_id))}
        if name in ("add_followup", "add_idea"):
            kind = "followup" if name == "add_followup" else "idea"
            f = task_fields(args, kind)
            if not f["title"]:
                raise ToolError("text is required")
            if dry_run:
                return {"status": "pending_confirmation", "task": _short({**f, "id": "new"})}
            return {"status": "added", "task": _short(create_task(c, conn, uid, f, batch_id))}
        if name == "add_category":
            nm = (args.get("name") or "").strip()[:64]
            if not nm:
                raise ToolError("name is required")
            if dry_run:
                return {"status": "pending_confirmation"}
            cid = new_id()
            conn.execute("INSERT INTO categories(id, user_id, name, updated_at, rev) VALUES (?, ?, ?, ?, ?)",
                         (cid, uid, nm, now_iso(), c.next_rev(conn)))
            conn.execute("INSERT INTO action_log(user_id, batch_id, entity, entity_id, before, after, created_at) VALUES (?, ?, 'category', ?, NULL, ?, ?)",
                         (uid, batch_id, cid, json.dumps({"name": nm}), now_iso()))
            return {"status": "added"}
        task = _owned(conn, uid, args.get("task_id", ""))
        if name == "complete_task":
            if task["done_at"]:
                return {"status": "already_done", "task": _short(task)}
            if dry_run:
                return {"status": "pending_confirmation", "task": _short(task)}
            return {"status": "done", "task": _short(complete_task(c, conn, uid, task["id"], batch_id, tz))}
        if name == "delete_task":
            if dry_run:
                return {"status": "pending_confirmation", "task": _short(task)}
            delete_task(c, conn, uid, task["id"], batch_id)
            return {"status": "deleted", "task": _short(task)}
        if name == "reschedule_task":
            d, t = _when(args, tz)
            f = {"due_date": d, "due_time": t, "remind_at": dates.local_to_utc_iso(d, t, tz) if d and t else None}
        else:  # update_task
            f = {k: args[k] for k in ("title", "important", "persistent", "notes") if k in args}
            if "category" in args:
                f["category_id"] = _category_id(conn, uid, args["category"])
            if "recurrence" in args:
                f["recurrence"] = _recurrence(args["recurrence"])
        if dry_run:
            return {"status": "pending_confirmation", "task": _short({**task, **f})}
        return {"status": "updated", "task": _short(update_task(c, conn, uid, task["id"], f, batch_id))}


# --- conversations and the loop ----------------------------------------------------------------------------

def _load_conversation(c: Ctx, user_id: int, conv_id: str | None, mode: str) -> tuple[str, list]:
    if conv_id:
        row = c.one("SELECT * FROM conversations WHERE id = ? AND user_id = ?", (conv_id, user_id))
        if row:
            return conv_id, json.loads(row["messages"])
    return new_id(), []


def _save_conversation(c: Ctx, user_id: int, conv_id: str, mode: str, messages: list) -> None:
    # Keep the tail, starting at a user message so no tool result is orphaned.
    if len(messages) > MAX_HISTORY:
        tail = messages[-MAX_HISTORY:]
        while tail and tail[0].get("role") != "user":
            tail = tail[1:]
        messages = tail
    with c.lock:
        c.conn.execute(
            "INSERT INTO conversations(id, user_id, mode, messages, created_at, updated_at) VALUES (?, ?, ?, ?, ?, ?) "
            "ON CONFLICT(id) DO UPDATE SET messages = excluded.messages, updated_at = excluded.updated_at",
            (conv_id, user_id, mode, json.dumps(messages, ensure_ascii=False), now_iso(), now_iso()))


def summarize(action: dict, lang: str) -> str:
    """A one-line human description of an action, for confirmation cards and fallback replies."""
    a, r = action["args"], action.get("result", {})
    t = r.get("task", {}) if isinstance(r, dict) else {}
    title = t.get("title") or a.get("title") or a.get("what") or a.get("text") or a.get("name") or ""
    when = " ".join(x for x in (t.get("due_jalali") if lang == "fa" else t.get("due_date"), t.get("due_time")) if x)
    verbs = {
        "fa": {"add_task": "افزودن", "add_followup": "پیگیری", "add_idea": "ایده", "add_category": "دستهٔ جدید",
               "complete_task": "انجام‌شده", "reschedule_task": "جابه‌جایی", "update_task": "ویرایش", "delete_task": "حذف"},
        "en": {"add_task": "Add", "add_followup": "Follow up", "add_idea": "Idea", "add_category": "New category",
               "complete_task": "Done", "reschedule_task": "Move", "update_task": "Edit", "delete_task": "Delete"},
    }[lang]
    who = f"{a.get('person')}: " if a.get("person") else ""
    return f"{verbs.get(action['tool'], action['tool'])}: {who}{title}" + (f" — {when}" if when else "")


async def run(c: Ctx, user, text: str, *, conversation_id: str | None = None, mode: str = "apply",
              source: str = "text") -> dict:
    """mode: apply (text commands), plan (voice/photo: propose, confirm later), think (think-with-me chat)."""
    lang = user["lang"]
    conv_id, history = _load_conversation(c, user["id"], conversation_id, mode)
    messages = [{"role": "system", "content": system_prompt(c, user, mode)}, *history, {"role": "user", "content": text}]
    batch_id = new_id()
    actions: list[dict] = []
    seen: set[str] = set()
    reply = ""
    nudged = False
    model = None
    think_model = provider.load_config(c).think_model if mode == "think" else None
    for _ in range(MAX_ROUNDS):
        try:
            msg, model = await provider.chat(c, messages, TOOLS, user_id=user["id"], kind=mode, model=think_model)
        except provider.ProviderError as e:
            if actions:  # partial work was done; say so instead of failing silently
                reply = ""
                break
            raise ApiError(503 if "not configured" not in str(e) else 503,
                           "provider_unconfigured" if "not configured" in str(e) else "provider_error")
        calls = provider.tool_calls(msg)
        messages.append({k: v for k, v in msg.items() if k in ("role", "content", "tool_calls")} | {"role": "assistant"})
        if not calls:
            reply = (msg.get("content") or "").strip()
            if reply or nudged:
                break
            nudged = True
            messages.append({"role": "system", "content": "Now reply to the user in one or two short spoken sentences." if lang == "en"
                             else "حالا در یک یا دو جملهٔ کوتاه و گفتاری به کاربر جواب بده."})
            continue
        for call_id, name, args in calls:
            key = f"{name}:{json.dumps(args, sort_keys=True, ensure_ascii=False)}"
            if name in MUTATING and key in seen:
                result = {"status": "skipped_duplicate"}  # never apply the same action twice
            else:
                seen.add(key)
                try:
                    result = run_tool(c, user, name, args, batch_id, dry_run=(mode == "plan"))
                except ToolError as e:
                    result = {"error": str(e)}
                except ApiError as e:
                    result = {"error": e.code, **e.extra}
                if name in MUTATING and "error" not in result and result.get("status") not in ("already_done",):
                    actions.append({"tool": name, "args": args, "result": result})
            messages.append({"role": "tool", "tool_call_id": call_id, "content": json.dumps(result, ensure_ascii=False)})
    if not reply:
        reply = ("؛ ".join(summarize(a, lang) for a in actions) or "انجام شد.") if lang == "fa" else \
                ("; ".join(summarize(a, lang) for a in actions) or "Done.")
    for a in actions:
        a["summary"] = summarize(a, lang)
    _save_conversation(c, user["id"], conv_id, mode, messages[1:])
    out = {"conversation_id": conv_id, "reply": reply, "actions": actions, "model": model, "source": source}
    if mode == "plan":
        plans = c.extra.setdefault("plans", {})
        now = time.time()
        for k in [k for k, v in plans.items() if v["at"] < now - PLAN_TTL]:
            plans.pop(k)
        plan_id = new_id()
        plans[plan_id] = {"user_id": user["id"], "actions": actions, "at": now}
        out["plan_id"] = plan_id
        out["batch_id"] = None
    else:
        out["batch_id"] = batch_id if actions else None
    return out


def apply_plan(c: Ctx, user, plan_id: str, selected: list[int] | None) -> dict:
    plan = c.extra.get("plans", {}).pop(plan_id, None)
    if plan is None or plan["user_id"] != user["id"]:
        raise ApiError(404, "not_found")
    batch_id = new_id()
    applied, errors = [], []
    for i, a in enumerate(plan["actions"]):
        if selected is not None and i not in selected:
            continue
        try:
            a = {**a, "result": run_tool(c, user, a["tool"], a["args"], batch_id, dry_run=False)}
            a["summary"] = summarize(a, user["lang"])
            applied.append(a)
        except (ToolError, ApiError) as e:
            errors.append({"index": i, "error": str(e) if isinstance(e, ToolError) else e.code})
    return {"batch_id": batch_id if applied else None, "applied": applied, "errors": errors}
