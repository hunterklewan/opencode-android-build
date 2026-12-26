# OpenCode Infinite Android — Handoff / สถานะล่าสุด

อัปเดต: 2026-12-26 (Asia/Bangkok)

## สรุปสั้น

- โปรเจกต์หลัก: `/storage/emulated/0/Documents/Codex/opencode-android-build` (branch `main`)
- โค้ด 11.80 ล่าสุด: `1997b34f` — Voice Chat เพิ่ม **Gemini 4 Live** เป็นแบ็กเอนด์เสียงสองทางจริง (WebSocket BidiGenerateContent, PCM 16k ไมค์ + PCM 24k เล่นผ่าน AudioTrack, AEC/NS, ถอดข้อความ input/output, สลับกับ Android TTS/SpeechRecognizer เดิมได้ในแผง “พูดคุยกับ AI”)
- Release ล่าสุด: **`tools-51928306507` = tools.11.80**
  - Release id: `498250860`
  - Workflow run: `51928306507` (success)
  - APK: `OpenCode-Infinite-Tools-arm64.apk` — 188,126,899 bytes
  - SHA-256: `28453917f2a7f0db605f22644512ffbe5e0a29c4c4b8e29967250a0ffc13574c`
  - URL: https://github.com/hunterklewan/opencode-android-build/releases/download/tools-51928306507/OpenCode-Infinite-Tools-arm64.apk
  - `versionCode=2640109`, `versionName=2.64.0-android.17-tools.11.80`
  - `LiveBrowser.VERSION=2.0.0-android-4` (ไม่แก้ของ 11.75)
- บนเครื่องผู้ใช้ ณ ตรวจล่าสุด: ยังไม่ยืนยันติดตั้ง 11.80 — **ต้องกดติดตั้งทับเอง** (คีย์เดิม)
- ลายเซ็น APK: `cc2614511732ff9b464e75b90459bbd539eaaefdfc9f848e9d2e63a101506f79` (คีย์เดิม ติดตั้งทับได้ ไม่ต้องถอน; ข้อมูล/automation ยังอยู่)
- Release ที่ต้องเก็บไว้ตลอด: `tools-51928306507` และ `blender-runtime` (release id `485125608`) — ลบ release/tag `tools-*` เก่าทั้งหมดแล้ว (`tools-51907515217`, `tools-51882166285`, `tools-51638370220`, `tools-51628124540`) เหลือชุดล่าสุดชุดเดียว + blender-runtime

## วิธีทำงาน (สำคัญ)

1. **แก้โค้ดในเครื่อง** ที่ `/storage/emulated/0/Documents/Codex/opencode-android-build`
2. bump `android/version.properties` (`versionCode` + `versionName`) ทุกครั้งที่จะปล่อย APK
3. ถ้าแก้ไฟล์ใน `android/app/src/main/assets/chrome-devtools-plugin/` ต้อง bump `LiveBrowser.VERSION` ใน `LiveBrowser.kt` ด้วย เพื่อให้แอปคัดลอก plugin ใหม่ทับของเดิมเมื่อเปิดแอป
4. ตรวจ syntax/test ในเครื่องเท่าที่ทำได้ (ดูหัวข้อ Tests)
5. commit แล้ว push `main` ขึ้น GitHub (รายละเอียดด้านล่าง — ห้ามพิมพ์ PAT)
6. dispatch workflow `.github/workflows/build-infinite.yml` ด้วย `publish=true`, `blender=false`
7. รอ run สำเร็จ → ตรวจ release tag `tools-<run_id>` ว่ามี APK + sha256 → ลบ release/tag/artifact `tools-*` ชุดก่อนหน้า (เก็บ `blender-runtime` ไว้)
8. ส่งลิงก์ APK + sha256 ให้ผู้ใช้ **กดติดตั้งทับเอง** (ไม่มี local Gradle/SDK/Rust จึง build ในเครื่องไม่ได้)

### Push ขึ้น GitHub

- PAT อยู่ที่ `/storage/emulated/0/Documents/Codex/token ห้ามลบ.txt` — **ห้ามพิมพ์หรือแสดงค่า token ในข้อความ/ไฟล์/เอกสารใด ๆ**
- `GIT_ASKPASS` ใน tmp อาจถูกล้าง ให้สร้าง `askpass.sh` ใหม่จาก token แบบ private (`chmod 700`) แล้วใช้:
  ```sh
  GIT_ASKPASS=/data/user/0/com.oc.inf/files/usr/tmp/opencode/askpass.sh \
  GIT_TERMINAL_PROMPT=0 git push https://github.com/hunterklewan/opencode-android-build.git main
  ```
- เรียก GitHub API ด้วย Python `Authorization: Bearer <token>` โดยอ่าน token จากไฟล์ในโค้ด ห้าม hardcode/print

### Dispatch + release cleanup

- Dispatch: `POST https://api.github.com/repos/hunterklewan/opencode-android-build/actions/workflows/build-infinite.yml/dispatches`
  body `{"ref":"main","inputs":{"publish":true,"blender":false}}`
- Workflow ใช้ native libs ปักเวอร์ชันจาก GitLab `v2.64.0-android.17` (ไม่ใช่ upstream main ใหม่), Build APK + เซ็นด้วยคีย์เดิม, สร้าง release `tools-$GITHUB_RUN_ID` พร้อม `OpenCode-Infinite-Tools-arm64.apk` และ `.sha256`
- หลังสำเร็จ ให้ตรวจ sha256, อัปเดต URL/สรุปให้ผู้ใช้, ลบ release/tag/artifacts เก่าของ `tools-*` ผ่าน API และ **ห้ามลบ release `blender-runtime` (id `485125608`)**
- Workflow ล่าสุด: run `51499560651` สำเร็จ; ก่อนหน้านั้น run `51499095818` ล้มเพราะเทสต์เก่าเรียก `browser`/`cache_shot` ที่ลบไปแล้ว (แก้ที่ `android/tests/browser-sessions.py`)

### ข้อจำกัดของ build environment

- ไม่มี Gradle/Android SDK, Rust/cargo/rustc, `npx`, `uv`, `glibc-runner`, Firefox ในเครื่อง
- มี Node v26.15.1 และ Python 3.14.11; build APK ผ่าน GitHub Actions เท่านั้น
- Upstream OpenCode ใหม่เป็น desktop/plugin-focused และไม่มี Android APK pipeline: คง native libs `v2.64.0-android.17` แล้วพอร์ตเฉพาะ engine fixes ที่ปลอดภัย (ดู 11.73/11.72)

## สรุปการเปลี่ยนแปลงล่าสุด

### tools.11.80 — Voice Chat + Gemini 4 Live สองทางเสียงจริง
- **เพิ่มตัวเลือกแบ็กเอนด์ในแผง “พูดคุยกับ AI”**: แท็บ `Android ฟรี` (TTS + SpeechRecognizer เดิม) กับ `Gemini 4 Live` (คีย์ผู้ใช้) พร้อมฟอร์มกรอก/แก้ Gemini API Key (ซ่อนรหัส) และชื่อรุ่น ค่าเริ่มต้น `gemini-4-live`; บันทึกใน SharedPreferences ส่วนตัว `voice_talk`, เปลี่ยนค่าแล้วสร้าง controller ใหม่ทันที
- **ไคลเอนต์ `GeminiLiveVoice.kt`** (ใหม่ ~857 บรรทัด): OkHttp WebSocket ต่อไป `generativelanguage.googleapis.com/ws/...BidiGenerateContent?key=...`, ส่ง setup JSON (`AUDIO`, `th-TH`, voice `Aoede`, input/output transcription), วนลองรุ่นสำรอง `gemini-4-live` → `gemini-live-1` → `gemini-3.8-live` → `gemini-2.5-flash-native-audio-preview-12-2025` → `...-09-2025` เมื่อรุ่นที่ตั้งใช้ไม่ได้ก่อน setup สำเร็จ, จำแนก error 401/403 เป็นข้อความคีย์ผิด, หลุดหลังเชื่อมต่อแล้วแจ้ง error/กดลองใหม่
- **เสียงสองทาง**: `AudioRecord` 16 kHz mono PCM16 (VOICE_COMMUNICATION/MIC + AcousticEchoCanceler + NoiseSuppressor) ส่ง `realtimeInput.audio` base64; รับ `serverContent.modelTurn.parts[].inlineData` audio/pcm 24 kHz mono PCM16 เล่นคิวผ่าน `AudioTrack` (`PcmPlayer` คิว + ประมาณเวลาเล่นจบ), รองรับ `interrupted` ล้างคิว, `turnComplete`, ถอดข้อความ input/output มาแสดงใน `TalkUi.heard/answer`; หยุด/เล่นต่อ/ปิด/เบื้องหลัง lifecycle เดิมของ `VoiceTalkSession`
- **`VoiceTalk.kt`**: เพิ่ม interface `VoiceTalkSession`, `GeminiLivePrefs`, ฟอร์ม `GeminiKeyForm`, แท็บเลือกแบ็กเอนด์ และข้อความส่วนท้ายแยกโหมด Android กับ Gemini (Gemini คุยตรงกับ Gemini ไม่มีบริบทแชต OpenCode)
- **Dependency**: เพิ่ม `com.squareup.okhttp3:okhttp:4.12.0` ใน `android/app/build.gradle.kts`; bump `android/version.properties` เป็น `2640109` / `2.64.0-android.17-tools.11.80`; อัปเดต release title/notes (`## tools.11.80`) และคำอธิบายเมนู Voice Chat
- **build**: run `51928306507` success; commit `1997b34f`; release `tools-51928306507` id `498250860`; APK 188,126,899 bytes, sha256 `28453917f2a7f0db605f22644512ffbe5e0a29c4c4b8e29967250a0ffc13574c` (ดาวน์โหลดตรวจแล้วตรงกับ `.sha256`, zip 174 entries ปกติ)
- **cleanup**: ลบ release/tag `tools-51907515217` (id 498109558) และ artifact เก่า run `51907515217` (`17896855605`, `17896735059`); เหลือ `tools-51928306507` + `blender-runtime` (id 485125608)
- **ข้อจำกัด**: Gemini Live ต้องใช้คีย์/internet ของผู้ใช้และโควตาตามบัญชี; ยังไม่ทดสอบเสียงจริงบนเครื่องผู้ใช้ (รอติดตั้ง 11.80); คีย์เก็บ plaintext ใน SharedPreferences ส่วนตัวแอป (ยังไม่เข้ารหัส Keystore)

### tools.11.79 — Voice Chat โหมดพูดคุยเสียงไทย
- **เพิ่มเมนู**: MoreMenu → "พูดคุยกับ AI · Voice Chat" เปิดแผง `TalkPanel` (Compose Dialog) ครบมีสถานะ, ข้อความที่ได้ยิน, คำตอบล่าสุด, ปุ่มหยุดชั่วคราว/เล่นต่อ/ลองใหม่/ปิด; ขอสิทธิ์ไมค์เมื่อเปิดแผงครั้งแรก
- **อ่านคำตอบเสียงไทย (TTS)**: ใช้ Android `TextToSpeech` ภาษา th-TH (fallback default), rate 1.02, แบ่งคำตอบเป็นท่อน ≤3400 ตัวอักษร, อ่านเฉพาะคำตอบผู้ช่วยล่าสุดผ่าน `window.ocTalkState()`, ล้าง markdown/code fence ก่อนอ่าน, กันอ่านซ้ำด้วย key `partId:length:hash`
- **ฟังและส่งต่ออัตโนมัติ**: `SpeechRecognizer` th-TH ทีละเทิร์น (on-device ถ้าเปิด `localVoice` และ API31+), half-duplex ทำลาย recognizer ระหว่าง TTS/AI กำลังตอบ, เมื่อได้ข้อความ ▶ `window.ocTalkSend(text)` ใส่ช่อง composer แล้วคลิกปุ่มส่ง, รอคำตอบใหม่จน busy=false นิ่ง 4 รอบ (สูงสุด 300 วิ) แล้ววนอ่านต่อ
- **JS asset ใหม่ `chat-talk.js`**: `ocTalkState()` ดึงข้อความ assistant จาก `[data-timeline-row="AssistantPart"] [data-component="text-part"]` (fallback) และตรวจ busy จาก `session-working`/aria-busy/stop icon; `ocTalkSend()` ใช้ execCommand insertText + คลิก submit; workflow ตรวจ `unzip cmp` + `node --check`
- **Manifest**: เพิ่ม `<queries>` intent `android.intent.action.TTS_SERVICE`
- **ข้อจำกัด**: Android SpeechRecognizer ระบุตัวตนเจ้าของเสียงไม่ได้ จึงกันเสียงตัวเองด้วย half-duplex (ปิดไมค์ตอนอ่าน/คิด) ไม่ได้แยกเสียงคนอื่นในห้อง
- **build**: run `51907515217` success; commit `1d35526e`; release `tools-51907515217` id `498109558`; APK 187,938,308 bytes, sha256 `94c0ca699d4b4d08bed1b98f5e016bde2811d398316c076d90e71e081952eb15`
- **cleanup**: ลบ release/tag/artifact `tools-51882166285` หลังตรวจ release ใหม่แล้ว; เหลือ `tools-51907515217` + `blender-runtime` (id 485125608)

### tools.11.78 — upstream 0.6.1 engine hardening + auto-compact
- **อัปเดตจาก upstream**: fetch `jekooo/opencode-infinite` ถึง `2d43de90` (baseline เดิม `f7f1fa09` plugin v0.5.0); พอร์ตเฉพาะ 3 คอมมิตที่เกี่ยวกับ engine แบบ Android-safe: `f69e8ce7` (purge pending work on Stop / gate stale recovery), `4532b47c` (source audit hardening), `41b3427b` (auto-compact หลัง resume ชน free-limit ทันที)
- **ไม่พอร์ต**: wallpaper/Kitty + plugin v0.6.2 (upstream revert ไปแล้ว), desktop/plugin TS/GUI, telemetry/control API, `infinite-tokens` hardening (เสี่ยงและ local เป็นเวอร์ชัน custom)
- **ไฟล์ที่แก้**: `web/crates/infinite-core/src/engine/{mod.rs,net.rs,probe.rs}` และ `web/crates/infinite-core/src/watch.rs`; bump `android/version.properties` เป็น `2640107` / `tools.11.78`; อัปเดต workflow release title + notes
- **Stop purge/stale gate**: latch `STOPPED` + `STOP_GENERATION`, `reset_for_stop()` เคลียร์ watch state/pending/limit waiters/status, ตรวจ stop/cancel ก่อนและหลัง await ใน rotate/auto/new_ip/probe/resume/SSE/watch; add unit test stale stop generation
- **Audit hardening**: `run_clean`/`probe_cli` อ่าน pipe แบบ capped 2 MiB (กัน deadlock/memory blowup), `fetch_list` จำกัด `MAX_LIST_BYTES`, `normalize_proxy` กัน UTF-8 slice panic, `mode_live(URNETWORK)` probe exit IP จริง, `tunnels_listening` รวม `LANTERN_SOCKS`
- **Auto-compact**: `session_needs_compact` + `maybe_compact_before_resume` (`OPENCODE_INFINITE_COMPACT_TOKENS`, default AnyNonEmpty, `0` ปิด, เลข = min tokens; cooldown 5 นาที) เรียกหลัง `clean_trailing_retries` ถ้า `reverted && burned_after_resume`
- **build**: run `51882166285` success; commit `27a16c41`; release `tools-51882166285` id `497950954`; APK 187,913,667 bytes, sha256 `83d5800fb829aac2256a36eb92f65b8addeb726102eddbc621bd23285884b8ff`
- **cleanup**: ลบ release/tag เก่า `tools-51638370220` (id 496448461) และ `tools-51628124540` (id 496380214); เหลือ `tools-51882166285` + `blender-runtime` (id 485125608) เท่านั้น

### tools.11.76 — รีลิมิต/ออโต้หมุน IP ไม่รี + เขียวปลอม
- **คำร้องเรียน**: "มันไม่ค่อยรีเลย ... ตอนแรกยังรีออโต้อยู่เลย ถึงขึ้นเขียวเหมือนมันขึ้นหลอกพอผมส่งมันก็รีใหม่" (เพื่อนก็เจอ: ไม่รี + ป้ายบัง)
- **สาเหตุที่ 1 (เขียวปลอม)**: `auto_connect()` วน `connection_order()` ซึ่งบน Android มี **TOR** fallback → WARP/PSIPHON/LANTERN ไม่ผ่านแล้วต่อ Tor ได้ → `set_auto_route(true)` + mode=TOR → StatusPill "Connected" เขียว แต่ `AUTO_ORDER=["WARP","PSIPHON","LANTERN"]` ไม่รวม Tor (comment ใน `mod.rs`: live test ธ.ค. 2026 exit Tor/URnetwork/free-proxy ทุกตัวตอบ "limit") → watch เห็น route_available (mode != NONE) แล้วหมุน Tor circuits เปล่า ๆ ลิมิตไม่เคยรี
- **สาเหตุที่ 2 (mode NONE)**: `cut_to_none()` มี caller เดียวคือ JNI `cutToNone` ← Kotlin `selectMode("NONE")` (ชิป NONE ข้าง AUTO ใน `ModeGroup` default มีแค่ 2 ปุ่ม, อนุญาตกดตอน busy) → บันทึก `mode=NONE, autoRoute=false` → `route_available_for(auto,mode)` false → watch ไม่หมุนเลย แต่ statusOk จาก checkIp ตรง → เขียว "Direct" + Auto-rotate เขียว (auto= true อยู่) — evidence: warp-direct.log จบ `Sending handshake initiation` 12:14:28Z แล้ว infinite.json mtime 12:14:29Z (โดน cut ตอน handshake)
- **แก้ในโค้ด**:
  - `web/crates/infinite-core/src/engine/mod.rs` `connection_order()`: เอา TOR กับ WARP_PLUS ออก (ค้างไว้ใน comment ว่าต้องไม่เป็น Auto route), เหลือ WARP + PSIPHON (ถ้ามี) + LANTERN (ถ้ามี)
  - `InfiniteController.kt` `boot()`: ถ้า `mode==NONE && !autoRoute && auto` → `saveOptions({auto:false})` (migrate configค้าง), `selected = if(autoRoute && mode!="NONE") "AUTO" else mode`
  - `refreshStatus()`: `selected = if(auto && mode!="NONE") "AUTO" else mode`
  - `selectMode()`: ตอน ok + choice==NONE → `saveOptions({auto:false})` + publish autoRotate=false
  - `toggleAutoRotate()`: ถ้าเปิด (before=false→true) แต่ mode==NONE → ไม่แค่บันทึก แต่เรียก `selectMode("AUTO")` ทันที (busy → ข้อความ "Connecting a rotating route…"); ถ้า busy ตอนปุ่มเปิดอยู่ → return
  - `fixConnection()`: อัปเดต `selected`/`autoRoute`/`autoRotate`/`options` จากผล autoConnect (เดิมค้างค่าเก่า)
  - `InfiniteUi.kt`: เพิ่ม `rotatingRoute(ui)`/`autoNeedsRoute(ui)`; `statusColor` เมื่อ autoNeedsRoute → **สีเหลืองเตือน** แทนเขียว; `AutoRotateButton` dot: ปิด=เทา, เปิดแต่ไม่มีเส้นทาง=เหลียว, พร้อม=เขียว; `StatusLine` เพิ่ม "ยังไม่มีเส้นทางหมุน IP — แตะ Auto-rotate เพื่อเชื่อมต่อ"
- **build**: run `51586732234` success; commit `76fa6a3a` + `20fce5c7`; release `tools-51586732234` id `496104197`
- **ทดสอบ**: หลังผู้ใช้ติดตั้ง 11.76 ให้แตะ AUTO หนึ่งครั้ง แล้วดูว่าเขียว "Connected" ที่มี route จริง (ไม่ใช่ Direct/Tor) และส่งข้อความจนชนลิมิต แล้วดูว่า watch หมุน IP จริง — ยังไม่ได้ทดสอบบนเครื่องผู้ใช้ (รอติดตั้ง)
- **รู้เพิ่ม**: Tor log บนเครื่องเป็นเวลา LOCAL; ไม่มี engine log ลงดิสก์ (Diagnostics in-memory 240 events); `opencode.log` มี free-limit error 1383 ครั้ง ล่าสุด 12:14:26Z; wireproxy (libwireproxy.so 11.3MB ใน APK) handshake ถูก cut ก่อนครบ ~8s

### tools.11.75 — Live Browser auto-open + AI DOM tools
- **สาเหตุที่ Live Browser "ใช้ไม่ได้"**: `vision.py` ยังลงทะเบียน tools `browser_*` เก่า (~45 tools) ที่ชี้ Unix socket ซึ่งถูกลบตั้งแต่ 11.67 ทำให้ AI เรียก `browser_open` แล้วค้าง/error; และ `open_live_browser` ไม่ได้เปิดแผงรีโมทบน Android; ส่วน `chrome-devtools` MCP fail exit 127 เพราะไม่มี `npx`
- **แก้แล้ว**:
  - ลบ `browser_*` schemas/helper/`cache_shot`/`browser()` ออกจาก `android/app/src/main/assets/vision.py` — เหลือ `show_image`, `show_video`, `show_audio` (+ `screen`/`control` เมื่อเปิด flags)
  - `live-browser-mcp.mjs`: แยก client ด้วย `clientInfo.name` (`opencode-android-live-browser` = app panel)
    - โมเดลเห็น 7 tools: `open_live_browser`, `live_browser_navigate`, `live_browser_read`, `live_browser_click`, `live_browser_fill`, `live_browser_scroll`, `live_browser_wait`
    - แผงแอปเห็น 4 tools: `open_live_browser`, `live_browser_navigate`, `live_browser_frame`, `live_browser_input`
    - ตัด `frameBase64` ออกก่อนส่งให้โมเดล (ไม่กิน context / AI ไม่แคปหน้าจอ) และบล็อก app-only tools ไม่ให้โมเดลเรียก
    - `live_browser_fill` ปฏิเสธช่องรหัสผ่าน (ให้ผู้ใช้พิมพ์เองในแผง)
    - เมื่อ AI เรียกเปิด/นำทาง/ পড়/คลิก/กรอก/เลื่อน/รอสำเร็จ จะเขียน `show.trigger` ที่ `$HOME/.gemini/antigravity-app/plugin_data/chrome-devtools-plugin/show.trigger` (throttle 700ms; ไม่เขียนเมื่อเป็น app panel)
  - `MainActivity.kt`: `LaunchedEffect` เฝ้า `show.trigger` ทุก 450ms แล้วเรียก `window.ocBrowserTab?.autoOpen()`
  - `browser-tab.js`: เพิ่ม `autoOpen()` เปิดแผงแบบ floating (ไม่พึ่ง DOM/new tab), มี `dismissed` set — ถ้าผู้ใช้กดปิด/ซ่อน (`clear`/`minimize`) จะไม่เด้งซ้ำจนกว่าจะเปิดแผงเองใหม่หรือโหลดหน้าใหม่
  - `LiveBrowser.kt`: `devtools` default `false` และตั้งค่า `chrome-devtools` MCP เฉพาะเมื่อมี `npx` (`$prefix/bin/npx` หรือ `$home/runtime/bin/npx`) + user เปิด toggle; diagnostic แสดง `npx`
  - bump `LiveBrowser.VERSION` เป็น `2.0.0-android-4`
  - แก้เทสต์ `android/tests/browser-sessions.py` ให้ตรวจ tools ใหม่ (ไม่มี browser_*) + show_image/show_audio

### tools.11.74 — Stealth Live Browser ใน APK
- `ensure-chromium.sh`: UA ปกติ `Chrome/<major>.0.0.0` (ไม่ใช่ HeadlessChrome), `--disable-blink-features=AutomationControlled`, `--lang=th-TH --accept-lang=th-TH,th,en-US,en`, `TZ=Asia/Bangkok`, anti-throttle flags (`--disable-background-timer-throttling`, `--disable-backgrounding-occluded-windows`, `--disable-renderer-backgrounding`)
- `live-browser-mcp.mjs`: `STEALTH_JS` ฉีดผ่าน `Page.addScriptToEvaluateOnNewDocument` + `Runtime.evaluate` หลัง `Page.enable`; ซ่อน `navigator.webdriver`, เพิ่ม `window.chrome.runtime`, languages `th-TH,th,en-US,en`, platform `Linux x86_64`, WebGL เป็น `Google Inc. (Intel)` / `ANGLE (Intel UHD Graphics 630)`, notification permission `prompt`, `pdfViewerEnabled=true`; ครอบ `new_tab`
- ทดสอบแล้ว `bot.sannysoft.com` ผ่าน WebDriver/WebDriver Advanced/Chrome/Permissions/Plugins/Languages/WebGL; **ไม่การันตี Turnstile/hCaptcha/DataDome**; `screen` ยัง 800x600 ขณะหน้าต่าง 1024x720

### tools.11.73 — Engine IP rotation/WARP fixes
- Backport upstream `plugin-v0.5.0` (`6cee8cb9`) เข้า `web/crates/infinite-core`:
  - ไม่ burn IP เดิมที่ยังใช้ได้, เพิ่ม egress epoch, เพิ่มแหล่ง proxy (proxifly/vakhov/Geonode) + multi-probe, WARP register-before-teardown/429 guards, ตรวจ limit จาก `session.execution.failed`, `check_ip` retry, split-CONNECT gate, session-idle cleanup wait, watchdog 5s/60s หลัง rotate
- 11.72: backport `plugin-v0.4.0` engine fixes (limit-hit session rotation, stale status clearing, forever mode attempt count)

### สถาปัตยกรรม Live Browser (ไฟล์สำคัญ)

- `android/app/src/main/assets/chrome-devtools-plugin/mcp/bin/live-browser-mcp.mjs` — MCP server over stdio, custom CDP WebSocket ไป `127.0.0.1:9222`, tools โมเดล/แผง, `STEALTH_JS`, trigger
- `android/app/src/main/assets/chrome-devtools-plugin/mcp/bin/ensure-chromium.sh` — เปิด Chromium headless stealth
- `android/app/src/main/assets/chrome-devtools-plugin/mcp/ui/live-browser.html` — UI ในแผง (poll `live_browser_frame` ทุก 1.5s, touch map → `live_browser_input`)
- `android/app/src/main/assets/browser-tab.js` — ปุ่ม/แท็บ Live Browser ใน web UI, `window.ocBrowserTab {launch, autoOpen, recover, clear, minimize}`, postMessage `OCBrowserSlot` ไป native
- `android/app/src/main/java/ai/opencode/infinite/BrowserPane.kt` — native overlay Compose + WebView, `LiveBrowserClient` (JSON-RPC stdio ชื่อ client `opencode-android-live-browser` versions 1.0), `serveBrowserLauncher()` (`vision/browser-launcher.socket`), `bindBrowserSlot` (รับ `OCBrowserSlot` origin = server page)
- `android/app/src/main/java/ai/opencode/infinite/ui/LiveBrowser.kt` — `VERSION`, `install()` คัดลอก asset, `configure()` ใส่ MCP env, `triggerFile()`, `npx()`, settings
- `android/app/src/main/java/ai/opencode/infinite/MainActivity.kt` — inject `browser-tab.js` ตอน `onPageFinished`, watcher `show.trigger` → `autoOpen()`, render `BrowserTab` overlay, `bindBrowserSlot`
- `android/app/src/main/assets/vision.py` — vision MCP (show_image/video/audio + screen/control) **ไม่มี browser tools แล้ว**
- แผงเป็น WebView แสดง JPEG จาก CDP ทุก ~1.5 วิ; browser headless รันแยกใน background (pid/port 9222 เปลี่ยนได้)

### Tests ที่ควรรัน / วิธีทดสอบ

- `node --check` กับ `live-browser-mcp.mjs` และ `browser-tab.js`
- `python3 -m py_compile android/app/src/main/assets/vision.py` (ลบ `__pycache__` ก่อน commit)
- `python3 -B android/tests/browser-sessions.py` (ผ่านในเครื่อง)
- `node --check` กับ `browser-*.js`; `browser-tab.html` และ `browser-touch.mjs` ต้องใช้ `google-chrome` (มีใน CI เท่านั้น; เครื่องนี้ไม่มี)
- MCP end-to-end ทดสอบกับ Chrome 9222 ในเครื่องได้ผ่าน JSON-RPC stdio (initialize → tools/list → open/read/fill/click/scroll/wait/frame); อย่าลืมคืนหน้าเป็น `https://example.com/`
- ดู log แอป: `/data/user/0/com.oc.inf/files/data/opencode/log/opencode.log`; diagnostics crash: `$P/diagnostics/last-crash.txt`

## Automation รายวัน

- Automation id: `aut_2a5b78df4001nRvSrpsFsDVpld`
- ชื่อ: `OpenCode Android: เช็ค upstream + build/release รายวัน 09:00`
- cron `0 9 * * *` tz `Asia/Bangkok`, active; เก็บใน app DB → ติดตั้งทับด้วยคีย์เดิมแล้วยังอยู่
- หน้าที่: เช็ค upstream, build/release ถ้ามี perubahan (run 2026-12-24 พบ upstream ไม่เปลี่ยน)
- **UI limitation**: server รองรับ `/automation` command แต่ bundled web UI รุ่นเก่าที่ build ไว้ไม่มีหน้า Automations/titlebar button; source UI ใหม่ใน repo มี `/automations` แต่ native `libopencode.so` ยังปัก `v2.64.0-android.17` ไม่ได้ rebuild — อย่าเพิ่งไปแก้ native pin ถ้าไม่จำเป็น

## Deep research: stealth browser ที่ใช้กับ OpenCode ได้ (สรุป 2026-12-24)

- **Official OpenCode**:
  - `browser` Code Mode namespace (`@opencode/plugin-browser`, desktop app): tabs/navigate/click/fill/screenshot/network ฯลฯ — ไม่ใช่ stealth และไม่มีใน native Android ที่ปักไว้
  - **OpenCode Browse** (`anomalyco/browse`): MCP + Chrome/Firefox extension ใช้ browser/profile จริง, human-like input, isolated world/ไม่เปิด CDP domain ที่หน้าเว็บจับได้; README บอก "hard to spot, not impossible" — ไม่ bypass CAPTCHA, binary desktop, Chromium ในแอปเรา `--disable-extensions`
- **Third-party ที่ "ใช้กับ OpenCode ได้" แต่ยังรันบน Android APK นี้ตรง ๆ ไม่ได้**:
  - `opencode-cloak-fetch` (npm plugin เปลี่ยน `webfetch` เป็น CloakBrowser) / `s-geissler/opencode-plugins` `cloakbrowser.ts` — ต้อง CloakBrowser binary (glibc arm64 ~200MB + free key), ไม่มี glibc-runner ในเครื่อง
  - CloakBrowser (`CloakHQ/CloakBrowser`): stealth Chromium 159 + C++ patches 108 จุด; arm64 build เป็น glibc
  - Camoufox MCP (`mcp-camoufox` 135 tools, `camoufox-mcp`, `camofox-mcp`, Storkseek cloud) — Firefox fork fingerprint ดีมาก แต่ headless อ่อนกว่า headed, ต้องมี Firefox (ไม่มีในเครื่อง)
  - `mcp-patchright` / Patchright — patched Playwright
  - `mcp-stealth-chrome` (`RobithYusuf`, 170 tools, nodriver + TLS), `stealth-chrome-devtools-mcp` (AGPL, Python 3.11+) — ต้องตั้ง Chrome/Chromium path/CDP, ยังไม่มีใครทดสอบ Android
  - `ultrastealth` (Python + rebrowser-playwright + Xvfb, headed Chrome), `obscura-plugin` (Rust headless, glibc), `browserless` cloud (paid/ToS)
- **ข้อสรุป**: ใช้ Live Browser stealth ที่อยู่ใน APK ต่อ; ถ้าจะอัปเกรดให้ลอกแนว Browse (persistent profile, human-like input, ซ่อน CDP domain) หรือทดลอง CloakBrowser glibc/PRoot sidecar; ใช้กับเว็บที่ได้รับอนุญาต/ตาม ToS เท่านั้น

## สิ่งที่ควรเช็คต่อ / งานค้าง

- รอผู้ใช้ยืนยันติดตั้ง **11.75** แล้วทดสอบ: AI เรียก browser → แผงลอยเด้ง, แตะ/พิมพ์ในแผงได้, AI อ่าน DOM ได้โดยไม่ส่งภาพ
- ถ้าแผงไม่เด้ง: ตรวจว่า `browser-tab.js` ถูก inject (ต้องมี `window.OCBrowserSlot`), `show.trigger` ถูกเขียน, `MainActivity` watcher ทำงาน, และดู log
- `chrome-devtools` MCP ยังใช้ไม่ได้ถ้าไม่มี `npx` (ปิดอัตโนมัติแล้ว); ถ้าต้องการต้องติดตั้ง/เพิ่ม npx ก่อน
- ข้อจำกัด stealth: screen 800x600 vs window 1024x720, CAPTCHA หนัก ๆ ยังไม่การันตี; polling ภาพ 1.5s อาจอัปเกรดเป็น CDP screencast ได้ในอนาคต
- MiniSkydive ยังไม่แตะ: repo `/storage/emulated/0/Documents/Codex/MiniSkydive`, HEAD `f108821`, release `v0.2.8-gemini-live` (id `494052210`, artifact `17629651991`) — อย่าไปแก้/ลบ
- Device: Chrome 9222 = Live Browser, Chrome 9333 = FatalEdge capture (pid 2044) — **ห้ามฆ่า 9333**; app UID `u0_a978`, prefix `/data/user/0/com.oc.inf/files`
