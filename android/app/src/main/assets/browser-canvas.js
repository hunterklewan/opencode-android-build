(key,index=0) => {
  const choices=[]
  const v=window.visualViewport, x=v?.offsetLeft||0, y=v?.offsetTop||0
  const vw=v?.width||innerWidth, vh=v?.height||innerHeight
  for(const el of document.querySelectorAll("canvas")){
    const r=el.getBoundingClientRect(), css=getComputedStyle(el)
    const w=Math.min(x+vw,r.right)-Math.max(x,r.left)
    const h=Math.min(y+vh,r.bottom)-Math.max(y,r.top)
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
    return [(r.left-x)/vw,(r.top-y)/vh,(r.right-x)/vw,(r.bottom-y)/vh]
  }catch(e){return e.name}
}
