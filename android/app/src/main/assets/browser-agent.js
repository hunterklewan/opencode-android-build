(action, arg, text="") => {
  if(action==="browser_site") {
    function keys(type){
      try {
        const store=window[type], names=[]
        for(let i=0;i<Math.min(40,store.length);i++){
          const k=store.key(i)
          names.push(/^[a-zA-Z_][a-zA-Z_.-]{0,31}$/.test(k)?k:"[masked]")
        }
        return {count:store.length,names}
      }catch{return "unavailable"}
    }
    const nav=performance.getEntriesByType("navigation")[0]
    const resources=performance.getEntriesByType("resource")
    return JSON.stringify({origin:location.origin,ready:document.readyState,contentType:document.contentType,
      status:nav?.responseStatus||null,protocol:nav?.nextHopProtocol||null,resources:resources.length,
      failedHTTP:resources.filter(r=>r.responseStatus>=400).length,
      localStorage:keys("localStorage"),sessionStorage:keys("sessionStorage")})
  }
  if(action==="browser_extract"){
    if(!Number.isSafeInteger(arg)||arg<0)return null
    const body=document.body
    if(!body||!body.getClientRects().length)return null
    const value=body.innerText||""
    if(arg>value.length)return null
    let end=Math.min(arg+4000,value.length)
    if(end<value.length && /[\uD800-\uDBFF]/.test(value[end-1]))end--
    return JSON.stringify({title:document.title.slice(0,200),offset:arg,next:end<value.length?end:null,total:value.length,text:value.slice(arg,end)})
  }
  if(action==="browser_wait") return document.body?.innerText.includes(text)?"found":null
  if(action==="browser_links"){
    const links=[]
    for(const el of document.links) {
      if(el.protocol==="https:" || (el.protocol==="http:" && el.origin===location.origin))links.push([el.innerText.slice(0,60),el.origin+el.pathname.slice(0,160)])
      if(links.length>=40)break
    }
    return JSON.stringify(links)
  }
  if(action==="browser_find"){
    const walker=document.createTreeWalker(document.body,NodeFilter.SHOW_TEXT)
    while(walker.nextNode()){
      const n=walker.currentNode
      if(n.nodeValue.includes(text)&&n.parentElement?.getClientRects().length){
        n.parentElement.scrollIntoView({block:"center"})
        return "Found"
      }
    }
    return "Not found"
  }
  const key = "__oc_visible_targets"
  if (action === "browser_scroll") {
    window.scrollBy(0, arg)
    delete window[key]
    return "Scrolled"
  }
  const vw=window.visualViewport?.width||innerWidth, vh=window.visualViewport?.height||innerHeight
  const ox=window.visualViewport?.offsetLeft||0, oy=window.visualViewport?.offsetTop||0
  const aim=(x,y)=>x>=ox && y>=oy && x<ox+vw && y<oy+vh ? [(x-ox)/vw,(y-oy)/vh] : null
  if(action==="point"){
    const {x,y}=arg
    if(!Number.isFinite(x)||!Number.isFinite(y)||!document.elementFromPoint(x,y))return null
    return aim(x,y)
  }
  const direct=action==="browser_target" || action==="aim_label"
  if (action === "browser_read" || direct) {
    const norm=s=>String(s||"").trim().replace(/\s+/g," ").normalize("NFC").toLowerCase()
    if(direct && (!norm(arg.label)||!["locate","click","fill","select"].includes(arg.op)))return null
    const targets = []
    const labels = []
    for (const el of document.querySelectorAll('a[href],button,summary,[role="button"],input,textarea,select')) {
      if (el.matches(":disabled,[aria-disabled=true],[inert]")) continue
      const b = el.getBoundingClientRect()
      const x = b.left + b.width/2, y = b.top + b.height/2
      if (!el.contains(document.elementFromPoint(x,y))) continue
      const names=[el.innerText,el.getAttribute("aria-label"),el.placeholder,el.title,el.id,el.name,
        ...Array.from(el.labels||[],l=>l.innerText),...(el.getAttribute("aria-labelledby")||"").split(" ").map(id=>document.getElementById(id)?.innerText)]
      if(direct && !names.some(n=>norm(n)===norm(arg.label)))continue
      const label = (el.innerText || el.getAttribute("aria-label") || el.placeholder || el.title || el.tagName).slice(0,160)
      const kind = el.type || el.tagName
      targets.push({el,x,y,href:el.href,label:el.innerText})
      labels.push(targets.length + " " + kind + " " + label)
      if (targets.length >= 60) break
    }
    if(direct){
      if(targets.length!==1)return targets.length?"Ambiguous label. Use browser_read IDs.":"No visible exact match"
      const t=targets[0]
      if(action==="aim_label")return aim(t.x,t.y)
      if(arg.op==="locate")return JSON.stringify({x:t.x,y:t.y,kind:t.el.tagName,viewport:[innerWidth,innerHeight]})
      if(arg.op==="fill" && namesSensitive(t.el))return null
      action="browser_"+arg.op
      arg=1
    }
    function namesSensitive(el){
      return /password|passcode|otp|token|secret|cvv|รหัส/i.test(Array.from(el.labels||[],l=>l.innerText).join(" "))
    }
    window[key] = targets
    if(!direct)return labels.join("\n") + "\n---\n" + (document.body?.innerText || "").slice(0,4000)
  }
  const item = window[key]?.[arg-1]
  if (!item || !item.el.isConnected) return null
  const {el,x,y} = item
  const b = el.getBoundingClientRect()
  if (el.disabled || item.href !== el.href || item.label !== el.innerText ||
      Math.abs(b.left+b.width/2-x)>2 || Math.abs(b.top+b.height/2-y)>2 ||
      !el.contains(document.elementFromPoint(x,y))) return null
  if (action === "aim") return aim(x,y)
  if(action==="browser_fill" || action==="browser_select"){
    if(el.readOnly || /password|passcode|one-time|otp|token|credit|cc-|secret|cvv|รหัส/i.test([el.autocomplete,el.name,el.id,el.placeholder,el.getAttribute("aria-label")].join(" ")))return null
    if(action==="browser_select"){
      if(el.tagName!=="SELECT")return null
      const option=[...el.options].find(o=>o.text===text&&!o.matches(":disabled"))
      if(!option)return null
      el.selectedIndex=option.index
    } else {
      if(!["text","search","textarea"].includes(el.type))return null
      const proto=el.tagName==="TEXTAREA"?HTMLTextAreaElement.prototype:HTMLInputElement.prototype
      Object.getOwnPropertyDescriptor(proto,"value").set.call(el,text)
    }
    delete window[key]
    for(const name of ["input","change"])el.dispatchEvent(new Event(name,{bubbles:true}))
    return "Updated"
  }
  if (action === "browser_click") {
    delete window[key]
    el.click()
    return "Click dispatched"
  }
  return null
}
