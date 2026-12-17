"""On-device voice for the Android app (Piper through sherpa-onnx, docs/DECISIONS.md).

The installer puts one voice in <data>/voices/<name>/ (model .onnx, tokens.txt, espeak-ng-data/). Phones download it
from here once, as a zip, so they never need to reach GitHub.
"""
import zipfile
from pathlib import Path

from fastapi import APIRouter, Depends
from fastapi.responses import FileResponse

from .core import ApiError, Ctx, ctx, current_user

router = APIRouter()


def find_voice(data_dir: Path) -> Path | None:
    root = data_dir / "voices"
    if not root.is_dir():
        return None
    for d in sorted(p for p in root.iterdir() if p.is_dir()):
        if (d / "tokens.txt").is_file() and (d / "espeak-ng-data").is_dir() and any(d.glob("*.onnx")):
            return d
    return None


def voice_zip(voice: Path) -> Path:
    """The voice as one stored (uncompressed: the model does not compress) zip, built once."""
    out = voice.parent / f"{voice.name}.zip"
    if out.is_file() and out.stat().st_mtime >= max(p.stat().st_mtime for p in voice.rglob("*")):
        return out
    tmp = out.with_suffix(".tmp")
    with zipfile.ZipFile(tmp, "w", zipfile.ZIP_STORED) as z:
        for p in sorted(voice.rglob("*")):
            if p.is_file():
                z.write(p, p.relative_to(voice).as_posix())
    tmp.replace(out)
    return out


@router.get("/api/voice")
def voice_info(user=Depends(current_user), c: Ctx = Depends(ctx)):
    v = find_voice(c.config.data_dir)
    if v is None:
        return {"available": False}
    z = voice_zip(v)
    return {"available": True, "name": v.name, "size": z.stat().st_size}


@router.get("/api/voice/download")
def voice_download(user=Depends(current_user), c: Ctx = Depends(ctx)):
    v = find_voice(c.config.data_dir)
    if v is None:
        raise ApiError(404, "not_found")
    return FileResponse(voice_zip(v), media_type="application/zip", filename=f"{v.name}.zip")
