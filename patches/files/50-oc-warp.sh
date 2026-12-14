# oc-warp: WARP egress pool baked into the app (limit reset inside the app)
if [ -x "$PREFIX/bin/oc-warp" ]; then
  case "$-" in *i*) "$PREFIX/bin/oc-warp" ensure >/dev/null 2>&1 ;; esac
  [ -f "$HOME/.oc-warp/proxy.env" ] && . "$HOME/.oc-warp/proxy.env"
fi
