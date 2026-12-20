(entries=performance.getEntries())=>{
  const rows=[]
  for(let i=entries.length-1;i>=0 && rows.length<100;i--){
    const e=entries[i]
    if(e.entryType!=="navigation" && e.entryType!=="resource")continue
    try{
      const url=new URL(e.name)
      if(!["http:","https:"].includes(url.protocol))continue
      const path=url.pathname.replace(/[^/]{40,}/g,"[masked]")
      rows.push({url:(url.origin+path).slice(0,180),method:e.entryType==="navigation"?"GET":null,
        delivery:e.deliveryType||null,transferBytes:e.transferSize??null,status:e.responseStatus||null,type:e.initiatorType,startMs:Math.round(e.startTime),durationMs:Math.round(e.duration)})
    }catch{}
  }
  return JSON.stringify(rows.reverse())
}
