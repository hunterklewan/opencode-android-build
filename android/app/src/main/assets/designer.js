(() => {
  if(window.ocTheme) return
  const specs={
    accent:['สีลิงก์','#83bbff'], bubble:['กล่องข้อความ','#292932'], panel:['ช่องพิมพ์','#202026'],
    size:['ตัวอักษร · px',16,13,24], radius:['มุมโค้ง · px',16,0,32],
    gap:['ระยะย่อหน้า · px',10,0,24], speed:['เลื่อนและจางเข้า · ms',180,0,600]
  }
  function pattern(t,scope){
    if(!Array.isArray(t.motif))return ''
    const paths=t.motif.slice(0,12).filter(p=>/^#[a-f0-9]{6}$/i.test(p.color)&&/^[Mm][MmLlHhVvQqCcZz0-9., -]{2,419}$/.test(p.d))
      .map(p=>'<path fill="'+p.color+'" d="'+p.d+'"/>').join('')
    if(!paths)return ''
    const svg='<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 110 110"><g transform="translate(5 5)" opacity=".21">'+paths+'</g></svg>'
    const tile='background-image:url("data:image/svg+xml,'+encodeURIComponent(svg)+'")!important;background-size:94px 94px!important;background-repeat:repeat!important;'
    return (scope==='body'?'body [data-slot="session-timeline-scroll"]':scope)+'{'+tile+'background-color:#06121e!important;color:white!important}'+
      scope+' [data-component="composer"]{'+tile+'background-size:60px 60px!important}'
  }
  function css(t,scope) {
    const rule=(sel,key,prop,unit='')=>{
      const value=t[key]
      if(typeof specs[key][1]==='string' ? !/^#[0-9a-f]{6}$/i.test(value) :
         !Number.isInteger(value)||value<specs[key][2]||value>specs[key][3]) return ''
      return scope+' '+sel+'{'+prop+':'+value+unit+'!important}'
    }
    const msg=':is([data-component="markdown"],[data-slot="user-message-text"])'
    const box=':is([data-component="composer"],[data-slot="user-message-text"])'
    return window.ocStudio.css(t,scope)+(t.preset==='winter'?window.ocWinter(scope,t):'')+pattern(t,scope)+rule('[data-component="markdown"] a','accent','color')+
      rule('[data-slot="user-message-text"]','bubble','background-color')+
      rule('[data-component="composer"]','panel','background-color')+
      rule(box,'radius','border-radius','px')+rule(msg,'size','font-size','px')+
      rule('[data-component="markdown"] p','size','font-size','px')+
      rule('[data-component="markdown"] p+p','gap','margin-top','px')+
      ((t.preset!=='winter'||t.motion!==false)&&Number.isInteger(t.speed)&&t.speed>0&&t.speed<=600 ?
        '@media(prefers-reduced-motion:no-preference){@keyframes ocIn{from{opacity:.45;transform:translateY(5px)}}'+
        scope+' '+msg+'{animation:ocIn '+t.speed+'ms ease-out}}':'')
  }
  const live=document.createElement('style')
  document.head.append(live)
  let saved={}
  window.ocTheme=t=>{saved=t; live.textContent=css(t,'body')}
  let current
  function open(event){
    const settings=event.currentTarget.closest('.settings')
    const content=settings?.querySelector('.settings-content')
    if(!content)return
    if(current&&!current.root.isConnected)current.close()
    if(document.getElementById('oc-design')) return
    const root=document.createElement('section')
    root.id='oc-design'
    root.innerHTML=`<style>
    .settings.oc-designing .settings-content > :not(#oc-design){display:none!important}
    .settings.oc-designing [data-oc-designer]{background:var(--v2-background-bg-selected,#38383b)}
    .settings.oc-designing .settings-nav-groups [data-slot="tabs-v2-trigger-wrapper"]:has([data-selected]){background:transparent!important}
    #oc-design{flex:1 1 0;min-height:0;min-width:0;width:100%;overflow:auto;overscroll-behavior:contain;padding:30px 6px 14px;container-type:inline-size;font:inherit;color:inherit}
    #oc-design,#oc-design *{box-sizing:border-box}
    #oc-design .actions{position:sticky;bottom:0;background:var(--v2-background-bg-base,#161618);padding:10px 0;z-index:1}
    #oc-design .card{color:#eee;color-scheme:dark}
    #oc-design .line button{font-size:13px}
    #oc-design :is(button,select,textarea){font:inherit;color:inherit;background:#29292e;border:1px solid #393940;border-radius:10px;padding:8px 11px;max-width:100%;cursor:pointer}
    #oc-design .primary{background:#a6cdff;color:#0f2542;font-weight:600}
    #oc-design .line{display:flex;gap:8px;align-items:center;justify-content:space-between;flex-wrap:wrap}
    #oc-design .grid{display:grid;grid-template-columns:minmax(0,1fr) minmax(282px,44%);gap:12px;margin:14px 0}
    #oc-design .card{padding:14px;border-radius:14px;background:#202023;min-width:0}
    #oc-design .demo{background:#101012;border-radius:12px;padding:16px;line-height:1.65;margin:12px auto}
    #oc-design .demo p{margin:8px 0}
    #oc-design .demo a{color:#98bcff}
    #oc-design .demo div[dir]{background:#303034;border-radius:12px;padding:9px 14px;width:fit-content;margin:22px 0 20px auto}
    #oc-design .demo footer{padding:15px;border:1px solid #393940;border-radius:12px;margin-top:36px}
    #oc-design small{color:#babac5;font-size:12px}
    #oc-design textarea,#oc-design select{width:100%;margin:6px 0}
    #oc-design input{accent-color:#97caff;cursor:pointer}
    #oc-design input[type=range]{width:100px}
    #oc-design .option{min-height:39px;border-bottom:1px solid #333}
    #oc-design output{display:block;white-space:pre-wrap;overflow-wrap:anywhere;max-height:120px;overflow:auto;color:#c6ddff;margin:8px 0}
    #oc-design img{width:58px;height:43px;object-fit:cover;border-radius:5px;display:block}
    #oc-design button:disabled{opacity:.45}
    @container (max-width:590px){#oc-design .grid{grid-template-columns:1fr}#oc-design .demo footer{margin-top:10px}}
    </style>
    <div class=line><strong>✧　AI Designer　/　หน้าแชท</strong><button id=leave>กลับ</button></div>
    <div class=grid><div class=card>
    <div class=line><b>ตัวอย่างสด</b><button id=compare>ดูแบบเดิม</button><button id=play>เล่นอีกครั้ง</button></div>
    <button id=winter style="margin-top:8px;width:100%;background:#550d1d;color:#ffe2ac;border-color:#a06039">❄　คริสต์มาส · คืนหิมะ</button>
    <details hidden id=season style="margin:10px 0"><summary style="cursor:pointer;color:#ffdc98">⚙ ตั้งค่าพรีเซ็ตคริสต์มาส</summary>
    <div id=seasonControls></div><small>แถบล่างและของขวัญแสดงหลังยืนยันบน Android</small></details>
    <div class=demo><div class=winter-scene><b class=winter-title>◫　โปรเจกต์ของฉัน</b></div><div dir=auto data-slot=user-message-text>ช่วยตรวจฉากเปิดเกมให้หน่อย</div>
    <small>✓　ตรวจแล้ว 3 ไฟล์</small><section data-component=markdown><p>ฉากเปิดโหลดได้แล้วครับ</p><p>ปรับมุมกล้องไว้ใน <a>▧ main.tscn</a></p></section>
    <div class=studio-split></div><footer data-component=composer>ถามอะไรก็ได้…<br><br>＋　♩　Boss ﹀　　　 ↑</footer></div>
    <b>ภาพอ้างอิง</b><div id=pics style="display:flex;overflow:auto;gap:6px;margin:8px 0"></div>
    <input hidden type=file multiple accept="image/*" id=files><button id=attach>＋ แนบภาพ</button>
    <label style="display:block;margin:8px 0"><input type=checkbox id=vision> ส่งภาพที่เลือกให้ AI วาดลายใหม่</label>
    <small>ต้องใช้โมเดลที่รับภาพได้ · หากไม่เปิดจะส่งเฉพาะสี</small>
    <button hidden id=clearPattern>เอาลาย AI ออก</button>
    </div><div class=card><b>คุยกับ AI</b><select aria-label="โมเดล"></select>
    <output aria-live=polite></output><textarea maxlength=1200 rows=2 placeholder="เช่น ลิงก์สีม่วง กล่องมน เลื่อนเข้าเบา ๆ"></textarea>
    <div class=line><button id=models>โหลดโมเดล</button><button id=ask class=primary>ลองปรับ ↗</button></div>
    <p style="margin:14px 0 4px"><b>เลือกสิ่งที่จะใช้</b></p><div id=options></div>
    <small>ตั้งเวลา 0 เพื่อปิดเอฟเฟกต์ · AI ใช้โควตาโมเดล</small></div></div>
    <div class="line actions"><button id=undo>ย้อนกลับ</button><button id=reset>ค่าเริ่มต้น</button><button id=save class=primary>ยืนยันใช้ธีม</button></div>`
    content.append(root)
    settings.classList.add('oc-designing')
    root.setAttribute('aria-label','AI Designer')
    const $=s=>root.querySelector(s),preview=document.createElement('style')
    root.append(preview)
    const history=[],images=[],models=$('select'),msg=$('output')
    let draft={...saved},original=false,picked=null,pending=null,timer
    const studio=window.ocStudio
    const pipeline=document.createElement('div')
    pipeline.innerHTML=`<select id=mode aria-label="โหมดออกแบบ"><option value=edit>ปรับธีมเดิม</option><option value=template>สร้างใหม่จากพรีเซ็ตที่เลือก</option><option value=image>สร้างใหม่จากภาพ</option><option value=text>สร้างใหม่จากคำสั่ง</option></select>
    <div id=stageMode hidden><label><input type=checkbox id=staged checked> สร้างทีละชุด · สูงสุด 3 คำขอ</label>
    <small style="display:block">แต่ละชุดใช้โควตาและส่งภาพซ้ำหากเลือกภาพ ปิดเพื่อใช้คำขอเดียว</small></div>
    <button id=halt hidden>หยุดหลังชุดนี้</button><div id=progress aria-live=polite></div>
    <small id=steps>เลือกต้นแบบ → สร้าง → ตรวจชิ้นงาน → บันทึก</small>
    <div id=pieces></div>
    <details><summary style="cursor:pointer;padding:9px 0">พรีเซ็ตของฉัน</summary>
    <input id=presetName maxlength=48 placeholder="ชื่อพรีเซ็ตใหม่" style="width:100%;background:#15151a;color:white;padding:8px">
    <div class=line><button id=store>เก็บเป็นแบบใหม่</button><button id=library>โหลดรายการ</button></div><div id=shelf></div></details>`
    models.after(pipeline)
    function pieces(){
      const box=$('#pieces');box.replaceChildren()
      if(!draft.assets)return
      for(const key of studio.keys){
        const row=document.createElement('div'),title=document.createElement('small'),lock=document.createElement('button'),retry=document.createElement('button')
        row.className='line option'
        const paths=draft.assets[key],locked=draft.locked?.includes(key)
        title.textContent=studio.names[key]+(paths?'':' · ขาด')
        if(paths){
          const img=new Image();img.src=studio.uri(key,paths);img.style.cssText='width:36px;height:32px;object-fit:contain';row.append(img)
          lock.textContent=locked?'ปลดล็อก':'ล็อก'
          lock.onclick=()=>{snapshot();draft.locked=locked?draft.locked.filter(k=>k!==key):[...(draft.locked||[]),key];pieces()}
        }
        retry.textContent='สร้างซ้ำ'
        retry.onclick=()=>send('ask',key)
        row.append(title);if(paths)row.append(lock);if(!locked)row.append(retry)
        box.append(row)
      }
    }
    function shelf(items){
      const box=$('#shelf');box.replaceChildren()
      for(const [name,value] of Object.entries(items)){
        const row=document.createElement('div'),load=document.createElement('button'),del=document.createElement('button')
        row.className='line option';load.textContent=name;load.style.overflowWrap='anywhere'
        load.onclick=()=>{snapshot();draft={...value};render();log('ตัวอย่าง · '+name)}
        del.textContent='ลบ';del.onclick=()=>{if(del.textContent==='ลบ'){del.textContent='ยืนยันลบ';return}send('remove',null,name)}
        row.append(load,del);box.append(row)
      }
      if(!box.children.length)box.textContent='ยังไม่มีพรีเซ็ต'
    }
    $('#store').onclick=()=>send('store',null,$('#presetName').value.trim())
    $('#library').onclick=()=>send('library')
    $('#mode').onchange=()=>{$('#stageMode').hidden=$('#mode').value==='edit';$('#ask').textContent=$('#mode').value==='edit'?'ลองปรับ ↗':'สร้างธีม ↗'}
    function log(s){msg.textContent=(msg.textContent+'\n'+s).slice(-1800);msg.scrollTop=msg.scrollHeight}
    function snapshot(){history.push({...draft});if(history.length>24)history.shift();original=false}
    function paint(){
      $('#winter').setAttribute('aria-pressed',String(draft.preset==='winter'))
      $('#winter').textContent=draft.preset==='winter'?'✓ คริสต์มาส · แตะเพื่อปิดของตกแต่ง':'❄　คริสต์มาส · คืนหิมะ'
      $('#clearPattern').hidden=!draft.motif
      preview.textContent=css(original?saved:draft,'#oc-design .demo')
      $('#compare').textContent=original?'ดูแบบใหม่':'ดูแบบเดิม'
    }
    function seasonal(){
      $('#season').hidden=draft.preset!=='winter'
      const controls=$('#seasonControls')
      controls.replaceChildren()
      if(draft.preset!=='winter')return
      const fields={motion:'เปิดแอนิเมชัน',snowfall:'หิมะตก',tempo:'ความเร็ว 1–3',density:'ความหนาแน่น 1–3',scene:'ฉากหมู่บ้าน',bow:'โบสีทอง',bulbs:'สายไฟ',hat:'หมวกซานต้า',flakes:'เกล็ดหิมะ',glow:'กรอบเรืองแสง',ribbon:'กระดิ่งและริบบิ้น',tabs:'แท็บหิมะ',tools:'กรอบเครื่องมือ',bar:'แถบควบคุม',gifts:'ของขวัญแนวตั้ง',night:'พื้นหลัง',rim:'สีขอบ',ruby:'สีปุ่ม',pine:'สีเน้นคำ'}
      const defaults={tempo:2,density:2,night:'#010a13',rim:'#ff9779',ruby:'#b70615',pine:'#0c7748'}
      for(const [key,name] of Object.entries(fields)){
        const row=document.createElement('label'),input=document.createElement('input')
        const value=draft[key]??defaults[key]??true
        row.className='line option'
        input.type=typeof value==='boolean'?'checkbox':typeof value==='number'?'range':'color'
        input.dataset.winterKey=key
        if(input.type==='checkbox')input.checked=value
        else {input.min=1;input.max=3;input.value=value}
        input.onchange=()=>{snapshot();draft[key]=input.type==='checkbox'?input.checked:input.type==='range'?+input.value:input.value;paint()}
        row.append(name,input);controls.append(row)
      }
    }
    function render(){
      seasonal();pieces()
      $('#options').replaceChildren()
      for(const [key,[name,val,min,max]] of Object.entries(specs)){
        const row=document.createElement('div'),label=document.createElement('label'),check=document.createElement('input'),input=document.createElement('input'),num=document.createElement('small')
        row.className='line option'
        check.type='checkbox';check.checked=key in draft
        input.type=min==null?'color':'range'
        if(min!=null){input.min=min;input.max=max}
        input.value=draft[key]??val
        num.textContent=input.value
        label.append(check,' '+name)
        row.append(label,num,input);$('#options').append(row)
        check.onchange=()=>{snapshot();if(check.checked)draft[key]=min==null?input.value:+input.value;else delete draft[key];paint()}
        let editing=false
        input.oninput=()=>{if(!editing)snapshot();editing=true;check.checked=true;num.textContent=input.value;draft[key]=min==null?input.value:+input.value;paint()}
        input.onchange=()=>editing=false
      }
      paint()
    }
    $('#clearPattern').onclick=()=>{snapshot();delete draft.motif;render()}
    function thumbs(){
      $('#pics').replaceChildren()
      for(const pic of images){
        const b=document.createElement('button'),img=new Image()
        img.src=pic.thumb;b.append(img,pic===picked?'✓ เลือกแล้ว':'ภาพ '+(images.indexOf(pic)+1))
        b.style.borderBottom='4px solid '+pic.colors[0]
        b.onclick=()=>{picked=pic===picked?null:pic;thumbs()}
        $('#pics').append(b)
      }
    }
    $('#attach').onclick=()=>$('#files').click()
    $('#files').onchange=async e=>{
      const files=Array.from(e.target.files);e.target.value=''
      for(const file of files){
        if(!root.isConnected)break
        if(images.length>=6){log('รองรับ 6 ภาพต่อครั้ง');break}
        try{
          if(file.size>12*1024*1024||!/^image\/(png|jpeg|webp)$/.test(file.type))throw Error()
          const bmp=await createImageBitmap(file)
          const scale=Math.min(1,768/Math.max(bmp.width,bmp.height))
          const ref=document.createElement('canvas')
          ref.width=Math.max(1,Math.round(bmp.width*scale));ref.height=Math.max(1,Math.round(bmp.height*scale))
          ref.getContext('2d').drawImage(bmp,0,0,ref.width,ref.height)
          const image=ref.toDataURL('image/jpeg',0.78)
          ref.width=ref.height=1
          const c=document.createElement('canvas');c.width=96;c.height=72
          const ctx=c.getContext('2d');ctx.drawImage(bmp,0,0,96,72);bmp.close()
          const data=ctx.getImageData(0,0,96,72).data,freq=new Map()
          for(let i=0;i<data.length;i+=4){
            if(data[i+3]<128)continue
            const hex='#'+[0,1,2].map(k=>(data[i+k]&240).toString(16).padStart(2,'0')).join('')
            freq.set(hex,(freq.get(hex)||0)+1)
          }
          const colors=[...freq.keys()].sort((a,b)=>freq.get(b)-freq.get(a)).slice(0,6)
          if(!colors.length)throw Error()
          picked={image,colors,thumb:c.toDataURL()};images.push(picked);thumbs()
        }catch{log('อ่านภาพไม่ได้ ใช้ PNG, JPG หรือ WebP ไม่เกิน 12 MB')}
      }
    }
    function checklist(task,active=[]){
      const box=$('#progress');box.replaceChildren()
      for(const k of task.targets){
        const line=document.createElement('div')
        const state=task.status[k]||(active.includes(k)?'◌ กำลังวาด':'○ รอ')
        line.textContent=state+' · '+studio.names[k]
        line.style.color=state.startsWith('✓')?'#91e8bd':state.startsWith('!')?'#ffc779':'#cad6ea'
        box.append(line)
      }
    }
    $('#halt').onclick=()=>{if(pending){pending.stop=true;$('#halt').hidden=true;log('จะหยุดเมื่อชุดนี้จบ')}}
    window.ocDesignStep=(ticket,index,batch,res)=>{
      if(!pending||pending.ticket!==ticket||!root.isConnected)return false
      const task=pending
      if(res.warning)log(res.warning)
      if(res.error)log(res.error)
      if(res.patch){
        if(!task.started){snapshot();task.started=true}
        const patch=task.done?{assets:res.patch.assets}:res.patch
        draft=studio.merge(draft,patch,{...task,targets:batch,mode:task.done?'template':task.mode})
        task.done=true
        render()
        for(const e of root.querySelectorAll('input,select,textarea,button'))e.disabled=!['halt','leave'].includes(e.id)
      }
      for(const k of batch)task.status[k]=res.patch?.assets?.[k]?'✓ พร้อม':'! ขาด'
      const next=task.groups[index+1]||[]
      checklist(task,task.stop||res.error?[]:next)
      $('#steps').textContent='ตรวจชุด '+(index+1)+' / '+task.groups.length+' แล้ว'
      return !task.stop&&!res.error
    }
    function unlock(){
      $('#halt').hidden=true
      clearTimeout(timer);pending=null
      for(const el of root.querySelectorAll('button,input,textarea,select'))el.disabled=false
    }
    function winter(){
      snapshot()
      delete draft.motif;delete draft.assets;delete draft.locked
      Object.assign(draft,{preset:'winter',accent:'#ffcf83',bubble:'#38141c',panel:'#280d18',radius:16,speed:200})
      render()
      log('❄ คริสต์มาส · หมู่บ้านหิมะและแสงทอง · ใช้ในเครื่อง')
    }
    $('#winter').onclick=()=>{
      if(draft.preset!=='winter')return winter()
      snapshot();delete draft.preset;render()
    }
    function send(action,single=null,name=''){
      const mode=$('#mode').value||'edit'
      const building=action==='ask'&&(!!single||mode!=='edit')
      const targets=studio.keys.filter(k=>(!single||single===k)&&!draft.locked?.includes(k))
      if(building&&!targets.length){log('ปลดล็อกอย่างน้อยหนึ่งชิ้นก่อน');return}
      if(action==='store'&&!name){log('ตั้งชื่อพรีเซ็ตก่อน');return}
      if(building&&mode==='image'&&!$('#vision').checked){log('แนบภาพและเปิดส่งภาพให้ AI ก่อน');return}
      if(building&&mode==='template'&&!draft.preset&&!single){log('เลือกพรีเซ็ตต้นแบบก่อน');return}
      if(pending)return
      if(original&&action==='save'){log('กดดูแบบใหม่ก่อนยืนยัน');return}
      if(action==='ask'&&!building)$('#progress').replaceChildren()
      const withImage=action==='ask'&&mode!=='text'&&$('#vision').checked
      if(withImage&&!picked){log('เลือกภาพก่อนส่ง');return}
      const request=$('textarea').value.trim()||(single?'วาดใหม่เฉพาะ '+studio.names[single]+' ให้เข้ากับแบบเดิม':withImage?'ออกแบบธีมและลายใหม่ตามภาพ':'')
      if(action==='ask'&&!request){log('พิมพ์คำสั่งก่อน');return}
      if(!building&&action==='ask'&&!picked&&/^(?:ช่วย|ขอ|ปรับ|เปลี่ยน|ทำ|ให้|เป็น|แบบ|โทน|ธีม|ตรีม|สี|\s)*(?:คริสต์?มาส|คริสมาส|christmas|xmas)(?:หน่อย|ที|ครับ|ค่ะ|นะ|ด้วย|\s)*$/i.test(request)){
        winter()
        $('textarea').value=''
        return
      }
      if(action==='ask')log('คุณ · '+request+(picked?' · ภาพ '+(images.indexOf(picked)+1):''))
      if(building)$('#steps').textContent='กำลังสร้าง '+targets.length+' ชิ้น…'
      pending={action,name,studio:building,mode:single?'template':mode,targets,single,image:withImage?picked.image:undefined,ticket:Date.now(),theme:{...draft},request,palette:mode==='text'?'':picked?.colors.join(',')||'',model:models.value?JSON.parse(models.value):null}
      if(building){
        pending.groups=[studio.keys.slice(0,2),studio.keys.slice(2,5),studio.keys.slice(5)].map(g=>g.filter(k=>targets.includes(k))).filter(g=>g.length)
        pending.staged=!single&&$('#staged').checked&&pending.groups.length>1
        pending.status={}
        $('#halt').hidden=!pending.staged
        checklist(pending,pending.staged?pending.groups[0]:targets)
      }
      for(const el of root.querySelectorAll('button,input,textarea,select'))el.disabled=el.id!=='halt'&&el.id!=='leave'||action==='save'
      log(action==='ask'?'กำลังออกแบบ…':action==='save'?'กำลังบันทึก…':'กำลังอ่านรายชื่อ…')
      timer=setTimeout(()=>{unlock();log('หมดเวลารอ ลองอีกครั้ง')},pending.staged?450000:action==='ask'?140000:20000)
      location.href='oc-design://'+action
    }
    window.ocDesignInput=()=>pending
    window.ocDesignResult=(ticket,res)=>{
      if(ticket!==pending?.ticket)return
      const task=pending
      unlock()
      if(task.studio){
        if(!res.finished)for(const k of task.targets)task.status[k]=res.patch?.assets?.[k]?'✓ พร้อม':'! ขาด'
        for(const k of task.targets)if(!task.status[k])task.status[k]='– ข้าม'
        checklist(task)
        if(res.finished){
          const n=task.targets.filter(k=>task.status[k]==='✓ พร้อม').length
          $('#steps').textContent=(res.stopped?'หยุดแล้ว':'จบการสร้าง')+' · พร้อม '+n+'/'+task.targets.length
          log('ตรวจตัวอย่างและสร้างซ้ำเฉพาะชิ้นที่ขาดได้')
          return
        }
      }
      if(task.studio)$('#steps').textContent=res.error?'สร้างไม่สำเร็จ · แบบเดิมยังอยู่':'ตรวจชิ้นงานก่อนบันทึก'
      if(res.library){shelf(res.library);log(task.action==='store'?'เก็บพรีเซ็ตแล้ว':'อัปเดตรายการแล้ว')}
      if(res.error)log(res.error)
      if(res.warning)log(res.warning)
      if(res.models){
        models.length=1
        for(const m of res.models)models.add(new Option(m.name+' · '+m.providerID,JSON.stringify(m)))
        log('พบ '+res.models.length+' โมเดล')
      }
      if(res.patch){snapshot()
        if(task.studio){
          draft=studio.merge(draft,res.patch,task)
          const missing=task.targets.filter(k=>!res.patch.assets?.[k])
          $('#steps').textContent='สร้างได้ '+(task.targets.length-missing.length)+' / '+task.targets.length+(missing.length?' · ขาด '+missing.map(k=>studio.names[k]).join(', '):' · ตรวจแล้วบันทึกได้')
        }else Object.assign(draft,res.patch)
        render();log(res.reply||'ตรวจตัวอย่างก่อนยืนยัน');$('textarea').value=''}
      if(res.saved){window.ocTheme(res.saved);draft={...res.saved};original=false;render();log('✓ ใช้ธีมแล้ว')}
    }
    models.add(new Option('ค่าเริ่มต้นของ OpenCode',''))
    for(const action of ['models','ask','save'])$('#'+action).onclick=()=>send(action)
    $('#compare').onclick=()=>{original=!original;paint()}
    $('#play').onclick=()=>{preview.textContent='';void $('.demo').offsetWidth;paint()}
    $('#undo').onclick=()=>{draft=history.pop()||{...saved};original=false;render()}
    $('#reset').onclick=()=>{$('#progress').replaceChildren();$('#steps').textContent='เลือกต้นแบบ → สร้าง → ตรวจชิ้นงาน → บันทึก';snapshot();draft={};render()}
    function navigate(e){
      if(!root.contains(e.target)&&!e.target.closest('[data-oc-designer]'))close()
    }
    function close(){
      clearTimeout(timer)
      settings.removeEventListener('click',navigate,true)
      settings.classList.remove('oc-designing')
      delete window.ocDesignStep
      delete window.ocDesignInput
      if(pending?.action!=='save')delete window.ocDesignResult
      else {
        const ticket=pending.ticket
        window.ocDesignResult=(id,res)=>{
          if(id===ticket&&res.saved)window.ocTheme(res.saved)
        }
      }
      root.remove()
      current=null
    }
    current={root,close}
    settings.addEventListener('click',navigate,true)
    $('#leave').onclick=close
    render()
  }
  function mount(){
    for(const parent of document.querySelectorAll('.settings-nav-groups,.settings-mobile-nav')){
      if(parent.querySelector('[data-oc-designer]'))continue
      const b=document.createElement('button')
      b.type='button';b.dataset.ocDesigner='';b.textContent='✧ AI Designer'
      b.style.cssText='font:inherit;color:inherit;padding:6px 10px;text-align:start;white-space:nowrap;border-radius:8px;cursor:pointer'
      b.onclick=open;(parent.querySelector('.settings-nav-group')||parent).append(b)
    }
  }
  mount()
  new MutationObserver(records=>{
    if(current&&!current.root.isConnected)current.close()
    if(records.some(r=>Array.from(r.addedNodes).some(n=>n.nodeType===1&&
      (n.matches('.settings-nav-groups,.settings-nav-group,.settings-mobile-nav')||n.querySelector('.settings-nav-group,.settings-mobile-nav')))))mount()
  }).observe(document.body,{childList:true,subtree:true})
})()
