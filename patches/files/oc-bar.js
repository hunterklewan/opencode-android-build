/* OC_BAR_V2 — OpenCode Infinite style bar: docked 4 tabs + slide-up sheet of chips.
   Layout/weights/labels mirror InfiniteBar + InfiniteSheet (New session · Change IP ·
   Auto-rotate · More). Palette = Pal (bg #0a0a0a, layer #161616/#1f1f1f, border #2e2e2e,
   text #ededed, muted #a3a3a3, accent #8aa9ff, success #57d68a, danger #e36a6a).
   Hidden while a text field is focused so the composer/send button stays visible. */
(function () {
  if (window.__ocBar) return;
  window.__ocBar = true;

  var BR = window.Android || null;
  function call(a) {
    try { return BR && BR.ocWarp ? String(BR.ocWarp(a) || "") : "no bridge"; }
    catch (e) { return "error: " + e.message; }
  }

  var css = `
  :root{--oc-bg:#0a0a0a;--oc-l1:#161616;--oc-l2:#1f1f1f;--oc-l3:#2c2c2c;--oc-bd:#2e2e2e;
    --oc-tx:#ededed;--oc-mu:#a3a3a3;--oc-fa:#7c7c7c;--oc-ac:#8aa9ff;--oc-ok:#57d68a;--oc-dg:#e36a6a}
  #ocb{position:fixed;left:0;right:0;bottom:0;z-index:2147483000;display:flex;gap:4px;
    padding:6px 8px calc(6px + env(safe-area-inset-bottom,0px));background:var(--oc-l1);
    border-top:1px solid var(--oc-bd);box-shadow:0 -6px 18px rgba(0,0,0,.5);
    font-family:ui-sans-serif,system-ui,-apple-system,sans-serif;transition:transform .2s}
  #ocb.hidden{transform:translateY(110%)}
  #ocb button{flex:1;height:40px;border:1px solid transparent;border-radius:8px;background:transparent;
    color:var(--oc-mu);font-size:10px;font-weight:500;display:flex;flex-direction:column;
    align-items:center;justify-content:center;gap:3px;transition:color .15s,background .15s,transform .1s}
  #ocb button b{font-size:16px;line-height:1;font-weight:400}
  #ocb button:active{transform:scale(.96)}
  #ocb button.on{color:var(--oc-ac);background:rgba(138,169,255,.10)}
  #ocb .dot{width:5px;height:5px;border-radius:50%;background:var(--oc-ok);position:absolute;margin:-14px 0 0 16px}
  #ocb .dot.bad{background:var(--oc-dg)}
  #ocb-sheet{position:fixed;left:0;right:0;bottom:0;z-index:2147483002;background:var(--oc-l1);
    border-top:1px solid var(--oc-bd);border-radius:16px 16px 0 0;padding:10px 12px calc(14px + env(safe-area-inset-bottom,0px));
    transform:translateY(102%);transition:transform .26s cubic-bezier(.22,.8,.24,1);max-height:74vh;overflow:auto;
    box-shadow:0 -14px 40px rgba(0,0,0,.65);font-family:ui-sans-serif,system-ui,-apple-system,sans-serif}
  #ocb-sheet.open{transform:none}
  #ocb-sheet .grab{width:38px;height:4px;border-radius:2px;background:#3a3a3a;margin:2px auto 10px}
  #ocb-sheet h4{margin:12px 0 6px;font-size:11px;font-weight:600;letter-spacing:.06em;
    text-transform:uppercase;color:var(--oc-fa)}
  #ocb-sheet .status{display:flex;align-items:center;gap:8px;background:var(--oc-l2);border:1px solid var(--oc-bd);
    border-radius:10px;padding:9px 11px;font:12px/1.45 ui-monospace,monospace;color:var(--oc-tx);
    white-space:pre-wrap;word-break:break-all}
  #ocb-sheet .chips{display:flex;flex-wrap:wrap;gap:6px}
  #ocb-sheet .chip{height:30px;padding:0 11px;border-radius:15px;border:1px solid var(--oc-bd);
    background:var(--oc-l2);color:var(--oc-tx);font-size:12px;display:flex;align-items:center;gap:5px}
  #ocb-sheet .chip.act{border-color:var(--oc-ac);color:var(--oc-ac);background:rgba(138,169,255,.12)}
  #ocb-sheet .chip.warn{border-color:rgba(227,106,106,.55);color:var(--oc-dg)}
  #ocb-sheet .note{margin-top:8px;font-size:11px;color:var(--oc-fa);line-height:1.6}
  #ocb-toast{position:fixed;left:10px;right:10px;bottom:calc(64px + env(safe-area-inset-bottom,0px));
    z-index:2147483003;background:#0f0f0f;color:var(--oc-tx);border:1px solid var(--oc-bd);border-radius:10px;
    padding:10px 12px;font:12px/1.55 ui-monospace,monospace;white-space:pre-wrap;max-height:34vh;overflow:auto;
    opacity:0;pointer-events:none;transform:translateY(6px);transition:opacity .18s,transform .18s}
  #ocb-toast.show{opacity:1;transform:none;pointer-events:auto}
  #ocb-modal{position:fixed;inset:0;z-index:2147483004;background:rgba(0,0,0,.6);display:none;
    align-items:center;justify-content:center;padding:20px;font-family:ui-sans-serif,system-ui,sans-serif}
  #ocb-modal.show{display:flex}
  #ocb-modal .card{background:var(--oc-l1);border:1px solid var(--oc-bd);border-radius:14px;padding:16px;
    max-width:340px;color:var(--oc-tx);font-size:13px;line-height:1.7}
  #ocb-modal .card b{color:var(--oc-ac)}
  #ocb-modal .btns{display:flex;gap:8px;margin-top:14px}
  #ocb-modal .btns button{flex:1;height:36px;border-radius:8px;border:1px solid var(--oc-bd);
    background:var(--oc-l2);color:var(--oc-tx);font-size:12px}
  #ocb-modal .btns button.pri{background:rgba(138,169,255,.16);border-color:var(--oc-ac);color:var(--oc-ac)}
  `;
  var st = document.createElement("style"); st.textContent = css; document.head.appendChild(st);

  var bar = document.createElement("div");
  bar.id = "ocb";
  bar.innerHTML = [
    '<button id="ocb-new"><b>\uFF0B</b>New session</button>',
    '<button id="ocb-ip"><span class="dot" id="ocb-dot"></span><b>\u21BB</b>Change IP</button>',
    '<button id="ocb-auto"><b>\u221E</b>Auto-rotate</button>',
    '<button id="ocb-more"><b>\u22EF</b>More</button>'
  ].join("");

  var sheet = document.createElement("div");
  sheet.id = "ocb-sheet";
  sheet.innerHTML = [
    '<div class="grab"></div>',
    '<div class="status" id="ocb-st">checking…</div>',
    '<h4>Connection</h4>',
    '<div class="chips">',
    '  <button class="chip" data-mode="direct">Direct</button>',
    '  <button class="chip act" data-mode="warp">WARP</button>',
    '  <button class="chip" data-mode="doh">WARP + DoH</button>',
    '  <button class="chip" data-mode="dot">WARP + DoT</button>',
    '  <button class="chip" data-mode="tunnel">Tunnel only</button>',
    '</div>',
    '<h4>Rotation</h4>',
    '<div class="chips">',
    '  <button class="chip" id="ocb-fast">Fast rotation</button>',
    '  <button class="chip" id="ocb-forever">Rotate forever</button>',
    '  <button class="chip" id="ocb-hop2">Change IP now</button>',
    '</div>',
    '<h4>Actions</h4>',
    '<div class="chips">',
    '  <button class="chip" id="ocb-fix">Fix connection</button>',
    '  <button class="chip" id="ocb-prov">Providers</button>',
    '  <button class="chip" id="ocb-diag">Diagnostics</button>',
    '  <button class="chip" id="ocb-jb">Auto JB</button>',
    '</div>',
    '<h4>System</h4>',
    '<div class="chips">',
    '  <button class="chip" id="ocb-shz">Shizuku</button>',
    '  <button class="chip" id="ocb-store">Storage</button>',
    '  <button class="chip warn" id="ocb-stop">Stop tunnel</button>',
    '</div>',
    '<div class="note">ธีมクリスマス: ปุ่ม 🎄 มุมซ้ายล่าง · terminal: <b>oc-warp status | hop | stop</b></div>'
  ].join("");

  var toast = document.createElement("div"); toast.id = "ocb-toast";
  var modal = document.createElement("div"); modal.id = "ocb-modal";

  function say(m) {
    toast.textContent = m; toast.classList.add("show");
    clearTimeout(say._t); say._t = setTimeout(function () { toast.classList.remove("show"); }, 9000);
  }
  var auto = true, hopping = false, lastHop = 0, forever = false;

  function status() {
    var s = call("status");
    var up = /^up:/i.test(s);
    var d = document.getElementById("ocb-dot");
    if (d) d.className = "dot" + (up ? "" : " bad");
    var el = document.getElementById("ocb-st");
    if (el) el.textContent = (up ? "WARP active\n" : "Direct / tunnel down\n") + s.replace(/^up:\s*/i, "");
    return s;
  }
  function hop(reason) {
    if (hopping) return say("Change IP: กำลังหมุนอยู่…");
    if (Date.now() - lastHop < 45000) return say("Change IP: รออีก " + Math.ceil((45000 - (Date.now() - lastHop)) / 1000) + "s");
    hopping = true; lastHop = Date.now();
    say("Change IP (" + reason + ") …");
    setTimeout(function () {
      var out = call("hop"); hopping = false;
      say((out || "no output").trim() + "\n" + status());
    }, 60);
  }

  document.addEventListener("click", function (ev) {
    var el = ev.target.closest && ev.target.closest("button, .chip");
    if (!el) return;
    var id = el.id, mode = el.getAttribute && el.getAttribute("data-mode");
    if (id === "ocb-new") {
      var b = document.querySelector('[aria-label*="New" i], [title*="New session" i], [data-action="new-session"]');
      if (b) b.click(); else say("New session: กดปุ่ม + ของแอป");
    } else if (id === "ocb-ip" || id === "ocb-hop2") {
      hop("manual");
    } else if (id === "ocb-auto") {
      auto = !auto; el.classList.toggle("on", auto);
      say("Auto-rotate: " + (auto ? "ON — เปลี่ยน IP อัตโนมัติเมื่อเจอ 429/1015" : "OFF"));
    } else if (id === "ocb-more") {
      sheet.classList.toggle("open"); status();
    } else if (mode) {
      Array.prototype.forEach.call(sheet.querySelectorAll("[data-mode]"), function (c) { c.classList.remove("act"); });
      el.classList.add("act");
      say("Connection mode: " + el.textContent + "\n(ใช้ WARP pool ในตัว: oc-warp ensure/hop)");
      if (mode === "direct") call("stop"); else call("ensure");
    } else if (id === "ocb-fast") {
      forever = false; say("Fast rotation: ON\nChange IP จะหมุนทันทีเมื่อเจอลิมิต");
    } else if (id === "ocb-forever") {
      forever = !forever; el.classList.toggle("act", forever);
      say("Rotate forever: " + (forever ? "ON — หมุนทุก 60 วิ" : "OFF"));
      if (forever) setInterval(function () { if (forever) hop("forever"); }, 60000);
    } else if (id === "ocb-fix") {
      say((call("stop") + "\n" + call("ensure")).trim()); setTimeout(status, 1200);
    } else if (id === "ocb-prov") {
      say("Providers: ตั้งค่าใน Settings → Providers ของแอป\n(แอปนี้รองรับ 75+ provider ตาม upstream)");
    } else if (id === "ocb-diag") {
      say("Diagnostics\n" + status() + "\nbridge: " + (BR && BR.ocWarp ? "ok" : "missing") +
        "\ntheme: " + (document.documentElement.classList.contains("oc-xmas") ? "xmas" : "default"));
    } else if (id === "ocb-jb") {
      say("Auto JB: ใช้ preset agents ของแอป (Settings → Extensions)");
    } else if (id === "ocb-shz") {
      var out = call("rish");
      if (/uid=2000|uid=0/.test(out)) say("Shizuku: เชื่อมแล้ว\n" + out.trim());
      else { say("Shizuku: ยังไม่เชื่อม\n" + out.trim()); shizukuCard(true); }
    } else if (id === "ocb-store") {
      say("Storage: /storage/emulated/0/Documents/OpenCode (ค่าเริ่มต้น)");
    } else if (id === "ocb-stop") {
      call("stop"); say("หยุด tunnel แล้ว — กลับไปใช้เน็ตตรง"); status();
    }
  });

  /* ---- first-run Shizuku card (the original asks for Shizuku on first launch) ---- */
  function shizukuCard(force) {
    var seen = false;
    try { seen = localStorage.getItem("oc.shizuku.asked") === "1"; } catch (e) {}
    if (seen && !force) return;
    modal.innerHTML = '<div class="card"><b>Shizuku</b><br>' +
      'แอปนี้ใช้ <b>rish</b> สั่งคำสั่งผ่าน Shizuku (ปิดแอปไม่ให้ระบบฆ่า, whitelist แบตเตอรี่)<br><br>' +
      '1) ติดตั้งแอป <b>Shizuku</b> (Play Store / GitHub)<br>' +
      '2) เปิด service: Wireless debugging หรือ root<br>' +
      '3) กลับมาแตะ “ตรวจอีกครั้ง”<br><br>' +
      '<span style="color:var(--oc-fa)">rish + rish_shizuku.dex ถูกติดตั้งไว้ใน usr/bin แล้ว</span>' +
      '<div class="btns"><button class="pri" id="shz-again">ตรวจอีกครั้ง</button>' +
      '<button id="shz-later">ไว้ก่อน</button></div></div>';
    modal.classList.add("show");
    document.getElementById("shz-again").onclick = function () {
      var out = call("rish");
      if (/uid=2000|uid=0/.test(out)) { modal.classList.remove("show"); say("Shizuku: เชื่อมแล้ว\n" + out.trim()); }
      else say("Shizuku: ยังไม่เชื่อม\n" + out.trim());
    };
    document.getElementById("shz-later").onclick = function () {
      modal.classList.remove("show");
      try { localStorage.setItem("oc.shizuku.asked", "1"); } catch (e) {}
    };
  }

  /* hide the bar while typing so the send button is always reachable */
  document.addEventListener("focusin", function (e) {
    if (e.target && (e.target.tagName === "TEXTAREA" || e.target.tagName === "INPUT" || e.target.isContentEditable)) {
      bar.classList.add("hidden"); sheet.classList.remove("open");
    }
  });
  document.addEventListener("focusout", function () { setTimeout(function () { bar.classList.remove("hidden"); }, 120); });

  /* ---- auto-hop on limit responses (unchanged real behaviour) ---- */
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
    document.body.appendChild(bar); document.body.appendChild(sheet);
    document.body.appendChild(toast); document.body.appendChild(modal);
    document.getElementById("ocb-auto").classList.add("on");
    setTimeout(function () {
      var out = call("ensure");
      status();
      if (!/ok|up/i.test(out)) say("oc-warp: " + (out || "").trim());
      setTimeout(function () { shizukuCard(false); }, 1500);
    }, 900);
    setInterval(status, 30000);
  }
  install();
})();
