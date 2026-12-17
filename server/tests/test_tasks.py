from datetime import date, timedelta

from dabir import dates
from dabir.tasks import next_occurrence


def today():
    return dates.today_local("Asia/Tehran")


def test_crud_views_and_undo(client, admin):
    t = today()
    a = client.post("/api/tasks", json={"title": "تماس با کیان", "due_date": t.isoformat(), "due_time": "16:00"}, headers=admin).json()
    b = client.post("/api/tasks", json={"title": "خرید", "due_date": (t + timedelta(days=1)).isoformat()}, headers=admin).json()
    client.post("/api/tasks", json={"title": "دیروزی", "due_date": (t - timedelta(days=1)).isoformat()}, headers=admin)
    client.post("/api/tasks", json={"title": "یه روزی"}, headers=admin)
    client.post("/api/tasks", json={"title": "ایده", "kind": "idea"}, headers=admin)
    view = lambda v: [x["title"] for x in client.get(f"/api/tasks?view={v}", headers=admin).json()]
    assert view("today") == ["تماس با کیان"]
    assert view("tomorrow") == ["خرید"]
    assert view("overdue") == ["دیروزی"]
    assert view("someday") == ["یه روزی"]
    assert view("ideas") == ["ایده"]
    # Tick off, then undo.
    done = client.patch(f"/api/tasks/{a['task']['id']}", json={"done": True}, headers=admin).json()
    assert view("today") == []
    client.post("/api/undo", json={"batch_id": done["batch_id"]}, headers=admin)
    assert view("today") == ["تماس با کیان"]
    # Delete, then undo.
    d = client.delete(f"/api/tasks/{b['task']['id']}", headers=admin).json()
    assert view("tomorrow") == []
    client.post("/api/undo", json={"batch_id": d["batch_id"]}, headers=admin)
    assert view("tomorrow") == ["خرید"]
    # Undo a create.
    client.post("/api/undo", json={"batch_id": a["batch_id"]}, headers=admin)
    assert view("today") == []
    assert client.post("/api/undo", json={"batch_id": a["batch_id"]}, headers=admin).json()["code"] == "nothing_to_undo"


def test_validation(client, admin):
    for bad in ({"title": ""}, {"title": "x", "due_date": "1405/09/26"}, {"title": "x", "due_time": "4pm"},
                {"title": "x", "kind": "colleague"}, {"title": "x", "recurrence": {"freq": "hourly"}}):
        assert client.post("/api/tasks", json=bad, headers=admin).status_code in (400, 422), bad


def test_recurring_task_creates_next(client, admin):
    t = today()
    r = client.post("/api/tasks", json={"title": "ورزش", "due_date": t.isoformat(), "recurrence": {"freq": "weekly"}}, headers=admin).json()
    done = client.patch(f"/api/tasks/{r['task']['id']}", json={"done": True}, headers=admin).json()
    assert done["task"]["next"]["due_date"] == (t + timedelta(weeks=1)).isoformat()
    # Undo removes both the completion and the next occurrence.
    client.post("/api/undo", json={"batch_id": done["batch_id"]}, headers=admin)
    upcoming = client.get("/api/tasks?view=upcoming", headers=admin).json()
    assert all(x["title"] != "ورزش" for x in upcoming)


def test_next_occurrence():
    d = date(2026, 12, 17)  # Thursday
    assert next_occurrence(d, {"freq": "daily"}) == date(2026, 12, 18)
    assert next_occurrence(d, {"freq": "weekly", "interval": 2}) == date(2026, 12, 31)
    # Saturday(5) and Monday(0)
    assert next_occurrence(d, {"freq": "weekly", "byweekday": [5, 0]}) == date(2026, 12, 19)
    assert next_occurrence(date(2026, 12, 19), {"freq": "weekly", "byweekday": [5, 0]}) == date(2026, 12, 21)
    assert next_occurrence(date(2026, 1, 31), {"freq": "monthly"}) == date(2026, 2, 28)
    assert next_occurrence(date(2028, 2, 29), {"freq": "yearly"}) == date(2029, 2, 28)


def test_category_crud_and_delete_clears_tasks(client, admin):
    cat = client.post("/api/categories", json={"name": "خانه"}, headers=admin).json()
    t = client.post("/api/tasks", json={"title": "x", "category_id": cat["id"]}, headers=admin).json()["task"]
    assert t["category_id"] == cat["id"]
    client.delete(f"/api/categories/{cat['id']}", headers=admin)
    assert client.get("/api/tasks?view=someday", headers=admin).json()[0]["category_id"] is None
