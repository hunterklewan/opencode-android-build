# Blender 4.5 headless

The app runs Blender 4.5 from TUR (`blender4`, binary `blender-4.5`) inside its
own prefix, `/data/data/com.oc.inf/files/usr`. It is a normal aarch64 Android
build with a Termux prefix, so it needs no proot and no second app.

## Why it is not in the APK

| | Size |
|---|---|
| `blender4` package | 66 MB (235 MB unpacked) |
| Full dependency closure | 580 MB download, 2.65 GB unpacked |

The closure is 267 packages: 206 from `termux-main`, 31 from `termux-x11`,
21 from TUR `tur` and 9 from TUR `tur-on-device`. Bundling it would turn a
136 MB APK into a ~700 MB APK and still need 2.65 GB of internal storage on
first launch, so the package is installed on demand instead.

## Install

In Terminal, or through the Bash tool of a session:

```sh
blender-install          # asks for confirmation
blender-install --yes    # unattended
```

It needs about 3.4 GB free while it runs (download plus unpacked tree).
`blender-install`:

1. writes `$PREFIX/etc/apt/sources.list.d/blender.list` with three lines, one
   repository component each:

   ```sh
   deb https://tur.kcubeterm.com tur-packages tur-on-device
   deb https://tur.kcubeterm.com tur-packages tur
   deb https://packages.termux.dev/apt/termux-x11 x11 main
   ```

2. runs `pkg update`,
3. runs `pkg install blender4`,
4. runs `pkg clean` to drop the .deb cache,
5. checks the install with `blender --version`.

### Why a private sources.list.d file

`agy-box` (the Rust `pkg` behind `bin/pkg`) reads only the **first** component
of a `deb` line. The `tur.list` shipped by `tur-repo` is

```sh
deb https://tur.kcubeterm.com tur-packages tur tur-on-device tur-nightly
```

so `blender4` stays invisible even after `pkg install tur-repo`. One component
per line is the only form that resolves. `blender.list` is separate from
apt's files, so removing it undoes the extra repositories:

```sh
rm $PREFIX/etc/apt/sources.list.d/blender.list && pkg update
```

## Run

`bin/blender` is a wrapper that fills in the paths TUR compiled for
`/data/data/com.termux/files/usr`:

```sh
blender -b -t 3 scene.blend -P script.py
blender -b --factory-startup -t 3 -P build.py
blender -b -t 3 --python-expr "import bpy; print(bpy.app.version_string)"
```

It exports `BLENDER_SYSTEM_RESOURCES`, `BLENDER_SYSTEM_SCRIPTS`,
`BLENDER_SYSTEM_DATAFILES`, `PYTHONHOME`, `PYTHONPATH`, `LD_LIBRARY_PATH`,
`TMPDIR` and `HOME`, then execs `blender-4.5 --python-use-system-env` with the
arguments it was given. Calling `blender-4.5` directly fails or loads the wrong
Python because the compiled-in prefix belongs to Termux.

A script that renders on the CPU:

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

Use `--python-exit-code 1` when a script must fail the shell, and
`--factory-startup` to ignore user preferences.

## Limits on Android

- **No GPU and no Eevee.** The app ships no X11 server or EGL surface, so
  Eevee cannot create a GPU context. Use Cycles on the CPU (`-t` sets threads);
  `--gpu-backend` is irrelevant here.
- **Headless only.** `-b` works; opening the UI needs Termux:X11 or a native
  Android build, neither of which is part of this app.
- **Cycles CPU is the only renderer** that is usable for final frames. Workbench
  renders also work headless for previews.
- **Python comes from the package.** `blender4` depends on Termux `python`,
  so `pkg install blender4` puts a second interpreter in `$PREFIX/bin/python3`.
  It takes priority over the embedded CPython payload, as
  [`android-tools.md`](android-tools.md) already notes.
- **TUR moves.** A `pkg upgrade` can bump a library Blender links against
  (`libopenvdb` did this once). If `blender` stops with
  `CANNOT LINK EXECUTABLE`, rerun `blender-install`.
- **Storage.** 2.65 GB unpacked, more while installing. `pkg clean` removes the
  cached .debs.

## Uninstall

```sh
pkg remove blender4
rm $PREFIX/etc/apt/sources.list.d/blender.list
pkg update
```

Dependencies stay installed; remove them with `pkg remove <name>` if the space
is needed.

## CI check

CI does not download Blender. `ci/check-blender.py` reads the three repository
indexes, resolves the `blender4` closure and fails the build when the package
is renamed, leaves `tur-on-device`, stops being `aarch64`, drops below 4.5, or
gains a dependency the repositories cannot satisfy:

```
blender4 4.5.14-3 from tur-on-device: 267 packages
  repositories: tur-on-device 9, tur 21, x11 31, main 206
  download 580 MB, installed 2653 MB
```

## Troubleshooting

| Symptom | Cause and fix |
|---|---|
| `blender: TUR blender4 is not installed` | Run `blender-install`. |
| `pkg: error: unknown package: blender4` | `blender.list` is missing or `pkg update` was not run. Run `blender-install`. |
| `CANNOT LINK EXECUTABLE "blender-4.5"` | A dependency moved. Run `blender-install` again, then `pkg upgrade`. |
| `ModuleNotFoundError` from a script | Run through `blender`, not `blender-4.5`; `PYTHONHOME` is not set otherwise. |
| `pkg install` stops on space | Free space, then rerun; `pkg clean` first. |
