/* OC_BAR_V4 — 1:1 port of OpenCode Infinite's bar/sheets (source: raidtech/opencode-rune-
   infinite-android ui/InfiniteUi.kt + engine/InfiniteController.kt) with the runtime of this
   app (Bionic userspace). Verified facts taken from the real source:
     • bar items/weights : New session 1.0 · Change IP 1.0 · Auto-rotate 1.2 · More
     • Sheet enum        : None · Providers · Settings · Status · Agents
     • modes (core)      : AUTO WARP TOR PROXY SOCKS MULLVAD WINDSCRIBE PSIPHON LANTERN URNETWORK NONE
     • limit detection   : error code "provider.free-limit" (fresh 60s)
     • resume            : run "/goal resume" (opt-in autoResumeGoal), AUTO_RESUME_TEXT as fallback
     • after rotation    : bump a `rotation` key -> the composer/chat is rebuilt (Infinite does this
                           in changeIp() so a stored free-limit state is dropped)
   Palette = Pal (bgBase #0a0a0a, layer1 #161616, layer2 #1f1f1f, border #2e2e2e, text #ededed,
   muted #a3a3a3, faint #7c7c7c, accent #8aa9ff, success #57d68a, warning #e8b44c, danger #e36a6a)
*/
(function () {
  if (window.__ocBar) return;
  window.__ocBar = true;

  var BR = window.Android || null;
  var K = {
    auto: "oc.auto", autoResume: "oc.autoResumeGoal", fast: "oc.fast", forever: "oc.rotateForever",
    attempts: "oc.attempts", country: "oc.country", rotateUrl: "oc.rotateUrl", vpn: "oc.vpnLocations",
    socks: "oc.socks", engine: "oc.warpEngine", stable: "oc.warpStable", verbose: "oc.verbose",
    allModes: "oc.allModes", fin: "oc.n.fin", err: "oc.n.err", bar: "oc.barHidden",
    deepai: "oc.deepaiKey", omniUrl: "oc.omniUrl", omniKey: "oc.omniKey", agents: "oc.agentsMd", agentsOn: "oc.agentsOn"
  };
  var LS = {
    g: function (k, d) { try { var v = localStorage.getItem(k); return v === null ? d : v; } catch (e) { return d; } },
    s: function (k, v) { try { localStorage.setItem(k, v); } catch (e) {} }
  };
  var MODES = [["AUTO", "Auto"], ["WARP", "WARP"], ["TOR", "Tor"], ["PROXY", "Proxy"], ["SOCKS", "SOCKS5"],
    ["MULLVAD", "Mullvad"], ["WINDSCRIBE", "Windscribe"], ["PSIPHON", "Psiphon"],
    ["LANTERN", "Lantern"], ["URNETWORK", "URnetwork"], ["NONE", "None"]];
  var MODE_LABEL = {}; MODES.forEach(function (m) { MODE_LABEL[m[0]] = m[1]; });

  var S = {
    auto: LS.g(K.auto, "1") === "1", autoResume: LS.g(K.autoResume, "1") === "1",
    fast: LS.g(K.fast, "1") === "1", forever: LS.g(K.forever, "0") === "1",
    attempts: parseInt(LS.g(K.attempts, "25"), 10), country: LS.g(K.country, ""), rotateUrl: LS.g(K.rotateUrl, ""),
    vpn: LS.g(K.vpn, ""), socks: LS.g(K.socks, ""), engine: LS.g(K.engine, "builtin"),
    stable: LS.g(K.stable, "0") === "1", verbose: LS.g(K.verbose, "0") === "1",
    allModes: LS.g(K.allModes, "0") === "1", fin: LS.g(K.fin, "1") === "1", err: LS.g(K.err, "1") === "1",
    barHidden: LS.g(K.bar, "0") === "1", mode: LS.g("oc.mode", "WARP"),
    agentsOn: LS.g(K.agentsOn, "0") === "1"
  };
  function set(k, v) { S[k] = v; LS.s(K[k], typeof v === "boolean" ? (v ? "1" : "0") : String(v)); }

  /* ------------------------------------------------------------------ bridge */
  function bridge(action, cb) {
    if (!BR || !BR.ocWarp) { if (cb) cb("no bridge"); return; }
    if (BR.ocWarpAsync) {
      BR.ocWarpAsync(action);
      var t0 = Date.now(), iv = setInterval(function () {
        var r = String(BR.ocWarpPoll ? BR.ocWarpPoll() : "");
        if (r !== "running" && r !== "\u2026") { clearInterval(iv); if (cb) cb(r); }
        else if (Date.now() - t0 > 90000) { clearInterval(iv); if (cb) cb("timeout"); }
      }, 800);
      return;
    }
    var o = ""; try { o = String(BR.ocWarp(action) || ""); } catch (e) { o = "err"; }
    if (cb) cb(o);
  }
  function notify(t, b, tag) { try { if (BR && BR.postNotification) BR.postNotification(t, b, tag); } catch (e) {} }

  /* --------------------------------------------- rotation core (Infinite parity) */
  var HOPPING = false, LAST_HOP = 0, STREAK = 0, LOCKED_UNTIL = 0, LIMIT_AT = 0;
  var COOLDOWN = 30000, STREAK_MAX = 10, LOCK_MS = 180000, LIMIT_FRESH = 60000; // LIMIT_FRESH_MS from mod.rs
  function usedIps() { try { return JSON.parse(LS.g("oc.usedIps", "[]")); } catch (e) { return []; } }
  function markUsed(ip) {
    if (!ip) return;
    var list = usedIps().filter(function (x) { return x !== ip; });
    list.unshift(ip); list = list.slice(0, 60);
    LS.s("oc.usedIps", JSON.stringify(list));
  }
  function isUsed(ip) { return usedIps().indexOf(ip) >= 0; }

  var AUTO_RESUME_TEXT = "The free usage limit was hit. The IP has been changed and the limit is gone. " +
    "Continue the previous request from where it stopped, without repeating completed work.";

  function sid() {
    var m = location.pathname.match(/(ses_[A-Za-z0-9]+)/) || location.href.match(/(ses_[A-Za-z0-9]+)/);
    if (m) return m[1];
    return LS.g("oc.lastSession", "") || null;
  }
  var PROBE_MODEL = "deepseek-v4.1-flash-free";   // mod.rs: PROBE_MODEL = opencode/deepseek-v4.1-flash-free
  var PROBE_TEXT = "ping";

  var warnedSame = false;
  function egress(cb) {
    // Java-side check first: independent of the oc-warp version installed in the prefix
    if (BR && BR.ocEgress) {
      try {
        var raw = String(BR.ocEgress() || "");
        var p1 = (raw.match(/proxy=(\S*)/) || [])[1] || "";
        var d1 = (raw.match(/direct=(\S*)/) || [])[1] || "";
        if (p1 && p1.indexOf("err") !== 0 && d1 && d1.indexOf("err") !== 0) {
          LS.s("oc.trace", raw);
          if (p1 === d1 && !warnedSame) {
            warnedSame = true;
            say("⚠ proxy = direct (" + p1 + ")\nengine ไม่ผ่าน WARP → Restart engine");
            notify("OpenCode: tunnel ไม่ทำงาน", "IP proxy = IP ตรง (" + p1 + ")", "ocb_same");
          }
          return cb(p1);
        }
      } catch (e) {}
    }
    bridge("trace", function (out) {
      var t = String(out || "");
      var px = (t.match(/proxy\s*:\s*(\S+)/) || [])[1] || "";
      var dr = (t.match(/direct\s*:\s*(\S+)/) || [])[1] || "";
      if (px && dr && px === dr && !warnedSame) {
        warnedSame = true;
        say("⚠ proxy กับ direct ได้ IP เดียวกัน (" + px + ")\nengine อาจไม่ผ่าน WARP → กด Fix / Reset limit → Restart engine");
        notify("OpenCode: tunnel ไม่ทำงาน", "IP ผ่าน proxy = IP ตรง (" + px + ")", "ocb_same");
      }
      cb(px);
    });
  }

  function jfetch(url, opt) {
    return fetch(url, opt).then(function (r) {
      return r.text().then(function (t) {
        var j = null;
        try { j = t ? JSON.parse(t) : null; } catch (e) { j = null; }
        return { ok: r.ok, status: r.status, text: t || "", json: j };
      });
    });
  }

  // The app's own server answers on both "/session" and "/api/session" depending on build,
  // and an empty body used to blow up JSON.parse (that was the "Unexpected end of JSON"
  // probe error). Try both bases and never throw.
  function newSession(cb, bases) {
    bases = bases || ["/session", "/api/session"];
    if (!bases.length) return cb(null);
    jfetch(bases[0], { method: "POST", credentials: "same-origin",
      headers: { "Content-Type": "application/json" }, body: "{}" })
      .then(function (r) {
        var id = r.json && (r.json.id || r.json.sessionID || (r.json.session && r.json.session.id));
        if (id) return cb({ id: id, base: bases[0] });
        return newSession(cb, bases.slice(1));
      })
      .catch(function () { newSession(cb, bases.slice(1)); });
  }

  function probe(cb) {
    newSession(function (sess) {
      if (!sess) return cb("no-session", "");
      jfetch(sess.base + "/" + sess.id + "/message", {
        method: "POST", credentials: "same-origin", headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ providerID: "opencode", modelID: PROBE_MODEL,
          parts: [{ type: "text", text: PROBE_TEXT }] })
      }).then(function (r) {
        jfetch(sess.base + "/" + sess.id, { method: "DELETE", credentials: "same-origin" }).catch(function () {});
        var t = r.text || "";
        var limited = LIMIT_RE.test(t) || /provider\.free-limit/.test(t) || r.status === 402;
        if (!t && !r.ok) return cb("empty", "status " + r.status);
        cb(limited ? "limit" : "ok", t.slice(0, 160));
      }).catch(function (e) { cb("error", String(e && e.message)); });
    });
  }

  function reviveTunnel(cb) {
    bridge("ensure", function () { setTimeout(function () { measureOnce(cb); }, 1500); });
  }
  function ensureTunnel(cb) {
    bridge("ensure", function (out) {
      var t = String(out || "").trim();
      pushDiag("ensure: " + t.replace(/\s+/g, " ").slice(0, 200));
      poolDiag();
      if (!/ok|up/i.test(t)) bridge("start", function (o2) {
        pushDiag("start: " + String(o2 || "").replace(/\s+/g, " ").slice(0, 200));
        if (cb) cb();
      });
      else if (cb) cb();
    });
  }

  function poolDiag() {
    try {
      if (BR && BR.ocPool) pushDiag("pool: " + String(BR.ocPool() || "").slice(0, 400));
    } catch (e) {}
  }

  function measureOnce(cb) {
    if (BR && BR.ocEgressAsync) {
      BR.ocEgressAsync();
      var t0 = Date.now();
      var iv = setInterval(function () {
        var raw = String(BR.ocEgressPoll ? BR.ocEgressPoll() : "");
        if (raw && raw !== "running") { clearInterval(iv); pushDiag("egress:" + raw); cb(raw.indexOf("proxy=err") === 0 ? "" : raw); }
        else if (Date.now() - t0 > 25000) { clearInterval(iv); cb(""); }
      }, 500);
      return;
    }
    cb("");
  }

  function rotate(reason, cb) {
    if (HOPPING) return;
    if (Date.now() < LOCKED_UNTIL) { say("พักอยู่: หมุน " + STREAK + " ครั้ง — รออีก " + Math.ceil((LOCKED_UNTIL - Date.now()) / 1000) + " วิ"); return; }
    if (Date.now() - LAST_HOP < COOLDOWN) { say("คูลดาวน์ " + Math.ceil((COOLDOWN - (Date.now() - LAST_HOP)) / 1000) + " วิ"); return; }

    HOPPING = true; LAST_HOP = Date.now(); STREAK++;
    setDot("busy");
    // docs/versions/rune.md: "up to Attempts (15 by default, 15 to 50 in Settings)"
    var cap = Math.max(3, Math.min(parseInt(S.attempts, 10) || 15, 15));
    var tries = 0;
    say("Change IP (" + reason + ") · สูงสุด " + cap + " ครั้ง");
    measureOnce(function (r) {
      if (!r) {
        say("tunnel ไม่ตอบ → กำลังเปิดใหม่");
        ensureTunnel(function () { measureOnce(function (r2) {
          if (!r2) { say("tunnel ยังไม่ขึ้น — ดู diag/tunnel.log"); HOPPING = false; setDot("bad"); if (cb) cb(false); return; }
          startRotation();
        }); });
      }
      else startRotation();
    });

    function startRotation() {

    function verify(n) {
      probe(function (state, detail) {
        if (state === "ok") {
          HOPPING = false; STREAK = 0; setDot("ok");
          say("probe: ตอบปกติ → ใช้ IP ใหม่ได้ (ครั้งที่ " + n + ")");
          pushDiag("probe-ok");
          HOPPING = false;
          try { sessionStorage.setItem("oc.keepResume", "1"); } catch (e) {}
          reloadChat(true);
          if (cb) cb(true);
          return;
        }
        if (state === "error" || state === "empty" || state === "no-session") {
          // probe unavailable: fall back to "did the exit change?" instead of stopping at try 1
          if (n >= cap) {
            HOPPING = false; setDot("bad");
            say("probe ใช้ไม่ได้ (" + state + ") และหมุนครบ " + n + "/" + cap);
            if (S.autoResume) resumeGoal(false);
            if (cb) cb(false);
            return;
          }
          say("probe ใช้ไม่ได้ (" + state + ") → หมุนต่อ (" + n + "/" + cap + ")");
          LAST_HOP = 0;
          setTimeout(step, 1200);
          return;
        }
        if (n >= cap) {
          HOPPING = false; setDot("bad");
          if (n >= 3) {
            LOCKED_UNTIL = Date.now() + LOCK_MS; STREAK = 0;
            notify("OpenCode: พักการหมุน", "หมุน " + n + " ครั้งยังตอบ limit — พัก 3 นาที", "ocb_pause");
          }
          say("probe: " + state + (detail ? "\n" + detail : "") + "\n→ หยุดที่ครั้งที่ " + n + "/" + cap);
          if (S.autoResume) resumeGoal(false);
          if (cb) cb(false);
          return;
        }
        say("probe: ยังตอบ limit → หมุนต่อ (" + n + "/" + cap + ")");
        LAST_HOP = 0;
        setTimeout(step, 1200);
      });
    }

    function measure(cb) {
      function parse(raw) {
        var p = (raw.match(/proxy=([^ \t]*)/) || [])[1] || "";
        var d = (raw.match(/direct=([^ \t]*)/) || [])[1] || "";
        return { proxy: (p === "running" || p.indexOf("err") === 0) ? "" : p, direct: d, raw: raw };
      }
      if (BR && BR.ocEgressAsync) {
        BR.ocEgressAsync();
        var t0 = Date.now();
        var iv = setInterval(function () {
          var raw = String(BR.ocEgressPoll ? BR.ocEgressPoll() : "");
          if (raw && raw !== "running") {
            clearInterval(iv);
            var r = parse(raw);
            pushDiag("egress:" + raw);
            cb(r.proxy);
          } else if (Date.now() - t0 > 25000) {
            clearInterval(iv);
            cb("");
          }
        }, 500);
        return;
      }
      if (BR && BR.ocEgress) {
        try { var r2 = parse(String(BR.ocEgress() || "")); pushDiag("egress:" + r2.raw); return cb(r2.proxy); } catch (e) {}
      }
      cb("");
    }

    var beforeIp = "";

    function step() {
      tries++;
      bridge("hop", function (out) {
        var txt = String(out || "");
        if (S.verbose || tries === 1) say(txt.trim());
        measure(function (after) {
          var changed = !!after && after !== beforeIp;
          pushDiag("hop#" + tries + " " + (changed ? "NEW " : "SAME ") + beforeIp + "->" + after);
          if (!changed) {
            if (tries >= cap) {
              HOPPING = false; setDot("bad");
              say("หมุน " + tries + " ครั้งแล้ว IP ออกไม่เปลี่ยน (" + (after || "?") + ")");
              if (S.autoResume) resumeGoal(false);
              if (cb) cb(false);
              return;
            }
            say("IP ออกยังเดิม (" + (after || "?") + ") → หมุนต่อ " + tries + "/" + cap);
            LAST_HOP = 0;
            return setTimeout(step, 1500);
          }
          if (beforeIp || !beforeIp) beforeIp = after;
          markUsed(after);
          verify(tries);
        });
      });
    }

      measure(function (ip0) { beforeIp = ip0; step(); });
    }   // end startRotation()
  }

  function canReload() {
    try {
      var t = parseInt(sessionStorage.getItem("oc.lastReloadAt") || "0", 10);
      return Date.now() - t > 25000;
    } catch (e) { return true; }
  }
  function reloadChat(okNew) {
    if (!okNew && !canReload()) { say("ข้ามการ reload (เพิ่งโหลดไป)"); return; }
    // Infinite bumps `rotation` after newIp() so the chat/composer is rebuilt and a stored
    // free-limit state is dropped. In a WebView the equivalent is a fresh load.
    if (S.verbose) say("rotation++ → rebuild chat");
    try { sessionStorage.setItem("oc.keepResume", "1"); } catch (e) {}
    try { sessionStorage.setItem("oc.lastReloadAt", String(Date.now())); } catch (e) {}
    setTimeout(function () { location.reload(); }, okNew ? 600 : 0);
  }
  function abortStale(cb) {
    var s = sid();
    if (!s) return cb && cb();
    var bases = ["/session/", "/api/session/"];
    (function attempt(i) {
      if (i >= bases.length) { pushDiag("abort: none"); return cb && cb(); }
      fetch(bases[i] + s + "/abort", { method: "POST", credentials: "same-origin",
        headers: { "Content-Type": "application/json" }, body: "{}" })
        .then(function (r) {
          pushDiag("abort:" + bases[i] + " -> " + r.status);
          if (r.ok) { cb && cb(); } else { attempt(i + 1); }
        })
        .catch(function () { attempt(i + 1); });
    })(0);
  }

  function resumeGoal(rotated) {
    var s = sid();
    if (!s) return;
    fetch("/session/" + s + "/message", {
      method: "POST", credentials: "same-origin", headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ parts: [{ type: "text", text: "/goal resume" }] })
    }).then(function (r) {
      if (r.ok) { notify("OpenCode: /goal resume", "หมุน IP แล้ว สั่งงานเดิมต่อ", "ocb_goal"); return; }
      return fetch("/session/" + s + "/message", {
        method: "POST", credentials: "same-origin", headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ parts: [{ type: "text", text: AUTO_RESUME_TEXT }] })
      }).then(function () { notify("OpenCode: resume", "ส่งข้อความ continue แทน /goal", "ocb_txt"); });
    }).catch(function () { notify("OpenCode: resume ล้มเหลว", "เซิร์ฟเวอร์ยังไม่พร้อม", "ocb_fail"); });
  }
  function onLimit() {
    if (!S.auto) return;
    if (Date.now() - LIMIT_AT < LIMIT_FRESH) return;
    LIMIT_AT = Date.now();
    pushDiag("limit");
    notify("OpenCode: provider.free-limit", "หมุน IP + /goal resume", "ocb_limit");
    rotate("provider.free-limit");
  }

  /* --------------------------------------------------------------------- CSS */
  var css = `
  html.ocb-fit{--ocb-h:0px}
  html.ocb-fit #root{height:calc(100dvh - var(--ocb-h)) !important;min-height:0 !important}
  html.ocb-fit body{height:calc(100dvh - var(--ocb-h)) !important;overflow:hidden}
  #ocb{position:fixed;left:0;right:0;bottom:0;z-index:2147483000;background:#0d0d0d;
    border-top:0.5px solid #232323;font-family:ui-sans-serif,system-ui,sans-serif;transition:transform .2s;
    padding-bottom:env(safe-area-inset-bottom,0px)}
  #ocb.hidden{transform:translateY(110%)}
  #ocb .r1{display:flex;align-items:center;padding:6px 8px 0 12px;gap:8px}
  #ocb .r2{display:flex;align-items:center;padding:6px 12px;gap:6px}
  #ocb .chips{display:flex;gap:6px;flex:1;overflow-x:auto}
  #ocb .mchip{height:28px;padding:0 10px;border:0;border-radius:6px;background:#1f1f1f;color:#a3a3a3;
    font-size:12px;font-weight:500;display:flex;align-items:center}
  #ocb .mchip.act{background:#2c2c2c;color:#ededed}
  #ocb .pill{height:30px;padding:0 8px;border:0;border-radius:8px;background:#161616;
    display:flex;align-items:center;gap:6px;color:#a3a3a3;font-size:11px;font-weight:500}
  #ocb .pill i{width:7px;height:7px;border-radius:50%;background:#57d68a;display:block}
  #ocb .pill i.bad{background:#e36a6a}
  #ocb .pill i.wait{background:#e8b44c}
  #ocb button.b{height:32px;border:0;border-radius:6px;background:#1f1f1f;color:#ededed;font-size:12px;
    display:flex;align-items:center;justify-content:center;padding:0 8px}
  #ocb button.b.grow{flex:1}
  #ocb button.b.auto{flex:1.2}
  #ocb button.b.on{background:#1b2536;color:#8aa9ff}
  #ocb .line{color:#7c7c7c;font-size:11px;padding:4px 12px 7px;line-height:1.35;
    display:-webkit-box;-webkit-line-clamp:2;-webkit-box-orient:vertical;overflow:hidden}
  #ocb-toggle{position:fixed;left:6px;z-index:2147483006;width:26px;height:26px;border-radius:50%;
    border:1px solid #2e2e2e;background:rgba(22,22,22,.94);color:#a3a3a3;font-size:13px}
  #ocb-back{position:fixed;inset:0;background:rgba(0,0,0,.5);z-index:2147483001;display:none}
  #ocb-back.show{display:block}
  #ocb-sheet{position:fixed;left:0;right:0;bottom:0;z-index:2147483002;background:#161616;color:#ededed;
    border-top:1px solid #2e2e2e;border-radius:16px 16px 0 0;padding:10px 12px calc(14px + env(safe-area-inset-bottom,0px));
    max-height:76vh;overflow:auto;pointer-events:none;transform:translateY(102%);
    transition:transform .24s cubic-bezier(.22,.8,.24,1);font-family:ui-sans-serif,system-ui,sans-serif}
  #ocb-sheet.open{transform:none;pointer-events:auto}
  #ocb-sheet .grab{width:38px;height:4px;border-radius:2px;background:#3a3a3a;margin:2px auto 8px}
  #ocb-sheet h4{margin:12px 0 6px;font-size:11px;font-weight:600;letter-spacing:.06em;text-transform:uppercase;color:#7c7c7c}
  #ocb-sheet .chips{display:flex;flex-wrap:wrap;gap:6px}
  #ocb-sheet .chip{height:30px;padding:0 11px;border-radius:15px;border:1px solid #2e2e2e;background:#1f1f1f;
    color:#ededed;font-size:12px}
  #ocb-sheet .chip.act{border-color:#8aa9ff;color:#8aa9ff;background:rgba(138,169,255,.12)}
  #ocb-sheet .chip.warn{border-color:rgba(227,106,106,.55);color:#e36a6a}
  #ocb-sheet .row{display:flex;align-items:center;justify-content:space-between;gap:10px;padding:7px 0;
    border-bottom:1px solid rgba(255,255,255,.05)}
  #ocb-sheet .row span{font-size:13px}
  #ocb-sheet input,#ocb-sheet textarea{background:#0f0f0f;border:1px solid #2e2e2e;border-radius:8px;
    color:#ededed;font:12px/1.5 ui-monospace,monospace;padding:7px 9px;width:100%;box-sizing:border-box}
  #ocb-sheet .st{background:#1f1f1f;border:1px solid #2e2e2e;border-radius:10px;padding:9px 11px;
    font:12px/1.45 ui-monospace,monospace;white-space:pre-wrap;word-break:break-all}
  #ocb-x{position:absolute;right:12px;top:8px;width:28px;height:28px;border-radius:8px;border:1px solid #2e2e2e;
    background:#1f1f1f;color:#a3a3a3}
  #ocb-toast{position:fixed;left:10px;right:10px;z-index:2147483003;background:#0f0f0f;color:#ededed;
    border:1px solid #2e2e2e;border-radius:10px;padding:10px 12px;font:12px/1.55 ui-monospace,monospace;
    white-space:pre-wrap;max-height:34vh;overflow:auto;opacity:0;pointer-events:none;transition:opacity .18s}
  #ocb-toast.show{opacity:1;pointer-events:auto}
  `;
  var st = document.createElement("style"); st.textContent = css; document.head.appendChild(st);

  /* ------------------------------------------------------------------- nodes */
  var toggle = document.createElement("button"); toggle.id = "ocb-toggle"; toggle.textContent = "\u2261";
  var bar = document.createElement("div"); bar.id = "ocb";
  bar.innerHTML =
    '<div class="r1"><div class="chips"><button class="mchip act" id="ocb-modechip">WARP</button></div>' +
    '<button class="pill" id="ocb-pill"><i id="ocb-dot"></i><span id="ocb-pillword">Checking</span></button></div>' +
    '<div class="r2">' +
    '<button class="b grow" id="ocb-new">New session</button>' +
    '<button class="b grow" id="ocb-ip">Change IP</button>' +
    '<button class="b auto" id="ocb-auto">Auto-rotate</button>' +
    '<button class="b" id="ocb-more" style="flex:0 0 40px">\u22EF</button>' +
    '</div>' +
    '<div class="line" id="ocb-line">WARP</div>';
  var back = document.createElement("div"); back.id = "ocb-back";
  var sheet = document.createElement("div"); sheet.id = "ocb-sheet";
  var toast = document.createElement("div"); toast.id = "ocb-toast";

  var dotState = "", dotAt = 0;
  function setDot(state) {
    var dot = document.getElementById("ocb-dot"), word = document.getElementById("ocb-pillword");
    if (!dot) return;
    if (state === dotState) return;
    if (Date.now() - dotAt < 1200 && state === "busy") return;
    dotState = state; dotAt = Date.now();
    dot.className = state === "ok" ? "" : state === "busy" ? "wait" : "bad";
    if (word) word.textContent = state === "ok" ? (S.mode === "NONE" ? "Direct" : "Connected")
      : state === "busy" ? "Changing" : "Offline";
  }
  function paint() {
    var ip = LS.g("oc.ip", "");
    var chip = document.getElementById("ocb-modechip");
    if (chip) { chip.textContent = MODE_LABEL[S.mode] || S.mode; chip.classList.add("act"); }
    var dot = document.getElementById("ocb-dot"), word = document.getElementById("ocb-pillword");
    var up = !!ip;
    if (dot) dot.className = up ? "" : "bad";
    if (word) word.textContent = up ? (S.mode === "NONE" ? "Direct" : "Connected") : "Checking";
    var line = document.getElementById("ocb-line");
    if (line) line.textContent = [MODE_LABEL[S.mode] || S.mode, ip, STREAK ? "streak " + STREAK : ""].filter(Boolean).join(" · ");
    var ab = document.getElementById("ocb-auto");
    if (ab) ab.classList.toggle("on", S.auto);
  }

  function pushDiag(tag) {
    try {
      var blob = JSON.stringify({
        t: new Date().toISOString(), tag: tag || "", mode: S.mode, auto: S.auto,
        autoResume: S.autoResume, attempts: S.attempts, ip: LS.g("oc.ip", ""),
        used: usedIps().slice(0, 10), streak: STREAK, locked: Date.now() < LOCKED_UNTIL,
        hopped: LAST_HOP ? new Date(LAST_HOP).toISOString() : "", dot: dotState,
        trace: LS.g("oc.trace", ""), sid: sid() || "",
        url: location.pathname, barHidden: S.barHidden
      });
      var payload = "diag:" + btoa(unescape(encodeURIComponent(blob)));
      if (BR && BR.ocWarpAsync) BR.ocWarpAsync(payload);
      else if (BR && BR.ocWarp) BR.ocWarp(payload);
    } catch (e) {}
  }

  function say(m) {
    toast.textContent = m; toast.classList.add("show"); place();
    clearTimeout(say._t); say._t = setTimeout(function () { toast.classList.remove("show"); }, 9000);
  }

  /* ------------------------------------------------------------------ sheets */
  var OPEN = null;
  function sheetHTML() {
    var h = ['<div class="grab"></div><button id="ocb-x">\u2715</button>'];
    if (OPEN === "connection") {
      h.push('<h4>Connection</h4><div class="chips">');
      (S.allModes ? MODES : [["WARP", "WARP"], ["AUTO", "Auto"], ["NONE", "None"]]).forEach(function (m) {
        h.push('<button class="chip' + (S.mode === m[0] ? " act" : "") + '" data-mode="' + m[0] + '">' + m[1] + "</button>");
      });
      h.push('</div><h4>Actions</h4><div class="chips">' +
        '<button class="chip" id="ocb-fix">Fix connection</button>' +
        '<button class="chip" id="ocb-recheck">Re-check</button>' +
        '<button class="chip act" id="ocb-open-fix">Fix / Reset limit</button></div>');
      h.push('<div class="st" style="margin-top:10px">IP: ' + (LS.g("oc.ip", "—")) + "\nmode: " + S.mode + "</div>");
      if (S.verbose) h.push('<div class="st" style="margin-top:8px">streak=' + STREAK + " attempts=" + S.attempts + " engine=" + S.engine + "</div>");
    } else if (OPEN === "settings") {
      h.push('<h4>Rotation</h4>');
      h.push(row("Fast rotation", "fast", S.fast));
      h.push(row("Rotate forever", "forever", S.forever));
      h.push(row("Resume the session after a limit", "autoResume", S.autoResume));
      h.push('<div style="margin:8px 0"><label style="font-size:12px;color:#a3a3a3">Attempts (15–50)</label>' +
        '<input id="ocb-attempts" type="number" min="15" max="50" value="' + S.attempts + '"></div>');
      h.push('<div style="margin:8px 0"><label style="font-size:12px;color:#a3a3a3">Country (two letters, empty for any)</label>' +
        '<input id="ocb-country" value="' + esc(S.country) + '"></div>');
      h.push('<div style="margin:8px 0"><label style="font-size:12px;color:#a3a3a3">Rotate URL (optional)</label>' +
        '<input id="ocb-rurl" value="' + esc(S.rotateUrl) + '"></div>');
      h.push('<h4>WARP engine</h4><div class="chips">');
      [["auto", "Automatic"], ["builtin", "Built-in"], ["client", "Cloudflare app"]].forEach(function (e) {
        h.push('<button class="chip' + (S.engine === e[0] ? " act" : "") + '" data-engine="' + e[0] + '">' + e[1] + "</button>");
      });
      h.push("</div>");
      h.push(row("WARP stable", "stable", S.stable));
      h.push('<h4>Advanced</h4>');
      h.push('<div style="margin:8px 0"><label style="font-size:12px;color:#a3a3a3">SOCKS5 servers (one per line)</label>' +
        '<textarea id="ocb-socks" rows="2">' + esc(S.socks) + "</textarea></div>");
      h.push('<div style="margin:8px 0"><label style="font-size:12px;color:#a3a3a3">VPN locations (comma separated)</label>' +
        '<textarea id="ocb-vpn" rows="2">' + esc(S.vpn) + "</textarea></div>");
      h.push(row("Verbose status", "verbose", S.verbose));
      h.push(row("Show every mode in the bar", "allModes", S.allModes));
      h.push('<h4>Notifications</h4>');
      h.push(row("ทำงานเสร็จ", "fin", S.fin));
      h.push(row("มีปัญหา", "err", S.err));
      h.push('<div style="display:flex;gap:8px;margin-top:12px">' +
        '<button class="chip act" id="ocb-save" style="flex:1;height:34px">Save</button>' +
        '<button class="chip" id="ocb-test" style="flex:1;height:34px">ทดสอบแจ้งเตือน</button></div>');
    } else if (OPEN === "providers") {
      h.push('<h4>DeepAI</h4>');
      h.push('<input id="ocb-deepai" placeholder="DeepAI API key (leave empty to keep)" value="' + esc(LS.g(K.deepai, "")) + '">');
      h.push('<div class="chips" style="margin-top:8px"><button class="chip" id="ocb-dsign">Sign in with DeepAI</button></div>');
      h.push('<h4>OmniRoute</h4><input id="ocb-omniurl" placeholder="OmniRoute base URL" value="' + esc(LS.g(K.omniUrl, "")) + '">');
      h.push('<div style="height:6px"></div><input id="ocb-omnikey" placeholder="OmniRoute API key (leave empty to keep)" value="' + esc(LS.g(K.omniKey, "")) + '">');
      h.push('<div class="chips" style="margin-top:10px"><button class="chip act" id="ocb-psave">Save</button>' +
        '<button class="chip" id="ocb-pdiag">Copy diagnostics</button></div>');
    } else if (OPEN === "status") {
      h.push('<h4>Status</h4><div class="st">' +
        "mode: " + MODE_LABEL[S.mode] + "\nIP: " + LS.g("oc.ip", "—") +
        "\nstreak: " + STREAK + "\nlocked: " + (Date.now() < LOCKED_UNTIL ? Math.ceil((LOCKED_UNTIL - Date.now()) / 1000) + "s" : "no") +
        "\nbridge: " + (BR && BR.ocWarp ? "ok" : "missing") + "</div>");
      h.push('<div class="chips" style="margin-top:10px"><button class="chip" id="ocb-fix2">Fix connection</button>' +
        '<button class="chip" id="ocb-recheck2">Re-check</button></div>');
    } else if (OPEN === "fix") {
      h.push('<h4>Fix / Reset limit</h4><div class="st" id="ocb-diag">กำลังตรวจ…</div>');
      h.push('<div class="chips" style="margin-top:10px">' +
        '<button class="chip act" id="ocb-do-trace">ตรวจ egress (proxy vs direct)</button>' +
        '<button class="chip" id="ocb-do-hop">หมุน IP + ตรวจซ้ำ</button></div>');
      h.push('<div class="chips" style="margin-top:6px">' +
        '<button class="chip" id="ocb-do-restart">Restart engine</button>' +
        '<button class="chip warn" id="ocb-do-clear">ล้างสถานะลิมิตของ UI</button></div>');
      h.push('<div style="font-size:11px;color:#7c7c7c;line-height:1.6;margin-top:8px">' +
        'ถ้า egress(proxy) ≠ direct = tunnel ทำงาน (ลิมิตน่าจะเป็นราย IP)<br>' +
        'ถ้า egress เท่ากัน = engine ไม่ผ่าน proxy → กด Restart engine<br>' +
        'ถ้าหมุนแล้วยังขึ้น “สมัคร Go” = ลิมิตบัญชี (ต้องเปลี่ยน provider/บัญชี)</div>');
    } else if (OPEN === "agents") {
      h.push('<h4>Auto JB</h4>');
      h.push(row("Auto JB is " + (S.agentsOn ? "on" : "off"), "agentsOn", S.agentsOn));
      h.push('<div style="margin:8px 0"><label style="font-size:12px;color:#a3a3a3">Jailbreak prompt (AGENTS.md)</label>' +
        '<textarea id="ocb-agents" rows="6">' + esc(LS.g(K.agents, "")) + "</textarea></div>");
      h.push('<div style="font-size:11px;color:#7c7c7c">' + LS.g(K.agents, "").length + " / 12000 characters</div>");
      h.push('<div class="chips" style="margin-top:10px"><button class="chip act" id="ocb-asave">Save</button>' +
        '<button class="chip" id="ocb-areset">Reset</button></div>');
    }
    return h.join("");
  }
  function row(label, key, val) {
    return '<div class="row"><span>' + label + '</span><button class="chip' + (val ? " act" : "") +
      '" data-toggle="' + key + '">' + (val ? "ON" : "OFF") + "</button></div>";
  }
  function esc(s) { return String(s == null ? "" : s).replace(/"/g, "&quot;").replace(/</g, "&lt;"); }

  function openSheet(which) {
    if (S.barHidden) return;
    OPEN = which; sheet.innerHTML = sheetHTML();
    sheet.classList.add("open"); back.classList.add("show");
  }
  function closeSheet() {
    OPEN = null; sheet.classList.remove("open"); sheet.style.transform = ""; back.classList.remove("show");
  }
  function render() { if (OPEN) sheet.innerHTML = sheetHTML(); }

  var lastH = -1;
  function place() {
    var barH = bar.getBoundingClientRect().height || 92;
    var h = S.barHidden ? 0 : barH;
    document.documentElement.classList.add("ocb-fit");
    if (h === lastH) return;               // only touch layout when the height really changed
    lastH = h;
    document.documentElement.style.setProperty("--ocb-h", h + "px");
    bar.style.bottom = "0px";
    toggle.style.bottom = (S.barHidden ? 8 : barH + 8) + "px";
    toast.style.bottom = ((S.barHidden ? 40 : barH + 34)) + "px";
    // the web UI measures its own viewport; re-dispatch a resize so it re-lays out
    try { window.dispatchEvent(new Event("resize")); } catch (e) {}
  }
  setInterval(place, 1500);

  /* ------------------------------------------------------------------- events */
  document.addEventListener("click", function (ev) {
    try { route(ev); } catch (e) { console.error("ocb", e); }
  });
  function route(ev) {
    if (ev.target === back) { closeSheet(); return; }
    var el = ev.target.closest && ev.target.closest("button, .chip");
    if (!el) return;
    var id = el.id || "", mode = el.getAttribute("data-mode"), eng = el.getAttribute("data-engine"), tg = el.getAttribute("data-toggle");

    if (id === "ocb-toggle") {
      S.barHidden = !S.barHidden; LS.s(K.bar, S.barHidden ? "1" : "0");
      bar.classList.toggle("hidden", S.barHidden); toggle.textContent = S.barHidden ? "\u2261" : "\u2715";
      if (S.barHidden) closeSheet(); place();
    } else if (id === "ocb-more") { OPEN ? closeSheet() : openSheet("connection"); }
    else if (id === "ocb-x") closeSheet();
    else if (id === "ocb-modechip") openSheet("connection");
    else if (id === "ocb-pill") openSheet("status");
    else if (id === "ocb-open-fix") { openSheet("fix"); diag(); }
    else if (id === "ocb-new") newSession();
    else if (id === "ocb-ip") rotate("manual");
    else if (id === "ocb-auto") { S.auto = !S.auto; LS.s(K.auto, S.auto ? "1" : "0"); el.classList.toggle("on", S.auto); say("Auto-rotate: " + (S.auto ? "ON" : "OFF")); }
    else if (id === "ocb-save") saveSettings();
    else if (id === "ocb-test") { notify("OpenCode: ทดสอบ", "ถ้าเห็นข้อความนี้ ระบบแจ้งเตือนทำงาน", "ocb_test"); say("ส่งทดสอบแล้ว"); }
    else if (id === "ocb-fix" || id === "ocb-fix2") { bridge("stop", function () { bridge("ensure", function (o) { say("Fix connection: " + String(o).trim()); }); }); }
    else if (id === "ocb-recheck" || id === "ocb-recheck2") { bridge("status", function (o) { say(String(o).trim()); }); }
    else if (id === "ocb-dsign") say("DeepAI: เปิด login flow ต้องมีคีย์ — ใส่คีย์ในช่องด้านบนแล้ว Save");
    else if (id === "ocb-psave") { LS.s(K.deepai, val("ocb-deepai")); LS.s(K.omniUrl, val("ocb-omniurl")); LS.s(K.omniKey, val("ocb-omnikey")); say("บันทึก provider แล้ว"); }
    else if (id === "ocb-pdiag") say("mode=" + S.mode + " ip=" + LS.g("oc.ip", "—") + " streak=" + STREAK);
    else if (id === "ocb-do-trace") { diag(); }
    else if (id === "ocb-do-hop") { rotate("fix"); setTimeout(diag, 4000); }
    else if (id === "ocb-do-restart") { bridge("restart", function (o) { say(String(o).trim()); }); }
    else if (id === "ocb-do-clear") {
      ["freeLimit", "oc.limit", "limitHit", "opencode.limit"].forEach(function (k) { try { localStorage.removeItem(k); } catch (e) {} });
      try { sessionStorage.clear(); } catch (e) {}
      say("ล้างสถานะลิมิตใน UI แล้ว — กำลังโหลดใหม่"); setTimeout(function () { location.reload(); }, 600);
    }
    else if (id === "ocb-asave") { LS.s(K.agents, val("ocb-agents")); say("บันทึก AGENTS.md แล้ว"); }
    else if (id === "ocb-areset") { LS.s(K.agents, ""); render(); say("ล้างแล้ว"); }
    else if (mode) { S.mode = mode; LS.s("oc.mode", mode); S.allModes = true; LS.s(K.allModes, "1"); bridge("ensure", function () { render(); }); say("โหมด: " + MODE_LABEL[mode] + (["WARP", "AUTO", "NONE"].indexOf(mode) < 0 ? " (โหมดนี้ต้องมี credential ของผู้ให้บริการนั้น)" : "")); }
    else if (eng) { S.engine = eng; LS.s(K.engine, eng); render(); }
    else if (tg) { S[tg] = !S[tg]; LS.s(K[tg], S[tg] ? "1" : "0"); render(); if (tg === "agentsOn") applyAgents(); }
  }
  function diag() {
    bridge("trace", function (out) {
      var t = String(out || "").trim();
      LS.s("oc.trace", t);
      var el = document.getElementById("ocb-diag");
      var px = (t.match(/proxy\s*:\s*(\S+)/) || [])[1] || "?";
      var dr = (t.match(/direct\s*:\s*(\S+)/) || [])[1] || "?";
      var same = px === dr && px !== "?";
      if (el) el.textContent = t + "\n\n" + (same
        ? "→ proxy กับ direct ได้ IP เดียวกัน: engine อาจไม่ผ่าน proxy (กด Restart engine)"
        : "→ tunnel ทำงาน: egress ผ่าน proxy ต่างจาก direct");
      paint();
    });
  }
  function val(id) { var n = document.getElementById(id); return n ? n.value : ""; }
  function applyAgents() {
    if (!S.agentsOn) return;
    try { localStorage.setItem("oc.agentsInject", LS.g(K.agents, "")); } catch (e) {}
  }
  function saveSettings() {
    var a = parseInt(val("ocb-attempts") || "25", 10);
    if (a < 15) a = 15; if (a > 50) a = 50;
    set("attempts", a); set("country", val("ocb-country")); set("rotateUrl", val("ocb-rurl"));
    S.socks = val("ocb-socks"); LS.s(K.socks, S.socks);
    S.vpn = val("ocb-vpn"); LS.s(K.vpn, S.vpn);
    paint();
    say("Saved · attempts=" + S.attempts + " country=" + (S.country || "any") + " engine=" + S.engine);
    render();
  }
  function newSession() {
    fetch("/session", { method: "POST", credentials: "same-origin", headers: { "Content-Type": "application/json" }, body: "{}" })
      .then(function (r) { return r.json(); })
      .then(function (j) { if (j && j.id) { LS.s("oc.lastSession", j.id); location.href = "/session/" + j.id; } })
      .catch(function () { say("New session: กด + ในแอป"); });
  }

  /* --- primary detection: the opencode event stream (same hook as Infinite core) ---
     Infinite (engine/mod.rs ~2252) watches `session.retry.scheduled` events whose
     data.error.type is `provider.free-limit`, within LIMIT_FRESH_MS (60 s), and only then
     rotates + resumes — that is why its UI never reaches the "Go" paywall. */
  function watchEvents() {
    try {
      var es = new EventSource("/event");
      var seen = {};
      es.onmessage = function (m) {
        var ev; try { ev = JSON.parse(m.data); } catch (e) { return; }
        var d = ev && ev.data ? ev.data : {};
        var errType = (d.error && d.error.type) || (ev.properties && ev.properties.error && ev.properties.error.type) || "";
        var isLimit = errType === "provider.free-limit" || /free-limit/i.test(String(errType));
        var created = ev.created || (d && d.created) || 0;
        var bootAt = 0;
        try { bootAt = parseInt(sessionStorage.getItem("oc.bootAt") || "0", 10); } catch (e) {}
        var fresh = !created || (Date.now() - created < 60000);         // LIMIT_FRESH_MS
        var afterBoot = !bootAt || (Date.now() - bootAt > 8000);        // don't react to the pre-reload event
        if ((ev.type === "session.retry.scheduled" || ev.type === "session.error") && isLimit && fresh && afterBoot) {
          var key = (d.sessionID || ev.sessionID || "") + "|" + Math.round(Date.now() / 60000);
          if (seen[key]) return;
          seen[key] = 1;
          setDot("bad");
          onLimit();
        }
        if (ev.type === "session.idle") setDot("ok");
      };
      es.onerror = function () { try { es.close(); } catch (e) {} setTimeout(watchEvents, 30000); };
    } catch (e) {}
  }

  /* --------------------------------------- limit detection: provider.free-limit */
  var LIMIT_RE = /provider\.free-limit|free usage limit|rate.?limit|too many requests|1015|status 429|used up|ใช้ข้อความฟรี|โควตา|ถึงขีดจำกัด|รีเซ็ตเวลา|อัปเกรด/i;
  (function () {
    var of = window.fetch;
    window.fetch = function (input, init) {
      var u = typeof input === "string" ? input : (input && input.url) || "";
      var m = u.match(/(ses_[A-Za-z0-9]+)/);
      if (m) LS.s("oc.lastSession", m[1]);
      return of.call(window, input, init).then(function (r) {
        if (S.err && (r.status >= 500 || r.status === 402)) notify("OpenCode: มีปัญหา", "HTTP " + r.status, "ocb_err" + r.status);
        try {
          var ct = (r.headers && r.headers.get && r.headers.get("content-type")) || "";
          if (/json|text/.test(ct)) r.clone().text().then(function (t) { if (t && LIMIT_RE.test(t)) onLimit(); }).catch(function () {});
        } catch (e) {}
        return r;
      }, function (e) { if (S.err) notify("OpenCode: เน็ตหลุด", String(e && e.message).slice(0, 80), "ocb_net"); throw e; });
    };
  })();

  /* --------------------------------------------------------------- done notice */
  var inflight = 0, wasBusy = false, busyAt = 0;
  (function () {
    var f = window.fetch;
    window.fetch = function () { inflight++; return f.apply(this, arguments).then(function (r) { inflight--; return r; }, function (e) { inflight--; throw e; }); };
  })();
  setInterval(function () {
    var busy = inflight > 0 || !!document.querySelector('[aria-label*="Stop" i], button[title*="Stop" i]');
    if (busy && !wasBusy) busyAt = Date.now();
    if (!busy && wasBusy && S.fin && Date.now() - busyAt > 4000) notify("OpenCode: ทำงานเสร็จ", "ใช้เวลา " + Math.round((Date.now() - busyAt) / 1000) + " วิ", "ocb_done");
    wasBusy = busy;
  }, 2500);

  /* ------------------------------------------------------------------ install */
  function install() {
    if (!document.body) return setTimeout(install, 300);
    document.body.appendChild(toggle); document.body.appendChild(back); document.body.appendChild(bar);
    document.body.appendChild(sheet); document.body.appendChild(toast);
    toggle.textContent = S.barHidden ? "\u2261" : "\u2715";
    bar.classList.toggle("hidden", S.barHidden);
    paint();
    place();
    try { sessionStorage.setItem("oc.bootAt", String(Date.now())); } catch (e) {}
    watchEvents();
    pushDiag("boot");
    setInterval(function () { pushDiag("tick"); }, 60000);
    setTimeout(function () { bridge("status", function (o) { var m = String(o).match(/([0-9a-f:.]{7,})/i); if (m) LS.s("oc.ip", m[1]); paint(); }); }, 1200);
    if (sessionStorage.getItem("oc.keepResume") === "1") {
      sessionStorage.removeItem("oc.keepResume");
      setTimeout(function () {
        notify("OpenCode: กลับมาแล้ว", "ยกเลิกคำขอค้าง แล้วสั่ง /goal resume", "ocb_back");
        abortStale(function () { resumeGoal(true); });
      }, 2200);
    }
  }
  install();
})();
