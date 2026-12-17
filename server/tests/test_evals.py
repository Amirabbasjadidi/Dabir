"""The evaluation runner and its checks, driven by scripted 'ideal' model answers through the mock provider."""
import asyncio
from datetime import timedelta

import httpx

from dabir import dates, evals, mock_provider
from tests.conftest import call, say


def run(cases_script: dict[str, list]):
    results = {}
    for case_id, script in cases_script.items():
        mock = mock_provider.create_app()
        mock.state.script = list(script)
        out = asyncio.run(evals.run_all("http://mock/v1", "k", None, {case_id}, httpx.ASGITransport(app=mock)))
        results[case_id] = out[0]
    return results


def test_ideal_answers_pass_and_bad_ones_fail():
    today = dates.today_local("Asia/Tehran")
    d = lambda n: (today + timedelta(days=n)).isoformat()  # noqa: E731
    good = run({
        "self_correction": [call("add_task", title="جلسه با آرش", date=d(1), time="17:00"), say("باشه، فردا ساعت پنج.")],
        "two_commands": [call("add_task", title="زنگ به نگار", date=d(1)), call("add_task", title="ارسال گزارش فروش", date=d(2)), say("هر دو ثبت شد.")],
        "vague_task": [say("کدوم کار رو بگم؟")],
        "weekly_recurrence": [call("add_task", title="جلسهٔ هفتگی", time="09:00", date=d(1), category="کارخونه",
                                   recurrence={"freq": "weekly", "weekdays": ["sat"]}), say("ثبت شد.")],
        "relative_time": [call("add_task", title="خوردن قرص", in_minutes=15), say("یه ربع دیگه یادت می‌اندازم.")],
    })
    assert all(r["ok"] for r in good.values()), {k: r["fails"] for k, r in good.items()}
    bad = run({
        "self_correction": [call("add_task", title="جلسه با آرش", date=d(1), time="16:00"), say("باشه")],
        "vague_task": [call("add_task", title="اون کار", date=d(1)), say("ثبت شد")],
    })
    assert not bad["self_correction"]["ok"] and "time 16:00 != 17:00" in bad["self_correction"]["fails"]
    assert not bad["vague_task"]["ok"]


def test_cases_cover_the_brief():
    ids = {c["id"] for c in evals.cases()}
    assert {"self_correction", "two_commands", "delete", "reschedule", "weekly_recurrence", "followup", "idea",
            "vague_date", "vague_task", "missing_item", "relative_time", "priority_question", "drafting_message"} <= ids
