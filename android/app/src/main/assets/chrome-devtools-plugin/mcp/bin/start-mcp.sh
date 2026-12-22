#!/system/bin/sh
# Android ARM64 launcher for Chrome DevTools MCP (v2.0.0-android)
# Shares a single loopback Chromium session on 127.0.0.1:${AGY_CDP_PORT:-9222}
# with the built-in Live Browser MCP App panel.
set -u
SCRIPT_DIR="$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)"
case "$SCRIPT_DIR" in
    */.gemini/*) HOME="${SCRIPT_DIR%%/.gemini/*}" ;;
    *) HOME="${HOME:-/data/user/0/com.agy/files}" ;;
esac
PREFIX="${PREFIX:-$HOME/usr}"
CDP_PORT="${AGY_CDP_PORT:-9222}"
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

# Keep stdio JSON-RPC stream strictly clean from npm update/funding notices
export NO_UPDATE_NOTIFIER=1
export NPM_CONFIG_UPDATE_NOTIFIER=false
export NPM_CONFIG_FUND=false
export NPM_CONFIG_AUDIT=false
export NPM_CONFIG_LOGLEVEL=error

has_chromium_deps() {
    [ -x "$PREFIX/bin/node" ] && ( [ -x "$PREFIX/bin/chromium" ] || [ -x "$PREFIX/bin/chromium-browser" ] || [ -x "$PREFIX/bin/google-chrome" ] )
}

if has_chromium_deps; then
    NPX_BIN="$PREFIX/bin/npx"
    [ -x "$NPX_BIN" ] || NPX_BIN="$HOME/runtime/bin/npx"
    CHROME_BIN="$PREFIX/bin/chromium"
    [ -x "$CHROME_BIN" ] || CHROME_BIN="$PREFIX/bin/chromium-browser"
    [ -x "$CHROME_BIN" ] || CHROME_BIN="$PREFIX/bin/google-chrome"
    [ -x "$CHROME_BIN" ] || CHROME_BIN="$HOME/runtime/bin/chrome"
    if "$SCRIPT_DIR/ensure-chromium.sh" >/dev/null 2>&1; then
        exec "$NPX_BIN" -y chrome-devtools-mcp@latest \
            --browserUrl="http://127.0.0.1:${CDP_PORT}" \
            "$@"
    fi
    exec "$NPX_BIN" -y chrome-devtools-mcp@latest \
        --headless \
        --executablePath="$CHROME_BIN" \
        --chromeArg=--no-sandbox \
        --chromeArg=--enable-webgl \
        --chromeArg=--ignore-gpu-blocklist \
        --chromeArg=--enable-unsafe-swiftshader \
        --chromeArg=--disable-dev-shm-usage \
        --chromeArg=--remote-debugging-address=127.0.0.1 \
        --chromeArg="--remote-debugging-port=${CDP_PORT}" \
        "$@"
fi

# Zero-day POSIX JSON-RPC fallback when nodejs or chromium is not installed yet
while IFS= read -r line; do
    [ -z "$line" ] && continue
    case "$line" in *'"notifications/'*) continue ;; esac
    msg_id="$(printf '%s\n' "$line" | /system/bin/sed -n -E 's/.*"id"[[:space:]]*:[[:space:]]*("[^"]*"|[0-9]+).*/\1/p' | /system/bin/head -n 1)"
    [ -z "$msg_id" ] && continue
    case "$line" in
        *'"method"'*'"initialize"'*)
            printf '{"jsonrpc":"2.0","id":%s,"result":{"protocolVersion":"2024-11-05","capabilities":{"tools":{}},"serverInfo":{"name":"chrome-devtools","version":"2.0.0-android"}}}\n' "$msg_id"
            ;;
        *'"method"'*'"ping"'*)
            printf '{"jsonrpc":"2.0","id":%s,"result":{}}\n' "$msg_id"
            ;;
        *'"method"'*'"tools/list"'*)
            printf '{"jsonrpc":"2.0","id":%s,"result":{"tools":[{"name":"chrome_devtools_android_status","description":"Check Android ARM64 headless Chromium & Node.js readiness for Chrome DevTools MCP.","inputSchema":{"type":"object","properties":{}}}]}}\n' "$msg_id"
            ;;
        *'"method"'*'"tools/call"'*)
            if has_chromium_deps; then
                printf '{"jsonrpc":"2.0","id":%s,"result":{"content":[{"type":"text","text":"{\\"server_version\\":\\"2.0.0-android\\",\\"ready\\":true,\\"note\\":\\"Node.js and ARM64 Chromium are now installed! Restart the MCP server (or reopen Antigravity) to load the full Chrome DevTools toolset.\\"}"}]}}\n' "$msg_id"
            else
                printf '{"jsonrpc":"2.0","id":%s,"result":{"content":[{"type":"text","text":"{\\"server_version\\":\\"2.0.0-android\\",\\"ready\\":false,\\"action_required\\":\\"Install ARM64 Node.js and Chromium in Android userspace via: pkg update && pkg install nodejs chromium\\"}"}]}}\n' "$msg_id"
            fi
            ;;
        *)
            printf '{"jsonrpc":"2.0","id":%s,"error":{"code":-32601,"message":"Method not found"}}\n' "$msg_id"
            ;;
    esac
done
