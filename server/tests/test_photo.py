import io

from PIL import Image
from PIL.PngImagePlugin import PngInfo

from dabir import provider


def png(text: str | None = None, size=(40, 30)) -> bytes:
    info = PngInfo()
    if text is not None:
        info.add_text("dabir", text)
    buf = io.BytesIO()
    Image.new("RGB", size, "white").save(buf, "PNG", pnginfo=info)
    return buf.getvalue()


def upload(client, h, data, ctype="image/png"):
    return client.post("/api/agent/read-photo", files={"file": ("page.png", data, ctype)}, headers=h)


def test_photo_needs_vision_model(client, admin, mock_ai):
    r = upload(client, admin, png("x"))
    assert r.status_code == 503 and r.json()["code"] == "vision_unconfigured"


def test_photo_reads_lines_then_plans_without_applying(client, admin, mock_ai):
    provider.save_settings(client.app.state.ctx, {"ai_vision_model": "mock-vision"})
    r = upload(client, admin, png("Call Kian tomorrow at 10\nBuy milk"))
    assert r.status_code == 200, r.text
    text = r.json()["transcript"]
    assert text == "Call Kian tomorrow at 10\nBuy milk"
    sent = mock_ai.state.requests[-1]
    assert sent["model"] == "mock-vision" and sent["messages"][0]["content"][1]["image_url"]["url"].startswith("data:image/png;base64,")
    # The transcript is planned like a voice one: nothing changes until the user confirms.
    plan = client.post("/api/agent/plan", json={"text": text, "source": "photo"}, headers=admin).json()
    assert plan["plan_id"] and plan["actions"] and plan["source"] == "photo"
    assert client.get("/api/tasks?view=all", headers=admin).json() == []
    applied = client.post("/api/agent/apply", json={"plan_id": plan["plan_id"], "selected": [0]}, headers=admin).json()
    assert len(client.get("/api/tasks?view=all", headers=admin).json()) == 1, applied


def test_photo_rejects_bad_uploads(client, admin, mock_ai):
    provider.save_settings(client.app.state.ctx, {"ai_vision_model": "mock-vision"})
    assert upload(client, admin, b"%PDF-1.4", "application/pdf").status_code == 400
    assert upload(client, admin, b"", "image/png").status_code == 400
    assert upload(client, admin, b"0" * (8 * 1024 * 1024 + 1), "image/jpeg").status_code == 400
    assert client.post("/api/agent/read-photo", files={"file": ("p.png", png(), "image/png")}).status_code == 401
