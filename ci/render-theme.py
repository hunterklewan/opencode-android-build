"""Capture the shipping WebView theme on a deterministic chat fixture. Android controls are stand-ins."""
from pathlib import Path
import subprocess, tempfile
assets=Path('android/app/src/main/assets')
scripts=';'.join((assets/name).read_text() for name in ['theme-studio.js','winter.js','designer.js'])
page=Path('ci/theme.html').read_text().replace('/*theme*/',scripts)
page=page.replace('/__oc_winter.webp',(assets/'winter.webp').absolute().as_uri()).replace('gifts.webp',(assets.parent/'res/drawable-nodpi/winter_gifts.webp').absolute().as_uri())
Path('preview').mkdir(exist_ok=True)
with tempfile.TemporaryDirectory() as tmp:
    src=Path(tmp,'preview.html')
    src.write_text(page)
    for name,w,h in [('portrait',800,1280),('landscape',1280,800)]:
        subprocess.run(['google-chrome','--headless','--no-sandbox','--hide-scrollbars','--disable-gpu','--user-data-dir='+tmp,
            '--window-size=%s,%s'%(w,h),'--screenshot='+str(Path('preview',name+'.png').absolute()),'--virtual-time-budget=1500',src.as_uri()],check=True,timeout=35)
