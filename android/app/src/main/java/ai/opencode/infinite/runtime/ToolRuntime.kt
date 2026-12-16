package ai.opencode.infinite.runtime

import ai.opencode.infinite.Diagnostics
import android.content.Context
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

internal object ToolRuntime {
    @Synchronized
    fun configure(ctx: Context, env: MutableMap<String, String>) {
        try {
            val prefix = File("/data/data/com.oc.inf/files/usr")
            check(prefix.parentFile!!.canonicalFile == ctx.filesDir.canonicalFile)
            if (!prefix.exists()) install(ctx, prefix)
            check(File(prefix, "bin/pkg").canExecute())
            val shell = File(ctx.filesDir, "shell/bash")
            shell.parentFile!!.mkdirs()
            val next = File(shell.parentFile, "bash.next")
            next.writeText("#!/system/bin/sh\nexport LD_LIBRARY_PATH=$prefix/lib\nexec $prefix/bin/bash \"\$@\"\n")
            check(next.setExecutable(true) && next.renameTo(shell))
            File(prefix, "tmp").mkdirs()
            env["PREFIX"] = prefix.path
            env["SHELL"] = shell.path
            env["TMPDIR"] = "$prefix/tmp"
            env["PATH"] = "$prefix/bin:${env["HOME"]}/.local/bin:${env["PATH"]}"
            for (key in listOf("SSL_CERT_FILE", "CURL_CA_BUNDLE", "GIT_SSL_CAINFO", "NODE_EXTRA_CA_CERTS")) {
                env[key] = "$prefix/etc/tls/cert.pem"
            }
            val snapshot = env.filterKeys { it in setOf("PATH", "HOME", "SHELL", "PREFIX", "TMPDIR", "ANDROID_DATA", "ANDROID_ROOT") }
            thread(name = "pkg-check", isDaemon = true) {
                try {
                    val pb = ProcessBuilder(shell.path, "-c", "exec pkg selftest").redirectErrorStream(true)
                    pb.environment().apply { clear(); putAll(snapshot) }
                    val p = pb.start()
                    p.outputStream.close()
                    if (!p.waitFor(12, TimeUnit.SECONDS)) p.destroyForcibly()
                    val result = p.inputStream.bufferedReader().use { it.readText().take(600) }
                    Diagnostics.log("runtime", "pkg selftest exit=${p.exitValue()} $result")
                } catch (e: Exception) {
                    Diagnostics.log("runtime", "pkg probe failed: ${e.message}")
                }
            }
        } catch (e: Exception) {
            Diagnostics.log("runtime", "Tool setup failed: ${e.message}")
        }
    }

    private fun install(ctx: Context, prefix: File) {
        val staging = File(ctx.filesDir, "usr.partial")
        val archive = File(ctx.cacheDir, "tools.tar.gz")
        val log = File(ctx.cacheDir, "tools-unpack.log")
        check(!staging.exists() || staging.deleteRecursively())
        check(staging.mkdir())
        try {
            ctx.assets.open("tools.tar.gz").use { input ->
                archive.outputStream().use { input.copyTo(it) }
            }
            val p = ProcessBuilder("/system/bin/toybox", "tar", "-xzf", archive.path)
                .directory(staging).redirectErrorStream(true).redirectOutput(log).start()
            if (!p.waitFor(90, TimeUnit.SECONDS)) {
                p.destroyForcibly()
                error("unpack timeout")
            }
            check(p.exitValue() == 0) { log.readText().take(300) }
            for (name in listOf("bash", "sh", "pkg", "agy-box")) {
                check(File(staging, "bin/$name").canExecute()) { "cannot execute $name" }
            }
            check(staging.renameTo(prefix))
        } finally {
            archive.delete()
            log.delete()
            if (staging.exists()) staging.deleteRecursively()
        }
    }
}
