"""HTTP routes for the agent, voice and the admin's AI provider settings."""
import json

from fastapi import APIRouter, Depends, File, Form, UploadFile
from fastapi.responses import Response
from pydantic import BaseModel, Field

from . import agent, provider
from .core import ApiError, Ctx, ctx, current_admin, current_user

router = APIRouter()
MAX_AUDIO = 15 * 1024 * 1024


class MessageIn(BaseModel):
    text: str = Field(min_length=1, max_length=4000)
    conversation_id: str | None = Field(default=None, max_length=64)
    mode: str = Field(default="apply", pattern="^(apply|think)$")


@router.post("/api/agent/message")
async def message(body: MessageIn, user=Depends(current_user), c: Ctx = Depends(ctx)):
    """A typed command: applied directly (every action can be undone with the returned batch_id)."""
    return await agent.run(c, user, body.text.strip(), conversation_id=body.conversation_id, mode=body.mode)


class PlanIn(BaseModel):
    text: str = Field(min_length=1, max_length=4000)
    conversation_id: str | None = Field(default=None, max_length=64)
    source: str = Field(default="voice", pattern="^(voice|photo|text)$")


@router.post("/api/agent/plan")
async def plan(body: PlanIn, user=Depends(current_user), c: Ctx = Depends(ctx)):
    """Voice or photo: propose the actions for a confirmation card; nothing is saved yet."""
    return await agent.run(c, user, body.text.strip(), conversation_id=body.conversation_id, mode="plan", source=body.source)


class ApplyIn(BaseModel):
    plan_id: str = Field(max_length=64)
    selected: list[int] | None = None


@router.post("/api/agent/apply")
def apply(body: ApplyIn, user=Depends(current_user), c: Ctx = Depends(ctx)):
    return agent.apply_plan(c, user, body.plan_id, body.selected)


async def _read_audio(file: UploadFile) -> bytes:
    data = await file.read(MAX_AUDIO + 1)
    if not data or len(data) > MAX_AUDIO:
        raise ApiError(400, "invalid", field="file")
    return data


@router.post("/api/agent/transcribe")
async def transcribe(file: UploadFile = File(...), user=Depends(current_user), c: Ctx = Depends(ctx)):
    """Speech to text, returned as soon as it arrives so the client can show it before planning."""
    audio = await _read_audio(file)
    vocab = json.loads(user["vocabulary"])
    prompt = ("، ".join(vocab)) if vocab else ""
    try:
        text = await provider.transcribe(c, audio, file.filename or "audio.webm", file.content_type or "application/octet-stream",
                                         language=user["lang"], prompt=prompt, user_id=user["id"])
    except provider.ProviderError as e:
        raise ApiError(503, "provider_unconfigured" if "not configured" in str(e) else "provider_error")
    return {"transcript": text}


MAX_IMAGE = 8 * 1024 * 1024
IMAGE_TYPES = {"image/jpeg", "image/png", "image/webp"}


@router.post("/api/agent/read-photo")
async def read_photo(file: UploadFile = File(...), user=Depends(current_user), c: Ctx = Depends(ctx)):
    """Notebook photo -> its lines, shown editable before planning (like a voice transcript)."""
    if (file.content_type or "") not in IMAGE_TYPES:
        raise ApiError(400, "invalid", field="file")
    image = await file.read(MAX_IMAGE + 1)
    if not image or len(image) > MAX_IMAGE:
        raise ApiError(400, "invalid", field="file")
    try:
        text = await provider.read_image(c, image, file.content_type, lang=user["lang"], user_id=user["id"])
    except provider.ProviderError as e:
        code = "vision_unconfigured" if "vision not configured" in str(e) else \
            "provider_unconfigured" if "not configured" in str(e) else "provider_error"
        raise ApiError(503, code)
    return {"transcript": text}


class SpeechIn(BaseModel):
    text: str = Field(min_length=1, max_length=2000)


@router.post("/api/tts")
async def tts(body: SpeechIn, user=Depends(current_user), c: Ctx = Depends(ctx)):
    try:
        audio = await provider.speech(c, body.text, user_id=user["id"])
    except provider.ProviderError:
        raise ApiError(404, "not_found")  # the client then uses its own voice
    return Response(audio, media_type="audio/mpeg")


@router.get("/api/agent/conversations/{conv_id}")
def conversation(conv_id: str, user=Depends(current_user), c: Ctx = Depends(ctx)):
    row = c.one("SELECT * FROM conversations WHERE id = ? AND user_id = ?", (conv_id, user["id"]))
    if row is None:
        raise ApiError(404, "not_found")
    msgs = [m for m in json.loads(row["messages"]) if m["role"] in ("user", "assistant") and m.get("content")]
    return {"id": row["id"], "mode": row["mode"], "messages": [{"role": m["role"], "content": m["content"]} for m in msgs]}


# --- admin: provider ---------------------------------------------------------------------------------------

@router.get("/api/admin/provider")
def get_provider(admin=Depends(current_admin), c: Ctx = Depends(ctx)):
    return provider.public_settings(c)


class ProviderIn(BaseModel):
    ai_base_url: str | None = Field(default=None, max_length=300)
    ai_api_key: str | None = Field(default=None, max_length=500)
    ai_main_model: str | None = Field(default=None, max_length=100)
    ai_fallback_model: str | None = Field(default=None, max_length=100)
    ai_think_model: str | None = Field(default=None, max_length=100)
    ai_stt_model: str | None = Field(default=None, max_length=100)
    ai_vision_model: str | None = Field(default=None, max_length=100)
    ai_tts_model: str | None = Field(default=None, max_length=100)
    ai_tts_voice: str | None = Field(default=None, max_length=50)
    ai_timeout: float | None = Field(default=None, ge=5, le=300)
    ai_fallback_after: float | None = Field(default=None, ge=1, le=120)
    ai_prices: dict | None = None


@router.put("/api/admin/provider")
def put_provider(body: ProviderIn, admin=Depends(current_admin), c: Ctx = Depends(ctx)):
    values = body.model_dump(exclude_none=True)
    if "ai_base_url" in values and not values["ai_base_url"].startswith(("http://", "https://")):
        raise ApiError(400, "invalid", field="ai_base_url")
    if "ai_prices" in values:
        values["ai_prices"] = json.dumps(values["ai_prices"])
    for k in ("ai_timeout", "ai_fallback_after"):
        if k in values:
            values[k] = f"{values[k]:g}"
    provider.save_settings(c, values)
    return provider.public_settings(c)


@router.post("/api/admin/provider/test")
async def test_provider(admin=Depends(current_admin), c: Ctx = Depends(ctx)):
    return await provider.test_connection(c)


@router.get("/api/admin/provider/models")
async def provider_models(admin=Depends(current_admin), c: Ctx = Depends(ctx)):
    try:
        return {"models": await provider.list_models(c)}
    except provider.ProviderError as e:
        return {"models": [], "error": str(e)}


class VisionTestIn(BaseModel):
    model: str = Field(min_length=1, max_length=100)


@router.post("/api/admin/provider/test-vision")
async def test_vision(body: VisionTestIn, admin=Depends(current_admin), c: Ctx = Depends(ctx)):
    return await provider.test_vision(c, body.model)


@router.get("/api/admin/usage")
def usage(days: int = 30, admin=Depends(current_admin), c: Ctx = Depends(ctx)):
    rows = c.all(
        "SELECT COALESCE(u.username, '-') AS username, l.model, l.kind, COUNT(*) AS calls, SUM(l.ok = 0) AS errors, "
        "SUM(l.prompt_tokens) AS prompt_tokens, SUM(l.completion_tokens) AS completion_tokens, "
        "ROUND(SUM(l.audio_seconds)) AS audio_seconds, CAST(AVG(l.ms) AS INTEGER) AS avg_ms "
        "FROM usage_log l LEFT JOIN users u ON u.id = l.user_id "
        "WHERE l.created_at >= strftime('%Y-%m-%dT%H:%M:%SZ', 'now', ?) GROUP BY 1, 2, 3 ORDER BY 1, 2, 3",
        (f"-{max(1, min(days, 365))} days",))
    prices = json.loads(provider.public_settings(c)["ai_prices"] or "{}")
    out = []
    for r in rows:
        d = dict(r)
        p = prices.get(d["model"])
        d["cost"] = round((d["prompt_tokens"] * p[0] + d["completion_tokens"] * p[1]) / 1e6, 4) if p else None
        out.append(d)
    return out
