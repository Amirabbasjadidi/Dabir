from dabir import db


def test_health(client):
    r = client.get("/api/health")
    assert r.status_code == 200
    assert r.json()["ok"] is True


def test_migrations_are_idempotent(tmp_path):
    conn = db.connect(tmp_path / "x.db")
    v1 = db.migrate(conn)
    assert db.migrate(conn) == v1 >= 1
