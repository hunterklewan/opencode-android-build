#!/system/bin/sh
# start-live-browser.sh - Launches the Live Browser MCP App server for
# chrome-devtools-plugin (v2.0.0-android). Falls back cleanly to a POSIX
# JSON-RPC stub with guided setup UI when Node.js is not installed yet.
set -u
SCRIPT_DIR="$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)"
case "$SCRIPT_DIR" in
    */.gemini/*) HOME="${SCRIPT_DIR%%/.gemini/*}" ;;
    *) HOME="${HOME:-/data/user/0/com.agy/files}" ;;
esac
PREFIX="${PREFIX:-$HOME/usr}"
export HOME PREFIX
export TMPDIR="${TMPDIR:-$PREFIX/tmp}"
mkdir -p "$TMPDIR" 2>/dev/null || true
export LD_LIBRARY_PATH="$PREFIX/lib${LD_LIBRARY_PATH:+:$LD_LIBRARY_PATH}"
PRELOAD_LIST=""
[ -f "$PREFIX/lib/libagy-go-dns.so" ] && PRELOAD_LIST="$PREFIX/lib/libagy-go-dns.so"
[ -f "$PREFIX/lib/libtermux-exec.so" ] && PRELOAD_LIST="${PRELOAD_LIST:+$PRELOAD_LIST:}$PREFIX/lib/libtermux-exec.so"
[ -n "$PRELOAD_LIST" ] && export LD_PRELOAD="$PRELOAD_LIST"
[ -f "$PREFIX/etc/tls/cert.pem" ] && export SSL_CERT_FILE="$PREFIX/etc/tls/cert.pem" && export CURL_CA_BUNDLE="$PREFIX/etc/tls/cert.pem"
[ -f "$PREFIX/etc/tls/openssl.cnf" ] && export OPENSSL_CONF="$PREFIX/etc/tls/openssl.cnf"
export PATH="$PREFIX/bin:$HOME/runtime/bin:$HOME/.gemini/antigravity-app/bin:$HOME/.local/bin:/system/bin"

if [ -x "$PREFIX/bin/node" ]; then
    exec "$PREFIX/bin/node" "$SCRIPT_DIR/live-browser-mcp.mjs" "$@"
fi

SETUP_HTML='<!doctype html><html><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><style>body{margin:0;padding:24px;font-family:var(--font-sans,system-ui,sans-serif);background:var(--color-background-primary,#0f1117);color:var(--color-text-primary,#f1f5f9);display:flex;align-items:center;justify-content:center;min-height:100vh;box-sizing:border-box}.card{max-width:440px;width:100%;padding:20px;border-radius:14px;border:1px solid var(--color-border-primary,rgba(255,255,255,.12));background:var(--color-background-secondary,rgba(255,255,255,.04))}h2{margin:0 0 8px;font-size:17px}p{margin:0 0 12px;font-size:13px;line-height:1.5;opacity:.82}pre{margin:0;padding:12px;border-radius:10px;background:rgba(0,0,0,.35);font-size:12px;overflow-x:auto;user-select:all}</style></head><body><div class="card"><h2>Live Browser — Setup Required</h2><p>Install ARM64 Node.js and Chromium once in the Antigravity terminal to enable real-time interactive browsing, LAN/router access, and shared Chrome DevTools CDP sessions:</p><pre>pkg update &amp;&amp; pkg install nodejs chromium</pre><p style="margin-top:12px;margin-bottom:0;opacity:.7">After installing, restart the Chrome DevTools plugin or reopen Antigravity.</p></div><script>window.parent.postMessage({jsonrpc:"2.0",id:1,method:"ui/initialize",params:{appInfo:{name:"Live Browser",version:"2.0.0"},appCapabilities:{},protocolVersion:"2026-01-26"}},"*");window.addEventListener("message",function(e){var m=e.data;if(!m||m.jsonrpc!=="2.0")return;if(m.id===1&&m.result){window.parent.postMessage({jsonrpc:"2.0",method:"ui/notifications/initialized",params:{}},"*");}else if(m.method==="ping"&&m.id!==undefined){window.parent.postMessage({jsonrpc:"2.0",id:m.id,result:{}},"*");}});</script></body></html>'
SETUP_HTML_ESC="$(printf '%s' "$SETUP_HTML" | /system/bin/sed 's/\\/\\\\/g; s/"/\\"/g')"

while IFS= read -r line; do
    [ -z "$line" ] && continue
    case "$line" in *'"notifications/'*) continue ;; esac
    msg_id="$(printf '%s\n' "$line" | /system/bin/sed -n -E 's/.*"id"[[:space:]]*:[[:space:]]*("[^"]*"|[0-9]+).*/\1/p' | /system/bin/head -n 1)"
    [ -z "$msg_id" ] && continue
    case "$line" in
        *'"method"'*'"initialize"'*)
            printf '{"jsonrpc":"2.0","id":%s,"result":{"protocolVersion":"2024-11-05","capabilities":{"tools":{},"resources":{}},"serverInfo":{"name":"live-browser","version":"2.0.0-android"}}}\n' "$msg_id"
            ;;
        *'"method"'*'"ping"'*)
            printf '{"jsonrpc":"2.0","id":%s,"result":{}}\n' "$msg_id"
            ;;
        *'"method"'*'"resources/list"'*)
            printf '{"jsonrpc":"2.0","id":%s,"result":{"resources":[{"uri":"ui://live-browser/app.html","name":"Live Browser","mimeType":"text/html;profile=mcp-app","_meta":{"ui":{"prefersBorder":false}}}]}}\n' "$msg_id"
            ;;
        *'"method"'*'"resources/read"'*)
            printf '{"jsonrpc":"2.0","id":%s,"result":{"contents":[{"uri":"ui://live-browser/app.html","mimeType":"text/html;profile=mcp-app","text":"%s","_meta":{"ui":{"prefersBorder":false}}}]}}\n' "$msg_id" "$SETUP_HTML_ESC"
            ;;
        *'"method"'*'"tools/list"'*)
            printf '{"jsonrpc":"2.0","id":%s,"result":{"tools":[{"name":"open_live_browser","title":"Live Browser","description":"Open the interactive Live Browser panel backed by local ARM64 Chromium + CDP.","inputSchema":{"type":"object","properties":{"url":{"type":"string"}}},"_meta":{"ui":{"resourceUri":"ui://live-browser/app.html"},"com.google.antigravity/ui":{"entrypoints":[{"type":"aux_pane","title":"Live Browser"},{"type":"global","title":"Live Browser"}]}}}]}}\n' "$msg_id"
            ;;
        *'"method"'*'"tools/call"'*)
            printf '{"jsonrpc":"2.0","id":%s,"result":{"content":[{"type":"text","text":"Live Browser requires Node.js and ARM64 Chromium. Run: pkg update && pkg install nodejs chromium"}],"structuredContent":{"ready":false,"installCmd":"pkg update && pkg install nodejs chromium"}}}\n' "$msg_id"
            ;;
        *)
            printf '{"jsonrpc":"2.0","id":%s,"error":{"code":-32601,"message":"Method not found"}}\n' "$msg_id"
            ;;
    esac
done
