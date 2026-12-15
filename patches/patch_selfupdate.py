#!/usr/bin/env python3
"""Make the bundled scripts self-updating.

The upstream installer only writes prefix files on first run, so a rebuilt APK keeps the OLD
usr/bin/oc-warp forever (that is why trace/diag/hop improvements never reached the device).
This patches CoreLauncher so every launch rewrites usr/bin/oc-warp from a base64 copy embedded
in the APK, guarded by a version marker.

usage: patch_selfupdate.py <repo-src-dir>
"""
import base64
import hashlib
import os
import sys

HERE = os.path.dirname(os.path.abspath(__file__))

JAVA_HELPER = """
    // OC_WARP_SELFUPDATE marker=__VER__
    private static void ocSelfUpdate(java.io.File filesDir) {
        final String marker = "__VER__";
        final String warpB64 = "__B64__";
        try {
            java.io.File prefix = new java.io.File(filesDir, "usr");
            java.io.File dest = new java.io.File(prefix, "bin/oc-warp");
            java.io.File stamp = new java.io.File(filesDir, ".oc-warp/.script-ver");
            String have = "";
            try {
                have = new String(java.nio.file.Files.readAllBytes(stamp.toPath()), "UTF-8").trim();
            } catch (Throwable ignored) {
            }
            if (!marker.equals(have)) {
                byte[] raw = android.util.Base64.decode(warpB64, android.util.Base64.DEFAULT);
                dest.getParentFile().mkdirs();
                java.io.FileOutputStream out = new java.io.FileOutputStream(dest, false);
                out.write(raw);
                out.close();
                new ProcessBuilder("/system/bin/chmod", "755", dest.getAbsolutePath()).start().waitFor();
                stamp.getParentFile().mkdirs();
                java.io.FileOutputStream st = new java.io.FileOutputStream(stamp, false);
                st.write(marker.getBytes("UTF-8"));
                st.close();
            }
        } catch (Throwable ignored) {
        }
    }
"""


def main():
    src = sys.argv[1] if len(sys.argv) > 1 else "src"
    script = open(os.path.join(HERE, "files/oc-warp"), "rb").read()
    b64 = base64.b64encode(script).decode()
    ver = hashlib.sha256(script).hexdigest()[:16]

    jl = os.path.join(src, "app/src/main/java/com/oc/ide/core/CoreLauncher.java")
    t = open(jl, encoding="utf-8").read()
    if "OC_WARP_SELFUPDATE" in t:
        print("selfupdate: already patched")
        return

    helper = JAVA_HELPER.replace("__VER__", ver).replace("__B64__", b64)
    anchor = "    public static Process launch(RuntimeManager runtime, File filesDir) throws IOException {"
    if anchor not in t:
        print("ERROR: launch() anchor not found")
        sys.exit(1)
    t = t.replace(anchor, helper + "\n" + anchor, 1)
    t = t.replace("        runtime.installCore();", "        ocSelfUpdate(filesDir);\n        runtime.installCore();", 1)
    open(jl, "w", encoding="utf-8").write(t)
    print("selfupdate: injected (marker %s, %d bytes)" % (ver, len(script)))


if __name__ == "__main__":
    main()
