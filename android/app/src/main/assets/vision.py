"""On-demand Android vision tools for OpenCode. No background capture."""
import base64, json, os, subprocess, sys, tempfile
from pathlib import Path

root = Path(__file__).resolve().parent
preview = root / "preview"
control = "--control" in sys.argv
screen = "--screen" in sys.argv
def schema(name, desc, fields):
    return dict(name=name, description=desc, inputSchema=dict(type="object",
        properties={k:dict(type=v) for k,v in fields.items()},required=list(fields),additionalProperties=False))
tools=[schema("show_image","Show a local PNG or JPEG to the user during processing and return it to the model. Use an absolute path for each meaningful progress update.",{"path":"string"})]
if screen:
    tools.append(schema("screen","Capture the Android screen once via Shizuku and display it. Avoid sensitive screens.",{}))
if control:
    tools.extend([schema("tap","Tap an authorized Android screen at pixel coordinates.",dict(x="integer",y="integer")),
        schema("swipe","Swipe on an authorized screen in pixels.",dict(x="integer",y="integer",endX="integer",endY="integer",ms="integer")),
        schema("back","Android back button.",{})])

def call(name,a):
    spec=next((t for t in tools if t["name"]==name),None)
    if not spec or set(a)!=set(spec["inputSchema"]["required"]):raise ValueError("Tool disabled or invalid parameters")
    if name=="show_image":
        p=Path(a["path"])
        if not p.is_absolute() or not p.is_file() or p.stat().st_size>8000000:raise ValueError("Expected a local image under 8 MB")
        data=p.read_bytes()
    else:
        if any(type(v)!=int or not 0<=v<=16384 for v in a.values()):raise ValueError("Invalid coordinates")
        if "ms" in a and not 1<=a["ms"]<=3000:raise ValueError("Invalid duration")
        cmd={"screen":"screencap -p","back":"input keyevent 4","tap":"input tap","swipe":"input swipe"}[name]
        cmd+="".join(" "+str(a[k]) for k in spec["inputSchema"]["required"])
        result=subprocess.run([str(root.parent/"device-bin/rish"),"-c",cmd],stdin=subprocess.DEVNULL,stdout=subprocess.PIPE,stderr=subprocess.DEVNULL,timeout=18)
        if result.returncode:raise ValueError("Check Shizuku service and permission")
        if name!="screen":return [dict(type="text",text=name+" sent")]
        data=result.stdout
    if len(data)>8000000:raise ValueError("Image exceeds 8 MB")
    if data.startswith(b"\x89PNG\r\n\x1a\n"):mime="image/png"
    elif data.startswith(b"\xff\xd8\xff"):mime="image/jpeg"
    else:raise ValueError("Expected PNG/JPEG. For screens check Shizuku.")
    with tempfile.NamedTemporaryFile(dir=root,delete=False) as f:f.write(data)
    os.replace(f.name,preview)
    return [dict(type="image",mimeType=mime,data=base64.b64encode(data).decode())]

def handle(q):
    method=q.get("method")
    if "id" not in q:return
    reply=dict(jsonrpc="2.0",id=q["id"])
    if method=="initialize":reply["result"]=dict(protocolVersion=q["params"]["protocolVersion"],capabilities={"tools":{}},serverInfo={"name":"infinite-vision","version":"1"})
    elif method=="ping":reply["result"]={}
    elif method=="tools/list":reply["result"]={"tools":tools}
    elif method=="tools/call":
        try:reply["result"]={"content":call(q["params"]["name"],q["params"].get("arguments",{}))}
        except Exception as e:reply["result"]=dict(isError=True,content=[dict(type="text",text=str(e)[:180])])
    else:reply["error"]=dict(code=-32601,message="Unknown method")
    return reply
if __name__=="__main__":
    for line in sys.stdin:
        try:
            reply=handle(json.loads(line))
            if reply:print(json.dumps(reply),flush=True)
        except Exception:continue
