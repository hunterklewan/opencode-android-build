#!/usr/bin/env python3
"""Add the OpenCode-Infinite style bottom navigation (WARP control) to the app.

1. Java: expose window.Android.ocWarp(action) -> runs the bundled usr/bin/oc-warp
2. Web: append oc-bar.js to the WebView boot script
"""
import os
import shutil
import sys

here = os.path.dirname(os.path.abspath(__file__))

JAVA_METHOD = '''
    // OC_WARP_BAR: bottom-bar controls for the bundled WARP egress pool (oc-warp).
    private volatile String ocWarpLast = "";

    /** Egress check done in Java (HttpsURLConnection + the local tunnel port) so it never
     *  depends on whichever oc-warp version the prefix happens to hold. */
    private volatile String ocEgressLast = "";

    /** Plain HTTP GET to the local tunnel control port — tells us how many exits are really up. */
    @JavascriptInterface
    public String ocPool() {
        java.net.HttpURLConnection c = null;
        try {
            java.net.URL url = new java.net.URL("http://127.0.0.1:8799/health");
            c = (java.net.HttpURLConnection) url.openConnection(java.net.Proxy.NO_PROXY);
            c.setConnectTimeout(3000);
            c.setReadTimeout(4000);
            java.io.BufferedReader r = new java.io.BufferedReader(
                    new java.io.InputStreamReader(c.getInputStream()));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = r.readLine()) != null && sb.length() < 2000) {
                sb.append(line);
            }
            r.close();
            return sb.toString();
        } catch (Throwable t) {
            return "err:" + t.getClass().getSimpleName();
        } finally {
            try {
                if (c != null) {
                    c.disconnect();
                }
            } catch (Throwable ignored) {
            }
        }
    }

    /** Non-blocking egress check: two HTTPS requests must never run on the WebView JS thread. */
    @JavascriptInterface
    public void ocEgressAsync() {
        ocEgressLast = "running";
        new Thread(new Runnable() {
            @Override
            public void run() {
                ocEgressLast = ocEgress();
            }
        }, "oc-egress").start();
    }

    @JavascriptInterface
    public String ocEgressPoll() {
        return ocEgressLast == null ? "" : ocEgressLast;
    }

    @JavascriptInterface
    public String ocEgress() {
        return "proxy=" + traceIp(true) + " direct=" + traceIp(false);
    }

    private String traceIp(final boolean useProxy) {
        java.net.HttpURLConnection c = null;
        try {
            java.net.Proxy px = useProxy
                    ? new java.net.Proxy(java.net.Proxy.Type.HTTP,
                            new java.net.InetSocketAddress("127.0.0.1", 8799))
                    : java.net.Proxy.NO_PROXY;
            java.net.URL url = new java.net.URL("https://www.cloudflare.com/cdn-cgi/trace");
            c = (java.net.HttpURLConnection) url.openConnection(px);
            int t = useProxy ? 8000 : 6000;
            c.setConnectTimeout(t);
            c.setReadTimeout(t);
            c.setRequestProperty("User-Agent", "oc-app/1.0");
            java.io.BufferedReader r = new java.io.BufferedReader(
                    new java.io.InputStreamReader(c.getInputStream()));
            String line;
            while ((line = r.readLine()) != null) {
                if (line.startsWith("ip=")) {
                    r.close();
                    return line.substring(3).trim();
                }
            }
            r.close();
            return "";
        } catch (Throwable t) {
            return "err:" + t.getClass().getSimpleName();
        } finally {
            try {
                if (c != null) {
                    c.disconnect();
                }
            } catch (Throwable ignored) {
            }
        }
    }

    /** Long WARP actions run off-thread so the WebView JS thread never blocks. */
    @JavascriptInterface
    public void ocWarpAsync(final String action) {
        if (!coreOriginActive) {
            ocWarpLast = "origin blocked";
            return;
        }
        final String a = action == null ? "status" : action;
        ocWarpLast = "running";
        new Thread(new Runnable() {
            @Override
            public void run() {
                ocWarpLast = ocWarp(a);
            }
        }, "oc-warp-" + a).start();
    }

    @JavascriptInterface
    public String ocWarpPoll() {
        return ocWarpLast == null ? "" : ocWarpLast;
    }

    @JavascriptInterface
    public String ocWarp(final String action) {
        if (!coreOriginActive) {
            return "{\\"ok\\":false,\\"error\\":\\"origin\\"}";
        }
        String cmd = (action == null || action.isEmpty()) ? "status" : action;
        if (cmd.startsWith("diag:")) {
            try {
                byte[] raw = android.util.Base64.decode(cmd.substring(5), android.util.Base64.DEFAULT);
                java.io.File dir = new java.io.File("/storage/emulated/0/OpenCode/diag");
                dir.mkdirs();
                java.io.FileOutputStream out = new java.io.FileOutputStream(
                        new java.io.File(dir, "bar.log"), true);
                out.write(raw);
                out.write(10);
                out.close();
                return "ok";
            } catch (Throwable t) {
                return "diag failed: " + t;
            }
        }
        if (!(cmd.equals("status") || cmd.equals("hop") || cmd.equals("ensure")
                || cmd.equals("start") || cmd.equals("stop") || cmd.equals("rish") || cmd.equals("direct") || cmd.equals("proxy")
                || cmd.equals("trace") || cmd.equals("restart") || cmd.equals("diag"))) {
            return "refused: " + cmd;
        }
        StringBuilder sb = new StringBuilder();
        try {
            java.io.File prefix = new java.io.File(appContext.getFilesDir(), "usr");
            java.io.File bin = new java.io.File(prefix, "bin/oc-warp");
            if (!bin.isFile()) {
                return "oc-warp missing in prefix";
            }
            java.io.File bash = new java.io.File(prefix, "bin/bash");
            // Android gives exec=13 on prefix files without the exec bit, and the installer
            // does not always preserve it, so chmod first and run the script through bash.
            try {
                new ProcessBuilder("/system/bin/chmod", "755",
                        bin.getAbsolutePath(),
                        new java.io.File(prefix, "bin/warp-minimal").getAbsolutePath())
                        .start().waitFor();
            } catch (Throwable ignored) {
            }
            java.util.List<String> argv = new java.util.ArrayList<String>();
            argv.add(bash.isFile() ? bash.getAbsolutePath() : "/system/bin/sh");
            argv.add(bin.getAbsolutePath());
            argv.add(cmd);
            ProcessBuilder pb = new ProcessBuilder(argv);
            pb.redirectErrorStream(true);
            java.util.Map<String, String> env = pb.environment();
            env.put("HOME", appContext.getFilesDir().getAbsolutePath());
            env.put("PREFIX", prefix.getAbsolutePath());
            env.put("TMPDIR", new java.io.File(prefix, "tmp").getAbsolutePath());
            env.put("PATH", prefix.getAbsolutePath() + "/bin:/system/bin");
            env.put("LD_LIBRARY_PATH", new java.io.File(prefix, "lib").getAbsolutePath());
            Process p = pb.start();
            java.io.BufferedReader r = new java.io.BufferedReader(
                    new java.io.InputStreamReader(p.getInputStream()));
            String line;
            while ((line = r.readLine()) != null && sb.length() < 4000) {
                sb.append(line).append('\\n');
            }
            p.waitFor();
        } catch (Throwable t) {
            return "error: " + t;
        }
        try {
            if (cmd.equals("ensure") || cmd.equals("start") || cmd.equals("hop")
                    || cmd.equals("restart")) {
                ocDumpTunnelLog();
            }
        } catch (Throwable ignored) {
        }
        return sb.toString();
    }

    /** Copy the tunnel log into the shared diag folder so a failure reason is readable. */
    private void ocDumpTunnelLog() {
        try {
            java.io.File log = new java.io.File(
                    new java.io.File(appContext.getFilesDir(), ".oc-warp"), "warp-minimal.log");
            java.io.File dir = new java.io.File("/storage/emulated/0/OpenCode/diag");
            dir.mkdirs();
            java.io.FileOutputStream out = new java.io.FileOutputStream(
                    new java.io.File(dir, "tunnel.log"), true);
            out.write(("==== " + new java.util.Date().toString() + " ====" + (char) 10).getBytes("UTF-8"));
            if (log.isFile()) {
                long len = log.length();
                long from = len > 8192 ? len - 8192 : 0;
                java.io.RandomAccessFile raf = new java.io.RandomAccessFile(log, "r");
                raf.seek(from);
                byte[] buf = new byte[(int) (len - from)];
                raf.readFully(buf);
                raf.close();
                out.write(buf);
            } else {
                out.write("(no warp-minimal.log)".getBytes("UTF-8"));
            }
            out.write((char) 10);
            out.close();
        } catch (Throwable ignored) {
        }
    }
'''


def main():
    src = sys.argv[1] if len(sys.argv) > 1 else "src"
    n = 0

    j = os.path.join(src, "app/src/main/java/com/oc/ide/bridge/AndroidBridge.java")
    t = open(j, encoding="utf-8").read()
    if "OC_WARP_BAR" not in t:
        anchor = t.rindex("}")
        t = t[:anchor] + JAVA_METHOD + t[anchor:]
        open(j, "w", encoding="utf-8").write(t)
        n += 1

    js_bar = os.path.join(here, "files/oc-bar.js")
    bar_code = open(js_bar, encoding="utf-8").read()
    boot = os.path.join(src, "web/__ce_android_boot.js")
    if not os.path.isfile(boot):
        cands = [os.path.join(dp, f) for dp, _, fs in os.walk(os.path.join(src, "web"))
                 for f in fs if f.endswith(".js")]
        boot = cands[0] if cands else boot
    b = open(boot, encoding="utf-8").read()
    if "OC_BOTTOM_BAR" not in b:
        open(boot, "a", encoding="utf-8").write("\n" + bar_code + "\n")
        n += 1

    xmas = os.path.join(here, "files/oc-xmas.js")
    if os.path.isfile(xmas):
        code = open(xmas, encoding="utf-8").read()
        b2 = open(boot, encoding="utf-8").read()
        if "OC_XMAS" not in b2:
            open(boot, "a", encoding="utf-8").write("\n" + code + "\n")
            n += 1

    print("bar+xmas patch: %d change(s) -> %s" % (n, boot))


if __name__ == "__main__":
    main()
