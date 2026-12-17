(() => {
  if (document.getElementById("oc-chat-file-links")) return;
  const style = document.createElement("style");
  style.id = "oc-chat-file-links";
  style.textContent = '[data-component="markdown"] [data-oc-file] { color: #62a7f8 !important; text-decoration: underline; cursor: pointer; } [data-oc-file] code { color: inherit !important; }';
  style.textContent += `
    [data-component="tool-result-images"] { display:flex; overflow-x:auto; gap:10px; padding:8px 0; }
    [data-component="tool-result-images"] [data-slot="tool-result-image"] {
      width:min(42vw,168px) !important; height:auto !important; max-height:240px;
      flex:none; border-radius:12px; overflow:hidden; cursor:zoom-in;
    }
    [data-slot="tool-result-image"] img {
      display:block; width:100% !important; height:auto !important; max-height:240px; object-fit:contain !important;
    }`;
  style.textContent += `
    a[data-oc-icon] {color:#69aafa !important}
    a[data-oc-icon]::before {content:"";display:inline-block;width:1.12em;height:1.12em;vertical-align:-.18em;margin-right:.27em;background-size:contain;background-position:center;background-repeat:no-repeat}
    /* CHAT_ICONS */`;
  document.head.append(style);

  const markdown = '[data-component="markdown"]';
  const looksLikePath = /^(?:\/(?!\/)|(?:\.\.?\/)?(?:[\p{L}\p{M}\d_.@-]+\/)+)[^\n]+$|^[\p{L}\p{M}\d_@.-]+\.[a-z\d]{1,12}(?::\d+(?::\d+)?)?$/iu;
  document.addEventListener("click", event => {
    const link = event.target.closest?.("a[data-oc-file]");
    if (!link || !event.isTrusted) return;
    event.stopImmediatePropagation();
  }, true);

  const types = {};
  for (const [name, exts] of Object.entries({
    image:"png jpg jpeg gif webp svg bmp heic heif avif ico", godot:"godot gd tscn tres gdshader res scn gdextension",
    blender:"blend blend1 blend2", python:"py pyw ipynb", roblox:"rbxl rbxlx rbxm rbxmx luau", lua:"lua",
    "3d":"glb gltf obj fbx stl dae", rust:"rs", javascript:"js jsx cjs mjs", typescript:"ts tsx",
    kotlin:"kt kts", markdown:"md mdx", android:"apk aab", zip:"zip tar gz xz 7z rar",
    video:"mp4 m4v mov mkv webm avi", audio:"mp3 wav ogg flac m4a", console:"sh bash zsh", database:"sql db sqlite",
    font:"otf ttf woff woff2", json:"json jsonc", pdf:"pdf", css:"css", html:"html htm", java:"java",
    yaml:"yml yaml", toml:"toml", xml:"xml", cpp:"cpp h hpp cc c"
  })) for (const ext of exts.split(" ")) types[ext]=name;
  function projectDirectory() {
    const segments = location.pathname.split("/");
    for (const value of segments) {
      if (!value.startsWith("L")) continue;
      try {
        const raw=atob(value.replace(/-/g,"+").replace(/_/g,"/"));
        const dir=new TextDecoder().decode(Uint8Array.from(raw,c=>c.charCodeAt(0)));
        if (dir.startsWith("/")) return dir;
      } catch {}
    }
    return "";
  }
  function setLink(link, path) {
    path=path.replace(/^file:\/\//i,"");
    const clean=path.replace(/(?:#L[0-9]+(?:-L?[0-9]+)?|:[0-9]+(?::[0-9]+)?)$/i,"");
    const ext=clean.split(".").pop().toLowerCase();
    link.dataset.ocIcon=types[ext] || (clean.split("/").pop().includes(".") ? "document":"folder");
    link.dataset.ocFile = "";
    link.href = "opencode-file://open?path=" + encodeURIComponent(path) + "&dir=" + encodeURIComponent(projectDirectory());
    link.removeAttribute("target");
  }

  function update(region) {
    for (const link of region.querySelectorAll("a[href]:not([data-oc-file])")) {
      const href = link.getAttribute("href");
      if (!href) continue;
      if (/^https?:/i.test(href)) {
        try {
          const host=new URL(href).hostname;
          if (/(^|\.)github\.com$/i.test(host)) link.dataset.ocIcon="github";
          if (/(^|\.)gitlab\.com$/i.test(host)) link.dataset.ocIcon="gitlab";
        } catch {}
        continue;
      }
      if (!looksLikePath.test(href) && !/^file:\/\/\//i.test(href) && !href.startsWith("~/")) continue;
      try { setLink(link, decodeURIComponent(href)); } catch {}
    }
    for (const code of region.querySelectorAll("code")) {
      if (code.closest("a, pre")) continue;
      const path = code.textContent.trim();
      if (!looksLikePath.test(path) && !path.startsWith("~/") && !path.startsWith("file:///")) continue;
      const link = document.createElement("a");
      setLink(link, path);
      code.before(link);
      link.append(code);
    }
    const walker = document.createTreeWalker(region, NodeFilter.SHOW_TEXT);
    const textNodes = [];
    while (walker.nextNode()) {
      const node = walker.currentNode;
      if (!node.parentElement.closest("a, code, pre") && node.data.includes("/")) textNodes.push(node);
    }
    for (const node of textNodes) {
      const paths = /(^|\s|\()((?:\/(?!\/)|(?:\.\.?\/)?(?:[\p{L}\p{M}\d_.@-]+\/)+)[\p{L}\p{M}\d_.@/-]+\.[a-z\d]{1,12}(?::\d+(?::\d+)?)?)(?=$|[\s),.!?])/giu;
      const fragment = document.createDocumentFragment();
      let offset = 0;
      for (const match of node.data.matchAll(paths)) {
        const start = match.index + match[1].length;
        fragment.append(node.data.slice(offset, start));
        const link = document.createElement("a");
        setLink(link, match[2]);
        link.textContent = match[2];
        fragment.append(link);
        offset = start + match[2].length;
      }
      if (offset) {
        fragment.append(node.data.slice(offset));
        node.replaceWith(fragment);
      }
    }

  }

  function extensionActions(root) {
    for (const tabs of root.matches?.(".settings-extensions-tabs") ? [root] : root.querySelectorAll(".settings-extensions-tabs")) {
      const body = tabs.closest(".settings-tab-body") || tabs.parentElement;
      if (!body || body.querySelector("[data-oc-add-extension]")) continue;
      const button = document.createElement("button");
      button.type = "button";
      button.dataset.ocAddExtension = "";
      button.textContent = "＋ เพิ่มส่วนขยาย";
      button.style.cssText = "align-self:flex-start;border-radius:12px;padding:9px 14px;margin:4px 0 12px;color:#70b4ff;background:#568df321;font-size:14px;cursor:pointer";
      button.onclick = event => {
        if (!event.isTrusted) return;
        const triggers = Array.from(tabs.querySelectorAll('[role="tab"]'));
        const index = triggers.findIndex(el => el.getAttribute("aria-selected")==="true" || el.hasAttribute("data-selected"));
        location.href = "opencode-settings://extensions/" + (["mcps","plugins","skills"][index] || "mcps");
      };
      tabs.before(button);
    }
  }
  extensionActions(document);
  const observer = new MutationObserver(changes => {
    const regions = new Set();
    for (const change of changes) {
      const parent = change.target.nodeType === 1 ? change.target : change.target.parentElement;
      const region = parent?.closest(markdown);
      if (region) regions.add(region);
      for (const node of change.addedNodes) {
        if (node.nodeType !== 1) continue;
        extensionActions(node);
        if (node.matches(markdown)) regions.add(node);
        node.querySelectorAll(markdown).forEach(item => regions.add(item));
      }
    }
    regions.forEach(update);
  });
  document.querySelectorAll(markdown).forEach(update);
  observer.observe(document.body, { subtree: true, childList: true, characterData: true });
})();

(() => {
  if (window.ocPlayVideo) return;
  const css=document.createElement("style");
  css.textContent=`
    .oc-movie{display:block;width:min(100%,360px);padding:0;border-radius:14px;overflow:hidden;background:#11151b;color:#eff4fc;margin:8px 0;border:1px solid #334155}
    .oc-movie button{border:0;cursor:pointer;font:inherit;color:inherit;background:transparent;padding:10px}
    .oc-movie .oc-start{display:flex;align-items:center;justify-content:center;width:100%;min-height:112px;font-size:30px;background:linear-gradient(140deg,#202e46,#111827)}
    .oc-movie video{display:block;width:100%;max-height:44vh;background:black}
    .oc-movie .oc-controls{display:flex;align-items:center;gap:4px;padding:0 6px;font-size:13px}
    .oc-movie .oc-name{min-width:0;flex:1;white-space:nowrap;overflow:hidden;text-overflow:ellipsis;padding:5px}
    .oc-movie button[aria-pressed=true]{color:#72b6ff;background:#163453;border-radius:9px}
    dialog.oc-movie{margin:auto;width:96vw;max-width:96vw;max-height:96vh}
    dialog.oc-movie::backdrop{background:#000e}
    dialog.oc-movie video{max-height:80vh;width:100%}`;
  document.head.append(css);
  let active=null, pending=null;
  function reset() {
    if(!active) return;
    const {card,video,start,controls,dialog}=active;
    active=null;
    video.pause();
    video.removeAttribute("src");
    video.load();
    dialog?.close();
    dialog?.remove();
    video.remove();
    controls.remove();
    start.hidden=false;
    start.style.display="";
  }
  function button(label,title,handler) {
    const b=document.createElement("button");
    b.type="button";b.textContent=label;b.title=title;b.setAttribute("aria-label",title);
    b.onclick=e=>{e.preventDefault();e.stopPropagation();if(e.isTrusted)handler();};
    return b;
  }
  window.ocPlayVideo=(id,src)=>{
    if(!pending || pending.id!==id || !pending.card.isConnected || pending.page!==location.href) return;
    reset();
    const {card,start,name}=pending;
    pending=null;
    const video=document.createElement("video");
    video.controls=true;video.playsInline=true;video.preload="metadata";
    video.setAttribute("controlslist","nofullscreen nodownload");
    const controls=document.createElement("span");
    controls.className="oc-controls";
    const loop=button("↻","เล่นวน",()=>{video.loop=!video.loop;loop.setAttribute("aria-pressed",String(video.loop));});
    const expand=button("⛶","ขยายหรือย่อ",()=>{
      if(active?.dialog) { active.dialog.close(); return; }
      const dialog=document.createElement("dialog");
      dialog.className="oc-movie";
      active.dialog=dialog;
      const playing=!video.paused;
      document.body.append(dialog);
      dialog.append(video,controls);
      expand.textContent="ย่อ";
      dialog.onclose=()=>{
        if(active?.dialog!==dialog) return;
        const resume=!video.paused;
        active.dialog=null;
        card.append(video,controls);
        expand.textContent="⛶";
        dialog.remove();
        if(resume) video.play().catch(()=>{});
      };
      dialog.showModal();
      if(playing) video.play().catch(()=>{});
    });
    const caption=document.createElement("span");
    caption.className="oc-name";caption.textContent=name;
    controls.append(caption,loop,expand,button("×","ปิดวิดีโอ",reset));
    active={card,video,start,controls};
    start.style.display="none";
    card.append(video,controls);
    video.onerror=()=>{
      if(active?.video!==video) return;
      reset();
      start.textContent="เปิดคลิปไม่ได้ · แตะพาธเพื่อเปิดด้วยแอปอื่น";
      start.style.fontSize="13px";
    };
    video.src=src;
    video.play().catch(()=>{});
  };
  function mount(anchor,path,dir) {
    if(!anchor.parentElement || anchor.closest(".oc-movie") || !/\.(mp4|webm|m4v)$/i.test(path)) return;
    if(anchor.nextElementSibling?.classList.contains("oc-movie")) return;
    const card=document.createElement("span");
    card.className="oc-movie";
    const name=path.split("/").pop();
    const start=button("▶","เล่น "+name,()=>{
      const id=crypto.randomUUID();
      pending={id,card,start,name,page:location.href};
      location.href="opencode-video://play/"+id+"?path="+encodeURIComponent(path)+"&dir="+encodeURIComponent(dir);
    });
    card.append(start);start.className="oc-start";
    anchor.after(card);
  }
  function scan(root) {
    for(const a of root.querySelectorAll('a[data-oc-icon="video"]')) {
      const url=new URL(a.href);
      if(url.protocol==="opencode-file:") mount(a,url.searchParams.get("path")||"",url.searchParams.get("dir")||"");
    }
    for(const item of root.querySelectorAll('[data-component="tool-part-wrapper"],[data-component="tool-output"]')) {
      if(item.querySelector("[data-oc-marker],.oc-movie")) continue;
      const match=item.textContent.match(/OC_VIDEO:\s*(\/[^\n\r`]+?\.(?:mp4|webm|m4v))(?=\s|$|["'`])/i);
      if(!match) continue;
      const a=document.createElement("a");
      a.dataset.ocMarker="";a.dataset.ocFile="";
      a.textContent=match[1].split("/").pop();
      a.href="opencode-file://open?path="+encodeURIComponent(match[1]);
      a.style.color="#69aafa";
      item.append(a);
      mount(a,match[1],"");
    }
  }
  let scheduled=false;
  const observer=new MutationObserver(changes=>{
    if(active && !active.card.isConnected) reset();
    if(scheduled || !changes.some(c=>c.type==="attributes" ? c.target.dataset.ocIcon==="video" :
      c.type==="characterData" ? c.target.data.includes("OC_VIDEO:") :
      Array.from(c.addedNodes).some(n=> n.nodeType===1 ?
        n.matches('a[data-oc-icon="video"],[data-component="tool-part-wrapper"]') ||
        n.querySelector('a[data-oc-icon="video"],[data-component="tool-part-wrapper"]') ||
        n.textContent?.includes("OC_VIDEO:") : n.textContent?.includes("OC_VIDEO:")))) return;
    scheduled=true;
    requestAnimationFrame(()=>{ scheduled=false;scan(document); });
  });
  observer.observe(document.body,{childList:true,subtree:true,characterData:true,attributes:true,attributeFilter:["data-oc-icon"]});
  window.addEventListener("pagehide",reset);
  scan(document);
})();
