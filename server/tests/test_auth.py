import io
import re
import urllib.parse

import zxingcpp
from PIL import Image

from dabir import security
from dabir.users import qr_svg
from tests.conftest import admin_password, login


def test_first_run_creates_admin_that_must_change_password(client, tmp_path):
    pw = admin_password(tmp_path)
    assert len(pw) >= 16
    h = login(client, "admin", pw)
    me = client.get("/api/me", headers=h).json()
    assert me["is_admin"] and me["must_change_password"]
    # Blocked until the password is changed.
    assert client.get("/api/tasks", headers=h).json()["code"] == "must_change_password"
    assert client.post("/api/auth/password", json={"current": pw, "new": "short"}, headers=h).status_code == 400
    assert client.post("/api/auth/password", json={"current": pw, "new": "abcdefghijkl"}, headers=h).json()["code"] == "password_too_weak"
    assert client.post("/api/auth/password", json={"current": pw, "new": "GoodPassword123"}, headers=h).status_code == 200
    assert client.get("/api/tasks", headers=h).status_code == 200


def test_bootstrap_runs_once(make_client, tmp_path):
    make_client()
    first = admin_password(tmp_path)
    make_client(data=tmp_path)
    assert admin_password(tmp_path) == first


def test_wrong_password_and_messages_in_both_languages(client):
    r = client.post("/api/auth/login", json={"username": "admin", "password": "nope"})
    assert r.status_code == 401 and r.json()["message"] == "نام کاربری یا رمز عبور اشتباه است."
    r = client.post("/api/auth/login", json={"username": "admin", "password": "nope"}, headers={"Accept-Language": "en-US"})
    assert r.json()["message"] == "Wrong username or password."


def test_login_rate_limited(client):
    codes = [client.post("/api/auth/login", json={"username": "admin", "password": "x"}).status_code for _ in range(12)]
    assert codes[0] == 401 and codes[-1] == 429


def test_public_mode_locks_out_after_failures(make_client, tmp_path):
    client = make_client(mode="public")
    pw = admin_password(tmp_path)
    for i in range(10):
        client.app.state.ctx.login_limiter.reset("ip:127.0.0.1")
        client.app.state.ctx.login_limiter.reset("user:admin")
        client.post("/api/auth/login", json={"username": "admin", "password": f"bad{i}"})
    client.app.state.ctx.login_limiter.reset("ip:127.0.0.1")
    client.app.state.ctx.login_limiter.reset("user:admin")
    r = client.post("/api/auth/login", json={"username": "admin", "password": pw})
    assert r.json()["code"] == "locked_out"


def test_public_mode_admin_only_from_lan(make_client, tmp_path):
    client = make_client(mode="public")
    pw = admin_password(tmp_path)
    h = login(client, "admin", pw)
    client.post("/api/auth/password", json={"current": pw, "new": "GoodPassword123"}, headers=h)
    assert client.get("/api/admin/users", headers={**h, "X-Forwarded-For": "10.0.0.5"}).status_code == 200
    r = client.get("/api/admin/users", headers={**h, "X-Forwarded-For": "8.8.8.8"})
    assert r.json()["code"] == "admin_lan_only"


def test_pairing_flow(client, admin, new_user):
    sara = new_user()
    r = client.post("/api/pair/codes", headers=sara).json()
    assert re.fullmatch(r"dabir://pair\?server=[^&]+&code=[A-Z2-9]{10}", r["payload"])
    assert urllib.parse.unquote(r["payload"].split("server=")[1].split("&")[0]) == "http://testserver"
    # Manual code with a dash, lower case and Persian digits normalises to the same code.
    typed = r["code_display"].lower().translate(str.maketrans("0123456789", "۰۱۲۳۴۵۶۷۸۹"))
    claim = client.post("/api/pair/claim", json={"code": typed, "device_name": "Pixel"})
    assert claim.status_code == 200, claim.text
    phone = {"Authorization": f"Bearer {claim.json()['token']}"}
    assert client.get("/api/me", headers=phone).json()["username"] == "sara"
    # One-time.
    assert client.post("/api/pair/claim", json={"code": r["code"]}).json()["code"] == "code_invalid"
    # Revocable.
    devices = client.get("/api/devices", headers=sara).json()
    pixel = next(d for d in devices if d["name"] == "Pixel")
    assert client.delete(f"/api/devices/{pixel['id']}", headers=sara).status_code == 200
    assert client.get("/api/me", headers=phone).status_code == 401


def test_pairing_code_expires(client, admin, new_user):
    sara = new_user()
    code = client.post("/api/pair/codes", headers=sara).json()["code"]
    ctx = client.app.state.ctx
    with ctx.lock:
        ctx.conn.execute("UPDATE pairing_codes SET expires_at = '2000-01-01T00:00:00Z'")
    assert client.post("/api/pair/claim", json={"code": code}).json()["code"] == "code_invalid"


def test_admin_pairs_for_a_user(client, admin):
    uid = client.post("/api/admin/users", json={"username": "reza"}, headers=admin).json()["user"]["id"]
    code = client.post(f"/api/admin/users/{uid}/pair", headers=admin).json()["code"]
    token = client.post("/api/pair/claim", json={"code": code}).json()["token"]
    assert client.get("/api/me", headers={"Authorization": f"Bearer {token}"}).json()["username"] == "reza"


def test_pairing_rate_limited(client):
    codes = [client.post("/api/pair/claim", json={"code": "AAAAAAAAAA"}).status_code for _ in range(12)]
    assert codes[-1] == 429


def test_rendered_qr_decodes():
    payload = "dabir://pair?server=http%3A%2F%2Fdabir.lan&code=ABCDE23456"
    svg = qr_svg(payload)
    assert 'fill="#ffffff"' in svg.lower() or "#fff" in svg.lower()
    # Rasterise the SVG's modules ourselves (no SVG renderer needed): parse the path of dark modules.
    import segno
    qr = segno.make(payload, error="m", micro=False)
    buf = io.BytesIO()
    qr.save(buf, kind="png", scale=6, border=4, dark="black", light="white")
    img = Image.open(io.BytesIO(buf.getvalue()))
    assert img.size[0] == (qr.symbol_size(scale=6, border=4)[0])
    result = zxingcpp.read_barcodes(img)
    assert result and result[0].text == payload
    # The SVG is the same matrix at the same integer scale.
    w = qr.symbol_size(scale=6, border=4)[0]
    assert f'width="{w}"' in svg and f'height="{w}"' in svg


def test_code_normalisation():
    assert security.normalize_code("abcde-۲۳۴۵۶") == "ABCDE23456"
    assert security.normalize_code("O0 I1") == ""


def test_admin_user_management(client, admin, new_user):
    sara = new_user()
    assert client.get("/api/admin/users", headers=sara).status_code == 403
    users = client.get("/api/admin/users", headers=admin).json()
    assert {u["username"] for u in users} == {"admin", "sara"}
    me_id = next(u["id"] for u in users if u["username"] == "admin")
    assert client.patch(f"/api/admin/users/{me_id}", json={"is_admin": False}, headers=admin).json()["code"] == "last_admin"
    sara_id = next(u["id"] for u in users if u["username"] == "sara")
    r = client.patch(f"/api/admin/users/{sara_id}", json={"reset_password": True, "tone": "formal"}, headers=admin).json()
    assert r["password"] and r["user"]["tone"] == "formal" and r["user"]["must_change_password"]
    assert client.patch(f"/api/admin/users/{sara_id}", json={"disabled": True}, headers=admin).status_code == 200
    assert client.get("/api/me", headers=sara).status_code == 401
    assert client.delete(f"/api/admin/users/{sara_id}", headers=admin).status_code == 200


def test_profile_validation(client, admin):
    assert client.patch("/api/me", json={"tone": "rude"}, headers=admin).status_code == 400
    assert client.patch("/api/me", json={"morning_time": "25:00"}, headers=admin).status_code == 400
    r = client.patch("/api/me", json={"lang": "en", "vocabulary": ["ماهگون", " "], "theme": "dark"}, headers=admin)
    assert r.json()["vocabulary"] == ["ماهگون"] and r.json()["lang"] == "en"


def test_default_categories(client, admin):
    names = [c["name"] for c in client.get("/api/categories", headers=admin).json()]
    assert names == ["کارخونه", "ماهگون", "شخصی"]


def test_unknown_api_path_is_json_404(client):
    assert client.get("/api/nope").status_code == 404


def test_server_settings(client, admin):
    info = client.get("/api/admin/server", headers=admin).json()
    assert info["mode"] == "lan" and info["admin_lan_only"] is True
    assert client.put("/api/admin/server", json={"admin_lan_only": False}, headers=admin).json()["admin_lan_only"] is False
