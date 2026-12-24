# Infinite Tools สำหรับ Android

**สถานะล่าสุด (2026-12-24): `tools.11.75`** — ดูรายละเอียดงานส่งต่อ/build/ข้อควรรู้ทั้งหมดที่ [`docs/HANDOFF.md`](docs/HANDOFF.md)

- [⬇ ดาวน์โหลด APK ล่าสุด (tools.11.75)](https://github.com/hunterklewan/opencode-android-build/releases/download/tools-51499560651/OpenCode-Infinite-Tools-arm64.apk) — sha256 `4f1fe79379da456ea403048a7eb52de43e6325fe069c9a8acee16f7fcc8444ec`

tools.11.75 Live Browser เปิดแผงรีโมทอัตโนมัติเมื่อ AI ใช้เบราว์เซอร์, AI ใช้ DOM (`live_browser_read/click/fill/scroll/wait`) โดยไม่ส่งภาพหน้าจอ/ไม่กิน context, ลบ tools `browser_*` เก่าที่ค้างออกจาก `vision.py`, ปิด `chrome-devtools` MCP อัตโนมัติเมื่อไม่มี `npx` และ bump `LiveBrowser.VERSION=2.0.0-android-4`

tools.11.74 Live Browser stealth ใน APK: UA ปกติ, ภาษาไทย/timezone, ปิด AutomationControlled, ฉีดสคริปต์ซ่อน webdriver/ตั้ง WebGL เป็น Intel (ผ่าน Sannysoft; ไม่การันตี Turnstile/hCaptcha/DataDome)

tools.11.73 Backport engine IP rotation/WARP fixes จาก upstream `plugin-v0.5.0`: ไม่ burn IP เดิม, เพิ่ม proxy lists/multi-probe, WARP 429 guards, watchdog หลัง rotate 5s/60s

tools.11.69 ปุ่ม « แถบ ที่ขอบซ้ายชัดเจนขึ้นสำหรับเปิดแถบควบคุมคืนหลังจากซ่อน และเปิด WebGL2/SwiftShader ใน Chromium headless ของ Live Browser เพื่อแสดงโมเดล 3D (อัปเดตปลั๊กเป็น 2.0.0-android-2)

tools.11.68 เปลี่ยนชื่อป้ายเบราว์เซอร์เป็น Live Browser ทั้งแท็บ หน้าต่างลอย และหัวแผง

tools.11.67 เบราว์เซอร์ใหม่จาก Yhoanes Chrome DevTools + Live Browser MCP: แผง Live Browser แทนเบราว์เซอร์ WebView เดิม ใช้ Chromium headless ผ่าน CDP พร้อมแท็บ ที่อยู่ ป้อนข้อความ/สัมผัส และคุกกี้ แคช โปรไฟล์เว็บเก็บถาวร (ติดตั้ง Node.js + Chromium ใน Tools ด้วย `pkg update && pkg install nodejs chromium`)

tools.11.66 อัปเดตจาก upstream main: ตรวจ HTTP 429 ของ WARP ทั่วไปและหยุดวนลงทะเบียนซ้ำ รอเซสชันอื่นทำงานเสร็จก่อนเปลี่ยน IP และให้ rotate-forever ลองใหม่พร้อมคงสถานะพัก/คูลดาวน์

tools.11.24 AI Designer สร้าง 8 ชิ้นจากพรีเซ็ต ภาพ หรือคำสั่ง แสดงผลทีละชุดพร้อมรายการตรวจสอบ สูงสุด 3 คำขอ ปิดตัวเลือกนี้เพื่อใช้ครั้งเดียว ล็อก สร้างซ้ำ และเก็บได้ 12 พรีเซ็ตในเครื่อง

tools.11.23 เมนูตั้งค่าพรีเซ็ตคริสต์มาส 19 รายการ ปรับหิมะ แสงไฟ กระดิ่ง สี ความเร็ว และปิดแอนิเมชันได้ ปรับผ่าน AI ได้เมื่อเลือกพรีเซ็ต

tools.11.22 คริสต์มาส · คืนหิมะ เพิ่มโบ ไฟ แท็บหิมะ กระดิ่งและแถบควบคุม Android แนวนอนลดความสูงหัวแชทและซ่อนฉากของขวัญ

tools.11.21 AI Designer เลือกภาพแล้วเปิดส่งภาพให้โมเดลที่รองรับภาพเพื่อออกแบบลายเวกเตอร์บนแชทและช่องพิมพ์ ใช้เซสชันชั่วคราว

tools.11.20 ตั้งค่า → AI Designer → คริสต์มาส · คืนหิมะ → ยืนยันใช้ธีม ฉากและของตกแต่งอยู่ในแอป

tools.11.19 AI Designer ใช้ API สร้างข้อความโดยตรง แยกข้อผิดพลาด และรองรับคำสั่งธีมคริสต์มาสในเครื่อง

tools.11.18 AI Designer เปิดในแผงขวาของหน้าตั้งค่า เลือกหมวดอื่นทางซ้ายได้ทันที แผงแคบจะเรียงพรีวิวและเครื่องมือในแนวตั้ง

tools.11.17 ตั้งค่าหลัก → AI Designer ปรับหน้าแชท ดูตัวอย่างและยืนยันได้ เลือกโมเดลผ่านปุ่มโหลดโมเดล แนบภาพเพื่อดึงชุดสีในเครื่อง ส่งเฉพาะคำสั่ง ค่าธีมและชุดสีไปยังโมเดล คำขอ AI ใช้โควตาตามผู้ให้บริการ

tools.11.16 แตะ ซ่อน ข้างเอเจนต์ย่อย แล้วกด แสดงคืน ในเมนูเดียวกันได้ ซ่อนเฉพาะในหน้าที่เปิดอยู่ รีโหลดเพื่อคืนทั้งหมด สถานะงานบนเซิร์ฟเวอร์และประวัติยังคงเดิม

tools.11.15 ไมค์ฟังต่อระหว่างประโยค แตะซ้ำเพื่อหยุด คำระหว่างพูดขึ้นกับบริการเสียงของเครื่อง แตะชื่อไฟล์เสียงใน Markdown เพื่อเล่นในหน้าเดิม รองรับโปรเจกต์ Godot ในโฟลเดอร์ย่อยหนึ่งระดับ

tools.11.14 แตะลิงก์ในแชทเพื่อเปิดแท็บไฟล์ของ OpenCode ในโปรเจกต์เดียวกัน ยกเลิกการค้นหาทั้งเครื่องและตัวแสดงแยกของ Android ปุ่ม ▶ ยังเล่นในแชทได้

tools.11.13 ถอดระบบถามทุกแชตและสร้างรายงานไฟล์ชั่วคราวออกแล้ว

tools.11.12 ใช้ไมค์ข้างปุ่มบวกเพียงจุดเดียว เส้นสีขาวแสดงระดับเสียง แตะซ้ำเพื่อจบหรือย้อนกลับเพื่อยกเลิก ข้อความจะต่อท้ายร่างเดิมโดยไม่ส่งอัตโนมัติ ใช้บริการเสียงของ Android หรือเลือกออฟไลน์ในการตั้งค่า

tools.11.11 เปิดลิงก์ไฟล์ในแผงขวา ค้นหาชื่อซ้ำในพื้นที่ส่วนกลางได้ 12 วินาที สูงสุด 40 รายการ ในตั้งค่า → ส่วนขยาย กดเพิ่มแล้วเลือกหลายไฟล์ UTF-8 ไม่เกิน 64 KiB ต่อไฟล์ เลือกวิเคราะห์เพื่อส่งข้อความให้โมเดลสร้างทักษะ ตรวจเนื้อหาก่อนติดตั้ง JSON รองรับ mcp/mcpServers แบบ HTTPS ไม่มีข้อมูลยืนยันตัวตน และ plugin แบบรายการ npm เริ่มเซิร์ฟเวอร์ใหม่หลังงานจบเพื่อโหลด

tools.11.10 ให้ Agent เรียก vision.show_audio พร้อมพาธเต็มของ MP3, WAV, OGG, OGA, Opus, M4A, FLAC หรือ AAC แล้วใส่พาธใน backticks ในแชต แตะ ▶ เพื่อโหลดไฟล์ต้นฉบับ ย่ออัตโนมัติเมื่อจบหรือสลับคลิป ควบคุมความเร็วและวนซ้ำได้ การถอดรหัสขึ้นกับ WebView ความยาวปรากฏหลังเปิดครั้งแรก

tools.11.9 ใช้ vision.show_video กับพาธเต็มของไฟล์ MP4, WebM หรือ M4V ที่มีอยู่แล้ว และใส่พาธใน backticks ในแชตเพื่อเล่นแม้พับผลเครื่องมือ ใช้ตัวถอดรหัสของ WebView แนะนำ MP4 H.264 และ AAC เปิดครั้งละคลิป อ่านจากต้นฉบับโดยไม่แคชวิดีโอเพิ่ม


tools.11.8 เปิด Settings → Extensions เพื่อเพิ่ม MCP ผ่าน HTTPS, ปลั๊กอิน npm หรือโฟลเดอร์ Skills ใช้ปุ่ม + เพิ่ม แล้วกดบันทึกเมื่องานว่างเพราะเซิร์ฟเวอร์จะเริ่มใหม่ หน้าตั้งค่า Android ใช้ Compose และโมดูล Rust ARM64 ตรวจข้อมูลกับจำแนกคำสั่ง

การหยุดงานอัตโนมัติปิดไว้ตามค่าเริ่มต้น เปิดใน Options → Agent Watchdog → Auto Recovery แล้วเปิดสวิตช์ Godot ค่าตั้งต้น 10 นาที ปรับได้ 5–120 นาที เฉพาะคำสั่งเดี่ยว godot --headless --script หรือ -s ที่ชื่อสคริปต์มีคำบ่งชี้การทดสอบ เมื่อเซสชันเจ้าของ Idle และขนาด output ไม่เปลี่ยนตลอดเวลาที่ตรวจ จะขอยกเลิก Job เดียวผ่าน OpenCode งานเงียบอาจยังทำงานอยู่ ใช้ Safe หากไม่ต้องการให้หยุด ไม่ส่ง continue ซ้ำ การแจ้งผลและการกลับมาทำงานขึ้นกับสถานะ worker ของเซิร์ฟเวอร์

tools.11.7 แตะลิงก์สีฟ้าเพื่อดูภาพหรืออ่านข้อความในแอป (สูงสุด 65,536 ตัวอักษร) เลือกเปิดด้วยแอปอื่นได้สำหรับไฟล์ที่แชร์ได้

tools.11.6 กด + เพื่อเลือกรูปภาพหรือไฟล์จากเมนูด้านซ้าย เปิด Options → Settings → ไมค์ · ถอดเสียงในเครื่อง เพื่อทดลองพิมพ์ไทยด้วยเสียงบน Android 12 ขึ้นไปที่มีระบบเสียงในเครื่องและชุดภาษาไทย เมื่อเปิดโหมดนี้จะไม่เปลี่ยนไปใช้บริการออนไลน์อัตโนมัติ

tools.11.5 เปิด Options → Agent Watchdog หรือ Settings เพื่อดูงานลูกและ Shell ที่ทำงานเบื้องหลัง ค่าเริ่มต้น Safe แจ้งเตือนในเครื่องเมื่อสถานะขัดกันหรืองานเงียบนาน โดยไม่สั่งงานซ้ำ Auto Recovery อ่านคำตอบล่าสุดที่ตรวจยืนยันได้ในแผงเท่านั้น (สูงสุด 4,000 ตัวอักษร) ปิดด้วย Off ได้ ระยะเวลาเงียบไม่ได้ยืนยันว่างานค้าง

ปุ่มไมค์อยู่บนแถบ Android ด้านล่าง กด + เพื่อเลือกรูปภาพหรือไฟล์

รุ่น tools.11.4 กดไมค์ข้างปุ่มส่งเพื่อพูดภาษาไทยด้วย Google แล้วตรวจข้อความก่อนกดส่ง บริการ Google อาจส่งเสียงไปประมวลผลออนไลน์

รุ่น tools.11.3 เพิ่ม Settings → Extensions สำหรับพาธ Skills, ปลั๊กอิน npm และ MCP ผ่าน HTTPS เว้นช่องว่างเพื่อลบรายการที่เพิ่มเอง บันทึกตอนงานว่างเพราะเซิร์ฟเวอร์จะเริ่มใหม่ ติดตั้งเฉพาะปลั๊กอินที่ไว้ใจได้

## ⬇ ดาวน์โหลด APK

**[โหลด APK เวอร์ชันล่าสุด](https://github.com/hunterklewan/opencode-android-build/releases/latest)**
→ เปิดหน้า release แล้วกด `OpenCode-Infinite-Tools-arm64.apk` ที่หัวข้อ **Assets**

- ARM64 sideload build (~168 MB)
- เซ็นด้วยคีย์เดิม → **ติดตั้งทับได้เลย ไม่ต้องถอน**
- ต้องมี Shizuku สำหรับ screencap และ `rish`

บิลด์แบบ Lite ใช้ Rust PTY ของ Yhoanes โดยปรับลิมิต replay เป็น 512 KiB ต่อหนึ่ง terminal
ส่วน OpenCode server ยังรันบน Bun เหมือนเดิม
ตรวจ diagnostics ได้จาก Settings เมื่อต้องการ

เครื่องมือ host, runtime เนทีฟ และ PTY สำหรับ Android Bionic มาจาก
[OpenCode for Android by Yhoanes](https://github.com/Yhoanes/opencode-android)
ดู LICENSE และ NOTICE ต้นฉบับได้ที่ `android/app/src/main/assets/yhoanes`
(คอมโพเนนต์เหล่านี้ใช้แบบไม่ใช่เชิงพาณิชย์)

รัน `oc-check` เพื่อตรวจแบบออฟไลน์ หรือ `oc-check --catalog` เพื่อรีเฟรช metadata ของ pkg
แล้วค้นหาแพ็กเกจ — ทั้งสองคำสั่ง **ไม่ติดตั้ง** อะไรลงเครื่อง
การเช็กเวอร์ชันไม่ยืนยันว่าได้ session แบบอินเทอร์แอคทีฟ ให้เปิด Terminal แล้วรัน `tty` เพื่อทดสอบ

# OpenCode Infinite Android with Python

repo นี้ต่อยอดจาก [OpenCode Rune Infinite Android v2.64.0-android.17](https://gitlab.com/raidtech/opencode-rune-infinite-android/-/tree/v2.64.0-android.17)
(commit `260a14e9b036f9cb07db50dc92addd2c02cfb573`) โดยมีซอร์ส Android, เว็บ และ Rust อยู่ใน repo นี้

รัน workflow [บิลด์ OpenCode Infinite Android (Python)](https://github.com/hunterklewan/opencode-android-build/actions/workflows/build-infinite.yml)
เพื่อรับ APK ARM64 — CI ใช้ไบนารีเอนจินเนทีฟตัวเดิมที่ปักเวอร์ชันไว้ และรวม CPython 3.14.11 จาก Python.org
([Yhoanes OpenCode Android](https://github.com/Yhoanes/opencode-android) ติดตั้ง Python ผ่าน package environment ของตัวเองซึ่งใช้โมเดลการรันบน Android คนละแบบ)

interpreter ที่ฝังมาพร้อมใช้ในชื่อ `python` และ `python3` ในสภาพแวดล้อมของ OpenCode server
แอปจะบันทึกผลตรวจ Python ตอนเริ่มทำงานไว้ที่ **Connection → Copy diagnostics**

## Blender 4.5 แบบ headless

Blender ไม่ได้อยู่ใน APK — โหลด payload ครั้งเดียวแล้วเรนเดอร์ด้วย Cycles บน CPU:

```sh
blender-install
blender -b -t 3 scene.blend -P script.py
```

`blender-install` จะดาวน์โหลด `blender-4.5-aarch64-android.tar.xz` จาก release `blender-runtime`
ตรวจ sha256 แล้วแตกไว้ที่ `$HOME/blender/4.5`
ส่วน `blender` เป็น wrapper ที่ตั้ง path ให้ตรงกับ prefix ที่ TUR คอมไพล์ไว้
ถ้าเรียก `blender-4.5` ตรง ๆ จะหา data กับ Python ไม่เจอ
ไม่มี GPU backend, Eevee หรือ GUI
รายละเอียด ขนาด และวิธีแก้ปัญหา: [`docs/BLENDER.md`](docs/BLENDER.md)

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
