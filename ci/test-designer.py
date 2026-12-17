"""Exercise the Android injection in a real browser with a minimal settings host."""
from pathlib import Path
import subprocess
import tempfile

assets = Path('android/app/src/main/assets')
script = (assets/'theme-studio.js').read_text() + ';' + (assets/'winter.js').read_text() + ';' + (assets/'designer.js').read_text()
script=script.replace("location.href='oc-design://'+action","window.mockAction=action")
fixture = """<!DOCTYPE html><meta charset=utf-8>
<style>
.settings{display:flex;height:490px}
.settings-sidebar{width:240px}
.settings-content{display:flex;flex-direction:column;min-width:0;flex:1;max-width:728px}
</style>
<div class=settings>
<aside class=settings-sidebar><div class=settings-nav-groups>
<div class=settings-nav-group><button id=general>ทั่วไป</button></div>
</div></aside>
<div class=settings-content><div id=original>General settings</div></div>
</div>
<script>""" + script + """</script>
<script>
const q=s=>document.querySelector(s)
const check=(ok,msg)=>{if(!ok){document.title=msg;throw Error(msg)}}
for(const width of [1000,600]){
  q('.settings').style.width=width+'px'
  q('[data-oc-designer]').click()
  const panel=q('.settings-content > #oc-design')
  check(panel && !q('dialog') && panel.clientHeight>=450,'height')
  check(!q('#original').offsetHeight && q('#general').offsetHeight,'navigation')
  check(q('.demo').offsetHeight>120 && q('.demo').getBoundingClientRect().top<400,'preview')
  check(panel.scrollWidth<=panel.clientWidth+1,'overflow')
  const cards=panel.querySelectorAll('.card')
  check((cards[0].offsetTop===cards[1].offsetTop)===(width===1000),'columns')
  q('#winter').click()
  check(getComputedStyle(q('.winter-scene')).backgroundImage.includes('winter.webp'),'scene')
  check(getComputedStyle(q('.demo footer')).backgroundImage.includes('svg'),'decoration')
  check(!q('#season').hidden,'settings')
  const motion=q('[data-winter-key="motion"]')
  check(motion.checked,'motion default')
  motion.click()
  check(getComputedStyle(q('.demo'),'::after').animationName==='none','stop animation')
  motion.click()
  if(matchMedia('(prefers-reduced-motion:no-preference)').matches)
    check(getComputedStyle(q('.demo'),'::after').animationName.startsWith('ocSnow'),'snow animation')
  q('#reset').click()
  check(getComputedStyle(q('.winter-scene')).backgroundImage==='none','reset')
  q('#mode').value='text'
  q('#mode').onchange()
  q('textarea').value='sakura'
  q('#ask').click()
  const task=window.ocDesignInput()
  check(task.staged && task.groups.length===3,'groups')
  const path=[{color:'#ffbbcc',d:'M0 0L50 50L100 0Z'}]
  check(window.ocDesignStep(task.ticket,0,task.groups[0],{patch:{assets:{scene:path,wall:path}}}),'first batch')
  check(getComputedStyle(q('.winter-scene')).backgroundImage.includes('svg'),'instant preview')
  q('#halt').click()
  check(!window.ocDesignStep(task.ticket,1,task.groups[1],{patch:{assets:{badge:path}}}),'stop')
  window.ocDesignResult(task.ticket,{finished:true,stopped:true})
  check(q('#steps').textContent.includes('3/8'),'partial result')
  q('#pieces button').click()
  const a=window.ocStudio.merge({locked:['scene'],assets:{scene:path}},{assets:{scene:[],wall:path}},{targets:['scene','wall'],mode:'template'})
  check(a.assets.scene===path&&a.assets.wall===path,'lock')
  q('#reset').click()
  panel.scrollTop=panel.scrollHeight
  check(q('#save').getBoundingClientRect().bottom<=panel.getBoundingClientRect().bottom+1,'save')
  q('#general').click()
  check(!q('#oc-design') && q('#original').offsetHeight,'restore')
}
const portrait=matchMedia('(orientation:portrait)').matches
document.querySelector('.settings').remove()
document.body.insertAdjacentHTML('beforeend','<header data-slot="titlebar-v2"><button data-slot="mobile-tabs-trigger">Title</button></header><div data-slot="session-timeline-scroll"><div data-slot="user-message-text">message</div></div><form data-component="composer"></form>')
if(portrait)document.body.insertAdjacentHTML('beforeend','<div data-slot="session-mobile-view-tabs"><button role="tab" aria-selected="true">Session</button></div>')
window.ocTheme({preset:'winter'})
const head=q('header')
check(getComputedStyle(head).backgroundImage.includes('winter.webp'),'header image')
check(portrait?head.offsetHeight>=78:head.offsetHeight>=68&&head.offsetHeight<=86,'orientation')
check(getComputedStyle(q('button'),'::before').pointerEvents==='none','ornaments')
check(getComputedStyle(q('form')).backgroundImage.includes('svg'),'composer')
check(portrait?getComputedStyle(q('[role=tab]')).backgroundImage.includes('svg'):!q('[role=tab]'),'tabs')
document.body.insertAdjacentHTML('beforeend','<span data-slot="session-compaction-label">Done</span>')
const lamp=()=>getComputedStyle(q('header button'),'::after')
const bell=()=>getComputedStyle(q('[data-slot=session-compaction-label]'),'::before')
if(matchMedia('(prefers-reduced-motion:no-preference)').matches){
  check(lamp().animationName==='ocGlow' && bell().animationName==='ocBell','winter motion')
  const sample=ms=>{
    for(const anim of document.getAnimations()){anim.pause();anim.currentTime=ms}
    return [lamp().backgroundImage,bell().transform]
  }
  const start=sample(0), next=sample(1000)
  check(start[0]!==next[0] && start[1]!==next[1],'light and bell frames')
}
window.ocTheme({preset:'winter',motion:false})
check(lamp().animationName==='none' && bell().animationName==='none','motion off')
window.ocTheme({preset:'winter',bulbs:false,ribbon:false})
check(lamp().content==='none' && bell().content==='none','decorations off')
window.ocTheme({})
check(getComputedStyle(head).backgroundImage==='none','restore live')
document.title='DESIGNER_OK'
</script>"""
with tempfile.TemporaryDirectory() as tmp:
    page = Path(tmp, 'settings.html')
    page.write_text(fixture.replace('/__oc_winter.webp',(assets/'winter.webp').absolute().as_uri()))
    for viewport in ['1280,800', '800,1280']:
        html = subprocess.check_output([
            'google-chrome', '--headless', '--no-sandbox', '--disable-gpu',
            '--user-data-dir=' + tmp, '--window-size='+viewport, '--dump-dom', page.as_uri()
        ], text=True, timeout=45)
        if '<title>DESIGNER_OK</title>' not in html:
            raise RuntimeError(html.split('<title>')[-1][:100])
