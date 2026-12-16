package ai.opencode.infinite.runtime

import ai.opencode.infinite.Diagnostics
import android.content.Context
import java.io.File

internal object ToolRuntime {
    @Volatile var status = "Native tools pending"
        private set

    @Synchronized
    fun configure(ctx: Context, env: MutableMap<String, String>) {
        try {
            val prefix = File(ctx.filesDir, "usr")
            if (!prefix.exists()) install(ctx, prefix)
            check(File(prefix, "bin/pkg").canExecute()) { "Existing usr missing executable pkg" }
            // Existing installations keep their packages and any custom Blender commands.
            for (name in listOf("blender", "blender-install")) {
                val dest = File(prefix, "bin/$name")
                if (!java.nio.file.Files.exists(dest.toPath(), java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
                    runCatching {
                        val tmp = File.createTempFile("wrapper", null, dest.parentFile)
                        try {
                            ctx.assets.open(name).use { input -> tmp.outputStream().use { input.copyTo(it) } }
                            check(tmp.setExecutable(true) && tmp.renameTo(dest))
                        } finally { tmp.delete() }
                    }.onFailure { Diagnostics.log("runtime", "Cannot install $name") }
                }
            }
            val shell = File(ctx.filesDir, "shell/bash")
            shell.parentFile!!.mkdirs()
            val next = File(shell.parentFile, "bash.next")
            next.writeText("#!/system/bin/sh\nexport LD_LIBRARY_PATH=$prefix/lib\nexec $prefix/bin/bash \"\$@\"\n")
            check(next.setExecutable(true) && next.renameTo(shell))
            File(prefix, "tmp").mkdirs()
            env["PREFIX"] = prefix.path
            env["OPENSSL_CONF"] = "$prefix/etc/tls/openssl.cnf"
            env["GIT_EXEC_PATH"] = "$prefix/libexec/git-core"
            env["GIT_CONFIG_NOSYSTEM"] = "1"
            env["SHELL"] = shell.path
            env["TMPDIR"] = "$prefix/tmp"
            env["PATH"] = "$prefix/bin:${env["HOME"]}/.local/bin:${env["PATH"]}"
            for (key in listOf("SSL_CERT_FILE", "CURL_CA_BUNDLE", "GIT_SSL_CAINFO", "NODE_EXTRA_CA_CERTS")) {
                env[key] = "$prefix/etc/tls/cert.pem"
            }
            status = "Native prefix $prefix"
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
