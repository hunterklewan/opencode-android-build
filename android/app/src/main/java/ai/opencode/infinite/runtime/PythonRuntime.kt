package ai.opencode.infinite.runtime

import android.content.Context
import android.system.Os
import ai.opencode.infinite.Diagnostics
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream
import kotlin.concurrent.thread

internal object PythonRuntime {
    @Synchronized
    fun configure(context: Context, environment: MutableMap<String, String>) {
        val launcher = File(context.applicationInfo.nativeLibraryDir, "libocpython.so")
        if (!launcher.canExecute()) {
            Diagnostics.log("runtime", "Bundled Python launcher is missing or not executable")
            return
        }
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            context.assets.open("ocpython.zip").use { input ->
                val buffer = ByteArray(32 * 1024)
                while (true) {
                    val size = input.read(buffer)
                    if (size < 0) break
                    digest.update(buffer, 0, size)
                }
            }
            val version = digest.digest().joinToString("") { "%02x".format(it) }
            val runtime = File(context.filesDir, "python-$version")
            if (!runtime.isDirectory) install(context, runtime, launcher)

            val bin = File(runtime, "bin")
            // Android can change nativeLibraryDir after an application update.
            for (name in listOf("python", "python3")) {
                val link = File(bin, name)
                val replacement = File(bin, "$name.next")
                replacement.delete()
                Os.symlink(launcher.absolutePath, replacement.absolutePath)
                Os.rename(replacement.absolutePath, link.absolutePath)
            }

            environment["PYTHONHOME"] = runtime.absolutePath
            environment["PATH"] = bin.absolutePath + ":" + environment.getValue("PATH")
            val libraryPaths = listOfNotNull(
                launcher.parent,
                environment["LD_LIBRARY_PATH"]?.takeIf { it.isNotBlank() },
            )
            environment["LD_LIBRARY_PATH"] = libraryPaths.joinToString(":")
            val probeEnvironment = environment.filterKeys {
                it in setOf("HOME", "PATH", "TMPDIR", "PYTHONHOME", "LD_LIBRARY_PATH", "ANDROID_ROOT", "ANDROID_DATA")
            }
            thread(name = "check-python", isDaemon = true) { verify(probeEnvironment) }
        } catch (error: Exception) {
            Diagnostics.log("runtime", "Cannot initialize bundled Python (${error.javaClass.simpleName})")
        }
    }

    private fun verify(environment: Map<String, String>) {
        try {
            val builder = ProcessBuilder(
                "/system/bin/sh", "-c",
                "exec python3 -c 'import sqlite3, ssl, sys; print(sys.version.split()[0])'",
            ).redirectErrorStream(true)
            builder.environment().apply {
                clear()
                putAll(environment)
            }
            val process = builder.start()
            process.outputStream.close()
            if (!process.waitFor(8, TimeUnit.SECONDS)) {
                process.destroyForcibly()
                process.inputStream.close()
                Diagnostics.log("runtime", "Python startup check timed out")
                return
            }
            val version = process.inputStream.bufferedReader().use { it.readLine().orEmpty().take(40) }
            if (process.exitValue() == 0 && version.matches(Regex("""[0-9]+\.[0-9]+\.[0-9]+"""))) {
                Diagnostics.log("runtime", "Python $version OK (SQLite and SSL)")
            } else {
                Diagnostics.log("runtime", "Python startup check failed (exit ${process.exitValue()})")
            }
        } catch (error: Exception) {
            Diagnostics.log("runtime", "Python startup check failed (${error.javaClass.simpleName})")
        }
    }

    private fun install(context: Context, runtime: File, launcher: File) {
        val staging = File(context.filesDir, runtime.name + ".staging")
        staging.deleteRecursively()
        check(staging.mkdir())
        try {
            val root = staging.canonicalPath + File.separator
            ZipInputStream(context.assets.open("ocpython.zip")).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    val file = File(staging, entry.name)
                    check(file.canonicalPath.startsWith(root))
                    if (entry.isDirectory) {
                        file.mkdirs()
                    } else {
                        file.parentFile?.mkdirs()
                        file.outputStream().use { zip.copyTo(it) }
                    }
                    zip.closeEntry()
                }
            }
            check(File(staging, "lib/python3.14/encodings/__init__.py").isFile)
            check(File(staging, "bin").mkdir())
            check(launcher.canExecute())
            check(staging.renameTo(runtime))
        } finally {
            if (staging.exists()) staging.deleteRecursively()
        }
    }
}
