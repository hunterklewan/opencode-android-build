(() => {
  if (window.ocVoiceResult) return;
  const editorSelector = '[data-component="composer-editor"][contenteditable="true"]';
  let pending;
  const retryStyle = document.createElement("style");
  retryStyle.textContent = '[data-timeline-row="Retry"], [data-timeline-row="Retry"] * {color:#d6a342!important}';
  document.head.append(retryStyle);
  function display(mic, active) {
    mic.title = active ? "แตะเพื่อจบการพูด" : "พูดภาษาไทย";
    mic.setAttribute("aria-label", mic.title);
    mic.setAttribute("aria-pressed", String(active));
    mic.style.background = active ? "#303034" : "transparent";
    mic.firstElementChild.style.display = active ? "none" : "block";
    mic.lastElementChild.style.display = active ? "flex" : "none";
  }
  window.ocVoiceActive = id => !!pending && pending.id === id && pending.page === location.href &&
    pending.editor.isConnected && pending.mic.isConnected;
  window.ocVoiceLevel = (id, value) => {
    if (!pending || pending.id !== id) return;
    const { mic, samples } = pending;
    samples.shift();
    samples.push(value);
    Array.from(mic.lastElementChild.children).forEach((bar,i) => {
      bar.style.height = (value ? 3 + samples[i] : 2) + "px";
    });
  };
  // Replace only our provisional suffix. Never replace a user's edit or another session.
  window.ocVoiceDraft = (id, text, finalPart) => {
    if (!pending || pending.id !== id) return false;
    const {editor, page, suffix} = pending;
    if (location.href !== page || !editor.isConnected || !editor.isContentEditable ||
        !editor.textContent.replaceAll("\u00a0"," ").endsWith(suffix.replaceAll("\u00a0"," "))) return false;
    if (text !== pending.last) {
      editor.focus({preventScroll:true});
      const range = document.createRange();
      range.selectNodeContents(editor);
      range.collapse(false);
      if (suffix.length) {
        let remaining = suffix.length;
        const walker = document.createTreeWalker(editor,NodeFilter.SHOW_TEXT);
        const nodes = [];
        while (walker.nextNode()) nodes.push(walker.currentNode);
        for (const node of nodes.reverse()) {
          if (remaining <= node.length) {
            range.setStart(node,node.length-remaining);
            remaining=0;
            break;
          }
          remaining -= node.length;
        }
        if (remaining) return false;
      }
      const selection = window.getSelection();
      selection.removeAllRanges();
      selection.addRange(range);
      const prefix = !suffix && /\S$/.test(editor.textContent) ? " " : "";
      if (!document.execCommand("insertText",false,prefix+text)) return false;
      pending.suffix = text;
      pending.last = text;
    }
    if (finalPart) { pending.suffix=""; pending.last=""; }
    return true;
  };
  window.ocVoiceResult = (id, text) => {
    if (!pending || pending.id !== id) return false;
    const ok = !text || window.ocVoiceDraft(id,text,true);
    display(pending.mic, false);
    pending = null;
    return ok;
  };
  function mount() {
    for (const send of document.querySelectorAll('form [data-oci-attach], form [data-action="composer-submit"]')) {
      const form = send.closest("form");
      const plus = form.querySelector("[data-oci-attach]");
      if (plus && send !== plus) continue;
      const existing = form.querySelector("[data-oc-voice]");
      if (existing) {
        if (plus && plus.nextElementSibling !== existing) plus.after(existing);
        continue;
      }
      if (!form.querySelector('[data-component="composer-editor"]')) continue;
      let mic = send.parentElement.querySelector(":scope > [data-oc-voice]");
      if (mic) continue;
      mic = document.createElement("button");
      mic.type = "button";
      mic.dataset.ocVoice = "";

      mic.style.cssText = "display:grid;place-items:center;flex:none;width:40px;height:40px;align-self:center;border:0;border-radius:50%;background:transparent;color:inherit;cursor:pointer;padding:0";
      mic.innerHTML = '<svg viewBox="0 0 24 24" width="21" height="21" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" aria-hidden="true"><rect x="9" y="2" width="6" height="13" rx="3"/><path d="M5 11a7 7 0 0 0 14 0M12 18v4M9 22h6"/></svg>';
      const wave = document.createElement("span");
      wave.setAttribute("aria-hidden", "true");
      wave.style.cssText="align-items:center;gap:2px;height:18px;pointer-events:none";
      for (let i=0; i<7; i++) {
        const bar=document.createElement("span");
        bar.style.cssText="width:1.5px;height:2px;background:white;border-radius:2px;transition:height 90ms linear";
        wave.append(bar);
      }
      mic.append(wave);
      display(mic,false);
      mic.onmousedown = e => e.preventDefault();
      mic.onclick = e => {
        e.preventDefault();
        e.stopPropagation();
        const editor = form.querySelector(editorSelector);
        if (!e.isTrusted || !editor) return;
        if (pending) {
          if (pending.mic === mic) location.href = "opencode-voice://dictate/" + pending.id;
          return;
        }
        const id = crypto.randomUUID();
        pending = { id, editor, mic, suffix:"", last:"", samples:Array(7).fill(0), page: location.href };
        display(mic,true);
        window.ocVoiceLevel(id,0);
        location.href = "opencode-voice://dictate/" + id;
      };
      if (send.hasAttribute("data-oci-attach")) send.after(mic); else send.before(mic);
    }
  }
  mount();
  new MutationObserver(records => {
    if (records.some(r => Array.from(r.addedNodes).some(n => n.nodeType === 1 &&
      (n.matches('[data-oci-attach],[data-action="composer-submit"],[data-component="composer-editor"]') ||
       n.querySelector('[data-oci-attach],[data-action="composer-submit"],[data-component="composer-editor"]'))))) mount();
  }).observe(document.body, { childList:true, subtree:true });
})();
