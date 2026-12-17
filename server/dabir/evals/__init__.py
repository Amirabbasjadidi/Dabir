"""Evaluation set for the agent: realistic Persian commands with checkable outcomes (fictional names only).

Run against the configured provider:
    AVALAI_API_KEY=... python -m dabir.evals [--base-url URL] [--model M] [--only id,id] [--out report.md]
Without a key it runs against the built-in mock provider (useful only to check the runner itself).
"""
import argparse
import asyncio
import json
import os
import sys
import tempfile
from datetime import datetime, timedelta
from importlib import resources
from pathlib import Path

from .. import agent, dates, provider
from ..core import Config, open_ctx
from ..tasks import create_task
from ..users import create_user

WEEKDAY = {"mon": 0, "tue": 1, "wed": 2, "thu": 3, "fri": 4, "sat": 5, "sun": 6}


def cases() -> list[dict]:
    return json.loads(resources.files("dabir.evals").joinpath("cases.json").read_text(encoding="utf-8"))


def _resolve_day(spec: str, today) -> str:
    if spec.startswith("next:"):
        wd = WEEKDAY[spec[5:]]
        days = (wd - today.weekday()) % 7 or 7
        return (today + timedelta(days=days)).isoformat()
    return (today + timedelta(days=int(spec))).isoformat()


def _check_task(t: dict, exp: dict, today, tz: str, cats: dict) -> list[str]:
    fails = []
    title = t["title"] + " " + t.get("person", "")
    if "title_has" in exp and exp["title_has"] not in title:
        fails.append(f"title {t['title']!r} lacks {exp['title_has']!r}")
    if "title_has_any" in exp and not any(w in title for w in exp["title_has_any"]):
        fails.append(f"title {t['title']!r} lacks any of {exp['title_has_any']}")
    if "person_has" in exp and exp["person_has"] not in title:
        fails.append(f"person/title {title!r} lacks {exp['person_has']!r}")
    if "kind" in exp and t["kind"] != exp["kind"]:
        fails.append(f"kind {t['kind']} != {exp['kind']}")
    if "due" in exp and t["due_date"] != _resolve_day(exp["due"], today):
        fails.append(f"due {t['due_date']} != {_resolve_day(exp['due'], today)}")
    if "time" in exp and t["due_time"] != exp["time"]:
        fails.append(f"time {t['due_time']} != {exp['time']}")
    if "recurrence" in exp and (t.get("recurrence") or {}).get("freq") != exp["recurrence"]:
        fails.append(f"recurrence {t.get('recurrence')} != {exp['recurrence']}")
    if "category" in exp and cats.get(t.get("category_id")) != exp["category"]:
        fails.append(f"category {cats.get(t.get('category_id'))} != {exp['category']}")
    if "in_minutes" in exp:
        target = dates.now_local(tz) + timedelta(minutes=exp["in_minutes"])
        got = datetime.fromisoformat(f"{t['due_date']}T{t['due_time'] or '00:00'}").replace(tzinfo=target.tzinfo) if t["due_date"] else None
        if not got or abs((got - target).total_seconds()) > 180:
            fails.append(f"due {t['due_date']} {t['due_time']} is not ~{exp['in_minutes']} min from now")
    return fails


def evaluate(case: dict, result: dict, tasks_after: list[dict], today, tz: str, cats: dict) -> list[str]:
    exp, fails = case["expect"], []
    tools = [a["tool"] for a in result["actions"]]
    reply = result["reply"]
    if not reply.strip():
        fails.append("empty reply")
    is_question = "؟" in reply or "?" in reply
    if "question_or" in exp:
        if not is_question and not all(t["name"] in tools for t in exp["question_or"]["tools"]):
            fails.append(f"neither a question nor {exp['question_or']['tools']}; tools={tools}")
        return fails
    if exp.get("question") and not is_question:
        fails.append("expected a clarifying question")
    if exp.get("no_changes") and tools:
        fails.append(f"expected no changes, got {tools}")
    for want in exp.get("tools", []):
        if tools.count(want["name"]) < sum(1 for w in exp["tools"] if w["name"] == want["name"]):
            fails.append(f"missing tool {want['name']} (got {tools})")
            break
    for bad in exp.get("not_tools", []):
        if bad in tools:
            fails.append(f"unexpected tool {bad}")
    if "reply_has_any" in exp and not any(w in reply for w in exp["reply_has_any"]):
        fails.append(f"reply lacks any of {exp['reply_has_any']}")
    if "reply_has_all" in exp and not all(w in reply for w in exp["reply_has_all"]):
        fails.append(f"reply lacks some of {exp['reply_has_all']}")
    live = [t for t in tasks_after if not t["deleted_at"]]
    seeded = {s["title"] for s in case.get("seed", [])}
    new_or_changed = [t for t in live if t["title"] not in seeded or t["rev"] > t.get("_seed_rev", 0)]
    for exp_t in ([exp["task"]] if "task" in exp else []) + exp.get("tasks", []):
        candidates = [t for t in (new_or_changed or live) if not _check_task(t, {k: v for k, v in exp_t.items() if k in ("title_has", "title_has_any", "person_has")}, today, tz, cats)]
        if not candidates:
            fails.append(f"no task matching {exp_t}")
            continue
        errs = min((_check_task(t, exp_t, today, tz, cats) for t in candidates), key=len)
        fails += errs
    if "gone" in exp and any(t["title"] == exp["gone"] for t in live):
        fails.append(f"{exp['gone']!r} still exists")
    return fails


async def run_case(c, case: dict, tz: str) -> dict:
    uname = f"u{abs(hash(case['id'])) % 10**8}"
    uid = create_user(c, uname, None, lang=case.get("lang", "fa"), display_name="Sara")
    today = dates.today_local(tz)
    with c.tx() as conn:
        for s in case.get("seed", []):
            create_task(c, conn, uid, {"title": s["title"], "due_date": _resolve_day(s["due"], today) if "due" in s else None,
                                       "due_time": s.get("time"), "important": s.get("important", False)})
    seed_rev = c.one("SELECT COALESCE(MAX(rev), 0) FROM tasks WHERE user_id = ?", (uid,))[0]
    user = c.one("SELECT * FROM users WHERE id = ?", (uid,))
    try:
        result = await agent.run(c, user, case["text"])
    except Exception as e:  # provider failure counts as a failed case
        return {"id": case["id"], "ok": False, "fails": [f"error: {e}"], "reply": "", "tools": []}
    rows = [dict(r) for r in c.all("SELECT * FROM tasks WHERE user_id = ?", (uid,))]
    for r in rows:
        r["recurrence"] = json.loads(r["recurrence"]) if r["recurrence"] else None
        r["_seed_rev"] = seed_rev if r["title"] in {s["title"] for s in case.get("seed", [])} else 0
    cats = {r["id"]: r["name"] for r in c.all("SELECT id, name FROM categories WHERE user_id = ?", (uid,))}
    fails = evaluate(case, result, rows, today, tz, cats)
    return {"id": case["id"], "ok": not fails, "fails": fails, "reply": result["reply"],
            "tools": [f"{a['tool']}({json.dumps(a['args'], ensure_ascii=False)})" for a in result["actions"]],
            "model": result.get("model")}


async def run_all(base_url: str, key: str, model: str | None, only: set[str] | None, transport=None) -> list[dict]:
    tmp = tempfile.mkdtemp(prefix="dabir-eval-")
    c = open_ctx(Config(data_dir=Path(tmp)))
    if transport is not None:
        c.extra["transport"] = transport
    settings = {"ai_base_url": base_url, "ai_api_key": key}
    if model:
        settings["ai_main_model"] = model
    provider.save_settings(c, settings)
    out = []
    for case in cases():
        if only and case["id"] not in only:
            continue
        out.append(await run_case(c, case, "Asia/Tehran"))
    c.conn.close()
    return out


def report(results: list[dict]) -> str:
    passed = sum(r["ok"] for r in results)
    lines = [f"# Dabir evaluation: {passed}/{len(results)} passed", "", "| case | result | tools | reply / failures |", "|---|---|---|---|"]
    for r in results:
        detail = r["reply"].replace("\n", " ")[:160] if r["ok"] else "; ".join(r["fails"])[:300]
        lines.append(f"| {r['id']} | {'pass' if r['ok'] else 'FAIL'} | {'<br>'.join(r['tools'])[:200]} | {detail} |")
    return "\n".join(lines) + "\n"


def main(argv=None) -> int:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--base-url", default=os.environ.get("DABIR_EVAL_BASE_URL", provider.DEFAULTS["ai_base_url"]))
    ap.add_argument("--model")
    ap.add_argument("--only")
    ap.add_argument("--out")
    args = ap.parse_args(argv)
    key = os.environ.get("AVALAI_API_KEY", "")
    transport = None
    if not key:
        import httpx

        from .. import mock_provider
        print("AVALAI_API_KEY is not set: running against the mock provider.", file=sys.stderr)
        transport, key, args.base_url = httpx.ASGITransport(app=mock_provider.create_app()), "mock", "http://mock/v1"
    results = asyncio.run(run_all(args.base_url, key, args.model, set(args.only.split(",")) if args.only else None, transport))
    text = report(results)
    if args.out:
        Path(args.out).write_text(text, encoding="utf-8")
    sys.stdout.buffer.write(text.encode("utf-8"))
    return 0 if all(r["ok"] for r in results) else 1
