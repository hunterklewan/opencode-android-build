package ai.opencode.infinite.runtime

import ai.opencode.infinite.Diagnostics
import android.content.Context
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

internal object ToolRuntime {
    @Volatile var status = "Native tools pending"
        private set

    @Synchronized
    fun configure(ctx: Context, env: MutableMap<String, String>) {
        try {
            val prefix = File(ctx.filesDir, "usr")
            if (!prefix.exists()) install(ctx, prefix)
            check(File(prefix, "bin/pkg").canExecute()) { "Existing usr missing executable pkg" }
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
            status = "Native prefix $prefix"
            val snapshot = env.filterKeys { it in setOf("PATH", "HOME", "SHELL", "PREFIX", "TMPDIR", "ANDROID_DATA", "ANDROID_ROOT") }
            thread(name = "pkg-check", isDaemon = true) {
                try {
                    val pb = ProcessBuilder(shell.path, "-c", "exec pkg selftest").redirectErrorStream(true)
                    pb.environment().apply { clear(); putAll(snapshot) }
                    val p = pb.start()
                    p.outputStream.close()
                    if (!p.waitFor(12, TimeUnit.SECONDS)) p.destroyForcibly()
                    val result = p.inputStream.bufferedReader().use { it.readText().take(600) }
                    status = "Native pkg selftest exit=${p.exitValue()} $result"
                    Diagnostics.log("runtime", "pkg selftest exit=${p.exitValue()} $result")
                } catch (e: Exception) {
                    Diagnostics.log("runtime", "pkg probe failed: ${e.message}")
                }
            }
        } catch (e: Exception) {
            status = "Native setup failed: ${e.javaClass.simpleName} ${e.message}"
            Diagnostics.log("runtime", status)
        }
    }

    private fun install(ctx: Context, prefix: File) {
        val staging = File(ctx.filesDir, "usr.partial")
        // Never follow symlinks when cleaning up an interrupted install.
        fun clean(f: File) {
            if (!java.nio.file.Files.isSymbolicLink(f.toPath()) && f.isDirectory)
                f.listFiles()?.forEach { clean(it) }
            java.nio.file.Files.deleteIfExists(f.toPath())
        }
        clean(staging)
        check(staging.mkdir()) { "cannot create staging directory" }
        fun entry(name: String): File {
            require(!name.startsWith("/") && ".." !in name.split("/"))
            return File(staging, name)
        }
        try {
            val manifest = org.json.JSONObject(ctx.assets.open("tools.zip").use { raw ->
                java.util.zip.ZipInputStream(raw.buffered()).use { zip ->
                    var meta = ""
                    while (true) {
                        val item = zip.nextEntry ?: break
                        val dest = entry(item.name)
                        when {
                            item.name == "tools-manifest.json" -> meta = zip.readBytes().decodeToString()
                            item.isDirectory -> dest.mkdirs()
                            else -> {
                                dest.parentFile!!.mkdirs()
                                dest.outputStream().use { zip.copyTo(it) }
                            }
                        }
                        zip.closeEntry()
                    }
                    meta
                }
            })
            val executables = manifest.getJSONArray("executables")
            for (i in 0 until executables.length()) {
                val file = entry(executables.getString(i))
                android.system.Os.chmod(file.path, 448) // 0700
            }
            val links = manifest.getJSONObject("links")
            for (name in links.keys()) {
                val dest = entry(name)
                dest.parentFile!!.mkdirs()
                android.system.Os.symlink(links.getString(name), dest.path)
            }
            for (name in listOf("bash", "sh", "pkg", "agy-box")) {
                check(entry("bin/$name").canExecute()) { "cannot execute $name" }
            }
            check(staging.renameTo(prefix)) { "cannot activate native tools" }
        } finally {
            clean(staging)
        }
    }
}
