"""Prepare Yhoanes/opencode-android's arm64 bootstrap for Infinite."""
import hashlib
import io
import posixpath
import tarfile
from pathlib import Path

source = Path("env/bootstrap/bootstrap.tar.gz")
assert hashlib.sha256(source.read_bytes()).hexdigest() == "e4625c0f9502f1da345b833f34bb3529b4e0cee19b8dcc918b035725cf9de413"
assets = Path("android/app/src/main/assets")
assets.mkdir(parents=True, exist_ok=True)
extras = {}
for name, digest in {
    "bin/agy-box": "9761e56421b3f73f41fed66269d0c3e4508b3ab8",
    "bin/blender": "3a6867235ea65f0fb4b7b3451169d3c68c784230",
    "bin/blender-install": "992d8b82880be888210d585687fb5da0cecfdf67",
    "etc/pkg/repo.conf": "d467a555dd70b7ff8e71aab866f8eda680b18db7",
}.items():
    data = (Path("env/overlay") / name).read_bytes()
    assert hashlib.sha1(f"blob {len(data)}\0".encode() + data).hexdigest() == digest
    extras[name] = data
    if name.startswith("bin/blender"):
        (assets / Path(name).name).write_bytes(data)
extras["bin/pkg"] = b"""#!/system/bin/sh
export LD_LIBRARY_PATH="$PREFIX/lib"
exec "$PREFIX/bin/agy-box" pkg "$@"
"""
def relocate(data):
    for old in (b"/data/data/com.oc.ide/", b"/data/data/com.termux/"):
        new = b"/data/data/com.oc.inf/"
        assert len(new) == len(old)
        data = data.replace(old, new)
    return data

with tarfile.open(source) as src, tarfile.open(assets / "tools.bin", "w:gz", format=tarfile.GNU_FORMAT) as out:
    for member in src:
        name = member.name.removeprefix("./")
        # pkg replaces the Termux app's interactive first-login installer.
        if name == "etc/profile.d/01-termux-bootstrap-second-stage-fallback.sh":
            continue
        if name in extras or name in ("", "."):
            continue
        assert not name.startswith("/") and ".." not in name.split("/")
        assert member.isfile() or member.isdir() or member.issym()
        member.linkname = relocate(member.linkname.encode()).decode()
        if member.issym() and member.linkname.startswith("/"):
            root = "/data/data/com.oc.inf/files/usr/"
            assert member.linkname.startswith(root)
            member.linkname = posixpath.relpath(member.linkname[len(root):], posixpath.dirname(name))
        data = relocate(src.extractfile(member).read()) if member.isfile() else b""
        out.addfile(member, io.BytesIO(data))
    for name, data in extras.items():
        info = tarfile.TarInfo(name)
        info.mode = 0o700 if name.startswith("bin/") else 0o600
        info.size = len(data)
        out.addfile(info, io.BytesIO(data))

# Android installs files before links, preserving executable bits without toybox tar.
import zipfile
import json
archive = assets / "tools.bin"
manifest = {"links": {}, "executables": []}
with tarfile.open(archive) as src, zipfile.ZipFile(assets / "tools.zip", "w", zipfile.ZIP_DEFLATED) as z:
    for m in src:
        name = m.name.removeprefix("./")
        if m.issym():
            target = posixpath.normpath(posixpath.join(posixpath.dirname(name), m.linkname))
            assert not target.startswith(("/", "../")) and target != ".."
            manifest["links"][name] = m.linkname
        elif m.isdir():
            z.writestr(name + "/", b"")
        else:
            z.writestr(name, src.extractfile(m).read())
            if m.mode & 0o111:
                manifest["executables"].append(name)
    z.writestr("tools-manifest.json", json.dumps(manifest))
archive.unlink()
