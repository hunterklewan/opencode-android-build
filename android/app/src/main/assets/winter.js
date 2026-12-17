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
  const gift=art(66,55,'<path fill="url(#r)" d="M7 21H59V52H7Z M4 15H62V26H4Z"/><path fill="url(#g)" d="M27 15H38V52H27Z"/><path fill="none" stroke="url(#g)" stroke-width="4" d="M32 15C4 11 20 -9 32 15C59 12 48 -9 32 15Z"/>')
  const bow=art(64,34,'<path fill="url(#g)" d="M29 13L13 31L24 27L27 34L33 16L46 33L47 27L56 30L36 12Z"/><path fill="none" stroke="url(#g)" stroke-width="6" d="M32 13C0 26 4 -16 32 13C63 29 61 -16 32 13Z"/><circle cx="32" cy="13" r="6" fill="url(#g)"/>')
  return scope=>{
    const live=scope==='body'
    const prefix=live?'body:not(:has(.settings-screen))':scope
    const rule=(s,v)=>prefix+' '+s+'{'+v+'}'
    const scene='background:#03101d url("/__oc_winter.webp") right 65% / 100% 100% no-repeat!important;color:white!important;'
    const edge='border:1px solid #ff9779!important;box-shadow:inset 0 2px 5px #fff8,inset 0 -3px 6px #ff492344,0 0 13px #f43f3366!important;color:#fff!important;'
    const night='background:radial-gradient(ellipse at 75% 15%,#061728,transparent 65%),#010a13!important;color:#f4f7ff!important;'
    const red='background:linear-gradient(#b70615,#520110 75%,#a31114)!important;border:1px solid #dd8046!important;border-radius:12px!important;color:white!important;'
    return (live?
      rule('[data-slot="titlebar-v2"]',scene+'height:clamp(66px,9vw,108px)!important;')+
      rule('[data-slot="session-timeline-scroll"]',night)+
      rule('[data-slot="mobile-tab-title"]',red+'padding:4px 12px;max-width:54%;'):
      scope+'{'+night+'}'+rule('.winter-scene',scene+'display:flex;align-items:center;height:86px;margin:-16px -16px 14px;padding:8px;border-radius:12px 12px 0 0;'))+
      rule(':is(.winter-title,[data-slot="titlebar-v2"] [role="tab"][aria-selected="true"])',red+'background-image:'+bow+',linear-gradient(#a00012,#440310)!important;background-position:center top,center!important;background-size:30px auto,cover!important;background-repeat:no-repeat!important;padding-top:15px!important;box-shadow:0 2px 8px #ff992b66;padding:5px 10px;')+
      rule('[data-slot="user-message-text"]',edge+'background-image:'+hat+',linear-gradient(#91354444,#09031170)!important;background-position:right top,center!important;background-size:39px auto,100% 100%!important;background-repeat:no-repeat!important;padding:12px 40px 12px 14px!important;')+
      rule('[data-component="composer"]',edge+'background-image:'+snow+','+flake+',linear-gradient(#af213232,#05091466)!important;background-position:right top,right 8px center,center!important;background-size:94px auto,48px auto,100% 100%!important;background-repeat:no-repeat!important;')+
      rule('[data-component="markdown"] :is(p,li)', 'color:#f3f6ff!important;')+
      rule('[data-component="markdown"] li::marker','color:#4bd268!important;')+
      rule('[data-component="markdown"] :not(pre)>code','background:#142538!important;color:#fff!important;border-radius:6px;')+
      rule('[data-slot="session-compaction-line"]','background:repeating-linear-gradient(135deg,#b50a15 0 7px,#fff 7px 14px)!important;height:4px!important;')+
      rule('[data-slot="session-activity-chip"]','background:linear-gradient(#233040,#06111e)!important;color:#fff!important;border:1px solid #485462!important;')+
      rule('[data-action="composer-attach-file"]',red)+
      rule('[data-component="composer"]::after','content:"";display:block;pointer-events:none;height:20px;background:'+gift+' left bottom/25px auto no-repeat,'+snow+' center bottom/100% 9px no-repeat,'+gift+' right bottom/25px auto no-repeat;')
  }
})()
