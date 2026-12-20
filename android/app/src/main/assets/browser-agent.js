(action, arg) => {
  const key = "__oc_visible_targets"
  if (action === "browser_scroll") {
    window.scrollBy(0, arg)
    delete window[key]
    return "Scrolled"
  }
  if (action === "browser_read") {
    const targets = []
    const labels = []
    for (const el of document.querySelectorAll('a[href],button,summary,[role="button"],input[type="button"],input[type="submit"]')) {
      if (el.disabled) continue
      const b = el.getBoundingClientRect()
      const x = b.left + b.width/2, y = b.top + b.height/2
      if (!el.contains(document.elementFromPoint(x,y))) continue
      const label = (el.innerText || el.getAttribute("aria-label") || el.title || el.tagName).slice(0,80)
      targets.push({el,x,y,href:el.href,label:el.innerText})
      labels.push(targets.length + " " + label)
      if (targets.length >= 60) break
    }
    window[key] = targets
    return labels.join("\n") + "\n---\n" + (document.body?.innerText || "").slice(0,4000)
  }
  const item = window[key]?.[arg-1]
  if (!item || !item.el.isConnected) return null
  const {el,x,y} = item
  const b = el.getBoundingClientRect()
  if (el.disabled || item.href !== el.href || item.label !== el.innerText ||
      Math.abs(b.left+b.width/2-x)>2 || Math.abs(b.top+b.height/2-y)>2 ||
      !el.contains(document.elementFromPoint(x,y))) return null
  if (action === "aim") return [x/innerWidth,y/innerHeight]
  if (action === "browser_click") {
    delete window[key]
    el.click()
    return "Click dispatched"
  }
  return null
}
