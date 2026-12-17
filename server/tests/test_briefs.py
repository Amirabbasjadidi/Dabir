import asyncio
from datetime import datetime, timedelta, timezone
from zoneinfo import ZoneInfo

from dabir import briefs, dates

TZ = "Asia/Tehran"


def today():
    return dates.today_local(TZ)


def add(client, h, title, **f):
    r = client.post("/api/tasks", json={"title": title, **f}, headers=h)
    assert r.status_code == 200, r.text
    return r.json()["task"]


def at_local(hhmm: str, day=None) -> datetime:
    d = day or today()
    return datetime.fromisoformat(f"{d.isoformat()}T{hhmm}").replace(tzinfo=ZoneInfo(TZ)).astimezone(timezone.utc)


def test_morning_brief_lists_today_and_overdue(client, new_user):
    h = new_user()
    add(client, h, "زنگ به کیان", due_date=today().isoformat(), due_time="10:00")
    add(client, h, "گزارش ماهگون", due_date=(today() - timedelta(days=2)).isoformat())
    add(client, h, "فردا", due_date=(today() + timedelta(days=1)).isoformat())
    b = client.get("/api/briefs/morning", headers=h).json()
    assert b["title"].startswith("صبح بخیر")
    assert "امروز ۱ کار داری: زنگ به کیان." in b["body"]
    assert "۱ کار عقب‌افتاده" in b["body"]
    assert client.get("/api/briefs/noon", headers=h).status_code == 404


def test_evening_review_moves_unfinished_to_tomorrow_and_undo(client, new_user):
    h = new_user()
    t1 = add(client, h, "Call Kian", due_date=today().isoformat(), due_time="16:00",
             remind_at=dates.local_to_utc_iso(today().isoformat(), "16:00", TZ))
    t2 = add(client, h, "Old one", due_date=(today() - timedelta(days=3)).isoformat())
    add(client, h, "Not today", due_date=(today() + timedelta(days=5)).isoformat())
    ev = client.get("/api/briefs/evening", headers=h).json()
    assert {t["id"] for t in ev["left"]} == {t1["id"], t2["id"]}
    r = client.post("/api/review/move-to-tomorrow", json={}, headers=h).json()
    assert r["moved"] == 2
    tomorrow = (today() + timedelta(days=1)).isoformat()
    moved = {t["id"]: t for t in client.get("/api/tasks?view=tomorrow", headers=h).json()}
    assert moved[t1["id"]]["due_time"] == "16:00"
    assert moved[t1["id"]]["remind_at"] == dates.local_to_utc_iso(tomorrow, "16:00", TZ)
    assert moved[t2["id"]]["due_date"] == tomorrow
    client.post("/api/undo", json={"batch_id": r["batch_id"]}, headers=h)
    assert {t["id"] for t in client.get("/api/tasks?view=today", headers=h).json()} == {t1["id"]}


def test_move_only_selected_and_only_own(client, new_user):
    h, other = new_user("sara"), new_user("kian", "KianPass12345")
    mine = add(client, h, "Mine", due_date=today().isoformat())
    theirs = add(client, other, "Theirs", due_date=today().isoformat())
    keep = add(client, h, "Keep", due_date=today().isoformat())
    r = client.post("/api/review/move-to-tomorrow", json={"ids": [mine["id"], theirs["id"]]}, headers=h).json()
    assert r["moved"] == 1
    assert [t["id"] for t in client.get("/api/tasks?view=today", headers=other).json()] == [theirs["id"]]
    assert [t["id"] for t in client.get("/api/tasks?view=today", headers=h).json()] == [keep["id"]]


def test_weekly_report(client, new_user):
    h = new_user()
    for title in ("a", "b", "c"):
        t = add(client, h, title, due_date=today().isoformat())
        client.patch(f"/api/tasks/{t['id']}", json={"done": True}, headers=h)
    add(client, h, "late", due_date=(today() - timedelta(days=1)).isoformat())
    r = client.get("/api/report/weekly", headers=h).json()
    assert r["done_count"] == 3 and r["created_count"] == 4
    assert r["per_day"][-1] == {"date": today().isoformat(), "done": 3}
    assert len(r["per_day"]) == 7
    assert [t["title"] for t in r["overdue"]] == ["late"]


SUB = {"endpoint": "https://push.example.com/abc", "keys": {"p256dh": "BP", "auth": "x"}}


def test_push_subscribe_rules(client, new_user):
    h, other = new_user("sara"), new_user("kian", "KianPass12345")
    k1 = client.get("/api/push/key", headers=h).json()["key"]
    assert k1 == client.get("/api/push/key", headers=other).json()["key"] and len(k1) == 87  # 65-byte P-256 point
    assert client.post("/api/push/subscribe", json={**SUB, "endpoint": "http://insecure"}, headers=h).status_code == 422
    assert client.post("/api/push/subscribe", json={**SUB, "keys": {"x": "y"}}, headers=h).status_code == 400
    assert client.post("/api/push/subscribe", json=SUB, headers=h).status_code == 200
    client.post("/api/push/unsubscribe", json={"endpoint": SUB["endpoint"]}, headers=other)  # not theirs: no effect
    c = client.app.state.ctx
    assert c.one("SELECT COUNT(*) n FROM push_subscriptions")["n"] == 1


def test_scheduler_sends_briefs_and_reminders_once(client, new_user):
    h = new_user()
    c = client.app.state.ctx
    sent = []
    c.extra["push_sender"] = lambda sub, payload: (sent.append(payload), 201)[1]
    client.post("/api/push/subscribe", json=SUB, headers=h)
    d = today().isoformat()
    add(client, h, "Call Kian", due_date=d, due_time="08:05", remind_at=dates.local_to_utc_iso(d, "08:05", TZ))
    add(client, h, "Pills", due_date=d, due_time="08:00", persistent=True, remind_at=dates.local_to_utc_iso(d, "08:00", TZ))

    asyncio.run(briefs.tick(c, at_local("07:59")))
    assert sent == []
    asyncio.run(briefs.tick(c, at_local("08:06")))
    kinds = sorted(p["kind"] for p in sent)
    assert kinds == ["morning", "reminder", "reminder"]
    assert "Call Kian" in next(p for p in sent if p["kind"] == "morning")["body"]
    sent.clear()
    asyncio.run(briefs.tick(c, at_local("08:07")))
    assert sent == []  # each one only once
    asyncio.run(briefs.tick(c, at_local("08:11")))
    assert [p["body"] for p in sent] == ["Pills · ۰۸:۰۰"]  # persistent: again after 10 minutes


def test_scheduler_drops_dead_subscriptions_and_skips_users_without(client, new_user):
    h = new_user("sara")
    new_user("kian", "KianPass12345")  # no subscription: nothing is sent for them
    c = client.app.state.ctx
    calls = []
    c.extra["push_sender"] = lambda sub, payload: (calls.append(sub["endpoint"]), 410)[1]
    client.post("/api/push/subscribe", json=SUB, headers=h)
    asyncio.run(briefs.tick(c, at_local("08:01")))
    assert calls == [SUB["endpoint"]]
    assert c.one("SELECT COUNT(*) n FROM push_subscriptions")["n"] == 0


def test_evening_brief_skipped_when_nothing_left(client, new_user):
    h = new_user()
    c = client.app.state.ctx
    sent = []
    c.extra["push_sender"] = lambda sub, payload: (sent.append(payload), 201)[1]
    client.post("/api/push/subscribe", json=SUB, headers=h)
    asyncio.run(briefs.tick(c, at_local("21:00")))
    assert sent == []
    add(client, h, "Left over", due_date=today().isoformat())
    asyncio.run(briefs.tick(c, at_local("21:05", today())))
    assert sent == []  # already decided for today (marked), no second evening brief
