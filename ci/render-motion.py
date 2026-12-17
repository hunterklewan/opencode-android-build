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
    proc = subprocess.Popen(['ffmpeg','-loglevel','error','-y','-f','image2pipe','-framerate','20','-i','-','-pix_fmt','yuv420p','-c:v','libx264','-crf','16','-movflags','+faststart','preview/winter.mp4'],stdin=subprocess.PIPE)
    for frame in range(160):
        page.evaluate('(t)=>framesList.forEach(a=>a.currentTime=t)',frame*50)
        proc.stdin.write(page.screenshot())
    proc.stdin.close()
    assert proc.wait()==0
    browser.close()
