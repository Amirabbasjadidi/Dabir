"""Development and end-to-end server: Dabir + the mock AI provider + the built web app, with known accounts.

    python -m dabir.dev [--port 8000] [--mock-port 9100] [--web ../web/dist] [--data data-dev] [--reset]

Accounts: admin / AdminPass1234 (admin), sara / SaraPass1234 (user). Never use this for a real installation.
"""
import argparse
import shutil
import threading
from pathlib import Path

import uvicorn

from . import mock_provider, provider, security
from .core import Config
from .main import create_app
from .users import create_user


def main() -> None:
    ap = argparse.ArgumentParser()
    ap.add_argument("--port", type=int, default=8000)
    ap.add_argument("--host", default="127.0.0.1")
    ap.add_argument("--mock-port", type=int, default=9100)
    ap.add_argument("--web", default=str(Path(__file__).resolve().parents[2] / "web" / "dist"))
    ap.add_argument("--data", default="data-dev")
    ap.add_argument("--mode", default="lan")
    ap.add_argument("--reset", action="store_true")
    args = ap.parse_args()
    if args.reset:
        shutil.rmtree(args.data, ignore_errors=True)

    mock = uvicorn.Server(uvicorn.Config(mock_provider.create_app(), host="127.0.0.1", port=args.mock_port, log_level="warning"))
    threading.Thread(target=mock.run, daemon=True).start()

    app = create_app(config=Config(data_dir=Path(args.data), mode=args.mode, web_dir=Path(args.web),
                                    rate_limit_scale=20))  # test suites sign in many times a minute
    c = app.state.ctx
    with c.lock:
        c.conn.execute("UPDATE users SET password_hash = ?, must_change_password = 0 WHERE username = 'admin'",
                       (security.hash_password("AdminPass1234"),))
    if not c.one("SELECT 1 FROM users WHERE username = 'sara'"):
        create_user(c, "sara", "SaraPass1234", display_name="سارا")
    if not provider.load_config(c).configured:
        provider.save_settings(c, {"ai_base_url": f"http://127.0.0.1:{args.mock_port}/v1", "ai_api_key": "mock-key",
                                   "ai_vision_model": "mock-vision"})
    uvicorn.run(app, host=args.host, port=args.port, log_level="info")


if __name__ == "__main__":
    main()
