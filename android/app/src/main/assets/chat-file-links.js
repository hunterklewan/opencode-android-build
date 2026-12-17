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
    video:"mp4 mov mkv webm avi", audio:"mp3 wav ogg flac m4a", console:"sh bash zsh", database:"sql db sqlite",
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
