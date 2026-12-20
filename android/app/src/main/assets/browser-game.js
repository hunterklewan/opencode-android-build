(action,a,key) => {
  if(location.origin!==a.origin)return null
  if(action==="browser_frame_diff"){
    const el=[...document.querySelectorAll("canvas")].filter(c=>c.clientWidth&&c.clientHeight).sort((x,y)=>y.clientWidth*y.clientHeight-x.clientWidth*x.clientHeight)[0]
    if(!el)return null
    const sample=document.createElement("canvas")
    sample.width=64;sample.height=36
    const ctx=sample.getContext("2d")
    ctx.drawImage(el,0,0,64,36)
    const now=ctx.getImageData(0,0,64,36).data
    const last=window.__ocLastFrame
    window.__ocLastFrame={el,now,w:el.width,h:el.height}
    const compare=last?.el===el&&last.w===el.width&&last.h===el.height
    let changed=0,light=0
    for(let i=0;i<now.length;i+=4){
      if(now[i]+now[i+1]+now[i+2]>24)light++
      if(compare && Math.abs(now[i]-last.now[i])+Math.abs(now[i+1]-last.now[i+1])+Math.abs(now[i+2]-last.now[i+2])>30)changed++
    }
    return JSON.stringify({changedPercent:compare?Math.round(1000*changed/2304)/10:null,nearlyBlack:light<5,visibility:document.visibilityState})
  }
  if(action==="browser_eval"){
    window[key]=null
    ;(async()=>{
      try{
        const result=await (0,eval)(a.js)
        const value=JSON.stringify({result:result??null})
        window[key]=value.length<=1048576 ? value : '{"error":"Result too large"}'
      }catch(e){window[key]=JSON.stringify({error:String(e).slice(0,500)})}
    })()
    return "started"
  }
  if(action==="browser_network"){
    const entries=performance.getEntries().filter(e=>['resource','navigation'].includes(e.entryType))
    return JSON.stringify(entries.slice(-50).map(e=>{
      const url=new URL(e.name)
      return {url:(url.origin+url.pathname).slice(0,180),method:e.entryType==="navigation"?"GET":null,status:e.responseStatus||null,type:e.initiatorType}
    }))
  }
  const canvas=[...document.querySelectorAll("canvas")].filter(c=>c.getBoundingClientRect().width>0 && c.getBoundingClientRect().height>0)
    .sort((a,b)=>b.clientWidth*b.clientHeight-a.clientWidth*a.clientHeight)[0]
  if(action==="releaseHold"){window[key]?.();return "Released"}
  if(action==="browser_click_image"){
    if(![a.width,a.height,a.x,a.y].every(Number.isInteger)||a.x<0||a.y<0||a.x>=a.width||a.y>=a.height)return null
    a.x=(window.visualViewport?.offsetLeft||0)+(a.x+.5)*(window.visualViewport?.width||innerWidth)/a.width
    a.y=(window.visualViewport?.offsetTop||0)+(a.y+.5)*(window.visualViewport?.height||innerHeight)/a.height
    action="browser_click_xy"
  }
  if(action==="browser_click_xy"){
    const x=a.x,y=a.y,el=document.elementFromPoint(x,y)
    if(!el)return null
    if(el.tagName==="CANVAS")el.tabIndex=0
    el.focus?.({preventScroll:true})
    for(const type of ["pointerdown","mousedown","pointerup","mouseup","click"]){
      const ctor=type.startsWith("pointer")?PointerEvent:MouseEvent
      el.dispatchEvent(new ctor(type,{bubbles:true,cancelable:true,clientX:x,clientY:y,button:0,buttons:type.endsWith("down")?1:0,pointerId:1,pointerType:"mouse",isPrimary:true}))
    }
    return "Dispatched"
  }
  if(!canvas)return null
  canvas.tabIndex=0
  canvas.focus({preventScroll:true})
  const codes={Enter:13,Escape:27,Backspace:8,Tab:9,ArrowLeft:37,ArrowUp:38,ArrowRight:39,ArrowDown:40," ":32}
  function emit(type,k){
    const code=/^[a-z]$/i.test(k)?"Key"+k.toUpperCase():/^\d$/.test(k)?"Digit"+k:k===" "?"Space":k==="Shift"?"ShiftLeft":k
    const n=codes[k]??(type==="keypress"?k:k.toUpperCase()).charCodeAt(0)
    canvas.dispatchEvent(new KeyboardEvent(type,{key:k,code,keyCode:n,which:n,charCode:type==="keypress"?n:0,shiftKey:/^[A-Z]$/.test(k)||(action==="browser_hold" && String(a.keys).includes("Shift") && !(type==="keyup" && k==="Shift")),bubbles:true,cancelable:true}))
  }
  if(action==="browser_hold"){
    const keys=[...new Set(String(a.keys).split("+").map(k=>k.trim()).map(k=>k==="Space"?" ":/^[wasd]$/i.test(k)?k.toLowerCase():k))]
    if(!Number.isInteger(a.ms)||a.ms<50||a.ms>3000||keys.length>3||keys.some(k=>!["w","a","s","d","ArrowLeft","ArrowRight","ArrowUp","ArrowDown","Shift"," "].includes(k)))return null
    codes.Shift=16
    let timer
    const release=()=>{
      if(!window[key])return
      delete window[key]
      clearTimeout(timer)
      removeEventListener("blur",release)
      removeEventListener("pagehide",release)
      for(const k of [...keys].reverse())emit("keyup",k)
    }
    window[key]=release
    addEventListener("blur",release)
    addEventListener("pagehide",release)
    timer=setTimeout(release,a.ms)
    for(const k of keys)if(window[key])emit("keydown",k)
    return "Hold dispatched"
  }
  if(action==="browser_key")for(const c of a.text){
    emit("keydown",c);emit("keypress",c);emit("keyup",c)
  } else emit(action==="browser_key_down"?"keydown":"keyup",a.key)
  return "Dispatched to canvas"
}
