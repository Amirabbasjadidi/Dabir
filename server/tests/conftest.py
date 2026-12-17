import pytest
from fastapi.testclient import TestClient

from dabir.core import Config
from dabir.main import create_app


def admin_password(tmp_path) -> str:
    text = (tmp_path / "initial-admin.txt").read_text(encoding="utf-8")
    return dict(line.split("=", 1) for line in text.splitlines())["password"]


@pytest.fixture
def make_client(tmp_path):
    clients = []

    def make(mode="lan", data=None):
        app = create_app(config=Config(data_dir=data or tmp_path, mode=mode))
        app.state.ctx.extra["scheduler"] = False  # tests call briefs.tick() with a fixed clock
        c = TestClient(app, client=("127.0.0.1", 50000))
        c.__enter__()
        clients.append(c)
        return c

    yield make
    for c in clients:
        c.__exit__(None, None, None)


@pytest.fixture
def client(make_client):
    return make_client()


def login(client, username, password):
    r = client.post("/api/auth/login", json={"username": username, "password": password})
    assert r.status_code == 200, r.text
    return {"Authorization": f"Bearer {r.json()['token']}"}


@pytest.fixture
def admin(client, tmp_path):
    """Headers of a signed-in admin whose first-run password was already changed."""
    h = login(client, "admin", admin_password(tmp_path))
    r = client.post("/api/auth/password", json={"current": admin_password(tmp_path), "new": "NewAdminPass123"}, headers=h)
    assert r.status_code == 200, r.text
    return h


@pytest.fixture
def new_user(client, admin):
    def make(username="sara", password="SaraPass1234"):
        r = client.post("/api/admin/users", json={"username": username, "password": password}, headers=admin)
        assert r.status_code == 200, r.text
        return login(client, username, password)
    return make


@pytest.fixture
def mock_ai(client):
    """Points the provider at the in-process mock provider. Returns the mock app (script via .state.script)."""
    import httpx

    from dabir import mock_provider, provider
    mock = mock_provider.create_app()
    ctx = client.app.state.ctx
    ctx.extra["transport"] = httpx.ASGITransport(app=mock)
    provider.save_settings(ctx, {"ai_base_url": "http://mock/v1", "ai_api_key": "test-key"})
    return mock


def call(name, **args):
    import json
    return {"role": "assistant", "content": None, "tool_calls": [
        {"id": f"c_{name}_{len(json.dumps(args))}", "type": "function", "function": {"name": name, "arguments": json.dumps(args, ensure_ascii=False)}}]}


def say(text):
    return {"role": "assistant", "content": text}
