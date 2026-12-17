"""Sample CSS animation frames, including the actual agent badge styling."""
from pathlib import Path
from playwright.sync_api import sync_playwright
import subprocess
import base64

assets = Path('android/app/src/main/assets')
scene = 'data:image/webp;base64,' + base64.b64encode((assets/'winter.webp').read_bytes()).decode()
with sync_playwright() as pw:
    browser = pw.chromium.launch(channel='chrome', args=['--no-sandbox'])
    page = browser.new_page(viewport={'width': 480, 'height': 320}, device_scale_factor=2)
    page.set_content('''<!doctype html><meta charset=utf-8><style>
    *{box-sizing:border-box}body{margin:0;background:#020b16;color:white;font:16px Loma,sans-serif}
    header{display:flex;padding-left:16px}button{background:none;color:white;font:inherit}
    main{position:relative;overflow:hidden;min-height:240px;padding:12px 18px;text-align:center}p{margin:8px;color:#b4c4d7}
    </style><header data-slot="titlebar-v2"><button data-slot="mobile-tabs-trigger">คืนหิมะ · P1+P3</button></header>
    <main data-slot="session-timeline-scroll"><div data-slot="session-compaction-divider" data-state="done"><span data-slot="session-compaction-line"></span><span data-slot="session-compaction-label">บีบอัดแล้ว</span><span data-slot="session-compaction-line"></span></div>
    <p style="color:#f4f7ff">ตรวจไฟล์เสร็จแล้วครับ กำลังทดสอบฉากถัดไป</p><button data-slot="session-activity-chip">เอเจนต์ย่อย 3 ตัว　⌃</button></main>''')
    page.add_script_tag(content=(assets/'winter.js').read_text().replace('/__oc_winter.webp',scene))
    page.evaluate("""() => {
      const style=document.head.appendChild(document.createElement('style'))
      const chip=document.querySelector('[data-slot=session-activity-chip]')
      style.textContent=ocWinter('body',{motion:false})
      if(getComputedStyle(chip,'::before').animationName!=='none') throw Error('motion off')
      style.textContent=ocWinter('body')
      if(!getComputedStyle(chip,'::before').animationName.includes('ocGallop')) throw Error('missing motion')
      window.framesList=document.getAnimations()
      framesList.forEach(a=>a.pause())
    }""")
    page.wait_for_timeout(400)
    # Exercise a standalone collapsed header and a grouped expanded header.
    page.set_viewport_size({'width': 480, 'height': 550})
    page.evaluate("""() => {
      const header = '<div data-component="reasoning-part"><button style="text-align:left" data-slot="collapsible-trigger"><span data-slot="context-tool-group-title">ความคิด　6 วินาที</span></button></div>'
      const demo=document.createElement('section')
      demo.style='margin:18px 0;text-align:left;display:grid;gap:12px'
      demo.innerHTML=header+'<div data-component="collapsed-tool-group"><div data-component="collapsible"><button data-slot="collapsible-trigger" aria-expanded="true">ใช้ 2 เชลล์ ▴</button><div data-component="context-tool-group-list"><div data-slot="context-tool-group-item">'+header+'</div><div data-slot="context-tool-group-item"><span data-slot="basic-tool-tool-title">&gt;_ เชลล์</span>　python3 verify.py</div><div data-slot="context-tool-group-item"><div data-kind="tool-error-card"><span data-slot="basic-tool-tool-title">⚠ เชลล์ ล้มเหลว</span>　python3 check.py</div></div></div></div></div>'
      document.querySelector('main').append(demo)
      const [normal,failed]=demo.querySelectorAll('[data-slot=basic-tool-tool-title]')
      if(!getComputedStyle(normal).backgroundImage.includes('rgb(8, 119, 71)') ||
         getComputedStyle(failed).backgroundColor!=='rgb(83, 19, 24)') throw Error('missing shell badges')
      for(const el of [demo.firstChild, demo.querySelector('[aria-expanded]'),demo.querySelector('[data-component=context-tool-group-list]'),document.querySelector('[data-slot=session-activity-chip]')]){
        if(getComputedStyle(el).borderRadius!=='12px')throw Error('uneven outer corners')
      }
      if(getComputedStyle(demo.querySelector('[data-slot=context-tool-group-item] button')).borderRadius!=='0px')throw Error('nested corners')
    }""")
    page.screenshot(path='preview/frames.png')
    page.evaluate("document.querySelector('main section').remove()")
    page.set_viewport_size({'width': 480, 'height': 320})
    proc = subprocess.Popen(['ffmpeg','-loglevel','error','-y','-f','image2pipe','-framerate','20','-i','-','-pix_fmt','yuv420p','-c:v','libx264','-crf','16','-movflags','+faststart','preview/winter.mp4'],stdin=subprocess.PIPE)
    for frame in range(160):
        page.evaluate('(t)=>framesList.forEach(a=>a.currentTime=t)',frame*50)
        proc.stdin.write(page.screenshot())
    proc.stdin.close()
    assert proc.wait()==0
    browser.close()
