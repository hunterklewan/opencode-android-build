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

  var bEl, tEl;
  function apply(state) {
    on = state;
    try { localStorage.setItem(KEY, state ? "1" : "0"); } catch (e) {}
    var html = document.documentElement;
    html.classList.toggle("oc-xmas", on);
    if (!document.getElementById("ocx-style")) document.head.appendChild(style);
    if (!document.body) return;
    if (!tEl) {
      tEl = document.createElement("button");
      tEl.id = "ocx-tree"; tEl.textContent = "\uD83C\uDF84"; tEl.title = "Christmas theme";
      tEl.onclick = function () { apply(!on); };
    }
    if (!on) {
      cancelAnimationFrame(raf);
      if (cv && cv.isConnected) cv.remove();
      return;
    }
    if (!tEl.isConnected) document.body.appendChild(tEl);
    if (!cv) { cv = document.createElement("canvas"); cv.id = "ocx-snow"; cx = cv.getContext("2d"); addEventListener("resize", size); }
    if (!cv.isConnected) document.body.appendChild(cv);
    size(); seed(); cancelAnimationFrame(raf); tick();
  }

  function boot() {
    apply(on);
    var t = setInterval(function () {
      if (!document.getElementById("ocx-style")) document.head.appendChild(style);
      if (on && document.body && tEl && !tEl.isConnected) {
        document.body.appendChild(tEl); document.body.appendChild(cv);
      }
    }, 4000);
    setTimeout(function () { clearInterval(t); }, 60000);
  }
  if (document.body) boot(); else addEventListener("DOMContentLoaded", boot);
})();
