"""A tiny OpenAI-compatible mock provider for development, tests and end-to-end runs (no real key needed).

Run: uvicorn --factory dabir.mock_provider:create_app --port 9100, then set the base URL to
http://127.0.0.1:9100/v1 and any API key except "bad-key".

Behaviour: a scripted queue (POST /mock/script) wins; otherwise simple rules understand "add …",
"what's left?" and "I did …" in Persian and English. A model whose name contains "slow" sleeps 30 s,
one containing "broken" returns HTTP 500.
"""
import asyncio
import json
import re
import uuid

from fastapi import FastAPI, Request
from fastapi.responses import JSONResponse, Response

FA_DIGITS = str.maketrans("۰۱۲۳۴۵۶۷۸۹٠١٢٣٤٥٦٧٨٩", "01234567890123456789")


def _call(name: str, args: dict) -> dict:
    return {"role": "assistant", "content": None, "tool_calls": [
        {"id": f"call_{uuid.uuid4().hex[:8]}", "type": "function", "function": {"name": name, "arguments": json.dumps(args, ensure_ascii=False)}}]}


def _say(text: str) -> dict:
    return {"role": "assistant", "content": text}


def _table_date(system: str, offset: int) -> str | None:
    m = re.search(rf"\| \+{offset} \| [^|]+ \| (\d{{4}}-\d{{2}}-\d{{2}}) \|", system)
    return m.group(1) if m else None


NOTEBOOK_DEFAULT = "خرید شیر\nزنگ به کیان فردا ساعت ۱۰"


def read_notebook(messages: list) -> dict | None:
    """Vision stand-in: a PNG's `dabir` text chunk is "what is written"; any other picture reads as NOTEBOOK_DEFAULT."""
    content = messages[-1].get("content") if messages else None
    if not isinstance(content, list) or not any(p.get("type") == "image_url" for p in content):
        return None
    if not any("notebook" in p.get("text", "") or "دفترچه" in p.get("text", "") for p in content if p.get("type") == "text"):
        return None
    import base64
    import struct
    url = next(p["image_url"]["url"] for p in content if p.get("type") == "image_url")
    data, text, pos = base64.b64decode(url.split(",", 1)[1]), None, 8
    while data.startswith(b"\x89PNG") and pos + 8 <= len(data):  # walk the PNG chunks (no image library needed)
        size, kind = struct.unpack(">I4s", data[pos:pos + 8])
        body = data[pos + 8:pos + 8 + size]
        if kind == b"tEXt" and body.startswith(b"dabir\x00"):
            text = body[6:].decode("latin-1").encode("latin-1").decode("utf-8", "replace")
            break
        pos += 12 + size
    return _say(text if text is not None else NOTEBOOK_DEFAULT)


def rules(messages: list) -> dict:
    system = messages[0]["content"] if messages and messages[0]["role"] == "system" else ""
    fa = "دبیر" in system and "You are" not in system
    last_user = next((m["content"] for m in reversed(messages) if m["role"] == "user"), "") or ""
    if isinstance(last_user, list):  # image message: propose one task per line of the text part
        last_user = " ".join(p.get("text", "") for p in last_user if p.get("type") == "text")
    text = last_user.translate(FA_DIGITS)
    last = messages[-1]
    if last["role"] == "tool":
        result = json.loads(last["content"])
        call = next(m for m in reversed(messages) if m["role"] == "assistant" and m.get("tool_calls"))
        name = call["tool_calls"][0]["function"]["name"]
        if name == "find_tasks" and re.search(r"انجام دادم|I did", text, re.I):
            if result.get("tasks"):
                return _call("complete_task", {"task_id": result["tasks"][0]["id"]})
            return _say("چنین کاری پیدا نکردم. اضافه‌اش کنم؟" if fa else "I couldn't find that task. Shall I add it?")
        if name == "find_tasks":
            titles = [t["title"] for t in result.get("tasks", [])]
            if not titles:
                return _say("امروز کاری نمونده." if fa else "Nothing left for today.")
            return _say((f"امروز {len(titles)} کار مونده: " + "، ".join(titles) + ".") if fa else
                        (f"{len(titles)} left today: " + ", ".join(titles) + "."))
        if "error" in result:
            return _say("نشد: " + result["error"] if fa else "That failed: " + result["error"])
        title = (result.get("task") or {}).get("title", "")
        if name == "complete_task":
            return _say(f"«{title}» تیک خورد." if fa else f"Marked “{title}” as done.")
        return _say(f"باشه، «{title}» ثبت شد." if fa else f"OK, added “{title}”.")
    if re.search(r"چی مونده|چه کاری مونده|what'?s left|what is left", text, re.I):
        return _call("find_tasks", {"view": "today"})
    m = re.search(r"(.+?)\s*(?:رو\s*)?انجام دادم|I did (.+)", text, re.I)
    if m:
        return _call("find_tasks", {"query": (m.group(1) or m.group(2)).strip(" .")})
    args: dict = {}
    if re.search(r"فردا|tomorrow", text, re.I):
        args["date"] = _table_date(system, 1)
    elif re.search(r"امروز|today", text, re.I):
        args["date"] = _table_date(system, 0)
    t = re.search(r"(?:ساعت|at)\s*(\d{1,2})(?::(\d{2}))?", text, re.I)
    if t:
        h = int(t.group(1))
        h = h + 12 if h < 8 else h
        args["time"] = f"{h:02d}:{t.group(2) or '00'}"
    title = re.sub(r"^(add|اضافه کن|یادم بنداز|یادم باشه)\s*", "", last_user.strip(), flags=re.I)
    title = re.sub(r"\s*(فردا|امروز|tomorrow|today)\s*", " ", title, flags=re.I)
    title = re.sub(r"\s*(ساعت|at)\s*[\d۰-۹]{1,2}(:[\d۰-۹]{2})?\s*", " ", title, flags=re.I).strip(" .")
    return _call("add_task", {"title": title or last_user, **{k: v for k, v in args.items() if v}})


def create_app() -> FastAPI:
    app = FastAPI(title="Dabir mock provider")
    app.state.script = []
    app.state.requests = []

    def auth_error(request: Request):
        if request.headers.get("authorization", "") in ("", "Bearer ", "Bearer bad-key"):
            return JSONResponse({"error": {"message": "invalid api key"}}, status_code=401)
        return None

    @app.post("/mock/script")
    async def script(body: dict):
        app.state.script.extend(body.get("responses", []))
        return {"queued": len(app.state.script)}

    @app.post("/mock/reset")
    async def reset():
        app.state.script.clear()
        app.state.requests.clear()
        return {"ok": True}

    @app.get("/mock/requests")
    async def requests():
        return app.state.requests

    @app.get("/v1/models")
    async def models(request: Request):
        if err := auth_error(request):
            return err
        return {"object": "list", "data": [{"id": m, "object": "model"} for m in
                                           ("gpt-6-luna", "gpt-6.1-sol", "gpt-4o-mini-transcribe", "mock-vision", "mock-tts")]}

    @app.post("/v1/chat/completions")
    async def chat(request: Request):
        if err := auth_error(request):
            return err
        body = await request.json()
        app.state.requests.append({"path": "chat", "model": body.get("model"), "messages": body.get("messages")})
        model = body.get("model", "")
        if "slow" in model:
            await asyncio.sleep(30)
        if "broken" in model:
            return JSONResponse({"error": {"message": "boom"}}, status_code=500)
        msg = app.state.script.pop(0) if app.state.script else (read_notebook(body.get("messages", [])) or rules(body.get("messages", [])))
        return {"id": "mock", "object": "chat.completion", "model": model,
                "choices": [{"index": 0, "message": msg, "finish_reason": "tool_calls" if msg.get("tool_calls") else "stop"}],
                "usage": {"prompt_tokens": 100, "completion_tokens": 20, "total_tokens": 120}}

    @app.post("/v1/audio/transcriptions")
    async def transcriptions(request: Request):
        if err := auth_error(request):
            return err
        form = await request.form()
        audio = await form["file"].read()
        app.state.requests.append({"path": "stt", "model": form.get("model"), "language": form.get("language"), "prompt": form.get("prompt")})
        # Test audio files carry their transcript as UTF-8 after a "DABIR-TRANSCRIPT:" marker.
        marker = b"DABIR-TRANSCRIPT:"
        text = audio.split(marker, 1)[1].decode("utf-8", "ignore").strip() if marker in audio else "فردا ساعت ده جلسه با کیان"
        return {"text": text}

    @app.post("/v1/audio/speech")
    async def speech(request: Request):
        if err := auth_error(request):
            return err
        return Response(b"ID3mock-mp3", media_type="audio/mpeg")

    return app
