(action,a={})=>{
  const norm=s=>String(s||"").trim().replace(/\s+/g," ").normalize("NFC").toLowerCase()
  const field=e=>e.matches("input,textarea,select")
  const names=e=>[e.getAttribute("aria-label"),...(e.getAttribute("aria-labelledby")||"").split(/\s+/).map(id=>document.getElementById(id)?.innerText),
    ...Array.from(e.labels||[],l=>l.innerText),e.placeholder,e.title,field(e)?null:e.innerText,e.name,e.id,e.getAttribute("data-testid")].filter(Boolean).map(s=>s.trim().slice(0,140))
  const privateField=e=>field(e)&&/password|passcode|one-time|otp|token|secret|cvv|cc-|credit|รหัส/i.test([e.type,e.autocomplete,...names(e)].join(" "))
  const row=e=>{
    const r=e.getBoundingClientRect(),x=r.left+r.width/2,y=r.top+r.height/2
    if(!r.width||!r.height||getComputedStyle(e).opacity==="0"||!e.contains(document.elementFromPoint(x,y)))return null
    return {kind:e.getAttribute("role")||e.type||e.tagName,label:privateField(e)?"[private]":names(e)[0]||"",x:Math.round(x),y:Math.round(y),
      width:Math.round(r.width),height:Math.round(r.height),enabled:!e.matches(":disabled,[aria-disabled=true],[inert]")}
  }
  const all=()=>Array.from(document.querySelectorAll('button,a[href],input,textarea,select,summary,canvas,[draggable=true],[role=button],[role=tab],[data-testid]'))
  const find=label=>{
    if(!norm(label))return []
    return all().filter(e=>names(e).some(n=>norm(n)===norm(label))&&row(e))
  }
  if(action==="browser_private_input"){
    const fields=Array.from(document.querySelectorAll('input[type=password]')).filter(e=>!e.disabled&&!e.readOnly&&e.getClientRects().length)
    if(fields.length!==1)return "manual"
    fields[0].focus()
    return document.activeElement===fields[0]?"focused":"manual"
  }
  if(action==="browser_snapshot")return JSON.stringify({viewport:[innerWidth,innerHeight],targets:all().slice(0,800).map(row).filter(Boolean).slice(0,80)})
  if(action==="browser_fill_form"){
    if(!Array.isArray(a.fields)||!a.fields.length||a.fields.length>12)return "Invalid fields"
    const plan=[]
    for(const item of a.fields){
      const matches=find(item.label)
      const e=matches[0]
      if(matches.length!==1||!["text","search","textarea"].includes(e.type)||e.readOnly||!row(e).enabled||privateField(e)||typeof item.text!=="string"||item.text.length>1000||plan.some(v=>v.e===e))return "Invalid, ambiguous or protected field"
      plan.push({e,...{text:item.text,label:item.label}})
    }
    for(const {e,text,label} of plan){
      if(!e.isConnected||!row(e)?.enabled||privateField(e)||e.readOnly||!names(e).some(n=>norm(n)===norm(label)))return "Form changed. Check partial updates."
      const proto=e.tagName==="TEXTAREA"?HTMLTextAreaElement.prototype:HTMLInputElement.prototype
      Object.getOwnPropertyDescriptor(proto,"value").set.call(e,text)
      for(const name of ["input","change"])e.dispatchEvent(new Event(name,{bubbles:true}))
    }
    return "Updated "+plan.length
  }
  const matches=find(a.label)
  if(matches.length!==1)return matches.length?"Ambiguous":"Missing"
  const el=matches[0],info=row(el)
  if(action==="browser_inspect"){
    const style=getComputedStyle(el)
    return JSON.stringify({...info,color:style.color,display:style.display,fontSize:style.fontSize,position:style.position})
  }
  if(action==="browser_assert")return info.enabled?"PASS":"Disabled"
  if(!info.enabled||privateField(el))return "Unavailable"
  if(action==="browser_drag_drop"){
    const dest=find(a.destination)
    if(dest.length!==1||!row(dest[0]).enabled||privateField(dest[0]))return "Invalid destination"
    const dataTransfer=new DataTransfer()
    function drag(node,type){
      const r=row(node)
      if(!r)return false
      return node.dispatchEvent(new DragEvent(type,{clientX:r.x,clientY:r.y,bubbles:true,cancelable:true,dataTransfer}))
    }
    if(!drag(el,"dragstart"))return "Rejected"
    try {
      drag(dest[0],"dragenter")
      if(drag(dest[0],"dragover"))return "Drop refused"
      drag(dest[0],"drop")
      return "Dispatched"
    } finally {drag(el,"dragend")}
  }
  const events={browser_hover:["mouseover","mousemove"],browser_double_click:["click","click","dblclick"],browser_right_click:["contextmenu"]}[action]
  if(!events)return "Unsupported"
  events.forEach((name,i)=>el.dispatchEvent(new MouseEvent(name,{bubbles:true,cancelable:true,clientX:info.x,clientY:info.y,button:name==="contextmenu"?2:0,detail:name==="dblclick"?2:i+1})))
  return "Dispatched"
}
