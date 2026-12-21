// Send actual Chromium touch input to the launcher UNDER the native pane.
// No DOM .click() shortcut: verify hit testing and the tap synthesized after touchend.
import {spawn} from 'node:child_process'
import {mkdtempSync, rmSync, readFileSync} from 'node:fs'
import {tmpdir} from 'node:os'
import assert from 'node:assert/strict'
import {setTimeout as sleep} from 'node:timers/promises'
const dir=mkdtempSync(tmpdir()+'/browser-test-')
const chrome=spawn('google-chrome',['--headless','--no-sandbox','--enable-unsafe-webgpu','--use-angle=swiftshader','--enable-features=Vulkan','--use-vulkan=swiftshader','--disable-vulkan-surface','--remote-debugging-pipe','--user-data-dir='+dir],{stdio:['ignore','ignore','inherit','pipe','pipe']})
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
async function until(expression, tries=80){
  for(let i=0;i<tries;i++){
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
const timeout=setTimeout(()=>{chrome.kill();process.exit(1)},90000)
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
    await js(`document.body.insertAdjacentHTML("beforeend",'<div data-component="tool-result-images" style="width:400px"><button data-slot="tool-result-image"><img></button></div>');true`)
    await until('!!document.querySelector("[data-oc-shot-size]")')
    const widths=await js(`Array.from({length:4},()=>{
      document.querySelector("[data-oc-shot-size]").click()
      return document.querySelector("[data-slot=tool-result-image]").getBoundingClientRect().width
    }).sort((a,b)=>a-b)`)
    assert.deepEqual(widths,[160,240,320,400])
    console.log('Image widths passed',widths)
    console.log('Touch passed',width,height)
  }
  const agent=readFileSync(new URL('../app/src/main/assets/browser-agent.js',import.meta.url),'utf8')
  await js('window.runBrowserTest=('+agent+');true')
  await js(`document.body.innerHTML='<button onclick="window.pressed=true">Test</button><input type="text"><select><option>One</option><option>Two</option></select><input type="password"><a href="https://example.org/a?q=secret#hidden">Link</a><p style="margin-top:1600px">Bottom</p>'
    localStorage.setItem('theme','test-secret')
    sessionStorage.setItem('mode','test-secret')
    window.scrollTo(0,0)`)
  const run=(...args)=>js('window.runBrowserTest(...'+JSON.stringify(args)+')')
  await js('document.querySelector("input").placeholder="ชื่อผู้เล่น";true')
  const aim=await run("aim_label",{label:"Test",op:"click"})
  assert.equal(await js("!!window.pressed"),false)
  assert.ok(aim[0]>0 && aim[0]<1 && aim[1]>0 && aim[1]<1)
  assert.equal(await run("point",{x:-1,y:1}),null)
  await js('window.touches=0;document.querySelector("button").addEventListener("touchend",()=>window.touches++);true')
  const view=await js('[visualViewport.width,visualViewport.height]')
  const xy={x:aim[0]*view[0],y:aim[1]*view[1]}
  assert.deepEqual(await run("point",xy),aim)
  await js('window.savedViewportDescriptor=Object.getOwnPropertyDescriptor(window,"visualViewport");Object.defineProperty(window,"visualViewport",{configurable:true,value:{width:400,height:300,offsetLeft:80,offsetTop:40}});true')
  assert.deepEqual(await run("point",{x:280,y:190}),[.5,.5])
  assert.equal(await run("point",{x:79,y:100}),null)
  assert.equal(await run("point",{x:480,y:100}),null)
  await js('delete window.visualViewport;if(window.savedViewportDescriptor)Object.defineProperty(window,"visualViewport",window.savedViewportDescriptor);delete window.savedViewportDescriptor;true')
  console.log("Offset viewport tap bounds passed")
  const tapProbe=readFileSync(new URL('../app/src/main/assets/browser-tap.js',import.meta.url),'utf8')
  assert.equal(await js('('+tapProbe+')("receipt",'+aim[0]+','+aim[1]+')'),true)
  await call('Input.dispatchTouchEvent',{type:'touchStart',touchPoints:[xy]})
  await sleep(64)
  await call('Input.dispatchTouchEvent',{type:'touchEnd',touchPoints:[]})
  await until("window.touches===1 && window.pressed===true")
  await js('window.pressed=false')
  const receipt=await js("window.receipt()")
  assert.equal(receipt.received,true)
  assert.equal(receipt.sameTarget,true)
  assert.ok(receipt.deltaCSS.every(n=>Math.abs(n)<=1))
  console.log("Touch-only handler and label aim passed",receipt)
  assert.equal(await run("browser_target",{label:"ชื่อผู้เล่น",op:"fill"},"Alpha"),"Updated")
  assert.equal(await js('document.querySelector("input").value'),"Alpha")
  await js('document.querySelector("select").setAttribute("aria-label","ชื่อผู้เล่น");true')
  assert.match(await run("browser_target",{label:"ชื่อผู้เล่น",op:"fill"},"Beta"),/Ambiguous/)
  assert.equal(await js('document.querySelector("input").value'),"Alpha")
  assert.ok((await run('browser_read')).includes('Test'))
  assert.equal(await run('browser_fill',2,'ทดสอบ'),"Updated")
  assert.equal(await js('document.querySelector("input").value'),'ทดสอบ')
  await run('browser_read')
  assert.equal(await run('browser_select',3,'Two'),"Updated")
  assert.equal(await js('document.querySelector("select").selectedIndex'),1)
  await run('browser_read')
  assert.equal(await run('browser_fill',4,'x'),null)
  await run('browser_click',1)
  assert.equal(await js('window.pressed'),true)
  assert.equal(await run('browser_wait',0,'Bottom'),'found')
  assert.equal(await run('browser_wait',0,'missing'),null)
  assert.ok(!(await run('browser_links')).includes('secret'))
  const site=await run('browser_site')
  assert.ok(site.includes('theme') && site.includes('mode') && !site.includes('test-secret'))
  await run('browser_scroll',180)
  assert.equal(await js('scrollY>0'),true)
  assert.equal(await run('browser_find',0,'Bottom'),'Found')
  console.log("Browser form, click, wait, link, storage, scroll and find passed")
  await js(`document.body.innerHTML='<input type="password" value="secret"><span hidden>secret</span><main></main>';document.querySelector("main").textContent="A".repeat(3999)+"🎮ทดสอบ";true`)
  const firstChunk=JSON.parse(await run("browser_extract",0))
  assert.equal(firstChunk.next,3999)
  const lastChunk=JSON.parse(await run("browser_extract",firstChunk.next))
  assert.equal(lastChunk.next,null)
  assert.equal(firstChunk.text+lastChunk.text,"A".repeat(3999)+"🎮ทดสอบ")
  assert.equal(await run("browser_extract",-1),null)
  console.log("Paged Thai extraction and hidden field exclusion passed")
  const qaSource=readFileSync(new URL('../app/src/main/assets/browser-qa.js',import.meta.url),'utf8')
  const qa=(op,a={})=>js('('+qaSource+')('+JSON.stringify(op)+','+JSON.stringify(a)+')')
  await js(`document.body.innerHTML='<label>ชื่อ<input id="player"></label><input placeholder="team"><input type="password" id="pwd"><button>Go</button>';scrollTo(0,0);true`)
  assert.equal(await qa('browser_private_input'),'focused')
  assert.equal(await js('document.activeElement.id'),'pwd')
  assert.equal(await qa('browser_fill_form',{fields:[{label:'player',text:'A'},{label:'pwd',text:'test'}]}),'Invalid, ambiguous or protected field')
  assert.equal(await js('player.value'),'')
  assert.equal(await qa('browser_fill_form',{fields:[{label:'ชื่อ',text:'A'},{label:'team',text:'B'}]}),'Updated 2')
  assert.equal(await qa('browser_assert',{label:'Go'}),'PASS')
  assert.equal(JSON.parse(await qa('browser_snapshot')).targets.length,4)
  assert.equal(JSON.parse(await qa('browser_inspect',{label:'team'})).kind,'text')
  const devSource=readFileSync(new URL('../app/src/main/assets/browser-devtools.js',import.meta.url),'utf8')
  const dev=op=>js('('+devSource+')('+JSON.stringify(op)+')')
  await js('window.initialWS=window.WebSocket;true')
  assert.equal(JSON.parse(await dev("start")).monitor,true)
  assert.equal(JSON.parse(await dev("perf")).visibility,"visible")
  await dev("pick")
  await js(`(()=>{const r=document.querySelector("button").getBoundingClientRect();document.body.lastElementChild.dispatchEvent(new MouseEvent("click",{clientX:r.left+5,clientY:r.top+5}));return true})()`)
  assert.equal(JSON.parse(await dev("picked")).tag,"BUTTON")
  await dev("stop")
  assert.equal(await js('window.WebSocket===window.initialWS'),true)
  console.log("Private focus and QA checks passed; DevTools picker and monitor passed")
  const cacheSource=readFileSync(new URL('../app/src/main/assets/browser-cache.js',import.meta.url),'utf8')
  const cacheTest=new Function("window","location","caches","return ("+cacheSource+")")
  const cacheMock={keys:async()=>["test"],has:async()=>true,open:async()=>({keys:async()=>[{url:"https://example.org/a.json?secret=1"}]}),match:async()=>new Response("ทดสอบ",{headers:{"content-type":"text/plain"}})}
  const inspectCache=cacheTest({isSecureContext:true,caches:cacheMock},{origin:"https://example.org"},cacheMock)
  assert.equal((await inspectCache(-1,0)).cacheCount,1)
  assert.equal((await inspectCache(0,0)).rows[0].path,"/a.json")
  assert.equal((await inspectCache(0,0,"/a.txt")).text,"ทดสอบ")
  assert.ok((await inspectCache(0,0,"//other.example/a.txt")).error)
  assert.ok((await inspectCache(0,0,"/a.txt?q=secret")).error)
  console.log("Cache Storage mock tests passed")
  const network=readFileSync(new URL('../app/src/main/assets/browser-network.js',import.meta.url),'utf8')
  const samples=["http://127.0.0.1:8082/map?secret=1","https://user:secret@example.org/a#secret","data:text/plain,secret","bad"].map(name=>({name,entryType:"resource",responseStatus:200}))
  const seen=JSON.parse(await js('('+network+')('+JSON.stringify(samples)+')'))
  assert.deepEqual(seen.map(r=>r.url),["http://127.0.0.1:8082/map","https://example.org/a"])
  assert.ok(!JSON.stringify(seen).includes("secret"))
  console.log("Network local and HTTPS filtering passed")
  const game=readFileSync(new URL('../app/src/main/assets/browser-game.js',import.meta.url),'utf8')
  await js(`document.body.innerHTML='<canvas width="320" height="240"></canvas>'; scrollTo(0,0); window.actions=[]; for(const e of ["click","keydown","keyup"])document.querySelector("canvas").addEventListener(e,a=>actions.push(a.key||e))`)
  const play=(action,args)=>js('('+game+')('+JSON.stringify(action)+',Object.assign({origin:location.origin},'+JSON.stringify(args)+'),"gameResult")')
  assert.equal(JSON.parse(await play("browser_frame_diff",{})).changedPercent,null)
  await js('const paint=document.querySelector("canvas").getContext("2d");paint.fillStyle="red";paint.fillRect(0,0,320,240);true')
  assert.equal(JSON.parse(await play("browser_frame_diff",{})).changedPercent,100)
  assert.equal(JSON.parse(await play("browser_frame_diff",{})).changedPercent,0)
  await play("browser_click_xy",{x:50,y:50})
  await play("browser_key",{text:"A"})
  await play("browser_key_down",{key:"Enter"})
  await play("browser_key_up",{key:"Enter"})
  assert.deepEqual(await js('actions'),["click","A","A","Enter","Enter"])
  await js('window.actions=[];true')
  const size=await js('[innerWidth*2,innerHeight*2]')
  await play("browser_click_image",{x:100,y:100,width:size[0],height:size[1]})
  await play("browser_hold",{keys:"w+d",ms:120})
  await until("actions.length>=5")
  assert.deepEqual(await js('actions'),["click","w","d","d","w"])
  assert.equal(await play("browser_hold",{keys:"w",ms:5000}),null)
  console.log("Direct label, ambiguity, image click and movement release passed")
  await play("browser_eval",{js:"Promise.resolve(42)"})
  assert.equal(await js("JSON.parse(gameResult).result"),42)
  assert.equal(await play("browser_eval",{origin:"https://wrong.invalid",js:"1"}),null)
  console.log("Canvas input and local JS test passed")
  const probe=readFileSync(new URL('../app/src/main/assets/browser-probe.js',import.meta.url),'utf8')
  async function checkProbe(action){
    await js('('+probe+')("'+action+'","__test")')
    await until('typeof window.__test==="string"')
    const result=JSON.parse(await js('window.__test'))
    console.log(action,JSON.stringify(result))
    return result
  }
  let online=false
  for (const [url,expected] of [['https://example.org/','example domain'],['https://www.iana.org/help/example-domains','example domains'],['https://www.w3.org/','web']]) {
    try {
      const nav=await call('Page.navigate',{url})
      if(nav.errorText)throw Error(nav.errorText)
      const origin=JSON.stringify(new URL(url).origin)
      await until('location.origin==='+origin+' && document.readyState!=="loading" && !!document.body?.innerText',300)
      const read=await js('('+agent+')("browser_read")')
      const status=await js('performance.getEntriesByType("navigation")[0].responseStatus')
      console.log('Online HTTPS',url,status,await js('document.title.slice(0,60)'))
      if(status===200 && read.toLowerCase().includes(expected)){
        online=true
        break
      }
    } catch(e) {console.log('Online HTTPS error',url,e.message)}
  }
  assert.ok(online,"No public HTTPS test page returned the expected content")
  const perf=await checkProbe("browser_performance")
  assert.equal(perf.secure,true)
  await checkProbe("browser_gpu_info")
  const gpu=await checkProbe("browser_gpu_test")
  if(gpu.adapter){
    assert.equal(gpu.computePassed,true)
    const shot=readFileSync(new URL('../app/src/main/assets/browser-canvas.js',import.meta.url),'utf8')
    const data=await call('Runtime.evaluate',{awaitPromise:true,returnByValue:true,expression:`(async()=>{
      const c=document.createElement("canvas")
      c.width=720;c.height=480;c.style.cssText="position:fixed;inset:0;z-index:999999"
      document.body.replaceChildren(c)
      const device=await (await navigator.gpu.requestAdapter()).requestDevice()
      const ctx=c.getContext("webgpu")
      ctx.configure({device,format:navigator.gpu.getPreferredCanvasFormat()})
      const enc=device.createCommandEncoder()
      const pass=enc.beginRenderPass({colorAttachments:[{view:ctx.getCurrentTexture().createView(),loadOp:"clear",storeOp:"store",clearValue:[1,0,0,1]}]})
      pass.end();device.queue.submit([enc.finish()])
      const status=(${shot})("jpegTest")
      if(!Array.isArray(status))return status
      const bytes=Uint8Array.from(atob(window.jpegTest),s=>s.charCodeAt(0))
      const img=await createImageBitmap(new Blob([bytes],{type:"image/png"}))
      const sample=document.createElement("canvas").getContext("2d")
      sample.drawImage(img,0,0)
      device.destroy()
      return [...sample.getImageData(5,5,1,1).data]
    })()`})
    if(data.exceptionDetails)throw Error(data.exceptionDetails.exception?.description||data.exceptionDetails.text)
    const pixel=data.result.value
    console.log("WebGPU PNG pixel",pixel)
    assert.ok(pixel[0]>230 && pixel[1]<20 && pixel[2]<20)
  }
} finally {
  clearTimeout(timeout)
  chrome.kill()
  await sleep(400)
  rmSync(dir,{recursive:true,force:true,maxRetries:3})
}
