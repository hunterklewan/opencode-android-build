"""Exercise the Android injection in a real browser with a minimal settings host."""
from pathlib import Path
import subprocess
import tempfile

script = Path('android/app/src/main/assets/designer.js').read_text()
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
  panel.scrollTop=panel.scrollHeight
  check(q('#save').getBoundingClientRect().bottom<=panel.getBoundingClientRect().bottom+1,'save')
  q('#general').click()
  check(!q('#oc-design') && q('#original').offsetHeight,'restore')
}
document.title='DESIGNER_OK'
</script>"""
with tempfile.TemporaryDirectory() as tmp:
    page = Path(tmp, 'settings.html')
    page.write_text(fixture)
    html = subprocess.check_output([
        'google-chrome', '--headless', '--no-sandbox', '--disable-gpu',
        '--user-data-dir=' + tmp, '--window-size=1280,800', '--dump-dom', page.as_uri()
    ], text=True, timeout=45)
    if '<title>DESIGNER_OK</title>' not in html:
        raise RuntimeError(html.split('<title>')[-1][:100])
