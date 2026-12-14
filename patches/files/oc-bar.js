/* OC_BOTTOM_BAR — native-feel bottom navigation for the WARP egress pool.
   Adds the OpenCode-Infinite style bottom menu: Hop / Status / Auto / Hide,
   auto-ensures the tunnel on boot and auto-hops when the engine hits a limit. */
(function () {
  if (window.__ocBar) return;
  window.__ocBar = true;

  var BR = window.Android || null;
  function call(a) {
    try { return BR && BR.ocWarp ? String(BR.ocWarp(a) || "") : "no bridge"; }
    catch (e) { return "error: " + e.message; }
  }

  /* ---------------------------------------------------------------- styles */
  var css = `
  #ocb{position:fixed;left:0;right:0;bottom:0;z-index:2147483000;display:flex;gap:2px;
    padding:6px 8px calc(6px + env(safe-area-inset-bottom,0px));
    background:linear-gradient(180deg,rgba(16,18,24,.86),rgba(10,12,16,.97));
    backdrop-filter:blur(16px) saturate(1.4);-webkit-backdrop-filter:blur(16px) saturate(1.4);
    border-top:1px solid rgba(255,255,255,.08);
    box-shadow:0 -10px 30px rgba(0,0,0,.45);font-family:ui-sans-serif,system-ui,-apple-system,sans-serif}
  #ocb button{flex:1;display:flex;flex-direction:column;align-items:center;gap:2px;
    border:0;background:transparent;color:#8b93a7;font-size:10px;letter-spacing:.02em;
    padding:6px 2px 4px;border-radius:12px;transition:color .18s,background .18s,transform .12s}
  #ocb button b{font-size:17px;font-weight:500;line-height:1}
  #ocb button.on{color:#eaf2ff;background:rgba(120,170,255,.12)}
  #ocb button.on b{color:#7fb1ff;text-shadow:0 0 12px rgba(127,177,255,.55)}
  #ocb button:active{transform:scale(.94)}
  #ocb .dot{position:absolute;width:6px;height:6px;border-radius:50%;background:#3ddc84;
    margin:-16px 0 0 18px;box-shadow:0 0 8px #3ddc84}
  #ocb .dot.bad{background:#ff5c5c;box-shadow:0 0 8px #ff5c5c}
  #ocb-toast{position:fixed;left:12px;right:12px;bottom:calc(70px + env(safe-area-inset-bottom,0px));
    z-index:2147483001;background:rgba(12,15,20,.96);color:#dfe7f3;border:1px solid rgba(255,255,255,.10);
    border-radius:14px;padding:10px 12px;font:12px/1.5 ui-monospace,monospace;white-space:pre-wrap;
    max-height:38vh;overflow:auto;box-shadow:0 12px 40px rgba(0,0,0,.6);opacity:0;pointer-events:none;
    transform:translateY(8px);transition:opacity .2s,transform .2s}
  #ocb-toast.show{opacity:1;transform:translateY(0);pointer-events:auto}
  body{padding-bottom:64px !important}
  `;
  var st = document.createElement("style");
  st.textContent = css;
  document.head.appendChild(st);

  /* ------------------------------------------------------------------ bar */
  var bar = document.createElement("div");
  bar.id = "ocb";
  bar.innerHTML = [
    '<button id="ocb-hop"><b>\u26A1</b>Hop</button>',
    '<button id="ocb-stat"><b>\u25C9</b><span class="dot" id="ocb-dot"></span>Status</button>',
    '<button id="ocb-auto"><b>\u21BB</b>Auto</button>',
    '<button id="ocb-hide"><b>\u2715</b>Hide</button>'
  ].join("");
  var toast = document.createElement("div");
  toast.id = "ocb-toast";

  function say(msg) {
    toast.textContent = msg;
    toast.classList.add("show");
    clearTimeout(say._t);
    say._t = setTimeout(function () { toast.classList.remove("show"); }, 9000);
  }

  var auto = true, hopping = false, lastHop = 0;
  function refreshDot() {
    var s = call("status");
    var dot = document.getElementById("ocb-dot");
    var up = /^up:/i.test(s);
    dot.className = "dot" + (up ? "" : " bad");
    document.getElementById("ocb-stat").classList.toggle("on", up);
    return s;
  }

  function hop(reason) {
    if (hopping) return;
    if (Date.now() - lastHop < 45000) { say("hop: cooldown (" + Math.round((45000 - (Date.now() - lastHop)) / 1000) + "s)"); return; }
    hopping = true; lastHop = Date.now();
    say("hop: " + (reason || "manual") + " \u2026 หมุน egress ใหม่");
    setTimeout(function () {
      var out = call("hop");
      hopping = false;
      say((out || "hop: no output").trim() + "\n" + refreshDot());
    }, 60);
  }

  bar.addEventListener("click", function (ev) {
    var id = (ev.target.closest && ev.target.closest("button") || {}).id;
    if (id === "ocb-hop") {
      document.getElementById("ocb-hop").classList.add("on");
      hop("manual");
      setTimeout(function () { document.getElementById("ocb-hop").classList.remove("on"); }, 1200);
    } else if (id === "ocb-stat") {
      say(refreshDot() + "\n(tap Hop เพื่อรีเซ็ตลิมิต)");
    } else if (id === "ocb-auto") {
      auto = !auto;
      document.getElementById("ocb-auto").classList.toggle("on", auto);
      say("auto-hop: " + (auto ? "เปิด (เจอ 429/1015 จะหมุนให้เอง)" : "ปิด"));
    } else if (id === "ocb-hide") {
      bar.style.display = "none";
      setTimeout(function () { bar.style.display = "flex"; }, 6000);
      say("แถบซ่อน 6 วิ");
    }
  });

  /* -------------------------------------------------- limit sniffing (auto) */
  if (!window.__ocBarFetch) {
    window.__ocBarFetch = true;
    var of = window.fetch;
    window.fetch = function () {
      return of.apply(this, arguments).then(function (r) {
        try {
          if (auto && (r.status === 429 || r.status === 1015)) hop("HTTP " + r.status);
          else if (auto) {
            var cl = r.headers && r.headers.get && r.headers.get("content-type") || "";
            if (cl.indexOf("json") >= 0 || cl.indexOf("text") >= 0) {
              r.clone().text().then(function (t) {
                if (t && /(error code: 1015|status 429|rate limit|too many requests)/i.test(t) &&
                    !/rate_limit_ok/i.test(t)) hop("body limit");
              }).catch(function () {});
            }
          }
        } catch (e) {}
        return r;
      });
    };
  }

  /* ------------------------------------------------------------- installer */
  function install() {
    if (!document.body) return setTimeout(install, 300);
    document.body.appendChild(bar);
    document.body.appendChild(toast);
    document.getElementById("ocb-auto").classList.toggle("on", auto);
    setTimeout(function () {
      var out = call("ensure");
      say("oc-warp: " + (out || "").trim() + "\n" + refreshDot());
    }, 800);
    setInterval(refreshDot, 30000);
  }
  install();
})();
