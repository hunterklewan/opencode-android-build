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

with tempfile.TemporaryDirectory() as tmp:
    import os
    root=pathlib.Path(tmp)
    save=module["cache_shot"]
    save.__globals__["root"]=root
    folder=root/"capture-cache"
    old=save(b"old")
    os.utime(old,(0,0))
    keep=folder/"saved.jpg"
    keep.write_bytes(b"keep")
    for i in range(25):latest=save(b"x")
    assert not old.exists() and latest.exists() and len(list(folder.iterdir()))==21
    for i in range(12):latest=save(bytes(2000000))
    assert latest.exists() and sum(f.stat().st_size for f in folder.iterdir())<=20*1024*1024
    assert keep.read_bytes()==b"keep"
    print("Capture expiry, count, size and preserved files passed")

with tempfile.TemporaryDirectory() as tmp:
    root=pathlib.Path(tmp)
    browser=module["browser"]
    browser.__globals__["root"]=root
    def listen(key):
        sock=socket.socket(socket.AF_UNIX)
        name=root.name+key
        sock.bind("\0"+name)
        sock.listen()
        (root/f"browser-{key}.socket").write_text(name)
        return sock
    def bootstrap():
        with launcher.accept()[0] as client:
            assert json.loads(client.recv(4096))=={"action":"launch","session":"ses_auto"}
            client.sendall(b'{"text":"Opening browser"}\n')
        import time
        time.sleep(.12)
        with listen("ses_auto") as target, target.accept()[0] as client:
            assert json.loads(client.recv(4096))=={"action":"browser_open","url":"https://example.org/"}
            client.sendall(b'{"text":"Opening page"}\n')
    with listen("launcher") as launcher:
        worker=threading.Thread(target=bootstrap,daemon=True)
        worker.start()
        assert browser("browser_open",{"url":"https://example.org/"},"ses_auto")[0]["text"]=="Opening page"
        worker.join(2)
        assert not worker.is_alive()
    print("Browser auto launch and delayed session socket passed")
