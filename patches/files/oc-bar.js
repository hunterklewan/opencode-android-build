/* OC_BAR_V3 — clean rewrite.
   Rotation: oc-warp (real warp-minimal from the Termux lane, /health /recycle /exits).
   Resume   : POST {origin}/session/{id}/message  {"parts":[{"type":"text","text":...}]}
              (verified against opencode 1.19 server: creates an assistant message on that session)
   Sheet    : opens only from the More button, pointer-events:none while closed, closes on
              ✕ / backdrop / swipe-down / system back / 20s idle. Never auto-opens. */
(function () {
  if (window.__ocBar) return;
  window.__ocBar = true;

  var BR = window.Android || null;
  var LS = {
    get: function (k, d) { try { var v = localStorage.getItem(k); return v === null ? d : v; } catch (e) { return d; } },
    set: function (k, v) { try { localStorage.setItem(k, v); } catch (e) {} }
  };

  var AUTO = LS.get("oc.auto", "1") === "1";
  var AUTO_CONT = LS.get("oc.autoContinue", "1") === "1";
  var N_FIN = LS.get("oc.n.fin", "1") === "1";
  var N_ERR = LS.get("oc.n.err", "1") === "1";
  var BAR_HIDDEN = LS.get("oc.barHidden", "0") === "1";

  var ATTEMPTS = 0, PAUSE_UNTIL = 0, LAST_HOP = 0, HOPPING = false;
  var MAX_ATTEMPTS = 3, PAUSE_MS = 180000, COOLDOWN_MS = 30000;

  function bridge(action, cb) {
    if (!BR || !BR.ocWarp) { if (cb) cb("no bridge"); return; }
    if (BR.ocWarpAsync) {
      BR.ocWarpAsync(action);
      var t0 = Date.now();
      var iv = setInterval(function () {
        var r = String(BR.ocWarpPoll ? BR.ocWarpPoll() : "");
        if (r !== "running" && r !== "\u2026") { clearInterval(iv); if (cb) cb(r); }
        else if (Date.now() - t0 > 90000) { clearInterval(iv); if (cb) cb("timeout"); }
      }, 800);
      return;
    }
    var out = "";
    try { out = String(BR.ocWarp(action) || ""); } catch (e) { out = "err:" + e.message; }
    if (cb) cb(out);
  }

  function notify(title, body, tag) {
    try { if (BR && BR.postNotification) { BR.postNotification(title, body, tag); return; } } catch (e) {}
  }

  /* ---------------- session id + resume (real API) ---------------- */
  function sessionId() {
    var m = location.pathname.match(/(ses_[A-Za-z0-9]+)/) || location.href.match(/(ses_[A-Za-z0-9]+)/);
    if (m) return m[1];
    try { var s = JSON.parse(LS.get("oc.lastSession", "null")); if (s) return s; } catch (e) {}
    return null;
  }

  var RESUME_TEXT = "The free usage limit was hit. The IP has been changed and the limit is gone. " +
    "Continue the previous request from where it stopped, without repeating completed work.";

  function resumeTask(cb) {
    var sid = sessionId();
    if (!sid) { if (cb) cb("no-session"); return; }
    LS.set("oc.lastSession", JSON.stringify(sid));
    fetch("/session/" + sid + "/message", {
      method: "POST",
      credentials: "same-origin",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ parts: [{ type: "text", text: RESUME_TEXT }] })
    }).then(function (r) {
      if (r.ok) {
        notify("OpenCode: ต่องานเดิมแล้ว", "หมุน IP ใหม่ + ส่งข้อความ continue เข้าเซสชันเดิม", "ocb_resume");
        if (cb) cb("ok");
      } else {
        if (cb) cb("http " + r.status);
      }
    }).catch(function (e) { if (cb) cb("err " + (e && e.message)); });
  }

  /* ---------------- rotation ---------------- */
  function flash() {
    var ov = document.getElementById("ocb-flash");
    if (!ov) {
      ov = document.createElement("div");
      ov.id = "ocb-flash";
      ov.style.cssText = "position:fixed;inset:0;background:#fff;opacity:0;pointer-events:none;z-index:2147483600;transition:opacity .12s";
      document.body.appendChild(ov);
    }
    var i = 0;
    (function step() {
      if (i >= 8) { ov.style.opacity = 0; return; }
      ov.style.opacity = i % 2 ? 0 : 0.65;
      i++; setTimeout(step, 110);
    })();
  }

  function rotate(reason, done) {
    if (HOPPING) return;
    if (Date.now() < PAUSE_UNTIL) {
      var left = Math.ceil((PAUSE_UNTIL - Date.now()) / 1000);
      say("หยุดพักชั่วคราว: หมุนติดกัน " + ATTEMPTS + " ครั้ง — รออีก " + left + " วิ");
      return;
    }
    if (Date.now() - LAST_HOP < COOLDOWN_MS) {
      say("รอคูลดาวน์ " + Math.ceil((COOLDOWN_MS - (Date.now() - LAST_HOP)) / 1000) + " วิ");
      return;
    }
    HOPPING = true; LAST_HOP = Date.now(); ATTEMPTS++;
    flash();
    say("Change IP (" + reason + ") ครั้งที่ " + ATTEMPTS + "/" + MAX_ATTEMPTS + " …");
    bridge("hop", function (out) {
      HOPPING = false;
      var text = String(out || "");
      say(text.trim());
      var okNew = /new \/64|egress after/i.test(text) && !/unchanged/i.test(text);
      if (AUTO_CONT) {
        setTimeout(function () {
          resumeTask(function (st) {
            if (st !== "ok") say("resume: " + st);
            if (okNew && st === "ok") { ATTEMPTS = 0; }
            else if (ATTEMPTS >= MAX_ATTEMPTS) {
              PAUSE_UNTIL = Date.now() + PAUSE_MS;
              ATTEMPTS = 0;
              notify("OpenCode: พักการหมุน", "หมุนติดกัน " + MAX_ATTEMPTS + " ครั้งไม่สำเร็จ พัก 3 นาที", "ocb_pause");
            }
          });
        }, 2000);
      }
      if (done) done(okNew);
    });
  }

  /* ---------------- UI ---------------- */
  var css = `
  :root{--oc-bg:#0a0a0a;--oc-l1:#161616;--oc-l2:#1f1f1f;--oc-bd:#2e2e2e;--oc-tx:#ededed;
    --oc-mu:#a3a3a3;--oc-fa:#7c7c7c;--oc-ac:#8aa9ff;--oc-ok:#57d68a;--oc-dg:#e36a6a}
  #ocb{position:fixed;left:0;right:0;bottom:0;z-index:2147483000;display:flex;gap:4px;
    padding:6px 8px calc(6px + env(safe-area-inset-bottom,0px));background:var(--oc-l1);
    border-top:1px solid var(--oc-bd);font-family:ui-sans-serif,system-ui,sans-serif;transition:transform .2s}
  #ocb.hidden{transform:translateY(140%)}
  #ocb button{flex:1;height:40px;border:0;border-radius:8px;background:transparent;color:var(--oc-mu);
    font-size:10px;font-weight:500;display:flex;flex-direction:column;align-items:center;justify-content:center;gap:3px}
  #ocb button b{font-size:16px;font-weight:400}
  #ocb button.on{color:var(--oc-ac);background:rgba(138,169,255,.10)}
  #ocb .dot{width:5px;height:5px;border-radius:50%;background:var(--oc-ok);position:absolute;margin:-14px 0 0 16px}
  #ocb .dot.bad{background:var(--oc-dg)}
  #ocb-toggle{position:fixed;left:6px;bottom:calc(6px + env(safe-area-inset-bottom,0px));z-index:2147483006;
    width:26px;height:26px;border-radius:50%;border:1px solid var(--oc-bd);background:rgba(22,22,22,.94);
    color:var(--oc-mu);font-size:13px;display:flex;align-items:center;justify-content:center;opacity:.8}
  #ocb-back{position:fixed;inset:0;background:rgba(0,0,0,.5);z-index:2147483001;display:none}
  #ocb-back.show{display:block}
  #ocb-sheet{position:fixed;left:0;right:0;bottom:0;z-index:2147483002;background:var(--oc-l1);
    border-top:1px solid var(--oc-bd);border-radius:16px 16px 0 0;padding:10px 12px calc(14px + env(safe-area-inset-bottom,0px));
    max-height:74vh;overflow:auto;box-shadow:0 -14px 40px rgba(0,0,0,.65);
    pointer-events:none;transform:translateY(102%);transition:transform .24s cubic-bezier(.22,.8,.24,1);
    font-family:ui-sans-serif,system-ui,sans-serif}
  #ocb-sheet.open{transform:none;pointer-events:auto}
  #ocb-sheet .grab{width:38px;height:4px;border-radius:2px;background:#3a3a3a;margin:2px auto 8px}
  #ocb-sheet h4{margin:12px 0 6px;font-size:11px;font-weight:600;letter-spacing:.06em;text-transform:uppercase;color:var(--oc-fa)}
  #ocb-sheet .st{background:var(--oc-l2);border:1px solid var(--oc-bd);border-radius:10px;padding:9px 11px;
    font:12px/1.45 ui-monospace,monospace;color:var(--oc-tx);white-space:pre-wrap;word-break:break-all}
  #ocb-sheet .chips{display:flex;flex-wrap:wrap;gap:6px}
  #ocb-sheet .chip{height:30px;padding:0 11px;border-radius:15px;border:1px solid var(--oc-bd);
    background:var(--oc-l2);color:var(--oc-tx);font-size:12px;display:flex;align-items:center}
  #ocb-sheet .chip.act{border-color:var(--oc-ac);color:var(--oc-ac);background:rgba(138,169,255,.12)}
  #ocb-sheet .chip.warn{border-color:rgba(227,106,106,.55);color:var(--oc-dg)}
  #ocb-x{position:absolute;right:12px;top:8px;width:28px;height:28px;border-radius:8px;border:1px solid var(--oc-bd);
    background:var(--oc-l2);color:var(--oc-mu);font-size:14px}
  #ocb-toast{position:fixed;left:10px;right:10px;z-index:2147483003;background:#0f0f0f;color:var(--oc-tx);
    border:1px solid var(--oc-bd);border-radius:10px;padding:10px 12px;font:12px/1.55 ui-monospace,monospace;
    white-space:pre-wrap;max-height:34vh;overflow:auto;opacity:0;pointer-events:none;transition:opacity .18s}
  #ocb-toast.show{opacity:1;pointer-events:auto}
  `;
  var st = document.createElement("style"); st.textContent = css; document.head.appendChild(st);

  var toggle = document.createElement("button");
  toggle.id = "ocb-toggle"; toggle.textContent = "\u2261"; toggle.title = "ซ่อน/แสดงแถบ";

  var bar = document.createElement("div");
  bar.id = "ocb";
  bar.innerHTML = [
    '<button id="ocb-new"><b>\uFF0B</b>New session</button>',
    '<button id="ocb-ip"><span class="dot" id="ocb-dot"></span><b>\u21BB</b>Change IP</button>',
    '<button id="ocb-auto"><b>\u221E</b>Auto-rotate</button>',
    '<button id="ocb-more"><b>\u22EF</b>More</button>'
  ].join("");

  var back = document.createElement("div"); back.id = "ocb-back";

  var sheet = document.createElement("div");
  sheet.id = "ocb-sheet";
  sheet.innerHTML = [
    '<div class="grab"></div>',
    '<button id="ocb-x">\u2715</button>',
    '<div class="st" id="ocb-st">…</div>',
    '<h4>Connection</h4>',
    '<div class="chips"><button class="chip act" data-mode="warp">WARP</button>',
    '<button class="chip" data-mode="direct">Direct</button></div>',
    '<h4>Rotation</h4>',
    '<div class="chips"><button class="chip" id="ocb-hop2">Change IP now</button>',
    '<button class="chip act" id="ocb-cont">auto-continue</button></div>',
    '<h4>Notifications</h4>',
    '<div class="chips"><button class="chip act" id="ocb-n-fin">เสร็จ</button>',
    '<button class="chip act" id="ocb-n-err">ปัญหา</button>',
    '<button class="chip" id="ocb-n-test">ทดสอบ</button></div>',
    '<h4>Provider</h4>',
    '<div class="chips"><button class="chip" id="ocb-prov">Providers / API key</button></div>',
    '<h4>System</h4>',
    '<div class="chips"><button class="chip" id="ocb-shz">Shizuku</button>',
    '<button class="chip warn" id="ocb-stop">Stop tunnel</button></div>'
  ].join("");

  var toast = document.createElement("div"); toast.id = "ocb-toast";

  function say(m) {
    toast.textContent = m; toast.classList.add("show"); place();
    clearTimeout(say._t); say._t = setTimeout(function () { toast.classList.remove("show"); }, 9000);
  }

  var sheetOpen = false;
  function openSheet() {
    if (BAR_HIDDEN) return;
    sheetOpen = true;
    sheet.classList.add("open"); back.classList.add("show");
    status();
    pushBack(true);
  }
  function closeSheet(skipHistory) {
    sheetOpen = false;
    sheet.classList.remove("open"); sheet.style.transform = "";
    back.classList.remove("show");
    if (!skipHistory) pushBack(false);
  }
  var pushed = false;
  function pushBack(on) {
    try {
      if (on && !pushed) { pushed = true; history.pushState({ ocbSheet: 1 }, ""); }
      else if (!on && pushed) { pushed = false; history.back(); }
    } catch (e) {}
  }
  window.addEventListener("popstate", function () {
    if (pushed) { pushed = false; closeSheet(true); }
  });

  /* swipe down to close */
  (function () {
    var y0 = 0, dy = 0, drag = false;
    sheet.addEventListener("touchstart", function (e) {
      if (e.touches.length === 1) { y0 = e.touches[0].clientY; dy = 0; drag = true; }
    }, { passive: true });
    sheet.addEventListener("touchmove", function (e) {
      if (!drag) return;
      dy = e.touches[0].clientY - y0;
      if (dy > 0) sheet.style.transform = "translateY(" + dy + "px)";
    }, { passive: true });
    sheet.addEventListener("touchend", function () {
      if (!drag) return;
      drag = false;
      if (dy > 70) closeSheet(); else sheet.style.transform = "";
      dy = 0;
    }, { passive: true });
  })();

  function status() {
    bridge("status", function (s) {
      var up = /^up:/i.test(s);
      var d = document.getElementById("ocb-dot");
      if (d) d.className = "dot" + (up ? "" : " bad");
      var el = document.getElementById("ocb-st");
      if (el) el.textContent = (up ? "WARP active\n" : "Direct / tunnel down\n") + String(s).replace(/^up:\s*/i, "");
    });
  }

  function composerH() {
    var nodes = document.querySelectorAll('textarea, [contenteditable="true"]');
    var h = 0;
    for (var i = 0; i < nodes.length; i++) {
      var r = nodes[i].getBoundingClientRect();
      if (r.height > 8 && r.bottom > innerHeight * 0.45) h = Math.max(h, innerHeight - r.top + 8);
    }
    return Math.min(h, innerHeight * 0.6);
  }
  function place() {
    var h = composerH();
    if (!BAR_HIDDEN) bar.style.bottom = h + "px";
    var barH = bar.getBoundingClientRect().height || 52;
    var tb = BAR_HIDDEN ? 8 : h + barH + 6;
    toggle.style.bottom = tb + "px";
    toast.style.bottom = (tb + 34) + "px";
  }
  setInterval(place, 1500);

  /* ---------------- click router (single handler) ---------------- */
  document.addEventListener("click", function (ev) {
    try { routeClick(ev); } catch (e) { console.error("ocb click", e); }
  });
  function routeClick(ev) {
    if (ev.target === back) { closeSheet(); return; }
    var el = ev.target.closest && ev.target.closest("button, .chip");
    if (!el) return;
    var id = el.id || "", mode = el.getAttribute && el.getAttribute("data-mode");

    if (id === "ocb-toggle") {
      BAR_HIDDEN = !BAR_HIDDEN;
      LS.set("oc.barHidden", BAR_HIDDEN ? "1" : "0");
      bar.classList.toggle("hidden", BAR_HIDDEN);
      toggle.textContent = BAR_HIDDEN ? "\u2261" : "\u2715";
      if (BAR_HIDDEN) closeSheet();
      place();
    } else if (id === "ocb-more") {
      if (sheetOpen) closeSheet(); else openSheet();
    } else if (id === "ocb-x") {
      closeSheet();
    } else if (id === "ocb-ip" || id === "ocb-hop2") {
      rotate("manual");
    } else if (id === "ocb-auto") {
      AUTO = !AUTO; LS.set("oc.auto", AUTO ? "1" : "0");
      el.classList.toggle("on", AUTO);
      say("Auto-rotate: " + (AUTO ? "ON — ตรวจจับลิมิตแล้วหมุนให้เอง" : "OFF"));
    } else if (id === "ocb-cont") {
      AUTO_CONT = !AUTO_CONT; LS.set("oc.autoContinue", AUTO_CONT ? "1" : "0");
      el.classList.toggle("act", AUTO_CONT);
      say("auto-continue: " + (AUTO_CONT ? "ON" : "OFF"));
    } else if (id === "ocb-n-fin" || id === "ocb-n-err") {
      var isFin = id === "ocb-n-fin";
      if (isFin) { N_FIN = !N_FIN; LS.set("oc.n.fin", N_FIN ? "1" : "0"); el.classList.toggle("act", N_FIN); }
      else { N_ERR = !N_ERR; LS.set("oc.n.err", N_ERR ? "1" : "0"); el.classList.toggle("act", N_ERR); }
      say("แจ้งเตือน: " + (isFin ? "เสร็จ" : "ปัญหา") + " " + ((isFin ? N_FIN : N_ERR) ? "ON" : "OFF"));
    } else if (id === "ocb-n-test") {
      notify("OpenCode: ทดสอบ", "ถ้าเห็นข้อความนี้ ระบบแจ้งเตือนทำงาน", "ocb_test");
      say("ส่งทดสอบแล้ว");
    } else if (id === "ocb-prov") {
      var cands = document.querySelectorAll('a[href*="settings"], button');
      var opened = false;
      for (var i2 = 0; i2 < cands.length; i2++) {
        var tx = (cands[i2].textContent || "").trim();
        if (/^(settings|providers|ตั้งค่า)$/i.test(tx)) { cands[i2].click(); opened = true; break; }
      }
      say(opened ? "เปิด Settings แล้ว — ไปที่ Providers เพื่อใส่คีย์/เลือกโมเดลที่ไม่ติด Go"
        : "ไปที่ Settings → Providers ในแอป แล้วเลือก provider/ใส่ API key ของคุณเอง");
    } else if (id === "ocb-shz") {
      bridge("rish", function (o) { say(/uid=/.test(o) ? "Shizuku: เชื่อมแล้ว\n" + o.trim() : "Shizuku: ยังไม่เชื่อม\n" + o.trim()); });
    } else if (id === "ocb-stop") {
      bridge("stop", function () { say("หยุด tunnel แล้ว"); status(); });
    } else if (mode) {
      Array.prototype.forEach.call(sheet.querySelectorAll("[data-mode]"), function (c) { c.classList.remove("act"); });
      el.classList.add("act");
      bridge(mode === "direct" ? "direct" : "proxy", function () { bridge("ensure", function () { status(); }); });
    }
  }

  /* ---------------- limit detection: fetch bodies only, hard throttled ---------------- */
  var LIMIT_RE = new RegExp([
    "free usage limit", "free limit", "usage limit", "limit reached", "rate.?limit",
    "too many requests", "error code: ?1015", "status 429", "insufficient_quota",
    "quota exceeded", "upgrade your plan", "add credits", "out of credits", "plan limit",
    "ใช้ข้อความฟรี", "โควตา", "ครบโควตา", "ถึงขีดจำกัด", "รีเซ็ตเวลา", "อัปเกรด", "เติมเครดิต", "เครดิตหมด"
  ].join("|"), "i");

  if (!window.__ocBarFetch) {
    window.__ocBarFetch = true;
    var of = window.fetch;
    window.fetch = function (input, init) {
      var u = typeof input === "string" ? input : (input && input.url) || "";
      var m = ((init && init.method) || (input && input.method) || "GET").toUpperCase();
      var sidM = u.match(/(ses_[A-Za-z0-9]+)/);
      if (sidM) LS.set("oc.lastSession", JSON.stringify(sidM[1]));
      if (m === "POST" && /\/session\/ses_/.test(u)) LS.set("oc.lastSendUrl", u);
      return of.call(window, input, init).then(function (r) {
        if (N_ERR && (r.status >= 500 || r.status === 402)) notify("OpenCode: มีปัญหา", "HTTP " + r.status, "ocb_err" + r.status);
        try {
          var ct = (r.headers && r.headers.get && r.headers.get("content-type")) || "";
          if (AUTO && /json|text/.test(ct)) {
            r.clone().text().then(function (t) {
              if (t && LIMIT_RE.test(t)) onLimit(t);
            }).catch(function () {});
          }
        } catch (e) {}
        return r;
      }, function (e) { if (N_ERR) notify("OpenCode: เน็ตหลุด", String(e && e.message).slice(0, 90), "ocb_net"); throw e; });
    };
  }

  /* opencode's own "Go" paywall is an ACCOUNT limit (resets at a wall-clock time),
     so rotating the IP cannot clear it. What we can do is unblock the UI: close the
     modal and tell the user to switch provider. */
  var GO_PAYWALL = /(สมัคร\s*Go|ขีดจำกัดฟรี|เชื่อมต่อผู้ให้บริการ|sign up for Go|free limit reached)/i;
  var lastDismiss = 0;
  function dismissPaywall() {
    if (Date.now() - lastDismiss < 5000) return;
    lastDismiss = Date.now();
    var closed = false;
    var btns = document.querySelectorAll('button, [role="button"]');
    for (var i = 0; i < btns.length; i++) {
      var t = (btns[i].textContent || "").trim();
      var a = (btns[i].getAttribute("aria-label") || "").toLowerCase();
      if (/^(✕|×|x|ปิด|close|dismiss)$/i.test(t) || a.indexOf("close") >= 0) {
        try { btns[i].click(); closed = true; break; } catch (e) {}
      }
    }
    if (!closed) {
      try { document.dispatchEvent(new KeyboardEvent("keydown", { key: "Escape", keyCode: 27, bubbles: true })); } catch (e) {}
    }
    notify("OpenCode: ติดลิมิตบัญชี", "ลิมิต 'Go' เป็นรายบัญชี (รีเซ็ตตามเวลา) — หมุน IP ไม่ช่วย ต้องเปลี่ยน provider หรือรอ", "ocb_go");
    say("ลิมิตนี้เป็นของบัญชี (Go) ไม่ใช่ IP\n- รอถึงเวลารีเซ็ต หรือ\n- เปลี่ยน provider: More → Providers (ใส่คีย์ของคุณเอง)");
  }

  var lastLimit = 0;
  function onLimit(txt) {
    if (txt && GO_PAYWALL.test(txt)) { dismissPaywall(); return; }
    if (!AUTO) return;
    if (Date.now() - lastLimit < COOLDOWN_MS) return;
    lastLimit = Date.now();
    notify("OpenCode: ถึงลิมิต", "หมุน IP แล้วจะส่ง continue ให้เอง", "ocb_limit");
    rotate("limit");
  }

  /* done-watcher: notify when a long run ends */
  var inflight = 0, wasBusy = false, busyAt = 0;
  (function wrapCount() {
    var f = window.fetch;
    window.fetch = function () {
      inflight++;
      return f.apply(this, arguments).then(function (r) { inflight--; return r; },
        function (e) { inflight--; throw e; });
    };
  })();
  setInterval(function () {
    var busy = inflight > 0 || !!document.querySelector('[aria-label*="Stop" i], button[title*="Stop" i]');
    if (busy && !wasBusy) busyAt = Date.now();
    if (!busy && wasBusy && N_FIN && Date.now() - busyAt > 4000) {
      notify("OpenCode: ทำงานเสร็จแล้ว", "ใช้เวลา " + Math.round((Date.now() - busyAt) / 1000) + " วิ", "ocb_done");
    }
    wasBusy = busy;
  }, 2500);

  function install() {
    if (!document.body) return setTimeout(install, 300);
    try { buildUI(); } catch (e) { console.error("ocb install", e); setTimeout(install, 800); }
  }
  function buildUI() {
    document.body.appendChild(toggle);
    document.body.appendChild(back);
    document.body.appendChild(bar);
    document.body.appendChild(sheet);
    document.body.appendChild(toast);
    function cls(id, k, v) { var n = document.getElementById(id); if (n && n.classList) n.classList.toggle(k, v); }
    cls("ocb-auto", "on", AUTO);
    cls("ocb-cont", "act", AUTO_CONT);
    cls("ocb-n-fin", "act", N_FIN);
    cls("ocb-n-err", "act", N_ERR);
    bar.classList.toggle("hidden", BAR_HIDDEN);
    toggle.textContent = BAR_HIDDEN ? "\u2261" : "\u2715";
    place();
    setTimeout(function () { bridge("ensure", function () { status(); }); }, 1200);
  }
  install();
})();
