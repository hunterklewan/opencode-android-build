#!/system/bin/sh
# ensure-chromium.sh - Starts (or reuses) a single shared loopback ARM64 Chromium
# instance on 127.0.0.1:${AGY_CDP_PORT:-9222} so chrome-devtools MCP and the
# Live Browser MCP App share the exact same tabs, cookies, and login sessions.
set -u

SCRIPT_DIR="$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)"
case "$SCRIPT_DIR" in
    */.gemini/*) HOME="${SCRIPT_DIR%%/.gemini/*}" ;;
    *) HOME="${HOME:-/data/user/0/com.agy/files}" ;;
esac
PREFIX="${PREFIX:-$HOME/usr}"
CDP_PORT="${AGY_CDP_PORT:-9222}"
CDP_URL="http://127.0.0.1:${CDP_PORT}/json/version"
DATA_DIR="$HOME/.gemini/antigravity-app/plugin_data/chrome-devtools-plugin"
PROFILE_DIR="$DATA_DIR/profile"
LOG_FILE="$DATA_DIR/chromium.log"

export HOME PREFIX
export TMPDIR="${TMPDIR:-$PREFIX/tmp}"
mkdir -p "$TMPDIR" "$PROFILE_DIR" 2>/dev/null || true
chmod 0700 "$DATA_DIR" "$PROFILE_DIR" 2>/dev/null || true

export LD_LIBRARY_PATH="$PREFIX/lib${LD_LIBRARY_PATH:+:$LD_LIBRARY_PATH}"
PRELOAD_LIST=""
[ -f "$PREFIX/lib/libagy-go-dns.so" ] && PRELOAD_LIST="$PREFIX/lib/libagy-go-dns.so"
[ -f "$PREFIX/lib/libtermux-exec.so" ] && PRELOAD_LIST="${PRELOAD_LIST:+$PRELOAD_LIST:}$PREFIX/lib/libtermux-exec.so"
[ -n "$PRELOAD_LIST" ] && export LD_PRELOAD="$PRELOAD_LIST"
[ -f "$PREFIX/etc/tls/cert.pem" ] && export SSL_CERT_FILE="$PREFIX/etc/tls/cert.pem" && export CURL_CA_BUNDLE="$PREFIX/etc/tls/cert.pem"
[ -f "$PREFIX/etc/tls/openssl.cnf" ] && export OPENSSL_CONF="$PREFIX/etc/tls/openssl.cnf"
export PATH="$PREFIX/bin:$HOME/runtime/bin:$HOME/.gemini/antigravity-app/bin:$HOME/.local/bin:/system/bin"

cdp_ready() {
    if [ -x "$PREFIX/bin/node" ]; then
        "$PREFIX/bin/node" -e "const h=require('http');const r=h.get('${CDP_URL}',{timeout:600},res=>{res.resume();process.exit(res.statusCode===200?0:1)});r.on('error',()=>process.exit(1));r.on('timeout',()=>{r.destroy();process.exit(1)});" >/dev/null 2>&1
        return $?
    elif [ -x "$PREFIX/bin/curl" ]; then
        "$PREFIX/bin/curl" -fsS --max-time 1 "$CDP_URL" >/dev/null 2>&1
        return $?
    fi
    return 1
}

if cdp_ready; then
    exit 0
fi

CHROME_BIN=""
for cand in "$HOME/runtime/bin/chrome" "$PREFIX/bin/chromium" "$PREFIX/bin/chromium-browser" "$PREFIX/bin/google-chrome"; do
    if [ -x "$cand" ]; then
        CHROME_BIN="$cand"
        break
    fi
done

# Ensure actual Chromium binary exists (runtime/bin/chrome wraps $PREFIX/bin/chromium)
REAL_CHROME=""
for cand in "$PREFIX/bin/chromium" "$PREFIX/bin/chromium-browser" "$PREFIX/bin/google-chrome"; do
    if [ -x "$cand" ]; then
        REAL_CHROME="$cand"
        break
    fi
done
if [ -z "$REAL_CHROME" ]; then
    exit 127
fi
[ -z "$CHROME_BIN" ] && CHROME_BIN="$REAL_CHROME"

# Stealth: present a regular Chrome UA matching the real browser major version
# (drops the HeadlessChrome token) and a Thai locale consistent with TZ=Asia/Bangkok.
CHROME_MAJOR="$("$REAL_CHROME" --version 2>/dev/null | sed -n 's/[^0-9]*\([0-9][0-9]*\)\..*/\1/p' | head -n 1)"
[ -n "$CHROME_MAJOR" ] || CHROME_MAJOR=159
STEALTH_UA="Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/${CHROME_MAJOR}.0.0.0 Safari/537.36"
export TZ="${TZ:-Asia/Bangkok}"

launch_mode() {
    mode_flag="$1"
    "$CHROME_BIN" \
        "$mode_flag" \
        --no-sandbox \
        --enable-webgl \
        --ignore-gpu-blocklist \
        --enable-unsafe-swiftshader \
        --disable-dev-shm-usage \
        --no-first-run \
        --no-default-browser-check \
        --disable-background-networking \
        --disable-extensions \
        --disable-blink-features=AutomationControlled \
        --user-agent="$STEALTH_UA" \
        --lang=th-TH \
        --accept-lang=th-TH,th,en-US,en \
        --disable-background-timer-throttling \
        --disable-backgrounding-occluded-windows \
        --disable-renderer-backgrounding \
        --remote-debugging-address=127.0.0.1 \
        --remote-debugging-port="$CDP_PORT" \
        --remote-allow-origins="http://127.0.0.1:${CDP_PORT},http://localhost:${CDP_PORT}" \
        --user-data-dir="$PROFILE_DIR" \
        --window-size=1024,720 \
        about:blank </dev/null >>"$LOG_FILE" 2>&1 &
    CHROME_PID=$!
}

launch_mode "--headless=new"

i=0
while [ "$i" -lt 25 ]; do
    if cdp_ready; then
        exit 0
    fi
    if ! kill -0 "$CHROME_PID" 2>/dev/null; then
        # Older Chromium builds may not recognize --headless=new; retry with --headless
        launch_mode "--headless"
        break
    fi
    sleep 0.25 2>/dev/null || sleep 1
    i=$((i + 1))
done

j=0
while [ "$j" -lt 25 ]; do
    if cdp_ready; then
        exit 0
    fi
    sleep 0.25 2>/dev/null || sleep 1
    j=$((j + 1))
done

exit 1
