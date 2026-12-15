#!/usr/bin/env python3
"""Bake the WARP egress pool (same engine as the Termux lane) into the app.

Adds to the shipped Bionic userspace:
  usr/bin/warp-minimal        static aarch64 Go WARP client (HTTP API :8799)
  usr/bin/oc-warp             start|stop|hop|status|ensure|off
  etc/profile.d/50-oc-warp.sh auto-ensure + proxy env for every interactive shell

and patches CoreEnvironment.java so the opencode engine inherits HTTPS_PROXY when the
pool is up, which is what actually resets the free-tier limit bucket.
"""
import os
import re
import shutil
import stat
import sys

here = os.path.dirname(os.path.abspath(__file__))


def main():
    src = sys.argv[1] if len(sys.argv) > 1 else "src"
    overlay = os.path.join(src, "env/overlay")
    n = 0

    pairs = [
        (os.path.join(here, "bin/warp-minimal"), os.path.join(overlay, "bin/warp-minimal"), 0o755),
        (os.path.join(here, "files/oc-warp"), os.path.join(overlay, "bin/oc-warp"), 0o755),
        (os.path.join(here, "files/oc-tools"), os.path.join(overlay, "bin/oc-tools"), 0o755),
        (os.path.join(here, "files/50-oc-warp.sh"),
         os.path.join(overlay, "etc/profile.d/50-oc-warp.sh"), 0o644),
    ]
    for s, d, mode in pairs:
        os.makedirs(os.path.dirname(d), exist_ok=True)
        shutil.copyfile(s, d)
        os.chmod(d, mode)
        n += 1

    # ---- engine env: inherit the pool proxy when the lane is up ----
    j = os.path.join(src, "app/src/main/java/com/oc/ide/core/CoreEnvironment.java")
    t = open(j, encoding="utf-8").read()
    if "OC_WARP_PROXY_INJECT" not in t:
        anchor = '        env.put("OPENCODE_CONFIG_DIR", ocConfig.getAbsolutePath());'
        if anchor not in t:
            anchor = '        env.put("HOME", filesDir.getAbsolutePath());'
        inject = anchor + """
        // OC_WARP_PROXY_INJECT: route the engine through the bundled WARP pool (:8799)
        // when oc-warp has it up, which is what resets the free-tier limit bucket.
        try {
            File ocWarpEnv = new File(new File(filesDir, ".oc-warp"), "proxy.env");
            if (!new File(new File(filesDir, ".oc-warp"), "direct").isFile()) {
                String p = "http://127.0.0.1:8799";
                env.put("HTTPS_PROXY", p);
                env.put("HTTP_PROXY", p);
                env.put("ALL_PROXY", p);
                env.put("https_proxy", p);
                env.put("http_proxy", p);
                env.put("NO_PROXY", "localhost,127.0.0.1");
            }
        } catch (Throwable ignored) {
        }"""
        t = t.replace(anchor, inject, 1)
        if "import java.io.File;" not in t:
            t = t.replace("import java.util.", "import java.io.File;\nimport java.util.", 1)
        open(j, "w", encoding="utf-8").write(t)
        n += 1

    # ---- bring the WARP pool up before the opencode core starts ----
    jl = os.path.join(src, "app/src/main/java/com/oc/ide/core/CoreLauncher.java")
    t = open(jl, encoding="utf-8").read()
    if "OC_WARP_PRELAUNCH" not in t:
        anchor = "        runtime.installEnvInBackground();"
        add = anchor + """
        // OC_WARP_PRELAUNCH: the engine must start with the WARP proxy already listening,
        // otherwise its traffic bypasses the tunnel and IP rotation does nothing.
        try {
            java.io.File prefix = new java.io.File(filesDir, "usr");
            java.io.File warp = new java.io.File(prefix, "bin/oc-warp");
            if (warp.isFile()) {
                java.io.File bash = new java.io.File(prefix, "bin/bash");
                ProcessBuilder wb = new ProcessBuilder(
                        bash.isFile() ? bash.getAbsolutePath() : "/system/bin/sh",
                        warp.getAbsolutePath(), "ensure");
                java.util.Map<String, String> we = wb.environment();
                we.put("HOME", filesDir.getAbsolutePath());
                we.put("PREFIX", prefix.getAbsolutePath());
                we.put("TMPDIR", new java.io.File(prefix, "tmp").getAbsolutePath());
                we.put("PATH", prefix.getAbsolutePath() + "/bin:/system/bin");
                we.put("LD_LIBRARY_PATH", new java.io.File(prefix, "lib").getAbsolutePath());
                if (!warp.canExecute()) {
                    new ProcessBuilder("/system/bin/chmod", "755", warp.getAbsolutePath(),
                            new java.io.File(prefix, "bin/warp-minimal").getAbsolutePath())
                            .start().waitFor();
                }
                Process wp = wb.start();
                wp.waitFor();
            }
        } catch (Throwable ignored) {
        }"""
        t = t.replace(anchor, add, 1)
        open(jl, "w", encoding="utf-8").write(t)
        n += 1

    # ---- Shizuku: upstream ships rish as 0644, so isAvailable() is always false ----
    rish = os.path.join(overlay, "bin/rish")
    if os.path.isfile(rish):
        os.chmod(rish, 0o755)
        dex = os.path.join(src, "core/tools/rish_shizuku.dex")
        if os.path.isfile(dex):
            shutil.copyfile(dex, os.path.join(overlay, "bin/rish_shizuku.dex"))
            os.chmod(os.path.join(overlay, "bin/rish_shizuku.dex"), 0o644)
        n += 1

    # ---- keep the overlay's exec bits (bootstrap packer walks the tree) ----
    for rel in ("bin/oc-warp", "bin/warp-minimal"):
        p = os.path.join(overlay, rel)
        os.chmod(p, 0o755)

    print(f"warp patch: {n} change(s) applied")
    for rel in ("bin/warp-minimal", "bin/oc-warp", "etc/profile.d/50-oc-warp.sh"):
        p = os.path.join(overlay, rel)
        print("  ", rel, os.path.getsize(p), oct(stat.S_IMODE(os.stat(p).st_mode)))


if __name__ == "__main__":
    main()
