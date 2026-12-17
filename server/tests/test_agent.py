import json
from datetime import timedelta

from dabir import dates, provider
from tests.conftest import call, say


def tomorrow():
    return (dates.today_local("Asia/Tehran") + timedelta(days=1)).isoformat()


def test_unconfigured_provider(client, admin):
    r = client.post("/api/agent/message", json={"text": "سلام"}, headers=admin)
    assert r.status_code == 503 and r.json()["code"] == "provider_unconfigured"


def test_tool_loop_adds_task_and_replies(client, admin, mock_ai):
    mock_ai.state.script += [call("add_task", title="تماس با کیان", date=tomorrow(), time="16:00"), say("باشه، فردا ساعت چهار.")]
    r = client.post("/api/agent/message", json={"text": "فردا ساعت چهار به کیان رنگ بزنم"}, headers=admin).json()
    assert r["reply"] == "باشه، فردا ساعت چهار."
    assert r["actions"][0]["tool"] == "add_task" and r["batch_id"]
    task = client.get("/api/tasks?view=tomorrow", headers=admin).json()[0]
    assert task["title"] == "تماس با کیان" and task["due_time"] == "16:00" and task["remind_at"]
    # The tool result was fed back to the model.
    last = mock_ai.state.requests[-1]["messages"]
    assert last[-1]["role"] == "tool" and json.loads(last[-1]["content"])["status"] == "added"
    # Undo
    client.post("/api/undo", json={"batch_id": r["batch_id"]}, headers=admin)
    assert client.get("/api/tasks?view=tomorrow", headers=admin).json() == []


def test_system_prompt_has_dates_vocabulary_and_tone(client, admin, mock_ai):
    client.patch("/api/me", json={"vocabulary": ["ماهگون", "کیان"], "tone": "short"}, headers=admin)
    mock_ai.state.script += [say("سلام")]
    client.post("/api/agent/message", json={"text": "سلام"}, headers=admin)
    system = mock_ai.state.requests[-1]["messages"][0]["content"]
    assert "ماهگون" in system and tomorrow() in system and "| +13 |" in system and "خیلی کوتاه" in system


def test_multi_turn_clarification(client, admin, mock_ai):
    mock_ai.state.script += [say("برای کدوم روز؟")]
    r1 = client.post("/api/agent/message", json={"text": "جلسه با بردیا رو بذار"}, headers=admin).json()
    assert r1["actions"] == [] and r1["batch_id"] is None
    mock_ai.state.script += [call("add_task", title="جلسه با بردیا", date=tomorrow()), say("ثبت شد.")]
    r2 = client.post("/api/agent/message", json={"text": "فردا", "conversation_id": r1["conversation_id"]}, headers=admin).json()
    assert r2["actions"][0]["args"]["title"] == "جلسه با بردیا"
    sent = mock_ai.state.requests[-2]["messages"]
    assert [m["content"] for m in sent if m["role"] == "user"] == ["جلسه با بردیا رو بذار", "فردا"]


def test_same_action_never_applied_twice(client, admin, mock_ai):
    dup = call("add_task", title="خرید نان")
    dup["tool_calls"].append(dict(dup["tool_calls"][0], id="other"))
    mock_ai.state.script += [dup, call("add_task", title="خرید نان"), say("ok")]
    r = client.post("/api/agent/message", json={"text": "نان بخر"}, headers=admin).json()
    assert len(r["actions"]) == 1
    assert len(client.get("/api/tasks?view=someday", headers=admin).json()) == 1


def test_empty_reply_gets_a_spoken_answer(client, admin, mock_ai):
    mock_ai.state.script += [call("find_tasks", view="today"), say(""), say("")]
    r = client.post("/api/agent/message", json={"text": "چی مونده؟"}, headers=admin).json()
    assert r["reply"]  # never empty


def test_fallback_on_slow_main_model(client, admin, mock_ai):
    ctx = client.app.state.ctx
    provider.save_settings(ctx, {"ai_main_model": "slow-luna", "ai_fallback_after": "1"})
    mock_ai.state.script += [say("از مدل پشتیبان")]
    r = client.post("/api/agent/message", json={"text": "سلام"}, headers=admin).json()
    assert r["reply"] == "از مدل پشتیبان" and r["model"] == "gpt-6.1-sol"
    errors = ctx.all("SELECT model, ok FROM usage_log ORDER BY id")
    assert [(e["model"], e["ok"]) for e in errors][-2:] == [("slow-luna", 0), ("gpt-6.1-sol", 1)]


def test_fallback_on_server_error(client, admin, mock_ai):
    provider.save_settings(client.app.state.ctx, {"ai_main_model": "broken-luna"})
    mock_ai.state.script += [say("ok")]
    assert client.post("/api/agent/message", json={"text": "سلام"}, headers=admin).json()["model"] == "gpt-6.1-sol"


def test_bad_token(client, admin, mock_ai):
    provider.save_settings(client.app.state.ctx, {"ai_api_key": "bad-key"})
    r = client.post("/api/agent/message", json={"text": "سلام"}, headers=admin)
    assert r.status_code == 503 and r.json()["code"] == "provider_error"
    assert client.post("/api/admin/provider/test", headers=admin).json()["ok"] is False


def test_missing_item_reported_rest_done(client, admin, mock_ai):
    mock_ai.state.script += [
        call("find_tasks", query="گزارش"),
        call("add_task", title="خرید گل", date=tomorrow()),
        say("گزارشی پیدا نکردم، اضافه‌اش کنم؟ خرید گل برای فردا ثبت شد."),
    ]
    r = client.post("/api/agent/message", json={"text": "گزارش رو تیک بزن و فردا گل بخرم"}, headers=admin).json()
    assert [a["tool"] for a in r["actions"]] == ["add_task"]


def test_relative_time_in_code(client, admin, mock_ai):
    mock_ai.state.script += [call("add_task", title="قهوه", in_minutes=15), say("ok")]
    client.post("/api/agent/message", json={"text": "یه ربع دیگه یادم بنداز قهوه"}, headers=admin)
    task = client.get("/api/tasks?view=all", headers=admin).json()[0]
    expected = dates.now_local("Asia/Tehran") + timedelta(minutes=15)
    assert task["due_time"] in {expected.strftime("%H:%M"), (expected - timedelta(minutes=1)).strftime("%H:%M")}
    assert task["remind_at"]


def test_complete_reschedule_delete_by_id(client, admin, mock_ai):
    t = client.post("/api/tasks", json={"title": "گزارش ماهانه", "due_date": tomorrow()}, headers=admin).json()["task"]
    mock_ai.state.script += [call("find_tasks", query="گزارش"), call("reschedule_task", task_id=t["id"], date=tomorrow(), time="09:30"), say("ok")]
    client.post("/api/agent/message", json={"text": "گزارش رو بذار ساعت نه و نیم"}, headers=admin)
    assert client.get("/api/tasks?view=tomorrow", headers=admin).json()[0]["due_time"] == "09:30"
    mock_ai.state.script += [call("complete_task", task_id=t["id"]), say("ok")]
    client.post("/api/agent/message", json={"text": "گزارش رو انجام دادم"}, headers=admin)
    assert client.get("/api/tasks?view=tomorrow", headers=admin).json() == []
    mock_ai.state.script += [call("delete_task", task_id="nope"), say("پیدا نشد")]
    r = client.post("/api/agent/message", json={"text": "x رو پاک کن"}, headers=admin).json()
    assert r["actions"] == []


def test_voice_plan_then_apply_selected(client, admin, mock_ai):
    audio = "fake-ogg DABIR-TRANSCRIPT: فردا جلسه با کیان و یه ایده: اپ باشگاه".encode()
    tr = client.post("/api/agent/transcribe", files={"file": ("v.ogg", audio, "audio/ogg")}, headers=admin).json()
    assert tr["transcript"].startswith("فردا جلسه")
    stt = next(r for r in mock_ai.state.requests if r["path"] == "stt")
    assert stt["language"] == "fa" and stt["model"] == "gpt-4o-mini-transcribe"
    mock_ai.state.script += [call("add_task", title="جلسه با کیان", date=tomorrow()), call("add_idea", text="اپ باشگاه"),
                             say("جلسه با کیان برای فردا و ایدهٔ اپ باشگاه ثبت می‌شود.")]
    plan = client.post("/api/agent/plan", json={"text": tr["transcript"]}, headers=admin).json()
    assert len(plan["actions"]) == 2 and plan["plan_id"]
    assert client.get("/api/tasks?view=all", headers=admin).json() == []  # nothing saved before confirmation
    assert "پیش‌نهاد" not in plan["actions"][0]["summary"]
    applied = client.post("/api/agent/apply", json={"plan_id": plan["plan_id"], "selected": [0]}, headers=admin).json()
    assert len(applied["applied"]) == 1
    assert [t["title"] for t in client.get("/api/tasks?view=all", headers=admin).json()] == ["جلسه با کیان"]
    # A plan applies once.
    assert client.post("/api/agent/apply", json={"plan_id": plan["plan_id"]}, headers=admin).status_code == 404


def test_vocabulary_sent_to_transcription(client, admin, mock_ai):
    client.patch("/api/me", json={"vocabulary": ["ماهگون"]}, headers=admin)
    client.post("/api/agent/transcribe", files={"file": ("v.ogg", b"x", "audio/ogg")}, headers=admin)
    assert next(r for r in mock_ai.state.requests if r["path"] == "stt")["prompt"] == "ماهگون"


def test_audio_size_limit(client, admin, mock_ai):
    assert client.post("/api/agent/transcribe", files={"file": ("v.ogg", b"", "audio/ogg")}, headers=admin).status_code == 400


def test_admin_provider_settings_never_return_key(client, admin, mock_ai):
    s = client.get("/api/admin/provider", headers=admin).json()
    assert s["ai_api_key_set"] is True and "ai_api_key" not in s and "test-key" not in json.dumps(s)
    raw = client.app.state.ctx.one("SELECT value FROM settings WHERE key = 'ai_api_key'")["value"]
    assert raw != "test-key"  # encrypted at rest
    s = client.put("/api/admin/provider", json={"ai_main_model": "gpt-6.1-sol", "ai_timeout": 30}, headers=admin).json()
    assert s["ai_main_model"] == "gpt-6.1-sol" and s["ai_timeout"] == "30"
    assert "gpt-6-luna" in client.get("/api/admin/provider/models", headers=admin).json()["models"]
    t = client.post("/api/admin/provider/test", headers=admin).json()
    assert t["ok"] and t["main_model_listed"]
    assert client.post("/api/admin/provider/test-vision", json={"model": "mock-vision"}, headers=admin).json()["ok"]
    assert client.put("/api/admin/provider", json={"ai_base_url": "ftp://x"}, headers=admin).status_code == 400


def test_usage_log_and_cost(client, admin, mock_ai):
    client.put("/api/admin/provider", json={"ai_prices": {"gpt-6-luna": [1.0, 2.0]}}, headers=admin)
    mock_ai.state.script += [say("ok")]
    client.post("/api/agent/message", json={"text": "سلام"}, headers=admin)
    rows = client.get("/api/admin/usage", headers=admin).json()
    luna = next(r for r in rows if r["model"] == "gpt-6-luna")
    assert luna["username"] == "admin" and luna["calls"] == 1 and luna["cost"] == round((100 * 1 + 20 * 2) / 1e6, 4)


def test_mock_rules_end_to_end(client, admin, mock_ai):
    r = client.post("/api/agent/message", json={"text": "فردا ساعت ۴ تماس با کیان"}, headers=admin).json()
    assert r["reply"].startswith("باشه")
    r = client.post("/api/agent/message", json={"text": "فردا چی مونده؟"}, headers=admin).json()
    assert "مونده" in r["reply"] or "نمونده" in r["reply"]


def test_tts(client, admin, mock_ai):
    assert client.post("/api/tts", json={"text": "سلام"}, headers=admin).status_code == 404
    provider.save_settings(client.app.state.ctx, {"ai_tts_model": "mock-tts"})
    r = client.post("/api/tts", json={"text": "سلام"}, headers=admin)
    assert r.status_code == 200 and r.headers["content-type"] == "audio/mpeg"
