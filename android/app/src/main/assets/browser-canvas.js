(key) => {
  let best=null, area=0
  for(const el of document.querySelectorAll("canvas")){
    const r=el.getBoundingClientRect(), css=getComputedStyle(el)
    const w=Math.min(innerWidth,r.right)-Math.max(0,r.left)
    const h=Math.min(innerHeight,r.bottom)-Math.max(0,r.top)
    if(w<=0||h<=0||!el.width||!el.height||css.visibility==="hidden"||css.opacity==="0")continue
    if(w*h>area){area=w*h;best=el}
  }
  if(!best)return "missing"
  if(best.width*best.height>16777216)return "oversize"
  try {
    const result=best.toDataURL("image/jpeg",0.92)
    const prefix="data:image/jpeg;base64,"
    if(!result.startsWith(prefix))return "unavailable"
    const bytes=result.slice(prefix.length)
    if(bytes.length>3000000)return "oversize"
    window[key]=bytes
    return "ready"
  }catch(e){return e.name}
}
