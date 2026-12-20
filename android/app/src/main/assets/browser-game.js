(action,a,key) => {
  if(location.origin!==a.origin)return null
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
  const canvas=[...document.querySelectorAll("canvas")].find(c=>c.getBoundingClientRect().width>0)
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
    const code=/^[a-z]$/i.test(k)?"Key"+k.toUpperCase():/^\d$/.test(k)?"Digit"+k:k===" "?"Space":k
    const n=codes[k]??(type==="keypress"?k:k.toUpperCase()).charCodeAt(0)
    canvas.dispatchEvent(new KeyboardEvent(type,{key:k,code,keyCode:n,which:n,charCode:type==="keypress"?n:0,shiftKey:/^[A-Z]$/.test(k),bubbles:true,cancelable:true}))
  }
  if(action==="browser_key")for(const c of a.text){
    emit("keydown",c);emit("keypress",c);emit("keyup",c)
  } else emit(action==="browser_key_down"?"keydown":"keyup",a.key)
  return "Dispatched to canvas"
}
