(() => {
  if (window.ocVoiceResult) return;
  const editorSelector = '[data-component="composer-editor"][contenteditable="true"]';
  let pending;
  window.ocVoiceResult = (id, text) => {
    if (!pending || pending.id !== id) return false;
    const { editor, page } = pending;
    pending = null;
    if (!text) return true;
    if (location.href !== page || !editor.isConnected || !editor.matches(editorSelector)) return false;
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
    for (const send of document.querySelectorAll('form [data-action="composer-submit"]')) {
      const form = send.closest("form");
      if (!form.querySelector('[data-component="composer-editor"]')) continue;
      let mic = send.parentElement.querySelector(":scope > [data-oc-voice]");
      if (mic) continue;
      mic = document.createElement("button");
      mic.type = "button";
      mic.dataset.ocVoice = "";
      mic.title = "พูดภาษาไทยด้วย Google";
      mic.setAttribute("aria-label", mic.title);
      mic.style.cssText = "display:grid;place-items:center;flex:none;width:40px;height:40px;align-self:center;border:0;border-radius:50%;background:transparent;color:inherit;cursor:pointer;padding:0";
      mic.innerHTML = '<svg viewBox="0 0 24 24" width="21" height="21" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" aria-hidden="true"><rect x="9" y="2" width="6" height="13" rx="3"/><path d="M5 11a7 7 0 0 0 14 0M12 18v4M9 22h6"/></svg>';
      mic.onmousedown = e => e.preventDefault();
      mic.onclick = e => {
        e.preventDefault();
        e.stopPropagation();
        const editor = form.querySelector(editorSelector);
        if (!e.isTrusted || !editor) return;
        const id = crypto.randomUUID();
        pending = { id, editor, page: location.href };
        location.href = "opencode-voice://dictate/" + id;
      };
      send.before(mic);
    }
  }
  mount();
  new MutationObserver(records => {
    if (records.some(r => Array.from(r.addedNodes).some(n => n.nodeType === 1 &&
      (n.matches('[data-action="composer-submit"],[data-component="composer-editor"]') ||
       n.querySelector('[data-action="composer-submit"],[data-component="composer-editor"]'))))) mount();
  }).observe(document.body, { childList:true, subtree:true });
})();
