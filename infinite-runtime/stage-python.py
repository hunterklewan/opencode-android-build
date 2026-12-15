"""Add an Android CPython payload to an Infinite Android arm64 source checkout."""

import argparse
from pathlib import Path
import shutil
import subprocess
import tarfile
import tempfile
import zipfile


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("source", type=Path)
    parser.add_argument("python_archive", type=Path)
    parser.add_argument("android_clang", type=Path)
    args = parser.parse_args()

    app = args.source / "android/app/src/main"
    server = app / "java/ai/opencode/infinite/runtime/ServerManager.kt"
    original = server.read_text()
    anchor = '        env["SHELL"] = "/system/bin/sh"'
    insertion = anchor + '\n        PythonRuntime.configure(ctx, env)'
    if original.count(anchor) != 1:
        raise ValueError("Expected one shell environment assignment in ServerManager.kt")

    with tempfile.TemporaryDirectory() as work:
        with tarfile.open(args.python_archive) as archive:
            archive.extractall(work, filter="data")
        prefix = Path(work) / "prefix"
        library = prefix / "lib"
        standard_library = library / "python3.14"
        header = prefix / "include/python3.14/Python.h"
        if not (standard_library / "encodings/__init__.py").is_file() or not header.is_file():
            raise ValueError("Expected a CPython 3.14 Android embeddable archive")
        native = app / "jniLibs/arm64-v8a"
        assets = app / "assets"
        native.mkdir(parents=True, exist_ok=True)
        assets.mkdir(parents=True, exist_ok=True)

        subprocess.run([
            str(args.android_clang.resolve()), "-O2", "-Wl,-z,max-page-size=16384",
            "-Wl,-rpath,$ORIGIN", "-I" + str(header.parent), "-L" + str(library),
            str(Path(__file__).with_name("python-main.c")), "-lpython3.14",
            "-o", str(native / "libocpython.so"),
        ], check=True)
        for shared_library in library.glob("lib*.so"):
            shutil.copyfile(shared_library, native / shared_library.name)
        with zipfile.ZipFile(assets / "ocpython.zip", "w", zipfile.ZIP_DEFLATED) as payload:
            for file in sorted(standard_library.rglob("*")):
                if file.is_file():
                    payload.write(file, file.relative_to(prefix).as_posix())

    shutil.copyfile(Path(__file__).with_name("PythonRuntime.kt"), server.with_name("PythonRuntime.kt"))
    if insertion not in original:
        server.write_text(original.replace(anchor, insertion))


if __name__ == "__main__":
    main()
