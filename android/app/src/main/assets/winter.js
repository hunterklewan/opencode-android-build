// Graphics only. Keep menu hit targets and the virtual timeline geometry intact.
window.ocWinter = (() => {
  const art=(w,h,body)=>'url("data:image/svg+xml,'+encodeURIComponent(
    '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 '+w+' '+h+'"><defs>'+
    '<linearGradient id="r" x2="0.4" y2="1"><stop stop-color="#ff4748"/><stop offset=".5" stop-color="#b20010"/><stop offset="1" stop-color="#46000a"/></linearGradient>'+
    '<linearGradient id="s" x2="0" y2="1"><stop stop-color="white"/><stop offset=".55" stop-color="#e8eff9"/><stop offset="1" stop-color="#8392ab"/></linearGradient>'+
    '<linearGradient id="g"><stop stop-color="#884000"/><stop offset=".4" stop-color="#fff6a7"/><stop offset=".66" stop-color="#ffa829"/><stop offset="1" stop-color="#854100"/></linearGradient></defs>'+body+'</svg>').replaceAll("'",'%27')+'")'
  const hat=art(60,46,'<path fill="url(#r)" d="M4 11Q18 -5 37 3Q54 9 54 35L48 34L40 20L39 26Z"/><path fill="url(#s)" d="M1 13Q0 4 18 8Q41 11 44 23Q45 30 39 29Q24 18 4 18Q0 18 1 13"/><circle cx="52" cy="37" r="7" fill="url(#s)"/>')
  const snow=art(120,15,'<path fill="url(#s)" d="M1 10Q7 5 24 6T60 3Q86 -2 111 5Q119 7 119 14Q103 8 94 10T66 9Q51 7 34 10T1 10"/>')
  const flake=art(60,60,'<g stroke="white" opacity=".21" stroke-width="2.5" fill="none">'+Array.from({length:6},(_,i)=>'<path transform="rotate('+i*60+' 30 30)" d="M30 30V2M23 7L30 14L37 7M20 14L30 23L40 14"/>').join('')+'</g>')
  const bell=art(80,50,'<path fill="#175125" d="M28 25L4 13L8 22L0 26L13 31L6 40L32 34 M52 25L76 13L72 22L80 26L67 31L74 40L48 34"/><path fill="url(#r)" d="M40 12C8 -14 11 22 38 17L13 35L24 35L40 20L59 37L68 35L44 18C72 21 69 -13 40 12"/><circle cx="40" cy="42" r="6" fill="url(#g)"/><path fill="url(#g)" stroke="#854100" d="M23 40Q29 36 29 25C30 9 50 9 51 25Q51 36 57 40Q40 47 23 40"/><circle cx="40" cy="12" r="5" fill="url(#r)"/>')
  const holly=art(40,32,'<path fill="#337127" stroke="#7c9b31" d="M38 16Q25 10 24 2L17 7L6 3L9 12L1 15L10 19L5 28L18 24L22 30Z"/><path stroke="#9fbc43" d="M5 15L34 16M14 15L10 8M19 16L12 22"/>'+[[28,12],[26,20],[33,17]].map(([x,y])=>'<circle cx="'+x+'" cy="'+y+'" r="4" fill="url(#r)"/>').join(''))
  const lights=art(80,12,'<path d="M0 2Q40 9 80 2" fill="none" stroke="#a76d28"/>'+[6,23,40,57,74].map((x,i)=>'<circle cx="'+x+'" cy="'+(i%2?7:5)+'" r="3.6" fill="#ff9522" opacity=".29"/><circle cx="'+x+'" cy="'+(i%2?7:5)+'" r="1.6" fill="#ffdc90"/>').join(''))
  const bow=art(64,34,'<path fill="url(#g)" d="M29 13L13 31L24 27L27 34L33 16L46 33L47 27L56 30L36 12Z"/><path fill="none" stroke="url(#g)" stroke-width="6" d="M32 13C0 26 4 -16 32 13C63 29 61 -16 32 13Z"/><circle cx="32" cy="13" r="6" fill="url(#g)"/>')
  return (scope,t={})=>{
    const color=(key,def)=>/^#[0-9a-f]{6}$/i.test(t[key])?t[key]:def
    const tempo=[0,20,12,7][t.tempo]||12
    const spacing=[0,220,150,96][t.density]||150
    const animated=t.motion!==false
    const dust=art(511,617,Array.from({length:Math.round(2600/spacing)},(_,i)=>'<circle cx="'+((i*131+i*i*19)%511)+'" cy="'+((i*79+i*i*37)%617)+'" r="'+(0.55+i%4*.23)+'" fill="white" opacity=".36"/>').join(''))

    const live=scope==='body'
    const prefix=live?'body:not(:has(.settings-screen))':scope
    const rule=(s,v)=>{
      if((t.tools===false&&/tool-trigger|collapsed-tool-group|context-tool-group|reasoning-part|bash-output|tool-indicator|activity-chip/.test(s))||
         (t.ribbon===false&&s.includes('session-compaction'))||
         (t.tabs===false&&s.includes('session-mobile'))||
         (t.scene===false&&s.includes('titlebar-v2'))||
         (t.bulbs===false&&s.includes('titlebar-tab-item')&&s.endsWith('::after')))return ''
      return prefix+' '+s+'{'+v+'}'
    }
    const scene=t.scene===false?'':'background:#03101d url("/__oc_winter.webp") center 52% / cover no-repeat!important;color:white!important;'
    const edge=t.glow===false?'':'border:1px solid #ff9779!important;box-shadow:inset 0 2px 5px #fff8,inset 0 -3px 6px #ff492344,0 0 13px #f43f3366!important;color:#fff!important;'
    const night='background:radial-gradient(ellipse at 75% 15%,#061728,transparent 65%),#010a13!important;color:#f4f7ff!important;'
    const red='background:linear-gradient(#b70615,#520110 75%,#a31114)!important;border:1px solid #dd8046!important;border-radius:12px!important;color:white!important;'
    const field=live?prefix+' [data-slot="session-timeline-scroll"]':scope
    const snowfall=animated&&t.snowfall!==false?
      field+'{isolation:isolate;'+(live?'':'overflow:clip;position:relative')+'}'+
      field+'::after{content:"";pointer-events:none;position:absolute;inset:-617px 0 0 -32px;z-index:1;background-image:'+dust+';background-size:511px 617px;animation:ocSnow'+spacing+' '+tempo*3+'s linear infinite}'+
      '@keyframes ocSnow'+spacing+'{to{transform:translate3d(0,617px,0)}}':''
    const motion=animated?'@media(prefers-reduced-motion:no-preference){'+snowfall+
      '@keyframes ocGlow{from{opacity:.52}to{opacity:1}}@keyframes ocBell{from{transform:translateX(-50%) rotate(-7deg)}to{transform:translateX(-50%) rotate(7deg)}}'+
      rule(':is(.winter-title,[data-slot="mobile-tabs-trigger"],[data-slot="titlebar-tab-item"][data-active="true"])::after','animation:ocGlow '+tempo/7+'s ease-in-out infinite alternate')+
      rule('[data-slot="session-compaction-label"]::before','transform-origin:top;animation:ocBell '+tempo/10+'s ease-in-out infinite alternate')+
      rule('[data-component="composer"] button','transition:transform 150ms ease-out')+
      rule('[data-component="composer"] button:active','transform:scale(.94)')+'}':''
    const css=(live?
      rule('[data-slot="titlebar-v2"]',scene+'height:clamp(82px,16vw,142px)!important;min-height:78px!important;align-items:center!important;')+
      rule('[data-slot="session-timeline-scroll"]',night)+
      rule('[data-slot="mobile-tab-title"]','color:#fff!important;'):
      scope+'{'+night+'}'+rule('.winter-scene',scene+'display:flex;align-items:center;height:92px;margin:-16px -16px 14px;padding:8px;border-radius:12px 12px 0 0;'))+
      rule(':is(.winter-title,[data-slot="mobile-tabs-trigger"],[data-slot="titlebar-tab-item"][data-active="true"][data-orientation="horizontal"])',
        'color:#fff!important;position:relative;overflow:visible!important;max-width:39%;border:2px solid #bd792d!important;border-radius:11px!important;background:linear-gradient(#79151a,#350109 65%,#6d1112)!important;box-shadow:inset 0 0 7px #e38a3655,0 3px 10px #43100b!important;padding:5px 9px!important;')+
      rule(':is(.winter-title,[data-slot="mobile-tabs-trigger"],[data-slot="titlebar-tab-item"][data-active="true"][data-orientation="horizontal"])::before',
        'content:"";position:absolute;inset:-14px -3px auto;height:27px;background:'+(t.bow===false?'none':bow)+' center top/42px 23px no-repeat,'+snow+' left bottom/51% 15px no-repeat,'+snow+' right bottom/51% 15px no-repeat;pointer-events:none;')+
      rule(':is(.winter-title,[data-slot="mobile-tabs-trigger"],[data-slot="titlebar-tab-item"][data-active="true"][data-orientation="horizontal"])::after',
        'content:"";position:absolute;inset:auto 4px -11px;height:10px;background:'+lights+' center/66px 10px repeat-x;pointer-events:none;')+
      rule('[data-slot="session-mobile-view-navigation"]','background:#020b15!important;')+
      rule('[data-slot="session-mobile-view-tabs"] [role="tab"]','background:linear-gradient(#22303d,#010a13)!important;border:1px solid #48525d!important;border-radius:16px 16px 0 0!important;color:#eff5ff!important;')+
      rule('[data-slot="session-mobile-view-tabs"] [role="tab"][aria-selected="true"]','background:'+snow+' center -3px/100% 11px no-repeat,linear-gradient(#e30a18,#60000b 75%,#98010b)!important;border-color:#fc5232!important;box-shadow:0 2px 9px #ff642b99!important;color:white!important;')+
      rule('[data-slot="session-compaction-divider"]','display:flex!important;align-items:center!important;width:100%;height:auto!important;min-height:68px!important;gap:0!important;padding:29px 0 6px!important;overflow:visible!important;background:none;border:0;opacity:1!important;')+
      rule('[data-slot="session-compaction-line"]::after','content:"";position:absolute;right:0;top:50%;width:35px;height:30px;transform:translateY(-50%);background:'+holly+' center/contain no-repeat;pointer-events:none;')+
      rule('[data-slot="session-compaction-label"] + [data-slot="session-compaction-line"]::after','left:0;right:auto;transform:translateY(-50%) scaleX(-1);')+
      rule('[data-slot="session-compaction-line"]','position:relative!important;overflow:visible!important;flex:1;min-width:0;border-radius:5px;box-shadow:0 0 7px #eaac633a;')+
      rule('[data-slot="session-compaction-line"]::before','background:linear-gradient(#fff8,transparent 44%,#24000877),repeating-linear-gradient(135deg,#a5000b 0 8px,#fffbef 8px 16px)!important;')+
      rule('[data-slot="session-compaction-label"]','display:flex;align-items:center;position:relative;overflow:visible!important;color:#fff5dc!important;background:linear-gradient(#951719,#460205)!important;border:2px solid #efb255;border-radius:9px;padding:4px 13px;box-shadow:inset 0 0 0 2px #651404,0 0 8px #ff981c55;line-height:20px!important;font-size:14px!important;font-weight:600;')+
      rule('[data-slot="session-compaction-label"]::before','content:"";position:absolute;top:-26px;left:50%;transform:translateX(-50%);width:58px;height:33px;background:'+bell+' center/contain no-repeat;pointer-events:none;')+
      rule('[data-slot="session-compaction-divider"][data-state="done"] [data-slot="session-compaction-label"]::after','content:"✓";margin-left:7px;border:1px solid;border-radius:50%;width:15px;height:15px;font:12px/15px sans-serif;text-align:center')+
      rule('[data-component="collapsed-tool-group"] > [data-component="collapsible"] > [data-slot="collapsible-trigger"]','height:auto!important;min-height:36px!important;padding:7px 8px!important;margin:0!important;color:#fff!important;background:transparent!important;')+
      rule('[data-component="context-tool-group-trigger"]','height:auto!important;border:0!important;background:none!important;box-shadow:none!important;min-height:22px!important;line-height:22px!important;')+
      rule('[data-component="collapsed-tool-group"] [data-slot="context-tool-group-title"]','font-weight:600;color:#f6f7fa!important;')+
      rule('[data-component="collapsed-tool-group"] > [data-component="collapsible"] > [data-slot="collapsible-content"]','margin-inline:0!important;padding-inline:0!important;')+
      rule('[data-component="context-tool-group-list"],'+prefix+' [data-component="reasoning-part"]','border:1px solid #354553!important;background:#06111c!important;border-radius:12px;gap:0!important;padding:0!important;')+
      rule('[data-slot="context-tool-group-item"]','margin:0!important;padding:6px 11px!important;min-height:30px!important;border-top:1px solid #263444;')+
      rule('[data-slot="context-tool-group-item"]:first-child','border-top:0;')+
      rule('[data-component="reasoning-part"] [data-slot="collapsible-trigger"]','background:linear-gradient(#1c2d3c,#101d28)!important;border-radius:10px!important;min-height:34px!important;padding:6px 11px!important;margin:0!important;')+
      rule('[data-slot="context-tool-group-item"] [data-component="reasoning-part"]','border:none!important;background:transparent!important;')+
      rule('[data-slot="context-tool-group-item"]:has([data-component="reasoning-part"])','padding:0!important;')+
      rule('[data-component="reasoning-part"] [data-slot="context-tool-group-title"]::before','content:"•••";display:inline-block;background:#38d676;color:#003620;border-radius:10px;margin-right:7px;font:10px/15px sans-serif;text-align:center;width:18px')+
      rule('[data-slot="context-tool-group-item"] [data-slot="basic-tool-tool-title"]','background:linear-gradient(#087747,#00462c);border-radius:5px;padding:1px 6px;color:white!important;')+
      rule('[data-kind="tool-error-card"] :is([data-slot="basic-tool-tool-title"],[data-slot="tool-error-card-failed"])','color:#ff9c90!important;background:#531318!important;')+
      rule('[data-slot="composer-touch-bar"]','background:#030c16!important;border-radius:14px;')+
      rule('[data-component="bash-output"]','color:#e6edf5!important;background:#060e16!important;border-radius:9px;')+
      rule('[data-slot="basic-tool-tool-indicator"]','color:#57d786!important;')+
      rule('[data-component="markdown"] ul li > strong:first-child','background:linear-gradient(#0c7748,#00492b);color:white!important;border-radius:5px;padding-inline:3px;')+
      rule('[data-slot="user-message-text"]',edge+'background-image:'+(t.hat===false?'none':hat)+',linear-gradient(#91354444,#09031170)!important;background-position:right top,center!important;background-size:39px auto,100% 100%!important;background-repeat:no-repeat!important;padding:12px 40px 12px 14px!important;')+
      rule('[data-component="composer"]',edge+'background-image:'+snow+','+(t.flakes===false?'none':flake)+',linear-gradient(#af213232,#05091466)!important;background-position:right top,right 8px center,center!important;background-size:94px auto,48px auto,100% 100%!important;background-repeat:no-repeat!important;')+
      rule('[data-component="markdown"] :is(p,li)', 'color:#f3f6ff!important;')+
      rule('[data-component="markdown"] li::marker','color:#4bd268!important;')+
      rule('[data-component="markdown"] :not(pre)>code','background:#142538!important;color:#fff!important;border-radius:6px;')+
      rule('[data-slot="session-compaction-line"]','background:repeating-linear-gradient(135deg,#b50a15 0 7px,#fff 7px 14px)!important;height:6px!important;')+
      rule('[data-slot="session-activity-chip"]','background:linear-gradient(#233040,#06111e)!important;color:#fff!important;border:1px solid #485462!important;')+
      rule('[data-action="composer-attach-file"]',red)+
      rule('[data-action="composer-submit"]',red)+
      rule('[data-slot="session-timeline-scroll"]','background-image:'+(t.flakes===false?'none':flake)+','+(t.flakes===false?'none':flake)+',radial-gradient(ellipse at 75% 15%,#061728,transparent 65%)!important;background-position:96% 12%,8% 42%,center!important;background-size:25px,21px,cover!important;background-repeat:no-repeat!important;')+
      (live?'@media(orientation:landscape){'+
        rule('[data-slot="titlebar-v2"]','min-height:68px!important;height:clamp(68px,10vh,86px)!important;background-size:auto 196%!important;background-position:75% 51%!important;')+
        rule('[data-slot="titlebar-tab-item"][data-orientation="horizontal"]','max-width:100%!important;')+
        rule('[data-slot="session-timeline-scroll"]','background-image:'+(t.flakes===false?'none':flake)+','+(t.flakes===false?'none':flake)+',radial-gradient(ellipse at top,#081929,transparent 65%)!important;background-size:36px,28px,cover!important;background-position:94% 22%,6% 72%,center!important;')+
        '}':'')
    return css.replaceAll('#010a13',color('night','#010a13')).replaceAll('#ff9779',color('rim','#ff9779'))
      .replaceAll('#b70615',color('ruby','#b70615')).replaceAll('#e30a18',color('ruby','#e30a18'))
      .replaceAll('#0c7748',color('pine','#0c7748')) +motion
  }
})()
