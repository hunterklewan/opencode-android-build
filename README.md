# Infinite Tools for Android

Lite builds use the Yhoanes Rust PTY with a modified 512 KiB replay limit per terminal. Run diagnostics from Settings on demand. The OpenCode server still runs Bun.

Android Bionic host tools, native runtime and PTY from [OpenCode for Android by Yhoanes](https://github.com/Yhoanes/opencode-android). See the original LICENSE and NOTICE in android/app/src/main/assets/yhoanes for these noncommercial components.

Run `oc-check` for offline diagnostics or `oc-check --catalog` to refresh pkg metadata and search for packages. Neither installs packages. A version check does not confirm an interactive session. Test that by opening Terminal and running `tty`.

# OpenCode Infinite Android with Python

This repository is based on [OpenCode Rune Infinite Android v2.64.0-android.17](https://gitlab.com/raidtech/opencode-rune-infinite-android/-/tree/v2.64.0-android.17) (commit `260a14e9b036f9cb07db50dc92addd2c02cfb573`). The Android application, web and Rust sources are in this repository.

Run [Build Infinite Android with Python](https://github.com/hunterklewan/opencode-android-build/actions/workflows/build-infinite.yml) to obtain the ARM64 APK. CI uses the original pinned native engine binaries and bundles CPython 3.14.11 from Python.org. [Yhoanes OpenCode Android](https://github.com/Yhoanes/opencode-android) installs Python through its own package environment, which targets a different Android execution model.

The bundled interpreter is available as `python` and `python3` in the OpenCode server environment. The app records the Python startup check in **Connection → Copy diagnostics**.

## Blender 4.5 headless

Blender is not part of the APK. Fetch the payload once and render with Cycles on the CPU:

```sh
blender-install
blender -b -t 3 scene.blend -P script.py
```

`blender-install` downloads `blender-4.5-aarch64-android.tar.xz` from the `blender-runtime` release, checks its sha256 and unpacks it into `$HOME/blender/4.5`. `blender` is a wrapper that supplies the paths TUR compiled for the Termux prefix, so `blender-4.5` on its own will not find its data or Python. No GPU backend, Eevee or GUI is available. Details, sizes and troubleshooting: [`docs/BLENDER.md`](docs/BLENDER.md).

<details>
<summary>Upstream documentation</summary>

<img src="assets/logo.png" width="72" height="72" alt="OpenCode Source">

# OpenCode Source

Android source release for [OpenCode Infinite](https://gitlab.com/jekooo/opencode-infinite): the
Kotlin app, the Rust engine bridge, and the Bun server and web UI that run inside the APK.

The application is self-contained. It starts the server on the device, shows the real web UI in a
WebView, and drives the Infinite engine through a JNI library. No PC, no Termux, no root.

## Download

| File | Size | Notes |
|---|---|---|
| [`dist/OpenCode-Infinite-2.64.0-android.17-arm64.apk`](dist/OpenCode-Infinite-2.64.0-android.17-arm64.apk) | 136.2 MB | arm64-v8a, Android 8.0+, debug-signed |

SHA-256 checksums are in [`dist/SHA256SUMS`](dist/SHA256SUMS). The APK is stored with Git LFS.

## Install

```powershell
adb install -r dist\OpenCode-Infinite-2.64.0-android.17-arm64.apk
```

`-r` replaces the app and keeps its data. Every build uses the same signing key, so no uninstall is
required. For wireless debugging or a flaky connection, `scripts/push-install.ps1` splits the APK
into verified chunks, assembles it on the device and installs it.

Details and troubleshooting are in [`docs/INSTALL.md`](docs/INSTALL.md).

## Features

- **IP rotation.** `Change IP` performs a fresh Cloudflare WARP registration, so the exit address and
  device identity both change. Auto-rotate repeats it when a free limit is reached.
- **Free-limit recovery.** A limit is answered by rotating and resuming the same conversation. The
  limit card is cleared when the address changes, so the composer returns immediately.
- **Composer attachments.** A `+` button inside the input box opens the system picker and feeds the
  composer's own attachment pipeline.
- **Session persistence.** The open session survives engine restarts, renderer crashes and process
  death: the route is restored, its embedded server target is rebound to the new port, and the auth
  token is re-applied.
- **Device files.** One toggle grants All-files access and moves the workspace to
  `/storage/emulated/0/OpenCode/workspace`.
- **Downloads.** Blob and server downloads are streamed in 256 KiB chunks through a native bridge,
  capped at 200 MB, and written to `Downloads/OpenCode/`. Filenames and MIME types are normalised
  before they reach MediaStore; files over 2 MB show a progress notification. Server redirects are
  followed only while they stay on the local origin, so the Basic credential cannot leak.
- **Auto JB.** A saved prompt is injected as `AGENTS.md` on every request.
- **Native controls.** New session, Change IP, Auto-rotate, connection status, providers, settings,
  and Android back that closes web drawers before leaving the session.

## Repository layout

```
android/                 Kotlin/Compose app, WebView host, native bridges
  app/                   the APK module
  engine-jni/            Rust JNI library liboci_engine.so
web/                     Bun/TypeScript server, web UI and Infinite Rust crates
  packages/cli/          server entry point and the Android bundle script
  packages/app/          the web UI shown in the WebView
  crates/infinite-core/  the Infinite engine (WARP, rotation, recovery)
dist/                    APK and SHA256SUMS (Git LFS)
assets/                  logo and banner
scripts/                 build-release.ps1, push-install.ps1
docs/                    install notes
```

`web/` is the upstream source with the Android adaptations applied. Build outputs (`node_modules`,
`target`, `dist-*`, `.bun-cache`) and the prebuilt `.so` payloads are not committed;
`android/app/src/main/jniLibs/` is produced by the build.

## Build

### Requirements

- Windows or Linux host, Bun 1.4.5+, Rust with the Android targets
- Android NDK `27.2.12479018`, JDK 17, Gradle 8.7 (wrapper included), SDK platform 34
- Go with CGO for `libwireproxy.so`; `cargo install ripgrep` with the Android target for `librg.so`
- `android/local.properties` containing `sdk.dir=...`

### Build script

```powershell
# libopencode.so, liboci_engine.so, then the release APK into dist/
.\scripts\build-release.ps1

# x86_64 debug APK for an emulator
.\scripts\build-release.ps1 -Abi x86_64
```

The script stops with a clear message if `libwireproxy.so` or `librg.so` is missing. Build those two
once per ABI with the commands below and copy them into `android/app/src/main/jniLibs/<abi>/`.

### Manual build

```powershell
# 1. Web UI and server. The build deletes its outdir, so use one per ABI.
cd web\packages\cli
$env:OPENCODE_CHANNEL="prod"; $env:OPENCODE_VERSION="2.4.4"
$env:OPENCODE_TARGET="linux-arm64-android"
bun run script/build.ts --skip-install --outdir=dist-arm64-android
Copy-Item dist-arm64-android\cli-linux-arm64-android\bin\opencode `
  ..\..\..\android\app\src\main\jniLibs\arm64-v8a\libopencode.so -Force

# 2. Engine JNI
cd ..\..\..\android\engine-jni
cargo build --release --target aarch64-linux-android
Copy-Item target\aarch64-linux-android\release\liboci_engine.so `
  ..\app\src\main\jniLibs\arm64-v8a\liboci_engine.so -Force

# 3. Helper payloads (once per ABI)
#    libwireproxy.so: GOOS=android GOARCH=arm64 CGO_ENABLED=1 CC=<ndk>/.../aarch64-linux-android21-clang
#                     go build -trimpath -ldflags="-s -w" ./cmd/wireproxy
#    librg.so:        cargo install ripgrep --target aarch64-linux-android
#    copy both into android\app\src\main\jniLibs\arm64-v8a\

# 4. APK
cd ..\..
.\gradlew.bat :app:assembleRelease -Parm64Only
# android\app\build\outputs\apk\release\app-release.apk
```

The release variant is signed with the Android debug key. It sideloads like any APK and updates over
older builds without losing data, but it is not Play Store signed. Native libraries use
`android:extractNativeLibs="true"` so the server and helper binaries can execute from
`nativeLibraryDir`.

### Tests

JVM unit tests cover URL/origin and download rules, the server HTTP probe, and log redaction; no
device is needed:

```powershell
cd android
.\gradlew.bat :app:testReleaseUnitTest
```

The Rust bridge has its own unit tests for panic reporting:

```powershell
cd android\engine-jni
cargo test --lib
```

CI runs both suites, checks that the JNI crate builds against `web/crates/infinite-core`, then pulls
the release APK from Git LFS and verifies its version, signature, ABI, native payloads and SHA-256
against `dist/SHA256SUMS`. The release job depends on all three checks.

## Runtime layout

```
filesDir/
  home/                                  HOME
  data/                                  XDG data root; agents-md and presets
  state/                                 engine state (settings, WARP registrations)
  config/                                XDG config root; opencode.json
  cache/                                 XDG cache root
  logs/server.log                        server output
  server-password                        generated Basic-auth password
cacheDir/tmp/                            TMPDIR
externalFilesDir/workspace/              private workspace (default)
/storage/emulated/0/OpenCode/workspace/  shared workspace after the device-files grant
```

The WebView is opened with `?auth_token=<base64(opencode:password)>`. The web app keeps that token in
memory only, so every in-app reload re-applies it.

## Android changes

- `web/packages/cli/script/build.ts`: Android compile targets plus stubs for `@parcel/watcher`, fff,
  iroh and pty.
- `web/packages/core/...`: `OPENCODE_RG` points at the bundled `librg.so`; the shell falls back to
  `/system/bin/sh`; the platform ripgrep download is skipped.
- `web/crates/infinite-core`: `HostPaths` gains `cache_dir`; spawned helpers get
  HOME/XDG/TMPDIR/PATH/SHELL; `sidecar_pair()` reads the live sidecar endpoint so the background
  watch reconnects after the service restarts the server on another port; WARP and helper discovery
  work from `resources_dir` without desktop tools.
- `android/engine-jni`: JSON dispatcher over the engine API, Java callbacks for status, sidecar
  restart, browser opening and DeepAI sign-in.
- `android/app`: WebView viewport-unit repair (`100dvh` is 0 on this WebView), an early
  `serviceWorker.register` guard plus stale-worker cleanup (the server has no `/sw.js`, so an
  unguarded registration stuck in "installing"), renderer-crash recovery, route persistence with auth
  rebinding, a bridge nonce plus exact-origin check on both native bridges, chunked downloads with a
  size cap and progress notifications, a server health/watchdog restart path, redacted diagnostics,
  and an action bar and sheets. A manual Change IP clears the stored free limit and reloads the page,
  so the composer comes back instead of a "Free limit reached" card. URL, origin, download, probe and
  redaction rules live in plain Kotlin and are covered by JVM tests. Cleartext is limited to
  `127.0.0.1` and `localhost` by a network security config. WebView remote debugging is on for debug
  builds and for a release only after `adb shell settings put global oci_webview_debug 1`.

## Releases

Pushing a tag runs the pipeline, which creates a GitLab Release with the APK and checksums attached.

```bash
git tag v2.64.0-android.17
git push origin v2.64.0-android.17
```

The release job links both files through `/-/raw/<tag>/…`, so downloads work without authentication.
Git LFS must be enabled on the project (default on gitlab.com). The APK is the only LFS object over
100 MB, so a normal push works once LFS is installed.

Pipelines run on GitLab-hosted runners and require account identity verification on the Free plan.

## Credits

This port builds on two projects:

- **[OpenCode Infinite](https://gitlab.com/jekooo/opencode-infinite)** by
  [jekooo](https://gitlab.com/jekooo) — the Infinite engine and desktop apps: WARP rotation,
  free-limit recovery, connection modes, and the `infinite-core` Rust crates adapted here for
  Android.
- **[OpenCode](https://github.com/sst/opencode)** by the OpenCode authors — the server, web UI, CLI
  and session/tool runtime that run inside the APK.

## License

MIT. See [`LICENSE`](LICENSE).

</details>
