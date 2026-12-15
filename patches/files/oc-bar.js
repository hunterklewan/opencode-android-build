/* OC_BOTTOM_BAR — mirrors OpenCode Infinite's InfiniteBar exactly:
   New session · Change IP · Auto-rotate · Settings   (weights 1.0 / 1.0 / 1.2 / auto)
   Colours are Pal (bgBase #0a0a0a, layer1/2/3, accent #8aa9ff, danger #e36a6a). */
(function () {
  if (window.__ocBar) return;
  window.__ocBar = true;

  var BR = window.Android || null;
  function call(a) {
    try { return BR && BR.ocWarp ? String(BR.ocWarp(a) || "") : "no bridge"; }
    catch (e) { return "error: " + e.message; }
  }

  var css = `
  #ocb{position:fixed;left:8px;bottom:calc(88px + env(safe-area-inset-bottom,0px));z-index:2147483000;
    display:flex;flex-direction:column;gap:6px;align-items:flex-start;
    font-family:ui-sans-serif,system-ui,-apple-system,sans-serif}
  #ocb .row{display:none;flex-direction:column;gap:6px}
  #ocb.open .row{display:flex}
  #ocb button{height:32px;border:1px solid #2e2e2e;border-radius:6px;background:#1f1f1f;color:#ededed;
    font-size:12px;font-weight:500;display:flex;align-items:center;justify-content:center;gap:5px;
    padding:0 10px;white-space:nowrap;box-shadow:0 6px 16px rgba(0,0,0,.45);
    transition:background .15s,border-color .15s,color .15s,transform .1s}
  #ocb button:active{transform:scale(.97)}
  #ocb #ocb-fab{width:38px;height:38px;border-radius:999px;padding:0;font-size:16px;background:#161616;border-color:#3a3a3a}
  #ocb #ocb-auto.on{background:#1b2536;border-color:#8aa9ff;color:#8aa9ff}
  #ocb .dot{width:6px;height:6px;border-radius:50%;background:#57d68a;box-shadow:0 0 6px #57d68a}
  #ocb .dot.bad{background:#e36a6a;box-shadow:0 0 6px #e36a6a}
  #ocb-toast{position:fixed;left:8px;right:8px;bottom:calc(132px + env(safe-area-inset-bottom,0px));
    z-index:2147483001;background:#0f0f0f;color:#ededed;border:1px solid #2e2e2e;border-radius:10px;
    padding:10px 12px;font:12px/1.55 ui-monospace,monospace;white-space:pre-wrap;max-height:36vh;overflow:auto;
    box-shadow:0 10px 30px rgba(0,0,0,.6);opacity:0;pointer-events:none;transform:translateY(6px);
    transition:opacity .18s,transform .18s}
  #ocb-toast.show{opacity:1;transform:none;pointer-events:auto}
  `;
  var st = document.createElement("style");
  st.textContent = css;
  document.head.appendChild(st);

  var bar = document.createElement("div");
  bar.id = "ocb";
  bar.innerHTML = [
    '<div class="row">',
    '  <button id="ocb-new">New session</button>',
    '  <button id="ocb-auto">Auto-rotate</button>',
    '  <button id="ocb-set" title="Settings">Settings</button>',
    '</div>',
    '<button id="ocb-ip" title="Change IP"><span class="dot" id="ocb-dot"></span>\u26A1 Change IP</button>',
    '<button id="ocb-fab" title="WARP menu">\u26A1</button>'
  ].join("");
  var toast = document.createElement("div");
  toast.id = "ocb-toast";

  function say(m) {
    toast.textContent = m;
    toast.classList.add("show");
    clearTimeout(say._t);
    say._t = setTimeout(function () { toast.classList.remove("show"); }, 9000);
  }

  var auto = true, hopping = false, lastHop = 0;
  function status() {
    var s = call("status");
    var up = /^up:/i.test(s);
    var d = document.getElementById("ocb-dot");
    if (d) d.className = "dot" + (up ? "" : " bad");
    return s;
  }

  function hop(reason) {
    if (hopping) { say("Change IP: กำลังหมุนอยู่…"); return; }
    if (Date.now() - lastHop < 45000) { say("Change IP: รออีก " + Math.ceil((45000 - (Date.now() - lastHop)) / 1000) + "s"); return; }
    hopping = true; lastHop = Date.now();
    say("Change IP (" + reason + ") …");
    setTimeout(function () {
      var out = call("hop");
      hopping = false;
      say((out || "no output").trim() + "\n" + status());
    }, 60);
  }

  bar.addEventListener("click", function (ev) {
    var b = ev.target.closest && ev.target.closest("button");
    if (!b) return;
    if (b.id === "ocb-fab") {
      bar.classList.toggle("open");
      return;
    }
    if (b.id === "ocb-new") {
      // reuse the host UI's own new-session affordance if it exists
      var el = document.querySelector('[data-action="new-session"], [aria-label*="New session" i], button[title*="New" i]');
      if (el) { el.click(); say("New session: เปิดเซสชันใหม่แล้ว"); }
      else say("New session: กดปุ่ม + ในหน้าจอหลักของแอป");
    } else if (b.id === "ocb-ip") {
      hop("manual");
    } else if (b.id === "ocb-auto") {
      auto = !auto;
      b.classList.toggle("on", auto);
      say("Auto-rotate: " + (auto ? "ON — เจอ 429/1015 จะเปลี่ยน IP ให้เอง" : "OFF"));
    } else if (b.id === "ocb-set") {
      say("Settings\n" + status() + "\nauto-rotate: " + (auto ? "on" : "off") +
        "\n\nคำสั่งใน terminal: oc-warp status | hop | stop | ensure\nธีมクリスマス: ปุ่ม 🎄 มุมซ้ายล่าง");
    }
  });

  if (!window.__ocBarFetch) {
    window.__ocBarFetch = true;
    var of = window.fetch;
    window.fetch = function () {
      return of.apply(this, arguments).then(function (r) {
        try {
          if (auto && (r.status === 429 || r.status === 1015)) hop("HTTP " + r.status);
          else if (auto) {
            var ct = (r.headers && r.headers.get && r.headers.get("content-type")) || "";
            if (ct.indexOf("json") >= 0 || ct.indexOf("text") >= 0) {
              r.clone().text().then(function (t) {
                if (t && /(error code: 1015|status 429|rate limit|too many requests)/i.test(t)) hop("body limit");
              }).catch(function () {});
            }
          }
        } catch (e) {}
        return r;
      });
    };
  }

  function install() {
    if (!document.body) return setTimeout(install, 300);
    document.body.appendChild(bar);
    document.body.appendChild(toast);
    document.getElementById("ocb-auto").classList.toggle("on", auto);
    setTimeout(function () { say("oc-warp: " + (call("ensure") || "").trim() + "\n" + status()); }, 900);
    setInterval(status, 30000);
  }
  install();
})();
