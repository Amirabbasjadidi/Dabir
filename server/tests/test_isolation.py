import uuid


def test_users_cannot_see_or_touch_each_others_data(client, admin, new_user):
    sara, reza = new_user("sara"), new_user("reza", "RezaPass1234")
    t = client.post("/api/tasks", json={"title": "secret of sara"}, headers=sara).json()["task"]
    cat = client.get("/api/categories", headers=sara).json()[0]
    # Lists
    assert client.get("/api/tasks?view=all", headers=reza).json() == []
    assert all(c["id"] != cat["id"] for c in client.get("/api/categories", headers=reza).json())
    # Direct access by id
    assert client.patch(f"/api/tasks/{t['id']}", json={"title": "hacked"}, headers=reza).status_code == 404
    assert client.delete(f"/api/tasks/{t['id']}", headers=reza).status_code == 404
    assert client.patch(f"/api/categories/{cat['id']}", json={"name": "x"}, headers=reza).status_code == 404
    # Sync with a stolen id, and a cursor of 0
    out = client.post("/api/sync", json={"cursor": 0, "changes": [
        {"change_id": str(uuid.uuid4()), "entity": "task", "id": t["id"], "op": "upsert", "fields": {"title": "hacked"},
         "base_rev": None, "updated_at": "2099-01-01T00:00:00Z"},
        {"change_id": str(uuid.uuid4()), "entity": "task", "id": t["id"], "op": "delete", "fields": {},
         "base_rev": None, "updated_at": "2099-01-01T00:00:00Z"},
    ]}, headers=reza).json()
    assert [r["status"] for r in out["results"]] == ["rejected", "rejected"]
    assert all(x["id"] != t["id"] for x in out["tasks"])
    # Undo of someone else's batch
    batch = client.post("/api/tasks", json={"title": "x"}, headers=sara).json()["batch_id"]
    assert client.post("/api/undo", json={"batch_id": batch}, headers=reza).status_code == 404
    # Devices
    sara_dev = client.get("/api/devices", headers=sara).json()[0]["id"]
    assert client.delete(f"/api/devices/{sara_dev}", headers=reza).status_code == 404
    # Sara's data intact
    assert client.get("/api/tasks?view=all", headers=sara).json()[0]["title"] == "secret of sara"
