// Graphics only. Keep menu hit targets and the virtual timeline geometry intact.
window.ocWinter = (() => {
  const art=(w,h,body,stretch=false)=>'url("data:image/svg+xml,'+encodeURIComponent(
    '<svg xmlns="http://www.w3.org/2000/svg" '+(stretch?'preserveAspectRatio="none" ':'')+'viewBox="0 0 '+w+' '+h+'"><defs>'+
    '<linearGradient id="r" x2="0.4" y2="1"><stop stop-color="#ff4748"/><stop offset=".5" stop-color="#b20010"/><stop offset="1" stop-color="#46000a"/></linearGradient>'+
    '<linearGradient id="s" x2="0" y2="1"><stop stop-color="white"/><stop offset=".55" stop-color="#e8eff9"/><stop offset="1" stop-color="#8392ab"/></linearGradient>'+
    '<linearGradient id="g"><stop stop-color="#884000"/><stop offset=".4" stop-color="#fff6a7"/><stop offset=".66" stop-color="#ffa829"/><stop offset="1" stop-color="#854100"/></linearGradient></defs>'+body+'</svg>').replaceAll("'",'%27')+'")'
  const hat=art(60,46,'<path fill="url(#r)" d="M4 11Q18 -5 37 3Q54 9 54 35L48 34L40 20L39 26Z"/><path fill="url(#s)" d="M1 13Q0 4 18 8Q41 11 44 23Q45 30 39 29Q24 18 4 18Q0 18 1 13"/><circle cx="52" cy="37" r="7" fill="url(#s)"/>')
  const snow=art(120,15,'<path fill="url(#s)" d="M1 10Q7 5 24 6T60 3Q86 -2 111 5Q119 7 119 14Q103 8 94 10T66 9Q51 7 34 10T1 10"/>')
  const flake=art(60,60,'<g stroke="white" opacity=".21" stroke-width="2.5" fill="none">'+Array.from({length:6},(_,i)=>'<path transform="rotate('+i*60+' 30 30)" d="M30 30V2M23 7L30 14L37 7M20 14L30 23L40 14"/>').join('')+'</g>')
  const mirror=shape=>shape+'<g transform="translate(120 0) scale(-1 1)">'+shape+'</g>'
  const bell=art(120,64,
    '<defs><linearGradient id="brass"><stop stop-color="#582100"/><stop offset=".14" stop-color="#dd7511"/><stop offset=".35" stop-color="#fff8ac"/><stop offset=".48" stop-color="#ffca3e"/><stop offset=".78" stop-color="#a64202"/><stop offset="1" stop-color="#ffdd6d"/></linearGradient></defs>'+
    mirror('<path fill="url(#r)" stroke="#e07122" d="M60 18Q43 47 4 52L17 44L9 41Q34 40 53 14Z"/><path fill="url(#r)" stroke="#ff8057" d="M60 14C34 -15 26 13 36 24Q45 29 60 17Z"/><path fill="#65000b" d="M55 16Q36 8 36 19Q40 26 55 16"/><path fill="none" stroke="#ffad88" stroke-width="2" d="M36 10Q41 0 54 12"/>')+
    '<circle cx="60" cy="57" r="6" fill="url(#g)"/><path fill="url(#brass)" stroke="#ffc85a" d="M33 51C50 42 36 19 60 19S70 42 87 51Q61 59 33 51"/><ellipse cx="60" cy="52" rx="27" ry="5" stroke="url(#brass)" stroke-width="3" fill="#542007"/><path stroke="#ffd879" stroke-width="2" fill="none" d="M40 44Q60 37 80 44M46 31Q60 26 74 31"/><rect x="53" y="9" width="14" height="14" rx="5" fill="url(#r)" stroke="#ffb65d"/><path fill="#fffce0" d="M51 25L53 32L60 33L53 35L51 42L49 35L42 33L49 32Z"/>')
  const holly=art(60,44,
    [-26,4,32].map((angle,i)=>'<g transform="rotate('+angle+' 55 23)"><path stroke="#b38435" d="M6 23H57"/><path stroke="'+['#5f9d43','#92b647','#408657'][i]+'" stroke-width="1.6" stroke-linecap="round" d="'+Array.from({length:13},(_,j)=>'M'+(15+j*3)+' 23l-11 -'+(3+j%5)+'m11 '+(3+j%5)+'l-10 '+(4+j%5)).join(' ')+'"/></g>').join('')+
    [[37,19],[46,27],[48,15],[34,30]].map(([x,y],i)=>'<circle cx="'+x+'" cy="'+y+'" r="5" fill="url(#'+(i===3?'g':'r')+')"/><circle cx="'+(x-1)+'" cy="'+(y-2)+'" r="1.4" fill="#fffac2"/>').join(''))
  const plaque=art(120,44,mirror('<path d="M60 4H17Q15 11 5 11L2 22L5 33Q15 33 17 40H61" fill="none" stroke="url(#g)" stroke-width="3"/><path fill="url(#g)" d="M12 14L14 20L19 22L14 24L12 30L10 24L5 22L10 20Z"/>'),true)
  const ornament=art(36,38,'<path stroke="#ffd176" d="M15 0V12M27 0V18"/><circle fill="url(#g)" cx="27" cy="21" r="6"/><rect x="11" y="7" width="8" height="6" rx="2" fill="url(#g)"/><circle cx="15" cy="22" r="11" fill="url(#r)" stroke="#f0bc57"/><path fill="#ffeeb1" d="M15 13L17 20L23 22L17 24L15 31L13 24L7 22L13 20Z"/><circle cx="10" cy="16" r="2" fill="white"/>')
  const wire=art(80,18,'<path d="M0 4Q40 12 80 4" fill="none" stroke="#bd853d"/>'+[10,30,50,70].map((x,i)=>'<path stroke="#ebb356" stroke-width="2" d="M'+x+' '+(i===1||i===2?7:5)+'v3"/>').join(''))
  const lights=[10,30,50,70].map((x,i)=>{
    const lamp=i%2?'var(--oc-amber,#ffb333)':'var(--oc-ivory,#fff4ad)'
    return 'radial-gradient(circle at '+x+'px '+(i===1||i===2?11:9)+'px,'+lamp+' 1.6px,transparent 2.6px),radial-gradient(circle at '+x+'px '+(i===1||i===2?11:9)+'px,'+lamp+',transparent 7px)'
  }).join(',')+','+wire
  const bow=art(64,34,'<path fill="url(#g)" d="M29 13L13 31L24 27L27 34L33 16L46 33L47 27L56 30L36 12Z"/><path fill="none" stroke="url(#g)" stroke-width="6" d="M32 13C0 26 4 -16 32 13C63 29 61 -16 32 13Z"/><circle cx="32" cy="13" r="6" fill="url(#g)"/>')
  // Eight poses share the same artwork. Leave ::after for the live agent count.
  const sleigh=art(160,64*8,`
    <defs>
    <g id="sled">
      <path d="M6 28Q13 12 27 21L32 41H5Z" fill="#128560"/>
      <path d="M15 20L23 39M8 29L26 26" stroke="#ffcc58" stroke-width="3"/>
      <path fill="url(#r)" d="M22 40Q21 22 37 21Q51 22 50 41Z"/>
      <path fill="#ffbf91" d="M29 13H48V27H29Z"/>
      <path d="M31 16Q27 29 45 34L51 22L42 23L34 18Z" fill="white"/>
      <path fill="url(#r)" d="M14 16Q32 -9 48 13L30 18Q30 8 14 16"/>
      <path d="M29 16L48 13" stroke="white" stroke-width="5" stroke-linecap="round"/>
      <circle cx="15" cy="16" r="4" fill="white"/><circle cx="44" cy="18" r="1.7"/>
      <path d="M36 32L49 35L59 28" fill="none" stroke="#f72d34" stroke-width="8" stroke-linecap="round"/>
      <circle cx="59" cy="28" r="4" fill="#114937"/>
      <path d="M16 49L21 56M52 49L46 56M5 56H62Q76 54 71 49" stroke="url(#g)" stroke-width="3" fill="none"/>
      <path d="M2 31Q19 41 47 38Q61 38 65 31Q76 29 70 37L59 49Q54 53 19 50Q9 48 2 31" fill="url(#r)" stroke="#ffce60" stroke-width="2"/>
      <path d="M33 38L35 43L41 44L35 46L33 51L31 46L25 44L31 43Z" fill="#ffe599"/>
    </g>
    <g id="buck">
      <path d="M135 18Q124 10 125 3M129 13L118 9L116 5M136 18L137 6L143 3M137 10L132 6" fill="none" stroke="#ffd184" stroke-width="3" stroke-linecap="round"/>
      <path fill="#f9eee0" d="M96 32Q84 32 84 24L99 28Z"/>
      <path fill="#c3793c" d="M91 37Q91 22 113 27Q127 30 131 18L125 12L136 15Q143 11 147 21L155 22Q155 30 139 28L130 41Q121 47 98 43Z"/>
      <path d="M136 24L126 42L135 39L141 28Z" fill="#fff0d7"/>
      <path d="M126 26L137 33" stroke="#eb1a28" stroke-width="5"/>
      <circle cx="137" cy="34" r="3" fill="#ffdf74"/><circle cx="142" cy="20" r="2"/><circle cx="154" cy="23" r="4" fill="#ff332d"/>
      <path d="M107 26L108 44" stroke="#8e2011" stroke-width="5"/>
      <circle cx="108" cy="34" r="3" fill="#ffd276"/>
    </g></defs>`+
    Array.from({length:8},(_,i)=>{
      const phase=i*Math.PI/4, lift=3*Math.cos(phase)
      const legs=[100,122,100,122].map((x,j)=>{
        const fore=j%2, a=phase+(j>1?Math.PI:0)+(fore?0:1)
        const reach=Math.sin(a)*13, bend=(fore?1:-1)*5
        return `<path d="M${x} 38l${reach*.6+bend} 9l${reach*.6-bend} ${6+Math.cos(a)*4}" fill="none" stroke="${j<2?'#854822':'#e49b57'}" stroke-width="5" stroke-linecap="round"/>`
      }).join('')
      return `<g transform="translate(0 ${i*64})"><use href="#sled"/><path d="M59 28Q86 48 130 ${29+lift}" stroke="#ffd579" stroke-width="1.6" fill="none"/><g transform="translate(0 ${lift})">${legs}<use href="#buck"/></g></g>`
    }).join(''))
  return (scope,t={})=>{
    const color=(key,def)=>/^#[0-9a-f]{6}$/i.test(t[key])?t[key]:def
    const tempo=[0,20,12,7][t.tempo]||12
    const spacing=[0,220,150,96][t.density]||150
    const animated=t.motion!==false
    const dust=art(511,617,Array.from({length:Math.round(2600/spacing)},(_,i)=>'<circle cx="'+((i*131+i*i*19)%511)+'" cy="'+((i*79+i*i*37)%617)+'" r="'+(0.55+i%4*.23)+'" fill="white" opacity=".14"/>').join(''))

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
    // Fade only the artwork. A mask on the whole title bar would dim the controls too.
    const scene=t.scene===false?'':'background-color:#010a13!important;background-image:linear-gradient(to bottom,transparent 46%,#010a1326 61%,#010a1399 82%,#010a13 100%),linear-gradient(to right,#010a13,transparent 16%,transparent 88%,#010a13),url("/__oc_winter.webp")!important;background-size:100% 100%,cover,cover!important;background-position:center,center 51%,center 51%!important;background-repeat:no-repeat!important;color:white!important;'
    const pines=art(84,180,[[0,68,1],[23,8,1.35],[46,95,.77],[67,125,.48]].map(([x,y,k])=>
      `<path transform="translate(${x} ${y}) scale(${k})" fill="#78acca" opacity=".042" d="M0 0L-10 24L-5 22L-17 43L-8 40L-24 66L-12 61L-29 88L-3 84V103H3V84L29 88L12 61L24 66L8 40L17 43L5 22L10 24Z"/>`).join(''))
    const trees=t.scene===false?'none':pines
    const edge=t.glow===false?'':'border:1px solid #ff9779!important;box-shadow:inset 0 2px 5px #fff8,inset 0 -3px 6px #ff492344,0 0 13px #f43f3366!important;color:#fff!important;'
    const night='background:#010a13!important;color:#f4f7ff!important;'
    const red='background:linear-gradient(#b70615,#520110 75%,#a31114)!important;border:1px solid #dd8046!important;border-radius:12px!important;color:white!important;'
    const field=live?prefix+' [data-slot="session-timeline-scroll"]':scope
    const snowfall=animated&&t.snowfall!==false?
      field+'{isolation:isolate;'+(live?'':'overflow:clip;position:relative')+'}'+
      field+'::after{content:"";pointer-events:none;position:absolute;inset:-617px 0 0;z-index:1;mask-image:linear-gradient(to right,black,transparent 6%,transparent 94%,black);background-image:'+dust+';background-size:511px 617px;animation:ocSnow'+spacing+' '+tempo*3+'s linear infinite}'+
      '@keyframes ocSnow'+spacing+'{to{transform:translate3d(0,617px,0)}}':''
    const motion=animated?'@media(prefers-reduced-motion:no-preference){'+snowfall+
      '@property --oc-amber{syntax:"<color>";inherits:false;initial-value:#ffb333}@property --oc-ivory{syntax:"<color>";inherits:false;initial-value:#fff4ad}'+
      '@keyframes ocGlow{0%,100%{--oc-ivory:#fff8be;--oc-amber:#9f441350}50%{--oc-ivory:#c25c1855;--oc-amber:#ffca52}}'+
      '@keyframes ocGallop{to{background-position:0 100%}}@keyframes ocFloat{0%,100%{transform:translateY(1px)}50%{transform:translateY(-2px)}}'+
      rule('[data-slot="session-activity-chip"]::before','animation:ocGallop '+tempo/15+'s steps(8,jump-none) infinite,ocFloat '+tempo/7.5+'s ease-in-out infinite;')+
      '@keyframes ocBell{0%,50%,100%{transform:translateX(-50%) rotate(0)}7%{transform:translateX(-50%) rotate(-16deg)}16%{transform:translateX(-50%) rotate(15deg)}25%{transform:translateX(-50%) rotate(-10deg)}33%{transform:translateX(-50%) rotate(7deg)}42%{transform:translateX(-50%) rotate(-3deg)}}'+
      rule(':is(.winter-title,[data-slot="mobile-tabs-trigger"],[data-slot="titlebar-tab-item"][data-active="true"])::after','animation:ocGlow '+tempo/6+'s ease-in-out infinite')+
      rule('[data-slot="session-compaction-label"]::before','transform-origin:50% 22%;animation:ocBell '+tempo/3+'s ease-in-out infinite')+
      rule('[data-component="composer"] button','transition:transform 150ms ease-out')+
      rule('[data-component="composer"] button:active','transform:scale(.94)')+'}':''
    const frame='box-sizing:border-box!important;border-radius:12px!important;'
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
        'content:"";position:absolute;inset:auto 4px -14px;height:18px;background-image:'+lights+';background-position:center;background-size:80px 18px;background-repeat:repeat-x;pointer-events:none;')+
      rule('[data-slot="session-mobile-view-navigation"]','background:#010a13!important;')+
      rule('[data-slot="session-mobile-view-tabs"] [role="tab"]','background:linear-gradient(#22303d,#010a13)!important;border:1px solid #48525d!important;border-radius:16px 16px 0 0!important;color:#eff5ff!important;')+
      rule('[data-slot="session-mobile-view-tabs"] [role="tab"][aria-selected="true"]','background:'+snow+' center -3px/100% 11px no-repeat,linear-gradient(#e30a18,#60000b 75%,#98010b)!important;border-color:#fc5232!important;box-shadow:0 2px 9px #ff642b99!important;color:white!important;')+
      rule('[data-slot="session-compaction-divider"]','display:flex!important;align-items:center!important;width:100%;height:auto!important;min-height:80px!important;gap:0!important;padding:34px 0 4px!important;overflow:visible!important;background:none;border:0;opacity:1!important;')+
      rule('[data-slot="session-compaction-line"]::after','content:"";position:absolute;right:0;top:50%;width:52px;height:39px;transform:translateY(-50%);background:'+holly+' center/contain no-repeat;pointer-events:none;')+
      rule('[data-slot="session-compaction-label"] + [data-slot="session-compaction-line"]::after','left:0;right:auto;transform:translateY(-50%) scaleX(-1);')+
      rule('[data-slot="session-compaction-line"]','position:relative!important;overflow:visible!important;flex:1;min-width:0;border-radius:5px;box-shadow:0 0 7px #eaac633a;')+
      rule('[data-slot="session-compaction-line"]::before','background:linear-gradient(#fff8,transparent 44%,#24000877),repeating-linear-gradient(135deg,#a5000b 0 8px,#fffbef 8px 16px)!important;')+
      rule('[data-slot="session-compaction-label"]','display:flex;align-items:center;position:relative;overflow:visible!important;color:#fff5dc!important;background:'+plaque+' center/100% 100% no-repeat,linear-gradient(#bb3424,#68020b 54%,#350209)!important;border:0!important;border-radius:18px;padding:12px 27px 10px!important;box-shadow:inset 0 0 7px #260000,0 0 13px #ff981c66;text-shadow:0 1px 3px black;line-height:20px!important;font-size:14px!important;font-weight:600;')+
      rule('[data-slot="session-compaction-label"]::before','content:"";position:absolute;top:-35px;left:50%;transform:translateX(-50%);width:78px;height:42px;filter:drop-shadow(0 2px 2px #300000);background:'+bell+' center/contain no-repeat;pointer-events:none;')+
      rule('[data-slot="session-compaction-divider"][data-state="done"] [data-slot="session-compaction-label"]::after','content:"✓";margin-left:7px;border:1px solid;border-radius:50%;width:15px;height:15px;font:12px/15px sans-serif;text-align:center')+
      rule('[data-component="collapsed-tool-group"] > [data-component="collapsible"] > [data-slot="collapsible-trigger"]',frame+'width:fit-content!important;max-width:100%!important;height:auto!important;min-height:38px!important;padding:6px 15px 6px 40px!important;margin:4px 0!important;color:#fff!important;border:1px solid transparent!important;background:'+ornament+' 5px top/31px 33px no-repeat,'+snow+' right -3px/57px 8px no-repeat,linear-gradient(#16493f,#042820 60%,#071914) padding-box,linear-gradient(120deg,#a36322,#fff5ac 22%,#bd7124 48%,#ffdc82 77%,#88501b) border-box!important;box-shadow:inset 0 0 0 2px #001c17,inset 0 0 0 3px #caa05c70,0 2px 6px #0008!important;')+
      rule('[data-component="collapsed-tool-group"] > [data-component="collapsible"] > [data-slot="collapsible-trigger"]:is([aria-expanded="true"],[data-state="open"])','filter:brightness(1.24);')+
      rule('[data-component="context-tool-group-trigger"]','height:auto!important;border:0!important;background:none!important;box-shadow:none!important;min-height:22px!important;line-height:22px!important;')+
      rule('[data-component="collapsed-tool-group"] [data-slot="context-tool-group-title"]','font-weight:600;color:#f6f7fa!important;')+
      rule('[data-component="collapsed-tool-group"] > [data-component="collapsible"] > [data-slot="collapsible-content"]','margin-inline:0!important;padding-inline:0!important;')+
      rule('[data-component="context-tool-group-list"],'+prefix+' [data-component="reasoning-part"]',frame+'border:1px solid #405160!important;background:#06111c!important;overflow:clip!important;gap:0!important;padding:0!important;')+
      rule('[data-slot="context-tool-group-item"]','margin:0!important;padding:6px 11px!important;min-height:30px!important;border-radius:0!important;border-top:1px solid #263444!important;')+
      rule('[data-slot="context-tool-group-item"]:first-child','border-top:0!important;')+
      rule('[data-component="reasoning-part"] [data-slot="collapsible-trigger"]','background:linear-gradient(#1c2d3c,#101d28)!important;border:0!important;border-radius:0!important;box-shadow:none!important;width:100%!important;box-sizing:border-box!important;min-height:38px!important;padding:6px 11px!important;margin:0!important;')+
      rule('[data-slot="context-tool-group-item"] [data-component="reasoning-part"]','border:none!important;border-radius:0!important;background:transparent!important;')+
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
      rule('[data-slot="session-activity-chip"]',frame+'display:inline-flex;align-items:center;gap:6px;max-width:100%;min-height:44px;padding:5px 12px!important;background:radial-gradient(ellipse at 25% 100%,#22496a,transparent 65%),linear-gradient(#122438,#040b18)!important;color:#fff!important;border:1px solid #cf984d!important;box-shadow:inset 0 0 0 2px #071120,inset 0 0 0 3px #ffcd7630;')+
      rule('[data-slot="session-activity-chip"]::before','content:"";pointer-events:none;flex:none;width:clamp(58px,16vw,86px);aspect-ratio:5/2;background:'+sleigh+' 0 0/100% 800% no-repeat;')+
      rule('[data-action="composer-attach-file"]',red)+
      rule('[data-action="composer-submit"]',red)+
      rule('[data-slot="session-timeline-scroll"]','background-image:'+trees+','+trees+',radial-gradient(ellipse at 50% 0%,#5783a50a,transparent 42%)!important;background-position:left top,right top,center!important;background-size:min(6%,72px) auto,min(6%,72px) auto,cover!important;background-repeat:no-repeat!important;')+
      (live?'@media(orientation:landscape){'+
        rule('[data-slot="titlebar-v2"]','min-height:68px!important;height:clamp(68px,10vh,86px)!important;background-size:100% 100%,calc(clamp(68px,10vh,86px) * 5.88) 196%,auto 196%!important;background-position:center,75% 51%,75% 51%!important;')+
        rule('[data-slot="titlebar-tab-item"][data-orientation="horizontal"]','max-width:100%!important;')+
        '}':'')
    return css.replaceAll('#010a13',color('night','#010a13')).replaceAll('#ff9779',color('rim','#ff9779'))
      .replaceAll('#b70615',color('ruby','#b70615')).replaceAll('#e30a18',color('ruby','#e30a18'))
      .replaceAll('#0c7748',color('pine','#0c7748')) +motion
  }
})()
