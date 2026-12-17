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
  // Let the session Markdown handler open links in its existing file pane.
  const shorthand = /[^/]\.{2,}\d+(?:$|\s)/;
  const types = {};
  for (const [name, exts] of Object.entries({
    image:"png jpg jpeg gif webp svg bmp heic heif avif ico", godot:"godot gd tscn tres gdshader res scn gdextension",
    blender:"blend blend1 blend2", python:"py pyw ipynb", roblox:"rbxl rbxlx rbxm rbxmx luau", lua:"lua",
    "3d":"glb gltf obj fbx stl dae", rust:"rs", javascript:"js jsx cjs mjs", typescript:"ts tsx",
    kotlin:"kt kts", markdown:"md mdx", android:"apk aab", zip:"zip tar gz xz 7z rar",
    video:"mp4 m4v mov mkv webm avi", audio:"mp3 wav ogg oga opus flac m4a aac", console:"sh bash zsh", database:"sql db sqlite",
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
    link.dataset.localLink = path;
    link.dataset.ocDir = projectDirectory();
    link.setAttribute("role","link");
    link.tabIndex = 0;
    link.removeAttribute("href");
    link.removeAttribute("target");
  }

  function update(region) {
    for (const link of region.querySelectorAll("a[data-local-link]:not([data-oc-file]), a[href]:not([data-oc-file])")) {
      if (link.dataset.localLink) {
        setLink(link,link.dataset.localLink);
        continue;
      }
      if (link.hasAttribute("data-app-link")) continue;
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
      if (shorthand.test(path)) {
        if (code.dataset.inlineCodeKind==="path") code.removeAttribute("data-inline-code-kind");
        continue;
      }
      if (!path.startsWith("res://") && !looksLikePath.test(path) && !path.startsWith("~/") && !path.startsWith("file:///")) continue;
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
        if (shorthand.test(match[2])) continue;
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
      button.style.cssText = "align-self:flex-start;border-radius:12px;padding:9px 14px;margin:4px 0 12px;color:#70b4ff;background:#568df321;font:inherit;cursor:pointer";
      const panel=document.createElement("section");
      panel.style.cssText="font:inherit;overflow:auto;max-height:420px;flex-shrink:0;overflow-wrap:anywhere";
      panel.hidden=true;
      tabs.before(button,panel);
      const make=(parent,tag,label)=>{
        const el=document.createElement(tag);
        el.textContent=label;
        el.style.font="inherit";
        parent.append(el);
        return el;
      };
      const send=(action,message)=>{
        if(button.disabled) return;
        button.disabled=true;
        panel.hidden=false;
        panel.replaceChildren();
        make(panel,"div",message).setAttribute("role","status");
        window.ocImportResult=render;
        location.href="opencode-settings://"+action;
      };
      function render({rows,message}) {
        button.disabled=false;
        panel.hidden=!message && !rows.length;
        panel.replaceChildren();
        make(panel,"div",message).setAttribute("role","status");
        const selected=[];
        const action=(parent,label,run)=>{
          const el=make(parent,"button",label);
          el.type="button";
          el.style.cssText="font:inherit;color:#70b4ff;padding:8px;cursor:pointer";
          el.onclick=e=>{ if(e.isTrusted) run(); };
        };
        rows.forEach(({source,kind,title,detail},i)=>{
          const row=make(panel,"div","");
          row.style.cssText="border-bottom:1px solid #8884;padding:8px 0";
          const label=make(row,"label","");
          if(!["doc","error"].includes(kind)) {
            const check=make(label,"input","");
            check.type="checkbox";
            selected.push([i,check]);
          }
          make(label,"span"," "+source+" · "+(kind==="doc"?"รอวิเคราะห์":kind==="error"?title:kind+" · "+title));
          action(row,"เอาออก",()=>send("remove/"+i,"กำลังเอาออก"));
          if(detail) {
            const more=make(row,"details","");
            make(more,"summary","ตรวจเนื้อหาทักษะ");
            make(more,"div",detail).style.whiteSpace="pre-wrap";
          }
        });
        if(rows.some(r=>r.kind==="doc")) {
          make(panel,"div","ส่งเนื้อหาไฟล์ข้อความให้โมเดล OpenCode เพื่อสร้างทักษะ ใช้โควตาโมเดล โปรดตรวจว่าไม่มีความลับ");
          action(panel,"วิเคราะห์ด้วย AI",()=>send("analyze","กำลังวิเคราะห์ไฟล์ทีละรายการ…"));
        }
        if(selected.length) {
          make(panel,"div","เลือกเฉพาะรายการที่เชื่อถือได้ ปลั๊กอินรันโค้ดได้และ MCP ติดต่อเซิร์ฟเวอร์ภายนอก");
          action(panel,"ติดตั้งที่เลือก",()=>{
            const ids=selected.filter(([,box])=>box.checked).map(([i])=>i);
            if(ids.length) send("install/"+ids.join(","),"กำลังตรวจรายการ…");
            else panel.querySelector('[role=status]').textContent="เลือกรายการที่จะติดตั้งก่อน";
          });
        }
      }
      button.onclick=event=>{ if(event.isTrusted) send("attach","เลือกไฟล์ข้อความหรือ JSON ได้หลายไฟล์"); };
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
    span.oc-movie:not(.oc-open){display:inline-flex;width:auto;vertical-align:middle;background:none;border:0;margin:0 3px;align-items:center}
    .oc-movie .oc-start{display:inline-flex;align-items:center;justify-content:center;min-width:36px;min-height:34px;color:#79b6ff;font-size:14px;padding:4px 8px;gap:5px;border-radius:14px;background:#648fc71a}
    a.oc-track{display:inline-block;max-width:min(66%,264px);white-space:nowrap;overflow:hidden;text-overflow:ellipsis;vertical-align:middle}
    .oc-movie audio{display:block;width:100%;height:44px}
    .oc-movie canvas{display:block;width:100%;height:44px}
    .oc-movie .oc-controls button{min-width:36px;min-height:38px;padding:5px}
    .oc-movie .oc-controls select{color:#afd6ff;background:#182436;border:0;border-radius:8px;font-size:13px;padding:6px 2px}
    .oc-movie video{display:block;width:100%;max-height:44vh;background:black}
    .oc-movie .oc-controls{display:flex;align-items:center;gap:4px;padding:0 6px;font-size:13px}
    .oc-movie .oc-name{min-width:0;flex:1;white-space:nowrap;overflow:hidden;text-overflow:ellipsis;padding:5px}
    .oc-movie button[aria-pressed=true]{color:#72b6ff;background:#163453;border-radius:9px}
    dialog.oc-movie{margin:auto;width:96vw;max-width:96vw;max-height:96vh}
    dialog.oc-movie::backdrop{background:#000e}
    dialog.oc-movie video{max-height:80vh;width:100%}`;
  document.head.append(css);
  let active=null, pending=null;
  function wave(player) {
    const {video,card}=player;
    const Audio=window.AudioContext || window.webkitAudioContext;
    if (!Audio) return;
    let ctx;
    try {
      ctx=new Audio();
      // Do not route playback through a suspended Web Audio graph.
      if(ctx.state!=="running") { ctx.close().catch(()=>{}); return; }
      player.context=ctx;
      const analyser=ctx.createAnalyser();
      analyser.fftSize=1024;
      const samples=new Uint8Array(analyser.fftSize);
      const canvas=document.createElement("canvas");
      canvas.width=600;canvas.height=80;
      const pen=canvas.getContext("2d");
      if (!pen) { ctx.close().catch(()=>{}); return; }
      const source=ctx.createMediaElementSource(video);
      source.connect(ctx.destination);
      source.connect(analyser);
      card.insertBefore(canvas,video);
      player.canvas=canvas;
      let last=0;
      function draw(t) {
        if(active!==player || video.paused) return;
        if(t-last>48) {
          last=t;
          analyser.getByteTimeDomainData(samples);
          pen.clearRect(0,0,600,80);
          pen.fillStyle="#7db7ff";
          for(let i=0;i<64;i++) {
            let peak=0;
            for(let j=0;j<16;j++) peak=Math.max(peak,Math.abs(samples[i*16+j]-128));
            const h=Math.max(3,Math.min(74,peak*0.9));
            pen.fillRect(i*9+13,40-h/2,5,h);
          }
        }
        player.frame=requestAnimationFrame(draw);
      }
      video.onplay=()=>{
        ctx.resume().catch(()=>{});
        if(player.frame) cancelAnimationFrame(player.frame);
        player.frame=requestAnimationFrame(draw);
      };
    } catch { if(ctx) ctx.close().catch(()=>{}); }
  }
  function reset() {
    if(!active) return;
    const {card,video,start,controls,dialog,context,frame,canvas}=active;
    if(frame) cancelAnimationFrame(frame);
    if(context) context.close().catch(()=>{});
    canvas?.remove();
    card.classList.remove("oc-open");
    video.onplay=video.onended=video.onerror=video.onloadedmetadata=null;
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
    const audio=/\.(mp3|wav|ogg|oga|opus|m4a|flac|aac)$/i.test(name);
    const video=document.createElement(audio?"audio":"video");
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
    const speed=document.createElement("select");
    speed.setAttribute("aria-label","ความเร็วในการเล่น");
    for(const rate of [0.5,0.75,1,1.25,1.5,1.75,2]) {
      const option=document.createElement("option");
      option.value=String(rate);option.textContent=rate+"×";option.selected=rate===1;
      speed.append(option);
    }
    speed.onchange=()=>{video.playbackRate=Number(speed.value);};
    controls.append(caption,loop,speed);
    if(!audio) controls.append(expand);
    controls.append(button("×","ย่อเครื่องเล่น",reset));
    active={card,video,start,controls};
    card.classList.add("oc-open");
    start.style.display="none";
    card.append(video,controls);
    if(audio) wave(active);
    video.onended=()=>{ if(active?.video===video && !video.loop) reset(); };
    video.onloadedmetadata=()=>{
      if(!Number.isFinite(video.duration)) return;
      const seconds=Math.floor(video.duration);
      start.textContent=Math.floor(seconds/60)+":"+String(seconds%60).padStart(2,"0")+"  ▶";
    };
    video.onerror=()=>{
      if(active?.video!==video) return;
      reset();
      start.textContent="ลองอีกครั้ง ▶";
      start.style.fontSize="13px";
    };
    video.src=src;
    video.play().catch(()=>{});
  };
  function mount(anchor,path,dir) {
    if(!anchor.parentElement || anchor.closest(".oc-movie") || !/\.(mp4|webm|m4v|mp3|wav|ogg|oga|opus|m4a|flac|aac)$/i.test(path)) return;
    if(anchor.nextElementSibling?.classList.contains("oc-movie")) return;
    const card=document.createElement("span");
    card.className="oc-movie";
    const name=path.split("/").pop();
    anchor.classList.add("oc-track");
    anchor.title=path;
    if(anchor.textContent.trim()===path && name!==path) {
      const target=anchor.querySelector("code") || anchor;
      if(!target.children.length) target.textContent=name;
    }
    const play=()=>{
      reset();
      const id=crypto.randomUUID();
      pending={id,card,start,name,page:location.href};
      location.href="opencode-video://play/"+id+"?path="+encodeURIComponent(path)+"&dir="+encodeURIComponent(dir);
    };
    const start=button("▶","เล่น "+name,play);
    if (anchor.dataset.ocIcon==="audio" || (anchor.hasAttribute("data-oc-marker") && !anchor.dataset.localLink)) {
      anchor.addEventListener("click",start.onclick,true);
      anchor.addEventListener("keydown",e=>{ if(e.key==="Enter") start.onclick(e); },true);
    }
    card.append(start);start.className="oc-start";
    anchor.after(card);
  }
  function scan(root) {
    for(const a of root.querySelectorAll('a[data-oc-icon="video"],a[data-oc-icon="audio"]')) {
      if(a.dataset.localLink) mount(a,a.dataset.localLink,a.dataset.ocDir||"");
    }
    for(const item of root.querySelectorAll('[data-component="tool-part-wrapper"],[data-component="tool-output"]')) {
      if(item.querySelector("[data-oc-marker],.oc-movie")) continue;
      const match=item.textContent.match(/OC_(?:AUDIO|VIDEO):\s*(\/[^\n\r`]+?\.(?:mp4|webm|m4v|mp3|wav|ogg|oga|opus|m4a|flac|aac))(?=\s|$|["'`])/i);
      if(!match) continue;
      const a=document.createElement("a");
      a.dataset.ocMarker="";a.dataset.ocFile="";
      a.dataset.ocIcon=/\.(mp4|webm|m4v)$/i.test(match[1])?"video":"audio";
      a.textContent=match[1].split("/").pop();
      if(item.closest('[data-component="markdown"]')) {
        a.dataset.localLink=match[1];
        a.setAttribute("role","link");
        a.tabIndex=0;
      } else {
        a.setAttribute("role","button");
        a.tabIndex=0;
      }
      a.style.color="#69aafa";
      item.append(a);
      mount(a,match[1],"");
    }
  }
  let scheduled=false;
  const observer=new MutationObserver(changes=>{
    if(active && !active.card.isConnected) reset();
    if(scheduled || !changes.some(c=>c.type==="attributes" ? ["audio","video"].includes(c.target.dataset.ocIcon) :
      c.type==="characterData" ? c.target.data.includes("OC_") :
      Array.from(c.addedNodes).some(n=> n.nodeType===1 ?
        n.matches('a[data-oc-icon="video"],a[data-oc-icon="audio"],[data-component="tool-part-wrapper"]') ||
        n.querySelector('a[data-oc-icon="video"],a[data-oc-icon="audio"],[data-component="tool-part-wrapper"]') ||
        n.textContent?.includes("OC_") : n.textContent?.includes("OC_")))) return;
    scheduled=true;
    requestAnimationFrame(()=>{ scheduled=false;scan(document); });
  });
  observer.observe(document.body,{childList:true,subtree:true,characterData:true,attributes:true,attributeFilter:["data-oc-icon"]});
  window.addEventListener("pagehide",reset);
  scan(document);
})();
