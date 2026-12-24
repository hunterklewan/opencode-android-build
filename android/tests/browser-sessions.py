import base64, pathlib, runpy, tempfile

module = runpy.run_path(str(pathlib.Path(__file__).parents[1] / "app/src/main/assets/vision.py"))

def call(name, args=None):
    q = dict(id=1, method="tools/call", params=dict(
        name=name,
        arguments={} if args is None else args,
        _meta={"ai.opencode/sessionID": "ses_A"},
    ))
    return module["handle"](q)["result"]

names = [t["name"] for t in module["handle"](dict(id=1, method="tools/list"))["result"]["tools"]]
assert names == ["show_image", "show_video", "show_audio"], names
assert not any(name.startswith("browser_") for name in names)

for stale in ("browser_open", "browser_status", "browser_screenshot", "browser_read"):
    result = call(stale)
    assert result.get("isError"), stale
    assert result["content"][0]["text"] == "Tool disabled or invalid parameters", result

with tempfile.TemporaryDirectory() as tmp:
    root = pathlib.Path(tmp)
    png = root / "pixel.png"
    png.write_bytes(b"\x89PNG\r\n\x1a\n" + b"\x00" * 8)
    result = call("show_image", {"path": str(png)})
    assert result["content"][0]["type"] == "image"
    assert result["content"][0]["mimeType"] == "image/png"
    assert base64.b64decode(result["content"][0]["data"]) == png.read_bytes()

    bad = root / "not-image.jpg"
    bad.write_bytes(b"plain text")
    result = call("show_image", {"path": str(bad)})
    assert result.get("isError")
    assert result["content"][0]["text"] == "Expected PNG/JPEG. For screens check Shizuku."

    audio = root / "tone.mp3"
    audio.write_bytes(b"ID3")
    result = call("show_audio", {"path": str(audio)})
    assert result["content"][0]["text"] == "OC_AUDIO: " + str(audio) + "\n"

    result = call("show_audio", {"path": str(png)})
    assert result.get("isError")

print("Vision tools list, stale browser removal and media checks passed")
