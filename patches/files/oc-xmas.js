/* OC_XMAS — Christmas theme for the OpenCode WebView UI.
   Token-level: remaps the shadcn/opencode palette + layered depth + SVG garland + snow.
   Toggle with the 🎄 button (persisted). */
(function () {
  if (window.__ocXmas) return;
  window.__ocXmas = true;

  var KEY = "oc.xmas";
  var on = true;
  try { on = localStorage.getItem(KEY) !== "0"; } catch (e) {}

  var css = `
  :root, html.dark, body{
    --background:22 32 26 !important;
    --foreground:246 241 230 !important;
    --card:15 27 21 !important;
    --card-foreground:246 241 230 !important;
    --popover:12 24 18 !important;
    --popover-foreground:246 241 230 !important;
    --primary:227 193 115 !important;
    --primary-foreground:26 20 6 !important;
    --secondary:23 60 46 !important;
    --secondary-foreground:246 241 230 !important;
    --muted:23 44 34 !important;
    --muted-foreground:157 178 165 !important;
    --accent:180 41 47 !important;
    --accent-foreground:255 245 245 !important;
    --destructive:214 69 69 !important;
    --border:255 255 255 / .09 !important;
    --input:255 255 255 / .10 !important;
    --ring:227 193 115 !important;
    --radius:.7rem !important;
  }
  html.oc-xmas body{
    background-image:
      radial-gradient(120% 65% at 50% -15%, rgba(24,64,48,.62), transparent 60%),
      radial-gradient(85% 55% at 50% 115%, rgba(180,41,47,.18), transparent 65%),
      url("data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' width='120' height='120'%3E%3Cfilter id='n'%3E%3CfeTurbulence type='fractalNoise' baseFrequency='.9' numOctaves='2'/%3E%3CfeColorMatrix values='0 0 0 0 1 0 0 0 0 1 0 0 0 0 1 0 0 0 .03 0'/%3E%3C/filter%3E%3Crect width='120' height='120' filter='url(%23n)'/%3E%3C/svg%3E") !important;
    background-attachment:fixed,fixed,fixed !important;
  }
  html.oc-xmas ::selection{background:rgba(227,193,115,.30) !important;color:#fff !important}
  html.oc-xmas :focus-visible{outline:2px solid #E3C173 !important;outline-offset:2px}
  html.oc-xmas [class*="border"]{border-color:rgba(227,193,115,.16) !important}
  #ocx-garland{position:fixed;top:0;left:0;right:0;height:52px;z-index:2147482500;pointer-events:none;
    filter:drop-shadow(0 6px 10px rgba(0,0,0,.5));opacity:0;transition:opacity .3s}
  #ocx-garland.on{opacity:1}
  #ocx-snow{position:fixed;inset:0;z-index:2147482499;pointer-events:none}
  #ocx-tree{position:fixed;left:10px;bottom:calc(74px + env(safe-area-inset-bottom,0px));width:38px;height:38px;
    border-radius:999px;border:1px solid rgba(227,193,115,.45);font-size:17px;z-index:2147483002;
    background:radial-gradient(circle at 32% 26%,#FFF0BF,#E3C173 58%,#7E621F);color:#2A1F06;
    box-shadow:0 8px 20px rgba(0,0,0,.5),inset 0 1px 0 rgba(255,255,255,.7)}
  @media (prefers-reduced-motion:reduce){#ocx-snow{display:none}}
  `;

  var style = document.createElement("style");
  style.id = "ocx-style";
  style.textContent = css;

  function garland() {
    var w = 400, h = 52, swags = 3, d = "M0 8", i;
    for (i = 0; i < swags; i++) {
      var x0 = (w / swags) * i, x1 = (w / swags) * (i + 1);
      d += " Q" + (x0 + x1) / 2 + " " + (h - 12) + " " + x1 + " 8";
    }
    var b = "";
    for (i = 0; i < 15; i++) {
      var bx = 12 + i * 26 + (i % 2 ? 4 : 0);
      var by = 15 + Math.abs(Math.sin((i / 14) * Math.PI * swags)) * 20;
      var pal = ["uR", "uG", "uW"][i % 3];
      b += '<g><line x1="' + bx + '" y1="8" x2="' + bx + '" y2="' + (by - 6) + '" stroke="#C9A45B" stroke-width="1"/>' +
        '<circle cx="' + bx + '" cy="' + by + '" r="5.4" fill="url(#' + pal + ')"/>' +
        '<rect x="' + (bx - 1.6) + '" y="' + (by - 7.6) + '" width="3.2" height="2.4" rx="1" fill="#EAD79F"/>' +
        '<circle cx="' + (bx - 1.7) + '" cy="' + (by - 2) + '" r="1.2" fill="#fff" opacity=".6"/></g>';
    }
    return '<svg viewBox="0 0 ' + w + ' ' + h + '" preserveAspectRatio="none" style="width:100%;height:100%;display:block">' +
      '<defs>' +
      '<linearGradient id="rope" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#1F6B49"/><stop offset=".55" stop-color="#123F2D"/><stop offset="1" stop-color="#0A2A1E"/></linearGradient>' +
      '<radialGradient id="uR" cx="34%" cy="26%" r="78%"><stop offset="0" stop-color="#FFB3B3"/><stop offset=".5" stop-color="#C0303A"/><stop offset="1" stop-color="#69131A"/></radialGradient>' +
      '<radialGradient id="uG" cx="34%" cy="26%" r="78%"><stop offset="0" stop-color="#FFF4CE"/><stop offset=".5" stop-color="#D9B45A"/><stop offset="1" stop-color="#7E621F"/></radialGradient>' +
      '<radialGradient id="uW" cx="34%" cy="26%" r="78%"><stop offset="0" stop-color="#FFFFFF"/><stop offset=".55" stop-color="#E7F1E9"/><stop offset="1" stop-color="#A7C2B4"/></radialGradient>' +
      '<linearGradient id="needle" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#2C8A5F"/><stop offset="1" stop-color="#0E3A28"/></linearGradient>' +
      '</defs>' +
      '<path d="' + d + '" fill="none" stroke="url(#rope)" stroke-width="7" stroke-linecap="round"/>' +
      '<path d="' + d + '" fill="none" stroke="url(#needle)" stroke-width="2.4" stroke-dasharray="1.5 4.4" opacity=".85"/>' +
      b + '</svg>';
  }

  var cv, cx, flakes = [], raf = 0, dpr = Math.min(devicePixelRatio || 1, 2);
  function seed() {
    var n = Math.max(18, Math.min(70, Math.round((innerWidth * innerHeight) / 28000)));
    flakes = [];
    for (var i = 0; i < n; i++) {
      var L = i % 3;
      flakes.push({ x: Math.random() * innerWidth, y: Math.random() * innerHeight,
        r: [0.9, 1.6, 2.6][L] + Math.random() * 0.7, v: [0.15, 0.38, 0.78][L] + Math.random() * 0.3,
        d: Math.random() * 6.28, sw: [0.3, 0.6, 1.0][L], a: [0.2, 0.38, 0.6][L] });
    }
  }
  function size() {
    if (!cv) return;
    cv.width = innerWidth * dpr; cv.height = innerHeight * dpr;
    cv.style.width = innerWidth + "px"; cv.style.height = innerHeight + "px";
    cx.setTransform(dpr, 0, 0, dpr, 0, 0);
  }
  function tick() {
    cx.clearRect(0, 0, innerWidth, innerHeight);
    for (var i = 0; i < flakes.length; i++) {
      var f = flakes[i];
      f.y += f.v; f.d += 0.012; f.x += Math.sin(f.d) * f.sw;
      if (f.y > innerHeight + 6) { f.y = -6; f.x = Math.random() * innerWidth; }
      cx.globalAlpha = f.a; cx.beginPath(); cx.arc(f.x, f.y, f.r, 0, 6.2832);
      cx.fillStyle = "#fff"; cx.fill();
    }
    cx.globalAlpha = 1;
    raf = requestAnimationFrame(tick);
  }

  var gEl, bEl, tEl;
  function apply(state) {
    on = state;
    try { localStorage.setItem(KEY, state ? "1" : "0"); } catch (e) {}
    var html = document.documentElement;
    html.classList.toggle("oc-xmas", on);
    if (!document.getElementById("ocx-style")) document.head.appendChild(style);
    if (!document.body) return;
    if (!gEl) { gEl = document.createElement("div"); gEl.id = "ocx-garland"; gEl.innerHTML = garland(); }
    if (!tEl) {
      tEl = document.createElement("button");
      tEl.id = "ocx-tree"; tEl.textContent = "\uD83C\uDF84"; tEl.title = "Christmas theme";
      tEl.onclick = function () { apply(!on); };
    }
    if (!on) {
      cancelAnimationFrame(raf);
      if (gEl.isConnected) gEl.classList.remove("on");
      if (cv && cv.isConnected) cv.remove();
      return;
    }
    if (!gEl.isConnected) document.body.appendChild(gEl);
    requestAnimationFrame(function () { gEl.classList.add("on"); });
    if (!tEl.isConnected) document.body.appendChild(tEl);
    if (!cv) { cv = document.createElement("canvas"); cv.id = "ocx-snow"; cx = cv.getContext("2d"); addEventListener("resize", size); }
    if (!cv.isConnected) document.body.appendChild(cv);
    size(); seed(); cancelAnimationFrame(raf); tick();
  }

  function boot() {
    apply(on);
    var t = setInterval(function () {
      if (!document.getElementById("ocx-style")) document.head.appendChild(style);
      if (on && gEl && document.body && !gEl.isConnected) {
        document.body.appendChild(gEl); gEl.classList.add("on");
        document.body.appendChild(tEl); document.body.appendChild(cv);
      }
    }, 4000);
    setTimeout(function () { clearInterval(t); }, 60000);
  }
  if (document.body) boot(); else addEventListener("DOMContentLoaded", boot);
})();
