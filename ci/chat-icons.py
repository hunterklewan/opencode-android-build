"""Bundle existing OpenCode file icons in the injected chat stylesheet."""
from pathlib import Path
import base64
root = Path("web/packages/ui/src/assets/icons/file-types")
names = "image godot blender python lua roblox rust gitlab json javascript typescript markdown kotlin pdf audio video zip console folder document html css android 3d java cpp database yaml xml toml font github".split()
css = []
for name in names:
    path = root / (name + ".svg")
    if name == "github":
        path = Path("web/packages/session-ui/src/components/markdown-github.svg")
    svg = path.read_text()
    if name == "github":
        svg = svg.replace("<svg ", '<svg fill="#70acff" ', 1)
    if name == "image":
        svg = svg.replace("#26a69a", "#ff79b9")
    data = base64.b64encode(svg.encode()).decode()
    css.append('[data-oc-icon="'+name+'"]::before{background-image:url(data:image/svg+xml;base64,'+data+')}')
asset = Path("android/app/src/main/assets/chat-file-links.js")
src = asset.read_text()
assert "/* CHAT_ICONS */" in src
asset.write_text(src.replace("/* CHAT_ICONS */", "\n".join(css)))
