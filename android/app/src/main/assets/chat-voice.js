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
  window.ocVoiceLevel = (id, value) => {
    if (!pending || pending.id !== id) return;
    const { mic, samples } = pending;
    samples.shift();
    samples.push(value);
    Array.from(mic.lastElementChild.children).forEach((bar,i) => {
      bar.style.height = (value ? 3 + samples[i] : 2) + "px";
    });
  };
  window.ocVoiceResult = (id, text) => {
    if (!pending || pending.id !== id) return false;
    const { editor, page } = pending;
    display(pending.mic, false);
    pending = null;
    if (!text) return true;
    if (location.href !== page || !editor.isConnected || !editor.isContentEditable) return false;
    editor.focus();
    const range = document.createRange();
    range.selectNodeContents(editor);
    range.collapse(false);
    const selection = window.getSelection();
    selection.removeAllRanges();
    selection.addRange(range);
    const prefix = /\S$/.test(editor.textContent) ? " " : "";
    return document.execCommand("insertText", false, prefix + text);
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
        pending = { id, editor, mic, samples:Array(7).fill(0), page: location.href };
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
