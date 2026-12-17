"""App factory. Run with: uvicorn --factory dabir.main:create_app"""
import os
from contextlib import asynccontextmanager
from pathlib import Path

from fastapi import FastAPI

from . import __version__, db


def create_app(data_dir: Path | str | None = None) -> FastAPI:
    data = Path(data_dir or os.environ.get("DABIR_DATA_DIR", "data"))
    data.mkdir(parents=True, exist_ok=True)

    @asynccontextmanager
    async def lifespan(app: FastAPI):
        yield
        app.state.db.close()

    app = FastAPI(title="Dabir", version=__version__, lifespan=lifespan)
    app.state.db = db.connect(data / "dabir.sqlite3")
    app.state.schema = db.migrate(app.state.db)

    @app.get("/api/health")
    def health():
        return {"ok": True, "version": __version__, "schema": app.state.schema}

    return app
