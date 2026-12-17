(() => {
  const names={scene:'ฉากหัวแชท',wall:'ลายพื้นหลัง',particle:'อนุภาค',badge:'ตราชื่อ',corner:'มุมข้อความ',divider:'เส้นแบ่ง',composer:'ช่องพิมพ์',footer:'ขอบล่าง'}
  const keys=Object.keys(names)
  function uri(key,paths){
    const h=key==='scene'?32:['divider','footer'].includes(key)?16:100
    if(!Array.isArray(paths))return ''
    const body=paths.slice(0,12).filter(p=>/^#[a-f0-9]{6}$/i.test(p.color)&&/^[Mm][MmLlHhVvQqCcZz0-9., -]{2,419}$/.test(p.d))
      .map(p=>'<path fill="'+p.color+'" d="'+p.d+'"/>').join('')
    return body?'data:image/svg+xml,'+encodeURIComponent('<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 100 '+h+'" preserveAspectRatio="none">'+body+'</svg>'):''
  }
  function css(t,scope){
    if(t.preset!=='studio'||!t.assets)return ''
    const live=scope==='body'
    const q=live?'body:not(:has(.settings-screen))':scope
    const color=(key,fallback)=>/^#[a-f0-9]{6}$/i.test(t[key])?t[key]:fallback
    const night=color('night','#071422'),rim=color('rim','#ffc268')
    const url=k=>t.assets[k]?'url("'+uri(k,t.assets[k])+'")':'none'
    const area=live?q+' [data-slot="session-timeline-scroll"]':q
    const title=live?q+' [data-slot="titlebar-v2"]':q+' .winter-scene'
    const name=live?q+' :is([data-slot="mobile-tabs-trigger"],[data-slot="titlebar-tab-item"][data-active="true"])':q+' .winter-title'
    const split=live?q+' [data-slot="session-compaction-line"]':q+' .studio-split'
    const path={fall:'translateY(120px)',rise:'translateY(-120px)',drift:'translate(120px,120px)'}[t.animation]||'translateY(120px)'
    return area+'{background:linear-gradient('+night+'de,'+night+'de),'+url('wall')+' center/158px 158px,'+night+'!important;color:white!important;isolation:isolate;'+(live?'':'position:relative;overflow:hidden;')+'}'+
      title+'{background:'+night+' '+url('scene')+' center / cover no-repeat!important;color:white!important;min-height:clamp(56px,10vw,106px);display:flex;align-items:center;padding-inline:10px}'+
      name+'{background:'+url('badge')+' 5px center/24px 24px no-repeat,'+night+'dd!important;border:1px solid '+rim+'!important;border-radius:10px;padding:5px 10px 5px 32px!important;color:white!important}'+
      q+' [data-slot="user-message-text"]{background-image:'+url('corner')+'!important;background-repeat:no-repeat!important;background-position:right top!important;background-size:36px 36px!important;padding-right:40px!important;box-shadow:inset 0 0 0 1px '+rim+'!important;color:white!important}'+
      split+'{display:block;background:'+url('divider')+' center/110px 16px repeat-x!important;height:16px!important}'+split+'::before{background:none!important}'+
      q+' [data-component="composer"]{background-image:'+url('composer')+','+url('footer')+'!important;background-size:40px 40px,110px 16px!important;background-repeat:no-repeat,repeat-x!important;background-position:right 6px top 5px,bottom!important;box-shadow:inset 0 0 0 1px '+rim+'!important;color:white!important;padding-bottom:17px!important}'+
      (t.assets.particle&&t.animation!=='none'&&t.motion!==false?
        '@media(prefers-reduced-motion:no-preference){@keyframes studioFlow{to{transform:'+path+'}}'+area+'::after{content:"";position:absolute;inset:-120px 0;pointer-events:none;z-index:1;background:'+url('particle')+' center/120px 120px repeat;opacity:.13;animation:studioFlow 16s linear infinite}}':'')
  }
  function merge(base,patch,task){
    const next=task.single?{...base}:{...(task.mode==='template'?base:{}),...patch}
    const assets={...(base.assets||{})}
    for(const k of task.targets)if(patch.assets?.[k]&&!base.locked?.includes(k))assets[k]=patch.assets[k]
    next.assets=assets;next.locked=base.locked||[];next.preset='studio'
    delete next.motif
    return next
  }
  window.ocStudio={keys,names,uri,css,merge}
})()
