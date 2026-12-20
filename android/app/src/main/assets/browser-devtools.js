(op)=>{
  const k=Symbol.for("oc.browser.diagnostics")
  const state=window[k] ||= {picked:null}
  if(op==="stop"){
    state.cancel?.()
    state.stop?.()
    delete window[k]
    return "Stopped"
  }
  if(op==="pick"){
    state.cancel?.()
    state.picked=null
    const cover=document.createElement("div")
    cover.style.cssText="position:fixed;inset:0;z-index:2147483647;cursor:crosshair;touch-action:none;outline:2px solid #38bdf8;outline-offset:-2px"
    const timer=setTimeout(()=>cover.remove(),15000)
    state.cancel=()=>{clearTimeout(timer);cover.remove()}
    cover.addEventListener("click",e=>{
      e.preventDefault()
      e.stopPropagation()
      state.cancel()
      const el=document.elementFromPoint(e.clientX,e.clientY)
      if(!el||el.closest('input[type=password],[autocomplete=current-password],[autocomplete=new-password],[autocomplete=one-time-code]'))return
      const r=el.getBoundingClientRect(),style=getComputedStyle(el)
      const rect=[r.left,r.top,r.width,r.height].map(Math.round)
      state.picked={tag:el.tagName,role:el.getAttribute("role")?.slice(0,30),rect,point:[e.clientX,e.clientY],
        viewport:[innerWidth,innerHeight],relative:[(e.clientX-r.left)/r.width,(e.clientY-r.top)/r.height],
        fontSize:style.fontSize,color:style.color}
      const mark=document.createElement("div")
      mark.style.cssText="position:fixed;pointer-events:none;outline:2px solid #38bdf8;z-index:2147483647"
      Object.assign(mark.style,{left:r.left+"px",top:r.top+"px",width:r.width+"px",height:r.height+"px"})
      document.body.append(mark)
      setTimeout(()=>mark.remove(),1100)
    },{once:true})
    document.body.append(cover)
    return "Tap an element within 15 seconds"
  }
  if(op==="picked")return JSON.stringify(state.picked)
  if(op==="start"&&!state.stop){
    const events=[],ctrl=new AbortController(),opts={signal:ctrl.signal}
    const add=(type,status)=>{if(!ctrl.signal.aborted){events.push([Math.round(performance.now()),type,status]);if(events.length>50)events.shift()}}
    state.events=events
    const WS=window.WebSocket
    const proxy=new Proxy(WS,{construct(target,args,ctor){
      const ws=Reflect.construct(target,args,ctor)
      add("ws","connecting")
      let count=0
      ws.addEventListener("open",()=>add("ws","open"),opts)
      ws.addEventListener("error",()=>add("ws","error"),opts)
      ws.addEventListener("close",e=>add("ws.close",e.code),opts)
      ws.addEventListener("message",()=>{state.received++;if(++count===1)add("ws","first message")},opts)
      return ws
    }})
    state.received=0
    window.WebSocket=proxy
    const observer=new PerformanceObserver(list=>{
      for(const r of list.getEntries()){if(r.entryType==="longtask")state.longTasks++;else add(r.initiatorType,r.responseStatus||"unknown")}
    })
    state.longTasks=0;observer.observe({entryTypes:["resource","longtask"].filter(t=>PerformanceObserver.supportedEntryTypes.includes(t))})
    window.addEventListener("error",e=>add("error",e.lineno||0),opts)
    window.addEventListener("unhandledrejection",()=>add("promise","rejected"),opts)
    state.stop=()=>{
      observer.disconnect();ctrl.abort()
      if(window.WebSocket===proxy)window.WebSocket=WS
      delete state.stop
    }
  }
  if(op==="perf")return JSON.stringify({resources:performance.getEntriesByType("resource").length,
    heapMB:performance.memory?Math.round(performance.memory.usedJSHeapSize/1048576):null,
    longTasks:state.stop && PerformanceObserver.supportedEntryTypes.includes("longtask")?state.longTasks:null,visibility:document.visibilityState})
  return JSON.stringify({monitor:!!state.stop,wsMessages:state.received||0,events:state.events||[]})
}
