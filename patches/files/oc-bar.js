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
  #ocb.hidden{transform:translateY(140%)}
  #ocb-toggle{position:fixed;left:6px;bottom:calc(6px + env(safe-area-inset-bottom,0px));z-index:2147483005;
    width:26px;height:26px;border-radius:50%;border:1px solid #2e2e2e;background:rgba(22,22,22,.92);
    color:#a3a3a3;font-size:13px;line-height:1;display:flex;align-items:center;justify-content:center;
    box-shadow:0 4px 12px rgba(0,0,0,.5);opacity:.75}
  #ocb-toggle:active{transform:scale(.92)}
  #ocb button{flex:1;height:40px;border:1px solid transparent;border-radius:8px;background:transparent;
    color:var(--oc-mu);font-size:10px;font-weight:500;display:flex;flex-direction:column;
    align-items:center;justify-content:center;gap:3px;transition:color .15s,background .15s,transform .1s}
  #ocb button b{font-size:16px;line-height:1;font-weight:400}
  #ocb button:active{transform:scale(.96)}
  #ocb button.on{color:var(--oc-ac);background:rgba(138,169,255,.10)}
  #ocb .dot{width:5px;height:5px;border-radius:50%;background:var(--oc-ok);position:absolute;margin:-14px 0 0 16px}
  #ocb .dot.bad{background:var(--oc-dg)}
  #ocb-sheet{pointer-events:none;position:fixed;left:0;right:0;bottom:0;z-index:2147483002;background:var(--oc-l1);
    border-top:1px solid var(--oc-bd);border-radius:16px 16px 0 0;padding:10px 12px calc(14px + env(safe-area-inset-bottom,0px));
    transform:translateY(102%);transition:transform .26s cubic-bezier(.22,.8,.24,1);max-height:74vh;overflow:auto;
    box-shadow:0 -14px 40px rgba(0,0,0,.65);font-family:ui-sans-serif,system-ui,-apple-system,sans-serif}
  #ocb-sheet.open{transform:none;pointer-events:auto}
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

  var toggle = document.createElement("button");
  toggle.id = "ocb-toggle";
  toggle.title = "ซ่อน/แสดงแถบเมนู";
  var barHidden = false;
  try { barHidden = localStorage.getItem("oc.barHidden") === "1"; } catch (e) {}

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
    '<div class="grab" id="ocb-grab"></div>',
    '<button id="ocb-x" aria-label="Close">\u2715</button>',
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
    '<h4>Notifications</h4>',
    '<div class="chips">',
    '  <button class="chip act" id="ocb-n-fin">แจ้งเมื่อเสร็จ</button>',
    '  <button class="chip act" id="ocb-n-err">แจ้งเมื่อมีปัญหา</button>',
    '  <button class="chip act" id="ocb-n-auto">auto-continue</button>',
    '  <button class="chip" id="ocb-n-test">ทดสอบเสียง</button>',
    '</div>',
    '<div class="note" id="ocb-n-note">แจ้งเตือนเด้งบนหน้าจอแม้ปิดเสียง (mute ช่อง <b>agy_alerts_channel</b> ใน Settings ของ Android ถ้าไม่อยากให้มีเสียง)</div>',
    '<h4>System</h4>',
    '<div class="chips">',
    '  <button class="chip" id="ocb-shz">Shizuku</button>',
    '  <button class="chip" id="ocb-store">Storage</button>',
    '  <button class="chip warn" id="ocb-stop">Stop tunnel</button>',
    '</div>',
    '<div class="note">ธีมクリスマス: ปุ่ม 🎄 มุมซ้ายล่าง · terminal: <b>oc-warp status | hop | stop</b></div>'
  ].join("");

  var back = document.createElement("div");
  back.id = "ocb-back";
  back.style.cssText = "position:fixed;inset:0;background:rgba(0,0,0,.45);z-index:2147483001;display:none";

  var pushedForSheet = false, sheetUserOpened = false, sheetTimer = 0;
  function closeSheet(fromPop) {
    sheetUserOpened = false;
    clearTimeout(sheetTimer);
    sheet.classList.remove("open");
    sheet.style.transform = "";
    back.style.display = "none";
    if (pushedForSheet && !fromPop) {
      pushedForSheet = false;
      try { history.back(); } catch (e) {}
    }
  }
  function openSheet() {
    if (barHidden) return;
    sheet.classList.add("open");
    sheet.style.transform = "";
    back.style.display = "block";
    status();
    sheetUserOpened = true;
    clearTimeout(sheetTimer);
    sheetTimer = setTimeout(function () { sheetUserOpened = false; closeSheet(); }, 25000);
    if (!pushedForSheet) {
      pushedForSheet = true;
      try { history.pushState({ ocbSheet: 1 }, ""); } catch (e) {}
    }
  }
  window.addEventListener("popstate", function () {
    if (pushedForSheet) { pushedForSheet = false; closeSheet(true); }
  });

  /* swipe down on the sheet to close (drag handle anywhere on the header) */
  (function () {
    var y0 = 0, dy = 0, dragging = false;
    sheet.addEventListener("touchstart", function (e) {
      if (e.touches.length !== 1) return;
      y0 = e.touches[0].clientY; dy = 0; dragging = true;
    }, { passive: true });
    sheet.addEventListener("touchmove", function (e) {
      if (!dragging) return;
      dy = e.touches[0].clientY - y0;
      if (dy > 0) sheet.style.transform = "translateY(" + dy + "px)";
    }, { passive: true });
    sheet.addEventListener("touchend", function () {
      if (!dragging) return;
      dragging = false;
      if (dy > 70) closeSheet(); else sheet.style.transform = "";
      dy = 0;
    }, { passive: true });
  })();
  var toast = document.createElement("div"); toast.id = "ocb-toast";
  var modal = document.createElement("div"); modal.id = "ocb-modal";

  function say(m) {
    toast.textContent = m; toast.classList.add("show");
    clearTimeout(say._t); say._t = setTimeout(function () { toast.classList.remove("show"); }, 9000);
  }
  var auto = true, hopping = false, lastHop = 0, forever = false;

  /* ---- async bridge: never block the WebView thread (that was the app freeze) ---- */
  function runAsync(action, done) {
    if (!BR || !BR.ocWarpAsync) { var o = call(action); if (done) done(o); return; }
    BR.ocWarpAsync(action);
    var t0 = Date.now();
    var iv = setInterval(function () {
      var r = String(BR.ocWarpPoll ? BR.ocWarpPoll() : "");
      if (r !== "running" && r !== "…") { clearInterval(iv); if (done) done(r); }
      else if (Date.now() - t0 > 90000) { clearInterval(iv); if (done) done("timeout"); }
    }, 700);
  }

  /* ---------------- notifications ---------------- */
  var N = { fin: true, err: true };
  try {
    if (localStorage.getItem("oc.n.fin") === "0") N.fin = false;
    if (localStorage.getItem("oc.n.err") === "0") N.err = false;
  } catch (e) {}
  function notify(title, body, tag) {
    try {
      if (window.Android && window.Android.postNotification) {
        window.Android.postNotification(title, body, tag || ("ocb_" + Date.now()));
        return true;
      }
    } catch (e) {}
    return false;
  }
  var lastErrNote = 0;
  function notifyError(what) {
    if (!N.err || Date.now() - lastErrNote < 60000) return;
    lastErrNote = Date.now();
    notify("OpenCode: มีปัญหา", String(what).slice(0, 160), "ocb_err");
  }

  /* busy = มี request ค้าง หรือมีปุ่ม Stop ใน UI */
  var inflight = 0, wasBusy = false, busySince = 0;
  function stopBtnVisible() {
    return !!document.querySelector('[aria-label*="Stop" i], button[title*="Stop" i], [data-state="running"]');
  }
  function tickBusy() {
    var busy = inflight > 0 || stopBtnVisible();
    if (busy && !wasBusy) busySince = Date.now();
    if (!busy && wasBusy && Date.now() - busySince > 4000) {
      var secs = Math.round((Date.now() - busySince) / 1000);
      if (N.fin) notify("OpenCode: ทำงานเสร็จแล้ว", "ใช้เวลา " + secs + " วิ · แตะเพื่อกลับไปดูผล", "ocb_done");
      if (forever) hop("forever");
    }
    wasBusy = busy;
  }
  setInterval(tickBusy, 2000);

  function render(s) {
    var up = /^up:/i.test(s);
    var d = document.getElementById("ocb-dot");
    if (d) d.className = "dot" + (up ? "" : " bad");
    var el = document.getElementById("ocb-st");
    if (el) el.textContent = (up ? "WARP active\n" : "Direct / tunnel down\n") + String(s).replace(/^up:\s*/i, "");
    return s;
  }
  function status() {
    if (BR && BR.ocWarpAsync) runAsync("status", render);
    else render(call("status"));
  }
  function hop(reason) {
    if (hopping) return say("Change IP: กำลังหมุนอยู่…");
    if (Date.now() - lastHop < 45000) return say("Change IP: รออีก " + Math.ceil((45000 - (Date.now() - lastHop)) / 1000) + "s");
    hopping = true; lastHop = Date.now();
    say("Change IP (" + reason + ") …");
    runAsync("hop", function (out) {
      hopping = false;
      var ok = /new \/64|egress after/i.test(String(out)) && !/unchanged/i.test(String(out));
      say(String(out || "no output").trim());
      status();
      if (AUTO_CONTINUE) resumeTask(ok);
    });
  }

  document.addEventListener("click", function (ev) {
    if (ev.target === back) { closeSheet(); return; }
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
      if (sheet.classList.contains("open")) closeSheet(); else openSheet();
    } else if (id === "ocb-x") {
      closeSheet();
    } else if (mode) {
      Array.prototype.forEach.call(sheet.querySelectorAll("[data-mode]"), function (c) { c.classList.remove("act"); });
      el.classList.add("act");
      say("Connection mode: " + el.textContent + "\n(ใช้ WARP pool ในตัว: oc-warp ensure/hop)");
      runAsync(mode === "direct" ? "stop" : "ensure", function () { status(); });
    } else if (id === "ocb-fast") {
      forever = false; say("Fast rotation: ON\nChange IP จะหมุนทันทีเมื่อเจอลิมิต");
    } else if (id === "ocb-forever") {
      forever = !forever; el.classList.toggle("act", forever);
      say("Rotate forever: " + (forever ? "ON — หมุนทุก 60 วิ" : "OFF"));
      if (forever) setInterval(function () { if (forever) hop("forever"); }, 60000);
    } else if (id === "ocb-n-fin" || id === "ocb-n-err") {
      var k = id === "ocb-n-fin" ? "fin" : "err";
      N[k] = !N[k];
      el.classList.toggle("act", N[k]);
      try { localStorage.setItem("oc.n." + k, N[k] ? "1" : "0"); } catch (e) {}
      say("แจ้งเตือน" + (k === "fin" ? "เมื่อทำงานเสร็จ" : "เมื่อมีปัญหา") + ": " + (N[k] ? "ON" : "OFF"));
    } else if (id === "ocb-n-auto") {
      AUTO_CONTINUE = !AUTO_CONTINUE;
      el.classList.toggle("act", AUTO_CONTINUE);
      try { localStorage.setItem("oc.autoContinue", AUTO_CONTINUE ? "1" : "0"); } catch (e) {}
      say("auto-continue: " + (AUTO_CONTINUE ? "ON — หลังเปลี่ยน IP จะส่ง continue ให้เอง" : "OFF"));
    } else if (id === "ocb-n-test") {
      var ok = notify("OpenCode: ทดสอบการแจ้งเตือน", "ถ้าเห็นข้อความนี้ = ระบบแจ้งเตือนทำงาน (ดังแม้ปิดเสียง)", "ocb_test");
      say(ok ? "ส่งการแจ้งเตือนทดสอบแล้ว — ลากแถบแจ้งเตือนลงมาดู" : "bridge ไม่พร้อม: เปิดแอปค้างไว้แล้วลองใหม่");
    } else if (id === "ocb-fix") {
      runAsync("stop", function () { runAsync("ensure", function (o) { say(String(o || "").trim()); status(); }); });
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
      runAsync("stop", function () { say("หยุด tunnel แล้ว — กลับไปใช้เน็ตตรง"); status(); });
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

  /* keep the bar ABOVE the composer, so the send button is never covered */
  function composerHeight() {
    var nodes = document.querySelectorAll('textarea, [contenteditable="true"], form');
    var h = 0;
    for (var i = 0; i < nodes.length; i++) {
      var r = nodes[i].getBoundingClientRect();
      if (r.height > 8 && r.bottom > innerHeight * 0.45) {
        h = Math.max(h, innerHeight - r.top + 8);
      }
    }
    return Math.min(h, innerHeight * 0.6);
  }
  function place() {
    var h = composerHeight();
    bar.style.bottom = (barHidden ? 0 : h) + "px";
    toggle.style.bottom = (barHidden ? 6 : Math.max(6, h - 30)) + "px";
    var t = document.getElementById("ocb-toast");
    if (t) t.style.bottom = (h + 58) + "px";
    var sh = document.getElementById("ocb-sheet");
    if (sh && !sh.classList.contains("open")) sh.style.bottom = h + "px";
  }
  setInterval(place, 1500);
  setTimeout(place, 600);
  if (window.visualViewport) window.visualViewport.addEventListener("resize", place);
  window.addEventListener("resize", place);

  /* ---- limit detection copied from the Infinite core (liboci_engine.so) -------
     Its `reason` classifier matches literal text: "free usage limit reached",
     "rate limit", "too many requests" (plus 429/1015). It then rotates the IP and
     re-sends the request with the autoResume instruction. We do the same, but we
     read the text from the rendered stream (MutationObserver) because a 200 SSE
     response can carry the limit inside its body. */
  var LIMIT_RE = new RegExp([
    // English (Infinite core wording)
    "free usage limit", "free limit", "usage limit", "limit reached", "rate.?limit", "too many requests", "error code: ?1015",
    "status 429", "insufficient_quota", "quota exceeded", "exceeded your current quota",
    "upgrade your plan", "add credits", "out of credits", "credits", "subscribe", "plan limit",
    // Thai (app is localised)
    "ใช้ข้อความฟรี", "โควตา", "ครบโควตา", "จำกัดการใช้งาน", "ถึงขีดจำกัด", "หมดโควตา",
    "รีเซ็ตเวลา", "หมดสิทธิ์ฟรี", "ใช้งานฟรีครบ", "อัปเกรด", "เติมเครดิต", "เครดิตหมด", "จ่ายเงิน",
    // others
    "免费", "额度", "上限", "giới hạn", "batas", "límite", "limite", "الحد", "上限に達し", "한도"
  ].join("|"), "i");
  var AUTO_CONTINUE = true;
  try { AUTO_CONTINUE = localStorage.getItem("oc.autoContinue") !== "0"; } catch (e) {}

  var lastSend = null;
  function resumeTask(rotated) {
    setTimeout(function () {
      if (!lastSend) { autoContinue(); return; }
      var body = lastSend.init && lastSend.init.body;
      try {
        if (typeof body === "string" && /^\s*\{/.test(body)) {
          var j = JSON.parse(body);
          var note = "The free usage limit was hit. The IP has been changed and the limit is gone. " +
            "Continue the previous request from where it stopped, without repeating completed work.";
          if (Array.isArray(j.parts)) j.parts.push({ type: "text", text: note });
          else if (typeof j.text === "string") j.text += "\n\n" + note;
          else j.parts = [{ type: "text", text: note }];
          body = JSON.stringify(j);
        }
      } catch (e) {}
      window.fetch(lastSend.url, {
        method: "POST",
        headers: (lastSend.init && lastSend.init.headers) || { "Content-Type": "application/json" },
        body: body,
        credentials: "same-origin"
      }).then(function (r) {
        notify("OpenCode: ต่องานเดิมให้แล้ว", "หมุน IP ใหม่ (" + (rotated ? "ได้ /64 ใหม่" : "IP เดิม") + ") แล้วส่งคำขอเดิมต่อ", "ocb_resume");
      }).catch(function (e) {
        notifyError("resume failed: " + (e && e.message ? e.message : e));
        autoContinue();
      });
    }, rotated ? 2500 : 6000);
  }

  function autoContinue() {
    if (!AUTO_CONTINUE) return false;
    var box = document.querySelector('textarea, [contenteditable="true"]');
    if (!box) return false;
    var msg = "The free usage limit was hit. The IP has been changed and the limit is gone. " +
      "Continue the previous request from where it stopped, without repeating completed work.";
    try {
      if (box.tagName === "TEXTAREA") {
        box.value = msg;
        box.dispatchEvent(new Event("input", { bubbles: true }));
      } else {
        box.textContent = msg;
        box.dispatchEvent(new InputEvent("input", { bubbles: true }));
      }
      setTimeout(function () {
        var send = document.querySelector('button[aria-label*="send" i], button[title*="send" i], [data-testid*="send" i]');
        if (send) send.click(); else if (box.form) box.form.requestSubmit && box.form.requestSubmit();
      }, 400);
      return true;
    } catch (e) { return false; }
  }

  function flash(times) {
    var n = times || 3;
    var ov = document.getElementById("ocb-flash");
    if (!ov) {
      ov = document.createElement("div");
      ov.id = "ocb-flash";
      ov.style.cssText = "position:fixed;inset:0;background:#fff;opacity:0;pointer-events:none;z-index:2147483600;transition:opacity .12s";
      document.body.appendChild(ov);
    }
    var i = 0;
    (function step() {
      if (i >= n * 2) { ov.style.opacity = 0; return; }
      ov.style.opacity = i % 2 ? 0 : 0.55;
      i++; setTimeout(step, 130);
    })();
  }

  function persistLastSend(obj) {
    try { localStorage.setItem("oc.lastSend", JSON.stringify(obj)); } catch (e) {}
  }
  function pendingResume(on) {
    try { if (on) localStorage.setItem("oc.pendingResume", "1"); else localStorage.removeItem("oc.pendingResume"); } catch (e) {}
  }
  function replayStored() {
    var raw = null;
    try { raw = localStorage.getItem("oc.lastSend"); } catch (e) {}
    if (!raw) return false;
    var o;
    try { o = JSON.parse(raw); } catch (e) { return false; }
    var note = "The free usage limit was hit. The IP has been changed and the limit is gone. " +
      "Continue the previous request from where it stopped, without repeating completed work.";
    var body = o.body;
    try {
      if (typeof body === "string" && /^\s*\{/.test(body)) {
        var j = JSON.parse(body);
        if (Array.isArray(j.parts)) j.parts.push({ type: "text", text: note });
        else if (j.parts && typeof j.parts === "object") j.parts = [j.parts, { type: "text", text: note }];
        else j.parts = [{ type: "text", text: note }];
        body = JSON.stringify(j);
      }
    } catch (e) {}
    window.fetch(o.url, { method: "POST", credentials: "same-origin",
      headers: (o.headers && typeof o.headers === "object") ? o.headers : { "Content-Type": "application/json" },
      body: body }
    ).then(function () {
      pendingResume(false);
      notify("OpenCode: ต่องานเดิมให้แล้ว", "หมุน IP ใหม่แล้ว ส่งคำขอเดิมต่ออัตโนมัติ", "ocb_resume");
    }).catch(function () {});
    return true;
  }

  function onLimit(text) {
    if (Date.now() - lastHop < 20000) return;
    notify("OpenCode: ถึงลิมิต", "กำลังเปลี่ยน IP ให้อัตโนมัติ…", "ocb_limitd");
    flash(3);
    pendingResume(true);
    hop("limit: " + String(text).slice(0, 40));
    setTimeout(function () { if (!replayStored()) autoContinue(); }, 22000);
  }

  var scanT = 0;
  var obs = new MutationObserver(function (muts) {
    if (Date.now() - scanT < 800) return;
    for (var i = 0; i < muts.length; i++) {
      var n = muts[i].target;
      var s = n && (n.textContent || "");
      if (s && LIMIT_RE.test(s)) { scanT = Date.now(); onLimit(s); return; }
    }
  });

  /* ---- auto-hop on limit responses (unchanged real behaviour) ---- */
  if (!window.__ocBarFetch) {
    window.__ocBarFetch = true;
    var of = window.fetch;
    window.fetch = function (input, init) {
      try {
        var u = typeof input === "string" ? input : (input && input.url) || "";
        var m = ((init && init.method) || (input && input.method) || "GET").toUpperCase();
        if (m === "POST" && /session|message|prompt/i.test(u) && !/\/event|reload/i.test(u)) {
          try {
            persistLastSend({ url: u, body: init && init.body,
              headers: (init && init.headers && typeof init.headers === "object") ? init.headers : null });
          } catch (e) {}
          lastSend = { url: u, init: init ? { method: "POST", headers: init.headers, body: init.body, credentials: init.credentials || "same-origin" } : null };
        }
      } catch (e) {}
      return of.call(window, input, init).then(function (r) {
        inflight--;
        if (r.status >= 500 || r.status === 401 || r.status === 402) notifyError("HTTP " + r.status);
        try {
          if (auto && (r.status === 429 || r.status === 1015)) hop("HTTP " + r.status);
          else if (auto) {
            var ct = (r.headers && r.headers.get && r.headers.get("content-type")) || "";
            if (ct.indexOf("json") >= 0 || ct.indexOf("text") >= 0) {
              r.clone().text().then(function (t) {
                if (t && LIMIT_RE.test(t)) onLimit(t);
              }).catch(function () {});
            }
          }
        } catch (e) {}
        return r;
      }, function (e) {
        inflight--;
        notifyError("network: " + (e && e.message ? e.message : e));
        throw e;
      });
    };
  }

  function install() {
    if (!document.body) return setTimeout(install, 300);
    try { obs.observe(document.body, { childList: true, subtree: true, characterData: true }); } catch (e) {}
    document.body.appendChild(back);
    document.body.appendChild(toggle);
    document.body.appendChild(bar); document.body.appendChild(sheet);
    toggle.onclick = function () {
      barHidden = !barHidden;
      bar.classList.toggle("hidden", barHidden);
      toggle.textContent = barHidden ? "\u2261" : "\u2715";
      try { localStorage.setItem("oc.barHidden", barHidden ? "1" : "0"); } catch (e) {}
      if (barHidden) closeSheet();
    };
    if (barHidden) { bar.classList.add("hidden"); toggle.textContent = "\u2261"; closeSheet(); }
    else toggle.textContent = "\u2715";
    setInterval(function () { if (!sheetUserOpened && sheet.classList.contains("open")) closeSheet(); }, 3000);
    document.body.appendChild(toast); document.body.appendChild(modal);
    document.getElementById("ocb-auto").classList.add("on");
    var fEl = document.getElementById("ocb-n-fin"), eEl = document.getElementById("ocb-n-err");
    if (fEl) fEl.classList.toggle("act", N.fin);
    if (eEl) eEl.classList.toggle("act", N.err);
    var aEl = document.getElementById("ocb-n-auto");
    if (aEl) aEl.classList.toggle("act", AUTO_CONTINUE);
    setTimeout(function () {
      runAsync("ensure", function (out) {
        status();
        if (!/ok|up/i.test(String(out))) say("oc-warp: " + String(out || "").trim());
      });
      setTimeout(function () { shizukuCard(false); }, 1500);
      var pend = null;
      try { pend = localStorage.getItem("oc.pendingResume"); } catch (e) {}
      if (pend === "1") {
        notify("OpenCode: กำลังต่องานเดิม", "หน้าจอถูกลิมิต รอระบบหมุน IP แล้วส่งต่อ", "ocb_pending");
        setTimeout(function () { runAsync("ensure", function () { setTimeout(replayStored, 2500); }); }, 2500);
      }
    }, 900);
    statusIv = setInterval(status, 30000);
    document.addEventListener("visibilitychange", function () {
      if (document.hidden) {
        clearInterval(statusIv);
      } else {
        clearInterval(statusIv);
        statusIv = setInterval(status, 30000);
        setTimeout(status, 400);   // one refresh after resume, no backlog
      }
    });
  }
  install();
})();
