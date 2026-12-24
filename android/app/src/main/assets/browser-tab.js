(() => {
  if (window.ocBrowserTab || !window.OCBrowserSlot) return
  const style = document.createElement("style")
  style.textContent = `
    [role=tab][data-oc-browser] { font-size:0!important }
    [role=tab][data-oc-browser] > * { display:none!important }
    [role=tab][data-oc-browser]::before { content:"Live Browser";font:500 14px system-ui;color:#8bc6ff }

    [data-component="tool-result-images"]{width:100%;max-width:100%;min-width:0}
    [data-slot="tool-result-image"]:has(img){width:var(--oc-shot-width,80%)!important;height:auto!important;aspect-ratio:auto!important;max-width:100%;flex:none}
    [data-slot="tool-result-image"] img{object-fit:contain!important;height:auto!important;width:100%!important}
    [data-oc-shot-size]{color:#91caff;background:transparent;border:0;padding:4px 8px;font:12px system-ui;align-self:center}
  `
  document.head.append(style)
  const levels=[40,60,80,100]
  let size=80
  try {size=levels.find(x=>x===Number(localStorage.getItem("oc-shot-size"))) || 80} catch {}
  function applySize(){
    document.documentElement.style.setProperty("--oc-shot-width",size+"%")
    for(const b of document.querySelectorAll("[data-oc-shot-size]"))b.textContent="ขนาดภาพ "+size+"%"
  }
  applySize()
  function imageControls(){
    for(const group of document.querySelectorAll('[data-component="tool-result-images"]')){
      if(group.querySelector("[data-oc-shot-size]") || !group.querySelector("img"))continue
      const b=document.createElement("button")
      b.dataset.ocShotSize=""
      b.type="button"
      b.textContent="ขนาดภาพ "+size+"%"
      b.onclick=e=>{
        e.stopPropagation()
        size=levels[(levels.indexOf(size)+1)%levels.length]
        try {localStorage.setItem("oc-shot-size",String(size))} catch {}
        applySize()
      }
      group.append(b)
    }
  }
  const current=()=>(location.protocol==="file:" ? location.hash : location.pathname).match(/\/session\/(ses_[a-zA-Z0-9_-]{1,80})(?:\/|$)/)?.[1] || ""
  let session=current(), owner, body, previous="", frame=0
  const saved=new Map()
  const dismissed=new Set()
  const save=(mode)=>{if(session) saved.set(session,mode)}
  const resume=document.createElement("button")
  resume.type="button"
  resume.textContent="‹ Live Browser"
  resume.hidden=true
  resume.dataset.ocResume=""
  resume.style.cssText="position:fixed;right:0;top:42%;z-index:9999;padding:10px 12px;background:#162338;color:#abd3ff;border:1px solid #39516e;border-radius:14px 0 0 14px;font:500 13px system-ui"
  document.body.append(resume)
  resume.onclick=()=>{
    switchSession()
    if(!saved.has(session))return
    save("open")
    if(owner?.isConnected && owner.getAttribute("aria-selected")!=="true")owner.click()
    else {detach();save("floating")}
    queue()
  }
  function detach(){
    owner?.removeAttribute("data-oc-browser")
    unlock(body)
    body?.removeAttribute("data-oc-web-body")
    owner=body=null
    resize.disconnect()
  }
  function switchSession(){
    const next=current()
    if(next===session)return
    if(owner || saved.has(session)) send({state:"pause"})
    detach()
    session=next
    previous=""
    park(saved.has(session))
  }
  const resize = new ResizeObserver(queue)
  function queue() { if(!frame) frame=requestAnimationFrame(sync) }
  // Keep the tab strip live. Lock only the launchers under the native view.
  function unlock(panel) {
    if (!panel?.hasAttribute("data-oc-locked")) return
    panel.removeAttribute("data-oc-locked")
    panel.removeAttribute("inert")
  }
  function send(value) {
    const hideResume=value.state!=="pause" || !saved.has(session) || session!==current() || document.hidden ||
      !!document.querySelector('dialog[open],[role=dialog]:not([hidden]):not([aria-hidden=true]),[role=menu]:not([hidden]):not([aria-hidden=true])')
    if(resume.hidden!==hideResume)resume.hidden=hideResume
    if(value.state==="show" && body) {
      if(!body.hasAttribute("inert")) {
        body.setAttribute("data-oc-locked","")
        body.setAttribute("inert","")
      }
    } else unlock(body)
    const msg=JSON.stringify({...value,session})
    if(msg!==previous) { previous=msg; window.OCBrowserSlot.postMessage(msg) }
  }
  let parked=false
  function park(value) {
    parked=value
    for(const label of document.querySelectorAll("[data-oc-web-title]")) {
      const title=value ? "กลับไปที่ Live Browser" : "Live Browser"
      if(label.textContent!==title) label.textContent=title
    }
  }
  function release(keep) {
    park(keep)
    if(keep) save("minimized")
    else saved.delete(session)
    detach()
    send({state:keep ? "pause" : "close"})
  }
  window.ocBrowserTab={
    launch:id=>{
      switchSession()
      if(!session || session!==id)return false
      dismissed.delete(id)
      if(saved.get(id)==="floating" || (owner?.isConnected && owner.getAttribute("aria-selected")==="true" && body?.isConnected)){
        previous=""
        queue()
        return true
      }
      detach()
      const slot=document.querySelector('[data-pane-content] [role=tab][aria-selected=true][data-value^="new:"],[data-slot=session-side-pane] [role=tab][aria-selected=true][data-value^="new:"]')
      save(slot?"open":"floating")
      park(false)
      previous=""
      queue()
      return true
    },
    autoOpen:()=>{
      switchSession()
      if(!session || dismissed.has(session))return false
      const mode=saved.get(session)
      if(mode==="minimized")return false
      if(mode==="floating"){
        previous=""
        queue()
        return true
      }
      if(mode==="open" && owner?.isConnected && owner.getAttribute("aria-selected")==="true" && body?.isConnected){
        previous=""
        queue()
        return true
      }
      // Floating mode has no DOM/new-tab dependency, so an AI action can always
      // bring up the remote panel even while the user is in another tab.
      detach()
      save("floating")
      park(false)
      previous=""
      queue()
      return true
    },
    recover:ids=>{
      for(const id of ids)if(!saved.has(id))saved.set(id,"minimized")
      previous=""
      park(saved.has(session) && !owner)
      queue()
    },
    clear:id=>{const target=id||session;if(target)dismissed.add(target);if(!id||id===session)release(false);else saved.delete(id)},
    minimize:id=>{if(!id||id===session)release(true);else saved.set(id,"minimized")}
  }
  function install(pane,tab,panel) {
    const list=panel.querySelector("[data-scrollable] > div") || panel.querySelector("button")?.parentElement
    if(!list || list.querySelector("[data-oc-web-launch]")) return
    const rows=Array.from(list.children).filter(el=>el.matches("button"))
    const last=rows.at(-1)
    if(!last) return
    const button=document.createElement("button")
    button.type="button"
    button.dataset.ocWebLaunch=""
    button.className=last.className
    button.innerHTML='<span style="display:flex;gap:8px;align-items:center;font-size:13px;font-weight:440"><svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.6"><circle cx="12" cy="12" r="10"/><ellipse cx="12" cy="12" rx="4" ry="10"/><path d="M2 12h20"/></svg><span data-oc-web-title>Live Browser</span></span>'
    button.onclick=()=>{
      switchSession()
      if(!session && location.protocol!=="file:"){
        button.querySelector("[data-oc-web-title]").textContent="เริ่มแชทก่อนเปิดเบราว์เซอร์"
        return
      }
      if(session)dismissed.delete(session)
      const target=pane.querySelector('[role=tab][aria-selected=true]')
      if(!target) return
      if(owner && owner!==target) { owner.click(); return }
      park(false)
      save("open")
      owner=target
      owner.dataset.ocBrowser=""
      queue()
    }
    last.after(button)
    if(parked) park(true)
  }
  function sync() {
    frame=0
    imageControls()
    switchSession()
    if(!saved.has(session) && !resume.hidden)resume.hidden=true
    if(owner && !owner.isConnected) {
      detach()
      park(true)
    }
    let active=null
    for(const pane of document.querySelectorAll('[data-pane-content], [data-slot=session-side-pane] [data-component^=tabs]:not([data-pane-content])')) {
      const tab=pane.querySelector('[role=tab][aria-selected=true]')
      if(!tab || !(tab.dataset.value?.startsWith("new:") || /^(แท็บใหม่|new tab)$/i.test(tab.textContent.trim()))) continue
      const panel=Array.from(pane.querySelectorAll('[role=tabpanel]')).find(el=>
        el.getBoundingClientRect().height>0 && el.querySelector("button") && !el.parentElement.closest("[inert]") && (!el.hasAttribute("inert") || el.hasAttribute("data-oc-locked")))
      if(!panel) continue
      if(!owner && saved.get(session)==="open"){
        owner=tab
        owner.dataset.ocBrowser=""
        park(false)
      }
      if(owner===tab) active=panel
      else install(pane,tab,panel)
    }
    if(session && saved.get(session)==="floating"){
      if(document.hidden || document.querySelector('dialog[open],[role=dialog]:not([hidden]):not([aria-hidden=true]),[role=menu]:not([hidden]):not([aria-hidden=true])'))return send({state:"pause"})
      return send({state:"show",floating:true,rect:[.2,.1,.98,.55]})
    }
    if(session && saved.get(session)==="open" && (!owner || !active) &&
       (innerHeight>innerWidth || screen.orientation?.type?.startsWith("portrait")) &&
       !document.hidden && !document.querySelector('dialog[open],[role=dialog]:not([hidden]):not([aria-hidden=true])')){
      unlock(body)
      body=null
      return send({state:"show",portrait:true,rect:[.2,.1,.98,.55]})
    }
    if(!owner) { if(saved.has(session))send({state:"pause"}); return }
    if(active!==body) {
      unlock(body)
      body?.removeAttribute("data-oc-web-body")
      resize.disconnect()
      body=active
      if(body) {body.dataset.ocWebBody=""; resize.observe(body);resize.observe(owner.closest("[data-slot=session-side-pane]") || owner)}
    }
    if(!body) return send({state:"pause"})
    const r=body.getBoundingClientRect()
    const pane=owner.closest("[data-slot=session-side-pane]") || owner.closest("[data-pane-content]")
    const bounds=pane?.getBoundingClientRect()
    const strip=owner.closest("[data-pane-strip]") || owner
    const x=Math.max(0,r.left,bounds?.left||0)
    const y=Math.max(0,r.top,bounds?.top||0,strip.getBoundingClientRect().bottom)
    const end=Math.min(innerWidth,r.right,bounds?.right||innerWidth)
    const bottom=Math.min(innerHeight,r.bottom,bounds?.bottom||innerHeight)
    // During layout transitions a panel can briefly report the whole viewport.
    // Leave the launcher available and wait for a stable split instead of covering chat.
    const portrait=(innerHeight>innerWidth || screen.orientation?.type?.startsWith("portrait")) && y>0
    if(!portrait && x<innerWidth*.1) return send({state:"pause"})
    if(end-x<120 || bottom-y<100 || document.hidden ||
       Array.from(document.querySelectorAll('dialog[open],[role=dialog]:not([hidden]):not([aria-hidden=true]),[role=menu]:not([hidden]):not([aria-hidden=true])')).some(d=>d.getBoundingClientRect().height>0))
      return send({state:"pause"})
    send({state:"show",portrait,rect:[x/innerWidth,y/innerHeight,end/innerWidth,bottom/innerHeight]})
  }
  for(const method of ["pushState","replaceState"]){
    const original=history[method]
    history[method]=function(...args){
      const result=original.apply(this,args)
      switchSession()
      queue()
      return result
    }
  }
  window.addEventListener("pageshow",()=>{previous="";queue()})
  window.addEventListener("popstate",queue)
  new MutationObserver(queue).observe(document.body,{childList:true,subtree:true,attributes:true,attributeFilter:["aria-selected","hidden","inert","open","aria-hidden"]})
  for(const type of ["resize","transitionend","animationend","visibilitychange","pointerup"]) window.addEventListener(type,queue,true)
  queue()
})()
