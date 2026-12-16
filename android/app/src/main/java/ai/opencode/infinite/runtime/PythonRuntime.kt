package ai.opencode.infinite.runtime

import android.content.Context
import android.system.Os
import ai.opencode.infinite.Diagnostics
import java.io.File
import java.util.zip.ZipInputStream

internal object PythonRuntime {
    @Synchronized
    fun configure(context: Context, environment: MutableMap<String, String>) {
        val launcher = File(context.applicationInfo.nativeLibraryDir, "libocpython.so")
        if (!launcher.canExecute()) {
            Diagnostics.log("runtime", "Bundled Python launcher is missing or not executable")
            return
        }
        try {
            // The signed APK supplies the digest computed during packaging.
            val version = context.assets.open("ocpython.sha256").bufferedReader().use { it.readText().trim() }
            require(version.matches(Regex("[0-9a-f]{64}")))
            val runtime = File(context.filesDir, "python-$version")
            if (!runtime.isDirectory) install(context, runtime, launcher)

            val bin = File(runtime, "bin")
            // Android can change nativeLibraryDir after an application update.
            for (name in listOf("python", "python3")) {
                val link = File(bin, name)
                val replacement = File(bin, "$name.next")
                replacement.delete()
                replacement.writeText("#!/system/bin/sh\nexport PYTHONHOME=$runtime\nexport LD_LIBRARY_PATH=${launcher.parent}\nexec $launcher \"\$@\"\n")
                check(replacement.setExecutable(true))
                Os.rename(replacement.absolutePath, link.absolutePath)
            }

            environment["PATH"] = bin.absolutePath + ":" + environment.getValue("PATH")
        } catch (error: Exception) {
            Diagnostics.log("runtime", "Cannot initialize bundled Python (${error.javaClass.simpleName})")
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
