// Send actual Chromium touch input to the launcher UNDER the native pane.
// No DOM .click() shortcut: verify hit testing and the tap synthesized after touchend.
import {spawn} from 'node:child_process'
import {mkdtempSync, rmSync} from 'node:fs'
import {tmpdir} from 'node:os'
import assert from 'node:assert/strict'
import {setTimeout as sleep} from 'node:timers/promises'
const dir=mkdtempSync(tmpdir()+'/browser-test-')
const chrome=spawn('google-chrome',['--headless','--no-sandbox','--disable-gpu','--remote-debugging-pipe','--user-data-dir='+dir],{stdio:['ignore','ignore','inherit','pipe','pipe']})
const pending=new Map()
let input='',serial=0,sessionId
chrome.stdio[4].setEncoding('utf8').on('data',chunk=>{
  const packets=(input+chunk).split('\0')
  input=packets.pop()
  for(const packet of packets){
    const msg=JSON.parse(packet)
    pending.get(msg.id)?.(msg)
  }
})
function call(method,params={}){
  return new Promise((ok,fail)=>{
    const id=++serial
    pending.set(id,msg=>{
      pending.delete(id)
      if(msg.error) fail(Error(JSON.stringify(msg.error)))
      else ok(msg.result)
    })
    chrome.stdio[3].write(JSON.stringify({method,params,id,sessionId})+'\0')
  })
}
async function js(expression){
  const r=await call('Runtime.evaluate',{expression,returnByValue:true})
  if(r.exceptionDetails) throw Error(r.exceptionDetails.exception.description)
  return r.result.value
}
async function until(expression){
  for(let i=0;i<80;i++){
    if(await js(expression))return
    await sleep(50)
  }
  throw Error('Timeout '+expression)
}
async function tap(selector){
  const point=await js('(()=>{const r=document.querySelector('+JSON.stringify(selector)+').getBoundingClientRect();return {x:r.left+r.width/2,y:r.top+r.height/2}})()')
  await call('Input.dispatchTouchEvent',{type:'touchStart',touchPoints:[point]})
  await call('Input.dispatchTouchEvent',{type:'touchEnd',touchPoints:[]})
  await sleep(120)
}
const timeout=setTimeout(()=>{chrome.kill();process.exit(1)},45000)
try {
  const {targetId}=await call('Target.createTarget',{url:'about:blank'})
  sessionId=(await call('Target.attachToTarget',{targetId,flatten:true})).sessionId
  await call('Emulation.setTouchEmulationEnabled',{enabled:true})
  for(const [width,height] of [[1280,720],[800,1100]]){
    await call('Emulation.setDeviceMetricsOverride',{width,height,deviceScaleFactor:1,mobile:false})
    await call('Page.navigate',{url:new URL('browser-touch.html?'+width,import.meta.url).href})
    await until('location.search==="?'+width+'" && document.querySelector("[data-oc-web-launch]")!=null')
    await tap('[data-oc-web-launch]')
    await until('window.state==="show"')
    for(const selector of ['#review','#term','#files','[data-oc-web-launch]','#chat','#other']) await tap(selector)
    assert.deepEqual(await js('window.hits'),['chat','other'])
    await until('window.state==="pause"')
    await tap('#tab')
    await until('window.state==="show"')
    await tap('#review')
    assert.deepEqual(await js('window.hits'),['chat','other','tab'])
    await js('window.ocBrowserTab.minimize()')
    await until('window.state==="pause"')
    await tap('[data-oc-web-launch]')
    await until('window.state==="show"')
    await tap('#review')
    assert.deepEqual(await js('window.hits'),['chat','other','tab'])
    await js('document.querySelector("[data-pane-content]").style.marginLeft="0"; window.dispatchEvent(new Event("resize"))')
    await until(height>width?'window.state==="show"':'window.state==="pause"')
    await js('document.querySelector("[data-pane-content]").style.marginLeft="40%"; window.dispatchEvent(new Event("resize"))')
    await until('window.state==="show"')
    await call('Emulation.setDeviceMetricsOverride',{width:height,height:width,deviceScaleFactor:1,mobile:false})
    await until('window.innerWidth==='+height+' && window.state==="show"')
    await tap('#review')
    assert.deepEqual(await js('window.hits'),['chat','other','tab'])
    await js('window.ocBrowserTab.clear()')
    await until('window.state==="close"')
    for(const selector of ['#review','#term','#files'])await tap(selector)
    assert.deepEqual(await js('window.hits'),['chat','other','tab','review','term','files'])
    console.log('Touch passed',width,height)
  }
} finally {
  clearTimeout(timeout)
  chrome.kill()
  await sleep(400)
  rmSync(dir,{recursive:true,force:true,maxRetries:3})
}
