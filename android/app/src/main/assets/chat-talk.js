(() => {
  if (window.ocTalkState) return;

  const editorSelector = '[data-component="composer-editor"][contenteditable="true"]';
  const userMessageSelector = '[data-component="user-message"]';
  const assistantPartSelector = '[data-component="text-part"]';

  function visible(el) {
    if (!el || !el.isConnected) return false;
    const rect = el.getBoundingClientRect();
    if (rect.width <= 1 || rect.height <= 1) return false;
    const style = getComputedStyle(el);
    return style.display !== "none" && style.visibility !== "hidden" && style.opacity !== "0";
  }

  function activeEditor() {
    const all = Array.from(document.querySelectorAll(editorSelector)).filter(visible);
    for (let i = all.length - 1; i >= 0; i--) {
      const editor = all[i];
      const form = editor.closest("form");
      if (form && form.querySelector('[data-action="composer-submit"]')) return editor;
    }
    return all.length ? all[all.length - 1] : null;
  }

  function submitButton(scope) {
    const root = scope || document;
    const buttons = Array.from(root.querySelectorAll('[data-action="composer-submit"]')).filter(visible);
    return buttons.length ? buttons[buttons.length - 1] : null;
  }

  function assistantParts() {
    let nodes = Array.from(document.querySelectorAll('[data-timeline-row="AssistantPart"] [data-component="text-part"]'));
    if (!nodes.length) {
      nodes = Array.from(document.querySelectorAll(assistantPartSelector)).filter(el =>
        !el.closest('[data-component="user-message"], [data-component="session-compaction-message"]')
      );
    }
    return nodes.filter(visible);
  }

  function cleanText(el) {
    const clone = el.cloneNode(true);
    clone.querySelectorAll('button, svg, script, style, [data-slot="text-part-footer"], [data-component="text-part-footer"]')
      .forEach(node => node.remove());
    return (clone.innerText || clone.textContent || "")
      .replace(/\u00a0/g, " ")
      .replace(/[ \t]+/g, " ")
      .replace(/ *\n */g, "\n")
      .replace(/\n{3,}/g, "\n\n")
      .trim();
  }

  function lastAssistant() {
    const parts = assistantParts();
    for (let i = parts.length - 1; i >= 0; i--) {
      const text = cleanText(parts[i]);
      if (!text) continue;
      const partId = parts[i].getAttribute("data-timeline-part-id") ||
        parts[i].closest("[data-message-id]")?.getAttribute("data-message-id") || "";
      const bounded = text.slice(0, 16000);
      let hash = 5381;
      for (let j = 0; j < bounded.length; j++) hash = (((hash * 33) ^ bounded.charCodeAt(j)) >>> 0);
      return {
        text: bounded,
        key: partId + ":" + bounded.length + ":" + hash.toString(36),
        count: parts.length,
      };
    }
    return { text: "", key: "", count: parts.length };
  }

  function isBusy() {
    if (Array.from(document.querySelectorAll('[data-component="session-working"]')).some(visible)) return true;
    const buttons = Array.from(document.querySelectorAll('[data-action="composer-submit"]')).filter(visible);
    for (const button of buttons) {
      if (button.getAttribute("aria-busy") === "true") return true;
      if (button.querySelector('use[href*="icon-stop"], use[xlink\\:href*="icon-stop"]')) return true;
      const icon = button.querySelector('[data-slot="icon-svg"]');
      if (icon && /icon-stop/.test(icon.innerHTML || "")) return true;
    }
    return false;
  }

  window.ocTalkState = () => {
    try {
      const editor = activeEditor();
      const last = lastAssistant();
      const submit = submitButton(editor ? editor.closest("form") : null);
      return {
        ok: true,
        href: location.href,
        busy: isBusy(),
        editorReady: !!editor,
        hasEditor: !!editor,
        submitReady: !!submit,
        assistantText: last.text,
        assistantKey: last.key,
        assistantCount: last.count,
        userCount: document.querySelectorAll(userMessageSelector).length,
      };
    } catch (error) {
      return { ok: false, error: String(error) };
    }
  };

  window.ocTalkSend = text => {
    try {
      if (typeof text !== "string" || !text.trim()) return false;
      const editor = activeEditor();
      if (!editor) return false;
      const form = editor.closest("form");
      if (!submitButton(form)) return false;
      editor.focus({ preventScroll: true });
      const range = document.createRange();
      range.selectNodeContents(editor);
      range.collapse(false);
      const selection = window.getSelection();
      selection.removeAllRanges();
      selection.addRange(range);
      const prefix = /\S$/.test(editor.textContent || "") ? " " : "";
      if (!document.execCommand("insertText", false, prefix + text.trim())) return false;
      let tries = 0;
      const clickWhenReady = () => {
        try {
          const currentForm = editor.closest("form") || form;
          const button = submitButton(currentForm);
          if (button && !button.disabled && button.getAttribute("aria-disabled") !== "true") {
            button.click();
            return;
          }
        } catch (_) {}
        if (++tries < 14) setTimeout(clickWhenReady, 60);
      };
      setTimeout(clickWhenReady, 140);
      return true;
    } catch (_) {
      return false;
    }
  };
})();
