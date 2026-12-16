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
  document.head.append(style);

  const markdown = '[data-component="text-part"] [data-component="markdown"]';
  const looksLikePath = /^(?:\/(?!\/)|(?:\.\.?\/)?(?:[\w.@-]+\/)+)[^\n]+$|^[\w@.-]+\.[a-z\d]{1,12}(?::\d+(?::\d+)?)?$/i;
  document.addEventListener("click", event => {
    const link = event.target.closest?.("a[data-oc-file]");
    if (!link || !event.isTrusted) return;
    event.stopImmediatePropagation();
  }, true);

  function setLink(link, path) {
    link.dataset.ocFile = "";
    link.href = "opencode-file://open?path=" + encodeURIComponent(path);
    link.removeAttribute("target");
  }

  function update(region) {
    for (const link of region.querySelectorAll("a[href]:not([data-oc-file])")) {
      const href = link.getAttribute("href");
      if (!href || !looksLikePath.test(href)) continue;
      try { setLink(link, decodeURIComponent(href)); } catch {}
    }
    for (const code of region.querySelectorAll("code")) {
      if (code.closest("a, pre")) continue;
      const path = code.textContent.trim();
      if (!looksLikePath.test(path)) continue;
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
      const paths = /(^|\s|\()((?:\/(?!\/)|(?:\.\.?\/)?(?:[\w.@-]+\/)+)[\w.@/-]+\.[a-z\d]{1,12}(?::\d+(?::\d+)?)?)(?=$|[\s),.!?])/gi;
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

  const observer = new MutationObserver(changes => {
    const regions = new Set();
    for (const change of changes) {
      const parent = change.target.nodeType === 1 ? change.target : change.target.parentElement;
      const region = parent?.closest(markdown);
      if (region) regions.add(region);
      for (const node of change.addedNodes) {
        if (node.nodeType !== 1) continue;
        if (node.matches(markdown)) regions.add(node);
        node.querySelectorAll(markdown).forEach(item => regions.add(item));
      }
    }
    regions.forEach(update);
  });
  document.querySelectorAll(markdown).forEach(update);
  observer.observe(document.body, { subtree: true, childList: true, characterData: true });
})();
