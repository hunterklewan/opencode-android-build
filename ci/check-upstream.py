"""Read-only upstream audit. Compare with the last reviewed version, never overwrite Android patches."""
from urllib.request import urlopen
from pathlib import Path
import difflib, json, sys
from urllib.parse import quote

base = "https://gitlab.com/api/v4/projects/jekooo%2Fopencode-infinite/repository/"
reviewed = "fcb1c40beb9dcd7f82d11edbdae39101bc3a3d7d"
root = Path(__file__).resolve().parents[1]

def read(path):
    with urlopen(base + path, timeout=40) as r:
        return r.read().decode()

def remote(ref, path):
    return read("files/" + quote("opencode-app/" + path, safe="") + "/raw?ref=" + ref)

tag = json.loads(read("tags?per_page=1"))[0]
main = json.loads(read("branches/main"))
head = main["commit"]["id"]
print(tag["name"], tag["commit"]["id"], "main", head)
for path in ["crates/infinite-core/src/" + f + ".rs" for f in ("engine/mod", "engine/warp", "engine/net", "watch", "agents_md")] + ["packages/core/src/session/runner/retry.ts", "packages/core/src/config/plugin/instruction.ts"]:
    target = root / "web" / path
    latest = remote(head, path)
    old = latest if head == reviewed else remote(reviewed, path)
    local = target.read_text() if target.exists() else ""
    print(path, "upstream changed" if old != latest else "reviewed baseline",
          "matches" if local == latest else "Android differs")
    if "--diff" in sys.argv:
        print("".join(difflib.unified_diff(old.splitlines(True), latest.splitlines(True), reviewed, head)))
