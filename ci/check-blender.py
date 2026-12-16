"""Fail the build when the runtime Blender install would no longer resolve.

The app installs Blender with `blender-install`, so CI does not ship the ~2.7 GB
package. This check reads the same three repositories that `blender-install`
writes into sources.list.d and resolves the blender4 dependency closure, so a
renamed or dropped TUR package breaks the build instead of the phone.
"""
import re
import sys
import urllib.request

MAJOR = "4.5"
REPOS = (
    ("tur-on-device", "https://tur.kcubeterm.com/dists/tur-packages/tur-on-device/binary-aarch64/Packages"),
    ("tur", "https://tur.kcubeterm.com/dists/tur-packages/tur/binary-aarch64/Packages"),
    ("x11", "https://packages.termux.dev/apt/termux-x11/dists/x11/main/binary-aarch64/Packages"),
    ("main", "https://packages.termux.dev/apt/termux-main/dists/stable/main/binary-aarch64/Packages"),
)


def fetch(url):
    request = urllib.request.Request(url, headers={"User-Agent": "opencode-android-build"})
    with urllib.request.urlopen(request, timeout=120) as response:
        return response.read().decode("utf-8", "replace")


def stanzas(text):
    current = {}
    for line in text.splitlines():
        if not line.strip():
            if current:
                yield current
                current = {}
            continue
        if line[0] in " \t" or ": " not in line:
            continue
        key, value = line.split(": ", 1)
        current[key.strip()] = value.strip()
    if current:
        yield current


def alternatives(field):
    """Split a Depends value into the groups of names that satisfy each group."""
    groups = []
    for group in re.split(r",\s*", field or ""):
        names = []
        for alternative in group.split("|"):
            match = re.match(r"([A-Za-z0-9][A-Za-z0-9+.\-]*)", alternative.strip())
            if match:
                names.append(match.group(1))
        if names:
            groups.append(names)
    return groups


def main():
    available = {}
    provided = {}
    for repo, url in REPOS:
        for stanza in stanzas(fetch(url)):
            name = stanza.get("Package")
            if not name:
                continue
            available.setdefault(name, (repo, stanza))
            for virtual in stanza.get("Provides", "").split(","):
                virtual = virtual.strip().split(" ")[0].split("(")[0]
                if virtual:
                    provided.setdefault(virtual, name)

    def lookup(name):
        if name in available:
            return available[name]
        if name in provided:
            return available[provided[name]]
        return None

    if lookup("blender4") is None:
        sys.exit("blender4 is not in termux-main, termux-x11 or TUR; blender-install cannot work")

    resolved = {}
    missing = set()
    queue = ["blender4"]
    while queue:
        name = queue.pop()
        if name in resolved:
            continue
        entry = lookup(name)
        if entry is None:
            missing.add(name)
            continue
        resolved[name] = entry
        for group in alternatives(entry[1].get("Pre-Depends")) + alternatives(entry[1].get("Depends")):
            found = next((candidate for candidate in group if lookup(candidate) is not None), None)
            if found is None:
                missing.add(" | ".join(group))
            else:
                queue.append(found)

    if missing:
        sys.exit("unresolved dependencies for blender4: " + ", ".join(sorted(missing)))

    repo, blender = resolved["blender4"]
    version = blender.get("Version", "0")
    if not version.startswith(MAJOR + "."):
        sys.exit(f"blender4 is {version}, this build and docs describe {MAJOR}")
    if blender.get("Architecture") != "aarch64":
        sys.exit(f"blender4 architecture is {blender.get('Architecture')}, expected aarch64")

    counts = {}
    download = 0
    installed = 0
    for origin, stanza in resolved.values():
        counts[origin] = counts.get(origin, 0) + 1
        download += int(stanza.get("Size", 0))
        installed += int(stanza.get("Installed-Size", 0))

    print(f"blender4 {version} from {repo}: {len(resolved)} packages")
    print("  repositories: " + ", ".join(f"{name} {counts[name]}" for name, _ in REPOS if name in counts))
    print(f"  download {download // 1000000} MB, installed {installed // 1000} MB")
    print(f"  package {blender.get('Filename')} sha256 {blender.get('SHA256')}")


if __name__ == "__main__":
    main()
