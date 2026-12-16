# Install on a phone

## Requirements

- Android 8.0 or newer, arm64 (Pixel 7a used for the shipped build)
- About 400 MB of free space: the APK plus the extracted native payloads
- Optional: free space under the app's home for the Blender 4.5 payload
  (`blender-install`), see [`BLENDER.md`](BLENDER.md)

## USB

```powershell
adb install -r dist\OpenCode-Infinite-2.64.0-android.16-arm64.apk
```

`-r` replaces the installed app and keeps its data. Every release uses the same debug signing key, so
the install never asks to uninstall first.

## Wireless debugging

Pair once from Developer options, then either `adb install` directly or use the chunked pusher, which
survives a flaky transport:

```powershell
.\scripts\push-install.ps1
```

It picks the connected device (mDNS serial first), splits the APK into 8 MB parts, pushes each part,
verifies the size on the device, assembles the file, checks the total, and runs `pm install -r`. It
does not launch the app.

## First launch

The service starts the local server on `127.0.0.1` with a generated password, then the WebView opens
the app. First start takes a few seconds while the engine boots.

- **Change IP** registers a fresh WARP device and switches the exit address.
- **Auto-rotate** keeps doing that whenever a free limit is answered.
- **Options → Settings → Device files** grants All-files access and restarts the engine on
  `/storage/emulated/0/OpenCode/workspace`.
- **Options → Auto JB prompt** edits the prompt injected as `AGENTS.md`.

## Troubleshooting

- **"Connect to a server" after a reload** — the auth token only lives in memory; this build
  re-applies it on every reload it triggers. If the screen appears, tap Android back or use
  **Options → Reload UI**.
- **Status stays "Checking"** — the bar only shows Connected after `checkIp` answers. Wait for the
  minute tick or open **Options → Status → Re-check**.
- **A download did nothing** — check `Downloads/OpenCode/`; the WebView cannot save blobs by itself.
  Files over 200 MB are refused instead of being buffered into memory. Downloads over 2 MB show a
  progress notification when notifications are enabled.
- **Something went wrong** — **Options → Status → Copy diagnostics** copies the app version, device,
  server state, recent redacted logs and the last crash to the clipboard. Credentials and tokens are
  removed before anything is written there.
