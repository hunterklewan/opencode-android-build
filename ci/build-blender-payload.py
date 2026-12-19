"""Build the on-demand Blender 4.5 payload for aarch64 Android.

Blender is not bundled in the APK. This script resolves TUR `blender4` from the
Termux repositories, downloads the .debs, keeps only the files a headless
Blender loads and writes a relocatable tar.xz that `blender-install` unpacks
into $HOME/blender/<version>.

    python3 ci/build-blender-payload.py --out dist

The tarball root is a prefix tree (bin/, lib/, share/) with no absolute paths,
so any install directory works as long as the wrapper sets PYTHONHOME and
BLENDER_SYSTEM_*.
"""

import argparse
import gzip
import hashlib
import io
import lzma
import os
import re
import shutil
import struct
import subprocess
import sys
import tarfile
import time
import urllib.request
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

BLENDER = "blender4"
MAJOR = "4.5"
REPOS = {
    "tur-on-device": ("https://tur.kcubeterm.com", "dists/tur-packages/tur-on-device/binary-aarch64/Packages"),
    "tur": ("https://tur.kcubeterm.com", "dists/tur-packages/tur/binary-aarch64/Packages"),
    "x11": ("https://packages.termux.dev/apt/termux-x11", "dists/x11/main/binary-aarch64/Packages"),
    "main": ("https://packages.termux.dev/apt/termux-main", "dists/stable/main/binary-aarch64/Packages"),
}
DEB_PREFIX = "data/data/com.termux/files/usr/"
# The studio light previews are 70 MB of HDRIs that no headless job opens.
DROP = ("share/blender/4.5/datafiles/studiolights",)
KEEP_BIN = ("blender-4.5",)
# OpenImageDenoise dlopens its CPU device instead of linking it, so DT_NEEDED
# never names it and Cycles would fail with "unsupported device type: CPU".
KEEP_GLOB = ("lib/libOpenImageDenoise*",)
# Bionic ships these in /system/lib64, so no Termux package owns them.
SYSTEM = {
    "libandroid.so", "libaaudio.so", "libc.so", "libcamera2ndk.so", "libdl.so",
    "libEGL.so", "libGLESv2.so", "libjnigraphics.so", "liblog.so", "libm.so",
    "libmediandk.so", "libnativewindow.so", "libOpenSLES.so", "libsync.so",
    "libvulkan.so",
}


def fetch(url, cache=None):
    if cache is not None:
        cached = cache / Path(url).name
        if cached.is_file():
            return cached.read_bytes()
    last = None
    for attempt in range(4):
        try:
            request = urllib.request.Request(url, headers={"User-Agent": "opencode-android-build"})
            with urllib.request.urlopen(request, timeout=180) as response:
                data = response.read()
            break
        except Exception as error:  # retry flaky mobile and mirror connections
            last = error
            time.sleep(2 + attempt * 4)
    else:
        raise RuntimeError(f"download failed: {url}: {last}")
    if cache is not None:
        cache.mkdir(parents=True, exist_ok=True)
        (cache / Path(url).name).write_bytes(data)
    return data


def stanzas(text):
    current = {}
    for line in text.splitlines():
        if not line.strip():
            if current:
                yield current
                current = {}
            continue
        if line[0] in " \t" or ": " not in line:
            continue
        key, value = line.split(": ", 1)
        current[key.strip()] = value.strip()
    if current:
        yield current


def alternatives(field):
    groups = []
    for group in re.split(r",\s*", field or ""):
        names = []
        for alternative in group.split("|"):
            match = re.match(r"([A-Za-z0-9][A-Za-z0-9+.\-]*)", alternative.strip())
            if match:
                names.append(match.group(1))
        if names:
            groups.append(names)
    return groups


def resolve(cache):
    available = {}
    provided = {}
    for name, (base, path) in REPOS.items():
        index = fetch(base + "/" + path)
        for stanza in stanzas(index.decode("utf-8", "replace")):
            package = stanza.get("Package")
            if not package:
                continue
            available.setdefault(package, []).append((name, stanza))
            for virtual in stanza.get("Provides", "").split(","):
                virtual = virtual.strip().split(" ")[0].split("(")[0]
                if virtual:
                    provided.setdefault(virtual, package)

    def lookup(name):
        if name in available:
            return available[name][0]
        if name in provided:
            return available[provided[name]][0]
        return None

    if lookup(BLENDER) is None:
        sys.exit(f"{BLENDER} is not in termux-main, termux-x11 or TUR")

    resolved = {}
    missing = set()
    queue = [BLENDER]
    while queue:
        name = queue.pop()
        if name in resolved:
            continue
        entry = lookup(name)
        if entry is None:
            missing.add(name)
            continue
        resolved[name] = available.get(name) or [entry]
        for group in alternatives(entry[1].get("Pre-Depends")) + alternatives(entry[1].get("Depends")):
            found = next((candidate for candidate in group if lookup(candidate) is not None), None)
            if found is None:
                missing.add(" | ".join(group))
            else:
                queue.append(found)
    if missing:
        sys.exit("unresolved dependencies: " + ", ".join(sorted(missing)))
    return resolved


def ar_members(data):
    if not data.startswith(b"!<arch>\n"):
        raise ValueError("not an ar archive")
    offset = 8
    while offset + 60 <= len(data):
        header = data[offset:offset + 60]
        offset += 60
        name = header[:16].decode().strip().rstrip("/")
        size = int(header[48:58].decode().strip())
        body = data[offset:offset + size]
        offset += size + (size % 2)
        if name.startswith("data.tar"):
            return name, body
    raise ValueError("no data.tar in deb")


def decompress(name, body):
    if name.endswith(".xz"):
        return lzma.decompress(body)
    if name.endswith(".gz"):
        return gzip.decompress(body)
    raise ValueError(f"unsupported compression in {name}")


def safe_relative(name):
    name = name.removeprefix("./")
    if not name.startswith(DEB_PREFIX):
        return None
    relative = name[len(DEB_PREFIX):]
    if not relative or relative.startswith("/") or ".." in relative.split("/"):
        return None
    return relative


def extract_deb(data, root):
    name, body = ar_members(data)
    with tarfile.open(fileobj=io.BytesIO(decompress(name, body))) as archive:
        for member in archive:
            relative = safe_relative(member.name)
            if relative is None:
                continue
            target = root / relative
            if member.isdir():
                target.mkdir(parents=True, exist_ok=True)
                continue
            target.parent.mkdir(parents=True, exist_ok=True)
            if target.is_symlink() or target.exists():
                target.unlink()
            if member.issym():
                link = member.linkname
                if link.startswith("/" + DEB_PREFIX):
                    link = os.path.relpath(root / link[len(DEB_PREFIX):], target.parent)
                target.symlink_to(link)
            elif member.islnk():
                source = safe_relative(member.linkname)
                if source and (root / source).exists():
                    shutil.copy2(root / source, target)
            elif member.isfile():
                with archive.extractfile(member) as handle, open(target, "wb") as out:
                    shutil.copyfileobj(handle, out)
                os.chmod(target, member.mode & 0o777)


def elf_needed(path):
    data = path.read_bytes()
    if data[:4] != b"\x7fELF" or data[4] != 2:
        return []
    program_offset = struct.unpack_from("<Q", data, 0x20)[0]
    entry_size, entry_count = struct.unpack_from("<HH", data, 0x36)
    loads = []
    dynamic = None
    for index in range(entry_count):
        offset = program_offset + index * entry_size
        kind = struct.unpack_from("<I", data, offset)[0]
        file_offset = struct.unpack_from("<Q", data, offset + 8)[0]
        virtual = struct.unpack_from("<Q", data, offset + 16)[0]
        size = struct.unpack_from("<Q", data, offset + 32)[0]
        if kind == 1:
            loads.append((virtual, file_offset, size))
        elif kind == 2:
            dynamic = (file_offset, size)
    if dynamic is None:
        return []
    entries = []
    for index in range(dynamic[1] // 16):
        tag, value = struct.unpack_from("<qQ", data, dynamic[0] + index * 16)
        if tag == 0:
            break
        entries.append((tag, value))
    string_table = next((value for tag, value in entries if tag == 5), None)
    if string_table is None:
        return []
    base = None
    for virtual, file_offset, size in loads:
        if virtual <= string_table < virtual + size:
            base = file_offset + string_table - virtual
            break
    if base is None:
        return []
    needed = []
    for tag, value in entries:
        if tag == 1:
            end = data.index(b"\0", base + value)
            needed.append(data[base + value:end].decode("utf-8", "replace"))
    return needed


def python_library(root):
    candidates = sorted((root / "lib").glob("python3.*"))
    if not candidates:
        raise SystemExit("the payload has no python3.x standard library")
    return candidates[-1]


class MissingLib(Exception):
    """A DT_NEEDED entry that no unpacked package provides."""

    def __init__(self, soname, origin):
        super().__init__(f"{origin} needs {soname}")
        self.soname = soname
        self.origin = origin


def provides(package, soname):
    # libpython3.14.so <- python, libopenvdb.so.13.0 <- openvdb
    return package.replace("-", "").lower() in soname.lower()


def collect_keep(root, python):
    index = {}
    for path in (root / "lib").rglob("*"):
        if path.is_file() or path.is_symlink():
            index.setdefault(path.name, path)

    keep = set()
    queue = [root / "bin" / name for name in KEEP_BIN]
    queue += [path for path in (python / "lib-dynload").rglob("*.so") if path.is_file()]
    queue += [path for path in (root / "share/blender" / MAJOR).rglob("*") if path.is_file()]
    for pattern in KEEP_GLOB:
        queue += [path for path in root.glob(pattern) if path.is_file() or path.is_symlink()]
    while queue:
        path = queue.pop()
        if path in keep or not path.exists():
            continue
        keep.add(path)
        if path.is_symlink():
            resolved = path.resolve()
            if resolved.is_file():
                queue.append(resolved)
            continue
        for soname in elf_needed(path):
            found = index.get(soname)
            if found is None:
                if soname in SYSTEM:
                    continue
                raise MissingLib(soname, str(path.relative_to(root)))
            queue.append(found)
    # Python imports its standard library, not just the extension modules.
    queue = [path for path in python.rglob("*") if path.is_file()]
    while queue:
        path = queue.pop()
        if path in keep:
            continue
        keep.add(path)
        if path.is_symlink() and path.resolve().is_file():
            keep.add(path.resolve())
    return keep


def compress(tar_path, archive, threads):
    if shutil.which("xz"):
        with open(archive, "wb") as handle:
            subprocess.run(["xz", f"-T{threads}", "-6", "-c", str(tar_path)], check=True, stdout=handle)
    else:
        with open(tar_path, "rb") as src, lzma.open(archive, "wb", preset=6) as out:
            shutil.copyfileobj(src, out)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--out", type=Path, default=Path("dist"))
    parser.add_argument("--cache", type=Path, default=Path("env/blender-cache"))
    parser.add_argument("--work", type=Path, default=Path("env/blender-build"))
    parser.add_argument("--threads", default="0", help="xz threads, 0 for every core")
    args = parser.parse_args()

    cache = args.cache
    cache.mkdir(parents=True, exist_ok=True)
    packages = resolve(cache)
    print(f"resolve: {len(packages)} packages for {BLENDER}")

    def fetch_deb(name, repo, stanza):
        url = REPOS[repo][0] + "/" + stanza["Filename"]
        data = fetch(url, cache)
        digest = hashlib.sha256(data).hexdigest()
        if stanza.get("SHA256") and digest != stanza["SHA256"]:
            raise RuntimeError(f"sha256 mismatch for {url}")
        return data

    def download(item):
        # TUR prunes old files, so a listed package can answer 404. Fall back to
        # the next repository that ships the same name.
        name, candidates = item
        errors = []
        for repo, stanza in candidates:
            try:
                data = fetch_deb(name, repo, stanza)
            except Exception as error:
                errors.append(f"{repo}: {error}")
                continue
            if repo != candidates[0][0]:
                print(f"fallback: {name} from {repo}")
            return data, repo
        raise SystemExit(f"cannot download {name}: " + "; ".join(errors))

    downloaded = {}
    with ThreadPoolExecutor(max_workers=8) as pool:
        for (name, _), (data, repo) in zip(packages.items(), pool.map(download, packages.items())):
            downloaded[name] = (data, repo)
    print(f"download: {sum(len(data) for data, _ in downloaded.values()) // 1000000} MB")

    work = args.work
    if work.exists():
        shutil.rmtree(work)
    root = work / "root"
    root.mkdir(parents=True)
    unpacked = {}

    def unpack(name, repo, data):
        extract_deb(data, root)
        unpacked.setdefault(name, set()).add(repo)

    for name, (data, repo) in downloaded.items():
        unpack(name, repo, data)

    for dropped in DROP:
        path = root / dropped
        if path.exists():
            shutil.rmtree(path)

    # A name can exist in several repositories (python 3.13 in TUR and 3.14 in
    # main, openvdb 13 in tur-on-device and 14 in x11). The ELF needs decide
    # which one is right, so unpack the alternate of a duplicated name when the
    # first choice does not provide a soname Blender or Python asks for.
    while True:
        python = python_library(root)
        try:
            keep = collect_keep(root, python)
            break
        except MissingLib as missing:
            alternates = [
                name for name, candidates in packages.items()
                if any(repo not in unpacked.get(name, set()) for repo, _ in candidates)
                and provides(name, missing.soname)
            ]
            if not alternates:
                raise SystemExit(f"{missing.origin} needs {missing.soname}, which no package provides")
            for name in alternates:
                for repo, stanza in packages[name]:
                    if repo in unpacked.get(name, set()):
                        continue
                    print(f"alternate: {name} from {repo} for {missing.soname}")
                    unpack(name, repo, fetch_deb(name, repo, stanza))
                for dropped in DROP:
                    path = root / dropped
                    if path.exists():
                        shutil.rmtree(path)
    entries = sorted(root.rglob("*"), key=lambda item: len(item.parts), reverse=True)
    total = 0
    for path in entries:
        # A symlink to a directory reports is_dir() == True, but it is kept or
        # removed like a file and must never be handed to rmdir.
        if path.is_symlink() or not path.is_dir():
            if path not in keep:
                path.unlink()
                continue
            total += path.lstat().st_size
    for path in entries:
        if path.is_symlink() or not path.is_dir():
            continue
        if not any(path.iterdir()):
            path.rmdir()

    blender = root / "bin/blender-4.5"
    if not blender.is_file():
        raise SystemExit("blender-4.5 is missing from the payload")
    if not (root / "share/blender" / MAJOR / "scripts/modules/bpy/__init__.py").is_file():
        raise SystemExit("blender Python modules are missing from the payload")
    if not (python / "encodings/__init__.py").is_file():
        raise SystemExit("python standard library is missing from the payload")

    version = packages[BLENDER][0][1]["Version"]
    args.out.mkdir(parents=True, exist_ok=True)
    archive = args.out / f"blender-{MAJOR}-aarch64-android.tar.xz"
    tar_path = args.out / "payload.tar"
    with tarfile.open(tar_path, "w", format=tarfile.PAX_FORMAT) as out:
        for path in sorted(root.rglob("*")):
            out.add(path, arcname=path.relative_to(root).as_posix(), recursive=False)
    try:
        compress(tar_path, archive, args.threads)
    finally:
        tar_path.unlink(missing_ok=True)

    digest = hashlib.sha256(archive.read_bytes()).hexdigest()
    (args.out / (archive.name + ".sha256")).write_text(f"{digest}  {archive.name}\n")
    print(f"payload: blender {version}, {len(keep)} files, {total // 1000000} MB unpacked")
    print(f"wrote: {archive} {archive.stat().st_size // 1000000} MB sha256 {digest}")


if __name__ == "__main__":
    main()
