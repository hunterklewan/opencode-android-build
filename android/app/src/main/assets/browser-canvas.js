(key,index=0) => {
  const choices=[]
  for(const el of document.querySelectorAll("canvas")){
    const r=el.getBoundingClientRect(), css=getComputedStyle(el)
    const w=Math.min(innerWidth,r.right)-Math.max(0,r.left)
    const h=Math.min(innerHeight,r.bottom)-Math.max(0,r.top)
    if(w<=0||h<=0||!el.width||!el.height||css.visibility==="hidden"||css.opacity==="0")continue
    choices.push({el,r,area:w*h})
  }
  const item=choices.sort((a,b)=>b.area-a.area)[index]
  if(!item)return "missing"
  const {el,r}=item
  if(el.width*el.height>16777216)return "oversize"
  try {
    const result=el.toDataURL()
    const prefix="data:image/png;base64,"
    if(!result.startsWith(prefix))return "unavailable"
    const bytes=result.slice(prefix.length)
    if(bytes.length>6000000)return "oversize"
    window[key]=bytes
    return [r.left/innerWidth,r.top/innerHeight,r.right/innerWidth,r.bottom/innerHeight]
  }catch(e){return e.name}
}
