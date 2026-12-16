package ai.opencode.infinite.runtime

import ai.opencode.infinite.Diagnostics
import android.content.Context
import android.system.Os
import java.io.File
import java.util.concurrent.TimeUnit

internal object TerminalTools {
    @Volatile private var snapshot: Map<String, String>? = null

    @Synchronized
    fun configure(ctx: Context, env: MutableMap<String, String>) {
        val pty = File(ctx.applicationInfo.nativeLibraryDir, "libocpty.so")
        if (pty.canExecute()) env["OPENCODE_PTY_BIN"] = pty.absolutePath
        else Diagnostics.log("pty", "libocpty.so missing or not executable")
        runCatching {
            val dir = File(ctx.filesDir, "terminal-bin")
            check(dir.isDirectory || dir.mkdirs())
            val link = File(dir, "opencode-pty.next")
            link.delete()
            Os.symlink(pty.absolutePath, link.absolutePath)
            Os.rename(link.absolutePath, File(dir, "opencode-pty").absolutePath)
            val probe = File(dir, "oc-check.next")
            ctx.assets.open("oc-check").use { input -> probe.outputStream().use { input.copyTo(it) } }
            check(probe.setExecutable(true) && probe.renameTo(File(dir, "oc-check")))
            env["PATH"] = "$dir:${env["PATH"]}"
            val archive = File(dir, "test.zip")
            java.util.zip.ZipOutputStream(archive.outputStream()).use { out ->
                out.putNextEntry(java.util.zip.ZipEntry("test.txt"))
                out.write("UNZIP_OK".toByteArray())
                out.closeEntry()
            }
            env["OPENCODE_CHECK_ZIP"] = archive.path
            snapshot = env.filterKeys { it in setOf("PATH", "SHELL", "HOME", "PREFIX", "TMPDIR",
                "OPENCODE_CHECK_ZIP", "OPENCODE_PTY_BIN", "ANDROID_ROOT", "ANDROID_DATA", "LANG", "TERM", "SSL_CERT_FILE",
                "OPENSSL_CONF", "GIT_EXEC_PATH", "GIT_CONFIG_NOSYSTEM", "GIT_SSL_CAINFO",
                "CURL_CA_BUNDLE", "NODE_EXTRA_CA_CERTS") }
            Diagnostics.log("pty", "configured executable=${pty.canExecute()}")
        }.onFailure { Diagnostics.log("pty", "setup failed: ${it.message}") }
    }

    fun check(ctx: Context): String = runCatching {
        val env = snapshot ?: error("Server environment not ready")
        val log = File.createTempFile("check-", ".log", ctx.cacheDir)
        try {
            val pb = ProcessBuilder("/system/bin/sh", "-c", "exec oc-check")
                .directory(ctx.filesDir).redirectErrorStream(true).redirectOutput(log)
            pb.environment().apply { clear(); putAll(env) }
            val child = pb.start()
            child.outputStream.close()
            if (!child.waitFor(60, TimeUnit.SECONDS)) {
                child.destroyForcibly()
                "Timed out\n" + log.readText().take(4000)
            } else "${ToolRuntime.status}\noc-check exit=${child.exitValue()}\n" + log.readText().take(4000)
        } finally { log.delete() }
    }.getOrElse { "Tool test failed: ${it.message}" }.also { report ->
        report.lines().forEach { Diagnostics.log("tools", it) }
    }
}
