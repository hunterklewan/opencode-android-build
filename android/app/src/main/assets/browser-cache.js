async (index,offset,path)=>{
  if(!window.isSecureContext || !("caches" in window))return {error:"Cache Storage unavailable in this context"}
  try{
    const names=await caches.keys()
    if(index<0)return {cacheCount:names.length,indices:names.slice(0,100).map((_,i)=>i),origin:location.origin}
    if(index>=names.length || offset<0)return {error:"Invalid cache index or offset"}
    const name=names[index]
    if(path){
      const url=new URL(path,location.origin)
      if(url.origin!==location.origin||url.pathname!==path||url.search||url.hash||
        !/\.(?:css|js|mjs|txt|webmanifest|svg|json)$/i.test(path))return {error:"Use a same-origin static asset path without query"}
      const response=await caches.match(url.href,{cacheName:name})
      if(!response||!response.ok||response.redirected||response.type==="opaque"||
        (response.url && response.url!==url.href))return {error:"No readable cached response"}
      if(/private|no-store/i.test(response.headers.get("cache-control")||""))return {error:"Private response"}
      const type=(response.headers.get("content-type")||"").split(";")[0].trim()
      if(!/^(text\/(css|javascript|plain)|application\/(javascript|json|manifest\+json)|image\/svg\+xml)$/i.test(type)||!response.body)return {error:"Unsupported cached type"}
      const reader=response.body.getReader(),decoder=new TextDecoder()
      let text="",bytes=0
      try{
        while(text.length<=offset+4000){
          const {value,done}=await reader.read()
          if(done){text+=decoder.decode();break}
          bytes+=value.length
          if(bytes>2097152)return {error:"Asset exceeds read limit"}
          text+=decoder.decode(value,{stream:true})
        }
      }finally{reader.cancel().catch(()=>{})}
      let end=offset+4000
      if(/[\uD800-\uDBFF]/.test(text[end-1]||""))end--
      return {type,offset,next:text.length>end?end:null,text:text.slice(offset,end)}
    }
    if(!await caches.has(name))return {error:"Cache changed. List again"}
    const keys=await (await caches.open(name)).keys()
    const rows=keys.slice(offset,offset+50).map(r=>{
      const u=new URL(r.url)
      return {origin:u.origin,path:u.pathname.replace(/[^/]{40,}/g,"[masked]").slice(0,200),query:!!u.search}
    })
    return {index,count:keys.length,rows,next:keys.length>offset+50?offset+50:null}
  }catch(e){return {error:e.name||"Cache unavailable"}}
}
