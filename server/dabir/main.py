"""App factory. Run with: uvicorn --factory dabir.main:create_app"""
import logging
import mimetypes
from contextlib import asynccontextmanager
from pathlib import Path

from fastapi import FastAPI, Request
from fastapi.exceptions import RequestValidationError
from fastapi.responses import FileResponse, JSONResponse
from fastapi.staticfiles import StaticFiles

from . import __version__, api_agent, briefs, i18n, tasks, users, voice
from .core import ApiError, Config, error_response, open_ctx, request_lang


mimetypes.add_type("application/manifest+json", ".webmanifest")


def create_app(data_dir: Path | str | None = None, config: Config | None = None) -> FastAPI:
    logging.basicConfig(level=logging.INFO, format="%(asctime)s %(levelname)s %(name)s: %(message)s")
    config = config or Config.from_env(data_dir)
    c = open_ctx(config)
    briefs.install(c)
    users.bootstrap_admin(c)

    @asynccontextmanager
    async def lifespan(app: FastAPI):
        for start in c.extra.get("on_start", []):
            await start(app)
        yield
        for stop in c.extra.get("on_stop", []):
            await stop(app)
        c.conn.close()

    app = FastAPI(title="Dabir", version=__version__, lifespan=lifespan, docs_url=None, redoc_url=None)
    app.state.ctx = c

    @app.exception_handler(ApiError)
    async def api_error(request: Request, exc: ApiError):
        return error_response(request, exc)

    @app.exception_handler(RequestValidationError)
    async def validation_error(request: Request, exc: RequestValidationError):
        fields = [".".join(str(p) for p in e["loc"][1:]) for e in exc.errors()]
        return JSONResponse({"code": "invalid", "message": i18n.t("invalid", request_lang(request)), "fields": fields}, status_code=422)

    @app.get("/api/health")
    def health():
        return {"ok": True, "version": __version__, "schema": c.schema, "mode": config.mode}

    app.include_router(users.router)
    app.include_router(tasks.router)
    app.include_router(api_agent.router)
    app.include_router(voice.router)
    app.include_router(briefs.router)

    if config.web_dir and (config.web_dir / "index.html").exists():
        web = config.web_dir
        app.mount("/assets", StaticFiles(directory=web / "assets"), name="assets")

        @app.get("/{path:path}", include_in_schema=False)
        def spa(path: str):
            if path.startswith("api/"):
                raise ApiError(404, "not_found")
            f = (web / path).resolve()
            if path and f.is_file() and web.resolve() in f.parents:
                # The service worker must be re-checked on every visit, or updates would wait for the browser.
                return FileResponse(f, headers={"Cache-Control": "no-cache"} if path == "sw.js" else None)
            return FileResponse(web / "index.html", headers={"Cache-Control": "no-cache"})

    return app
