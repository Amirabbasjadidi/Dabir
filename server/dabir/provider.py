"""OpenAI-compatible AI provider: chat with tools, fallback model, speech to text, text to speech, model list.

All settings live in the settings table (editable in the admin panel, read on every call, so no restart).
The API key is encrypted at rest and never returned to clients.
"""
import asyncio
import json
import logging
import time
from dataclasses import dataclass

import httpx

from .core import Ctx, get_setting, now_iso, set_setting

log = logging.getLogger("dabir.provider")

DEFAULTS = {
    "ai_base_url": "https://api.avalai.ir/v1",
    "ai_main_model": "gpt-6-luna",
    "ai_fallback_model": "gpt-6.1-sol",
    "ai_think_model": "gpt-6.1-sol",
    "ai_stt_model": "gpt-4o-mini-transcribe",
    "ai_vision_model": "",  # verified with "test vision" in the panel before it is used
    "ai_tts_model": "",  # optional server-side speech for the web app; Android speaks on the device
    "ai_tts_voice": "alloy",
    "ai_timeout": "45",
    "ai_fallback_after": "8",
    "ai_prices": "{}",  # {"model": [input $/1M tokens, output $/1M tokens]}
}
PUBLIC_KEYS = list(DEFAULTS)


@dataclass
class ProviderConfig:
    base_url: str
    api_key: str
    main_model: str
    fallback_model: str
    think_model: str
    stt_model: str
    vision_model: str
    tts_model: str
    tts_voice: str
    timeout: float
    fallback_after: float

    @property
    def configured(self) -> bool:
        return bool(self.base_url and self.api_key)


def load_config(c: Ctx) -> ProviderConfig:
    g = lambda k: get_setting(c, k, DEFAULTS[k])  # noqa: E731
    return ProviderConfig(
        base_url=g("ai_base_url").rstrip("/"), api_key=get_setting(c, "ai_api_key", "") or "",
        main_model=g("ai_main_model"), fallback_model=g("ai_fallback_model"), think_model=g("ai_think_model"),
        stt_model=g("ai_stt_model"), vision_model=g("ai_vision_model"), tts_model=g("ai_tts_model"),
        tts_voice=g("ai_tts_voice"), timeout=float(g("ai_timeout")), fallback_after=float(g("ai_fallback_after")),
    )


def public_settings(c: Ctx) -> dict:
    out = {k: get_setting(c, k, v) for k, v in DEFAULTS.items()}
    out["ai_api_key_set"] = bool(get_setting(c, "ai_api_key", ""))
    return out


def save_settings(c: Ctx, values: dict) -> None:
    for k, v in values.items():
        if k == "ai_api_key":
            if v is not None:
                set_setting(c, k, str(v).strip(), secret=True)
        elif k in DEFAULTS and v is not None:
            set_setting(c, k, str(v).strip())


class ProviderError(Exception):
    def __init__(self, message: str, status: int | None = None):
        super().__init__(message)
        self.status = status


def _client(c: Ctx, cfg: ProviderConfig, timeout: float) -> httpx.AsyncClient:
    # Tests and the evaluation runner inject a transport (e.g. the mock provider app).
    return httpx.AsyncClient(base_url=cfg.base_url, timeout=timeout, transport=c.extra.get("transport"),
                             headers={"Authorization": f"Bearer {cfg.api_key}"})


def log_usage(c: Ctx, user_id: int | None, kind: str, model: str, started: float, ok: bool,
              usage: dict | None = None, error: str | None = None, audio_seconds: float = 0) -> None:
    usage = usage or {}
    with c.lock:
        c.conn.execute(
            "INSERT INTO usage_log(user_id, kind, model, prompt_tokens, completion_tokens, audio_seconds, ms, ok, error, created_at) "
            "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
            (user_id, kind, model, int(usage.get("prompt_tokens") or 0), int(usage.get("completion_tokens") or 0),
             audio_seconds, int((time.monotonic() - started) * 1000), int(ok), (error or "")[:300] or None, now_iso()),
        )


async def _chat_once(c: Ctx, cfg: ProviderConfig, model: str, messages: list, tools: list | None, timeout: float,
                     user_id: int | None, kind: str) -> dict:
    body = {"model": model, "messages": messages}
    if tools:
        body["tools"] = tools
        body["tool_choice"] = "auto"
    started = time.monotonic()
    try:
        async with _client(c, cfg, timeout) as http:
            r = await asyncio.wait_for(http.post("/chat/completions", json=body), timeout)
        if r.status_code != 200:
            raise ProviderError(f"HTTP {r.status_code}: {r.text[:200]}", r.status_code)
        data = r.json()
        msg = data["choices"][0]["message"]
    except (httpx.HTTPError, asyncio.TimeoutError, KeyError, ValueError, ProviderError) as e:
        err = e if isinstance(e, ProviderError) else ProviderError(f"{type(e).__name__}: {e}")
        log_usage(c, user_id, kind, model, started, False, error=str(err))
        raise err
    log_usage(c, user_id, kind, model, started, True, data.get("usage"))
    return msg


async def chat(c: Ctx, messages: list, tools: list | None = None, *, user_id: int | None = None,
               kind: str = "agent", model: str | None = None) -> tuple[dict, str]:
    """One completion. The main model gets `fallback_after` seconds; on error or timeout the fallback model is
    asked once with the full timeout. Returns (assistant message, model used). The caller executes tool calls
    only from the returned message, so an abandoned main-model answer can never apply anything."""
    cfg = load_config(c)
    if not cfg.configured:
        raise ProviderError("not configured")
    main = model or cfg.main_model
    try:
        return await _chat_once(c, cfg, main, messages, tools, cfg.fallback_after, user_id, kind), main
    except ProviderError as e:
        if not cfg.fallback_model or cfg.fallback_model == main or e.status in (401, 403):
            raise
        log.warning("Main model %s failed (%s); using fallback %s", main, e, cfg.fallback_model)
        return await _chat_once(c, cfg, cfg.fallback_model, messages, tools, cfg.timeout, user_id, kind), cfg.fallback_model


async def transcribe(c: Ctx, audio: bytes, filename: str, content_type: str, *, language: str = "fa",
                     prompt: str = "", user_id: int | None = None) -> str:
    cfg = load_config(c)
    if not cfg.configured:
        raise ProviderError("not configured")
    started = time.monotonic()
    data = {"model": cfg.stt_model, "language": language, "response_format": "json"}
    if prompt:
        data["prompt"] = prompt[:800]
    try:
        async with _client(c, cfg, cfg.timeout) as http:
            r = await http.post("/audio/transcriptions", data=data, files={"file": (filename, audio, content_type)})
        if r.status_code != 200:
            raise ProviderError(f"HTTP {r.status_code}: {r.text[:200]}", r.status_code)
        text = r.json().get("text", "").strip()
    except (httpx.HTTPError, ValueError, ProviderError) as e:
        err = e if isinstance(e, ProviderError) else ProviderError(str(e))
        log_usage(c, user_id, "stt", cfg.stt_model, started, False, error=str(err))
        raise err
    log_usage(c, user_id, "stt", cfg.stt_model, started, True, audio_seconds=len(audio) / 16000)
    return text


async def speech(c: Ctx, text: str, *, user_id: int | None = None) -> bytes:
    cfg = load_config(c)
    if not cfg.configured or not cfg.tts_model:
        raise ProviderError("tts not configured")
    started = time.monotonic()
    try:
        async with _client(c, cfg, cfg.timeout) as http:
            r = await http.post("/audio/speech", json={"model": cfg.tts_model, "voice": cfg.tts_voice, "input": text[:2000],
                                                       "response_format": "mp3"})
        if r.status_code != 200:
            raise ProviderError(f"HTTP {r.status_code}", r.status_code)
    except httpx.HTTPError as e:
        log_usage(c, user_id, "tts", cfg.tts_model, started, False, error=str(e))
        raise ProviderError(str(e))
    log_usage(c, user_id, "tts", cfg.tts_model, started, True)
    return r.content


async def list_models(c: Ctx) -> list[str]:
    cfg = load_config(c)
    if not cfg.configured:
        raise ProviderError("not configured")
    try:
        async with _client(c, cfg, min(cfg.timeout, 15)) as http:
            r = await http.get("/models")
        if r.status_code != 200:
            raise ProviderError(f"HTTP {r.status_code}: {r.text[:200]}", r.status_code)
        return sorted(m["id"] for m in r.json().get("data", []))
    except (httpx.HTTPError, ValueError, KeyError) as e:
        raise ProviderError(f"{type(e).__name__}: {e}")


async def test_connection(c: Ctx) -> dict:
    """Lists models and asks the main model for a one-word answer. Never raises."""
    out: dict = {"ok": False}
    try:
        models = await list_models(c)
        out["models"] = models
        cfg = load_config(c)
        out["main_model_listed"] = cfg.main_model in models
        msg, used = await chat(c, [{"role": "user", "content": "Reply with the single word: pong"}], kind="test")
        out.update(ok=True, model=used, reply=(msg.get("content") or "")[:100])
    except ProviderError as e:
        out["error"] = str(e)
    return out


async def test_vision(c: Ctx, model: str) -> dict:
    """Checks a model accepts an image by sending a tiny PNG. Never raises."""
    import base64
    # 1x1 white PNG
    png = base64.b64encode(bytes.fromhex(
        "89504e470d0a1a0a0000000d4948445200000001000000010806000000"
        "1f15c4890000000d49444154789c63f8ffff3f0005fe02fea7d6a4c40000000049454e44ae426082")).decode()
    messages = [{"role": "user", "content": [
        {"type": "text", "text": "What colour is this image? One word."},
        {"type": "image_url", "image_url": {"url": f"data:image/png;base64,{png}"}}]}]
    try:
        cfg = load_config(c)
        msg = await _chat_once(c, cfg, model, messages, None, cfg.timeout, None, "test")
        return {"ok": True, "reply": (msg.get("content") or "")[:100]}
    except ProviderError as e:
        return {"ok": False, "error": str(e)}


READ_PROMPT = {
    "fa": "این عکس یک صفحه از دفترچه یا یادداشت است. هر کار یا یادداشت را دقیقاً همان‌طور که نوشته شده، هر کدام در یک خط، "
          "بنویس. چیزی اضافه یا تفسیر نکن. اگر متنی خوانا نیست، هیچ چیز ننویس.",
    "en": "This photo is a notebook or note page. Write each task or note exactly as written, one per line. "
          "Add or interpret nothing. If no text is readable, write nothing.",
}


async def read_image(c: Ctx, image: bytes, content_type: str, *, lang: str = "fa", user_id: int | None = None) -> str:
    """Handwritten notebook page -> its lines as text (the vision model only reads; the agent plans afterwards)."""
    import base64
    cfg = load_config(c)
    if not cfg.configured:
        raise ProviderError("not configured")
    if not cfg.vision_model:
        raise ProviderError("vision not configured")
    url = f"data:{content_type};base64,{base64.b64encode(image).decode()}"
    messages = [{"role": "user", "content": [{"type": "text", "text": READ_PROMPT.get(lang, READ_PROMPT["en"])},
                                             {"type": "image_url", "image_url": {"url": url}}]}]
    msg = await _chat_once(c, cfg, cfg.vision_model, messages, None, cfg.timeout, user_id, "vision")
    return (msg.get("content") or "").strip()


def tool_calls(msg: dict) -> list[tuple[str, str, dict]]:
    """[(call id, name, arguments)] from an assistant message; bad JSON arguments become {}."""
    out = []
    for tc in msg.get("tool_calls") or []:
        fn = tc.get("function") or {}
        try:
            args = json.loads(fn.get("arguments") or "{}")
        except ValueError:
            args = {}
        out.append((tc.get("id", ""), fn.get("name", ""), args if isinstance(args, dict) else {}))
    return out
