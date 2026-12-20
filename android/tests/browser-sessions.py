import json, pathlib, runpy, socket, tempfile, threading
module=runpy.run_path(str(pathlib.Path(__file__).parents[1]/"app/src/main/assets/vision.py"))
def call(sid):
    return module["handle"](dict(id=1,method="tools/call",params=dict(name="browser_status",_meta={"ai.opencode/sessionID":sid})))["result"]
def serve(listener,sid):
    for _ in range(2):
        with listener.accept()[0] as client:
            assert json.loads(client.recv(4096))["action"]=="browser_status"
            client.sendall((json.dumps(dict(text=sid))+"\n").encode())
with tempfile.TemporaryDirectory() as tmp:
    root=pathlib.Path(tmp)
    module["browser"].__globals__["root"]=root
    for sid in ("ses_A","ses_B"):
        sock=socket.socket(socket.AF_UNIX)
        name=root.name+sid
        sock.bind("\0"+name)
        sock.listen()
        (root/f"browser-{sid}.socket").write_text(name)
        threading.Thread(target=serve,args=(sock,sid),daemon=True).start()
    for sid in ("ses_A","ses_B","ses_B","ses_A"):
        assert call(sid)["content"][0]["text"]==sid
    for sid in (None,"ses_C","ses_../A"):
        assert call(sid)["isError"]
print("Browser session isolation passed")
