(key,nx,ny)=>{
  const v=window.visualViewport
  const w=v?.width||innerWidth,h=v?.height||innerHeight
  const x=nx*w+(v?.offsetLeft||0),y=ny*h+(v?.offsetTop||0)
  const expected=document.elementFromPoint(x,y)
  if(!expected)return false
  const report={expected:expected.tagName,css:[Math.round(x),Math.round(y)],received:false}
  const events=["pointerdown","touchstart","click","touchcancel"]
  const stop=()=>{for(const e of events)window.removeEventListener(e,observe,true);delete window[key]}
  function observe(e){
    if(!e.isTrusted)return
    if(e.type==="click"){report.click=true;return}
    if(e.type==="touchcancel"){report.cancelled=true;return}
    const p=e.touches?.[0]||e
    report.received=true
    report.actual=e.target?.tagName
    report.deltaCSS=[Math.round(p.clientX-x),Math.round(p.clientY-y)]
    report.sameTarget=expected===e.target||expected.contains(e.target)
  }
  for(const e of events)window.addEventListener(e,observe,{capture:true,passive:true})
  window[key]=()=>{stop();return report}
  setTimeout(stop,1500)
  return true
}
