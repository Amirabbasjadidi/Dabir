import uuid

import pytest


def change(id, fields=None, op="upsert", base_rev=None, updated_at="2026-12-17T10:00:00Z", entity="task", change_id=None):
    return {"change_id": change_id or str(uuid.uuid4()), "entity": entity, "id": id, "op": op,
            "fields": fields or {}, "base_rev": base_rev, "updated_at": updated_at}


def sync(client, h, changes, cursor=0):
    r = client.post("/api/sync", json={"cursor": cursor, "changes": changes}, headers=h)
    assert r.status_code == 200, r.text
    return r.json()


def test_offline_queue_then_merge(client, admin):
    tid = str(uuid.uuid4())
    out = sync(client, admin, [change(tid, {"title": "نان بخر"}), change(tid, {"due_date": "2026-12-18"})])
    assert [r["status"] for r in out["results"]] == ["applied", "applied"]
    task = next(t for t in out["tasks"] if t["id"] == tid)
    assert task["title"] == "نان بخر" and task["due_date"] == "2026-12-18"
    # Nothing new since the cursor.
    assert sync(client, admin, [], out["cursor"])["tasks"] == []


def test_duplicate_change_applied_once(client, admin):
    tid = str(uuid.uuid4())
    ch = change(tid, {"title": "x"}, change_id="dup-1")
    sync(client, admin, [ch])
    out = sync(client, admin, [ch])
    assert out["results"][0]["status"] == "duplicate"
    assert len([t for t in client.get("/api/tasks?view=all", headers=admin).json() if t["id"] == tid]) == 1


def test_conflict_later_edit_wins_per_field(client, admin):
    tid = str(uuid.uuid4())
    rev = next(t for t in sync(client, admin, [change(tid, {"title": "old", "notes": "n"})])["tasks"] if t["id"] == tid)["rev"]
    # Server-side edit (another device) after the phone went offline.
    client.patch(f"/api/tasks/{tid}", json={"notes": "server notes"}, headers=admin)
    # Phone's older edit of the title: different field, applied because it is the only edit of that field... but older.
    out = sync(client, admin, [change(tid, {"title": "phone"}, base_rev=rev, updated_at="2000-01-01T00:00:00Z")])
    t = next(t for t in out["tasks"] if t["id"] == tid)
    assert out["results"][0]["status"] == "merged"
    assert t["title"] == "old" and t["notes"] == "server notes"
    # A newer edit wins.
    out = sync(client, admin, [change(tid, {"title": "phone"}, base_rev=rev, updated_at="2099-01-01T00:00:00Z")])
    t = next(t for t in out["tasks"] if t["id"] == tid)
    assert t["title"] == "phone" and t["notes"] == "server notes"


def test_done_wins(client, admin):
    tid = str(uuid.uuid4())
    rev = next(t for t in sync(client, admin, [change(tid, {"title": "x"})])["tasks"] if t["id"] == tid)["rev"]
    client.patch(f"/api/tasks/{tid}", json={"done": True}, headers=admin)
    out = sync(client, admin, [change(tid, {"done_at": None}, base_rev=rev, updated_at="2099-01-01T00:00:00Z")])
    assert next(t for t in out["tasks"] if t["id"] == tid)["done_at"] is not None


def test_delete_wins(client, admin):
    tid = str(uuid.uuid4())
    rev = next(t for t in sync(client, admin, [change(tid, {"title": "x"})])["tasks"] if t["id"] == tid)["rev"]
    client.delete(f"/api/tasks/{tid}", headers=admin)
    out = sync(client, admin, [change(tid, {"title": "edited offline"}, base_rev=rev, updated_at="2099-01-01T00:00:00Z")])
    assert out["results"][0]["status"] == "merged"
    assert next(t for t in out["tasks"] if t["id"] == tid)["deleted_at"] is not None
    # And an offline delete beats a server edit.
    tid2 = str(uuid.uuid4())
    rev2 = next(t for t in sync(client, admin, [change(tid2, {"title": "y"})])["tasks"] if t["id"] == tid2)["rev"]
    client.patch(f"/api/tasks/{tid2}", json={"title": "server edit"}, headers=admin)
    out = sync(client, admin, [change(tid2, op="delete", base_rev=rev2)])
    assert next(t for t in out["tasks"] if t["id"] == tid2)["deleted_at"] is not None


def test_bad_change_is_rejected_not_fatal(client, admin):
    out = sync(client, admin, [change("a", {"title": ""}), change("b", {"title": "ok"})])
    assert [r["status"] for r in out["results"]] == ["rejected", "applied"]


def test_category_sync(client, admin):
    cid = str(uuid.uuid4())
    out = sync(client, admin, [change(cid, {"name": "باشگاه"}, entity="category")])
    assert any(c["name"] == "باشگاه" for c in out["categories"])


def test_recurring_completed_offline_with_client_next(client, admin):
    tid, nid = str(uuid.uuid4()), str(uuid.uuid4())
    sync(client, admin, [change(tid, {"title": "ورزش", "due_date": "2026-12-17", "recurrence": {"freq": "daily"}})])
    out = sync(client, admin, [
        change(tid, {"done_at": "2026-12-17T08:00:00Z", "_next_created": True}),
        change(nid, {"title": "ورزش", "due_date": "2026-12-18", "recurrence": {"freq": "daily"}}),
    ])
    titles = [t for t in out["tasks"] if t["title"] == "ورزش" and not t["deleted_at"]]
    assert len(titles) == 2  # the original (done) and the client's next one, no server-made duplicate


def test_recurring_completed_without_client_next_gets_server_next(client, admin):
    tid = str(uuid.uuid4())
    sync(client, admin, [change(tid, {"title": "ورزش", "due_date": "2026-12-17", "recurrence": {"freq": "daily"}})])
    out = sync(client, admin, [change(tid, {"done_at": "2026-12-17T08:00:00Z"})])
    assert len([t for t in out["tasks"] if t["title"] == "ورزش"]) == 2
