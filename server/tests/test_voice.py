import io
import zipfile


def make_voice(data_dir, name="vits-piper-fa_IR-test"):
    d = data_dir / "voices" / name
    (d / "espeak-ng-data" / "lang").mkdir(parents=True)
    (d / "model.onnx").write_bytes(b"onnx")
    (d / "tokens.txt").write_text("a 1\n")
    (d / "espeak-ng-data" / "lang" / "fa").write_text("x")
    return d


def test_no_voice(client, new_user):
    h = new_user()
    r = client.get("/api/voice", headers=h)
    assert r.json() == {"available": False}
    assert client.get("/api/voice/download", headers=h).status_code == 404


def test_voice_download(client, new_user, tmp_path):
    make_voice(tmp_path)
    h = new_user()
    info = client.get("/api/voice", headers=h).json()
    assert info["available"] and info["name"] == "vits-piper-fa_IR-test"
    r = client.get("/api/voice/download", headers=h)
    assert r.status_code == 200 and len(r.content) == info["size"]
    names = set(zipfile.ZipFile(io.BytesIO(r.content)).namelist())
    assert names == {"model.onnx", "tokens.txt", "espeak-ng-data/lang/fa"}


def test_voice_needs_sign_in(client):
    assert client.get("/api/voice").status_code == 401
    assert client.get("/api/voice/download").status_code == 401
