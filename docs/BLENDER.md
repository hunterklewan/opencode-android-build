# Blender 4.5 headless

Blender runs from a payload that is downloaded on demand, not from the APK and
not from `pkg`. The build is TUR `blender4` (Blender 4.5) for aarch64 Android
bionic, repacked by CI as one relocatable tarball.

## Install

```sh
blender-install
```

That single command:

1. reads the payload size with a `HEAD` request,
2. requires 2.5x that size free under `$HOME/blender`,
3. downloads `blender-4.5-aarch64-android.tar.xz` from the
   [`blender-runtime` release][release],
4. checks the sha256 from the `.sha256` asset **before** unpacking and deletes
   the file on a mismatch,
5. unpacks into `$HOME/blender/.install.<pid>`, then swaps the tree into
   `$HOME/blender/4.5` with a rename and points `$HOME/blender/current` at it,
6. runs `blender --version` and prints the result.

An interrupted install leaves the previous tree untouched, because the new one
is only moved into place after it is complete.

[release]: https://github.com/hunterklewan/opencode-android-build/releases/tag/blender-runtime

Options:

```sh
blender-install --url <tar.xz> --sha256 <hex>   # pin a specific build
blender-install --remove                        # delete $HOME/blender
```

## Size

| | |
|---|---|
| Tarball | 236 MB (`blender-4.5-aarch64-android.tar.xz`) |
| Unpacked | about 945 MB in `$HOME/blender/4.5` (6361 files) |
| Peak during install | 2.5x the tarball, checked before downloading |

For comparison, the raw TUR closure is 267 packages, 580 MB of `.debs` and
2.65 GB unpacked. The payload drops everything a headless process never loads:
the studio light HDRIs, and every library that `bin/blender-4.5` and the Python
extension modules do not name in `DT_NEEDED`, plus the packages the GUI would
need (GTK, Qt, WebKit). OpenImageDenoise is kept whole because Cycles dlopens
its CPU device instead of linking it. The APK is unchanged.

## Run

```sh
blender -b -t 3 scene.blend -P script.py
blender -b --factory-startup -t 3 -P build.py
blender -b -t 3 --python-expr "import bpy; print(bpy.app.version_string)"
```

`bin/blender` sets the paths that TUR compiled for
`/data/data/com.termux/files/usr`, then execs `$HOME/blender/current/bin/blender-4.5`:

```sh
BLENDER_SYSTEM_RESOURCES=$ROOT/share/blender/4.5
BLENDER_SYSTEM_SCRIPTS=$ROOT/share/blender/4.5/scripts
BLENDER_SYSTEM_DATAFILES=$ROOT/share/blender/4.5/datafiles
PYTHONHOME=$ROOT
PYTHONPATH=$ROOT/share/blender/4.5/scripts/modules
LD_LIBRARY_PATH=$ROOT/lib
```

Calling `blender-4.5` directly fails to find its Python standard library and
its datafiles; always use the wrapper.

A CPU render:

```python
# render.py -- blender -b -t 3 scene.blend -P render.py
import bpy

scene = bpy.context.scene
scene.render.engine = "CYCLES"
scene.cycles.device = "CPU"
scene.cycles.samples = 32
scene.render.resolution_percentage = 50
scene.render.filepath = "/storage/emulated/0/OpenCode/blender/frame.png"
bpy.ops.render.render(write_still=True)
```

Add `--python-exit-code 1` so a failing script fails the shell, and
`--factory-startup` to ignore user preferences.

## Limits on Android

- **Cycles on the CPU only.** There is no CUDA, OptiX, HIP, oneAPI or Metal on
  a phone, and no EGL surface for Eevee.
- **No Eevee, no GUI.** Eevee needs a GPU context; opening the interface needs
  Termux:X11 or a native Android build, neither of which ships here.
- **Workbench** renders work headless for quick previews.
- **TMPDIR** is `$PREFIX/tmp`; large renders still need space in the output
  directory, which is not the app's private storage.
- **No USD plugin path.** The USD importer looks under the prefix the payload
  was built for; if USD import fails, convert the file elsewhere.

## Update and remove

```sh
blender-install          # downloads the current asset again and replaces 4.5
blender-install --remove # rm -rf $HOME/blender
```

The release asset name never changes, so the installer URL is stable across
payload builds. Each build ships its own `.sha256` and the installer always
verifies it.

## How CI builds it

The `blender` job in `.github/workflows/build-infinite.yml` is opt-in and
independent of the `apk` job: it only runs when the dispatch sets the `blender`
input, the APK job never waits for it, and the APK contains none of Blender.

1. `ci/build-blender-payload.py` resolves `blender4` from termux-main,
   termux-x11 and TUR `tur`/`tur-on-device`.
2. It downloads every `.deb`, checks each `SHA256` from the index and unpacks
   `data.tar.xz`, stripping `data/data/com.termux/files/usr/`.
3. It follows `DT_NEEDED` from `bin/blender-4.5` and every `.so` in
   `lib/python3.*/lib-dynload`, keeps the Python standard library,
   `share/blender/4.5` and the OpenImageDenoise device libraries, and deletes
   the rest. When a package name exists in several repositories it unpacks the
   alternate that provides the soname the ELF closure asks for (python 3.14
   from main, openvdb 14 from x11, and so on).
4. It writes `blender-4.5-aarch64-android.tar.xz` and its `.sha256`, checks the
   layout in CI, and uploads both as the `blender-4.5-aarch64-android` artifact.
5. It then uploads the same files to the `blender-runtime` release with
   `--clobber`, so the install URL stays the same.

Run it from **Actions → Build Infinite Android with Python → Run workflow**
with `blender` checked.

## Troubleshooting

| Symptom | Cause and fix |
|---|---|
| `blender: Blender 4.5 is not installed` | Run `blender-install`. |
| `need about N MB free` | Free space under `$HOME`, then rerun. |
| `sha256 mismatch, deleted ...` | The download was truncated or the asset changed; rerun. |
| `payload has no bin/blender-4.5` | Corrupt or foreign archive; do not use `--url` with an unknown file. |
| `ModuleNotFoundError` from a script | Always call `blender`, not `blender-4.5`; `PYTHONHOME` is set by the wrapper. |
| Render is slow | Lower `scene.cycles.samples` and resolution, raise `-t` to the core count. |
