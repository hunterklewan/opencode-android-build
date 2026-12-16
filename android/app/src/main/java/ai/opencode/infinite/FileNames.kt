package ai.opencode.infinite

import java.io.File

/**
 * Download naming rules. A name arrives from the web page, so it can contain separators, control
 * characters or only dots; writing it straight into Downloads would escape the target folder or
 * produce a file Android cannot index.
 */
object FileNames {

    private val UNSAFE = Regex("""[\\/:*?"<>|\u0000-\u001f\u007f]""")

    fun sanitize(name: String): String {
        val cleaned = UNSAFE.replace(name, "_").trim().trim('.')
        return cleaned.ifEmpty { "download" }
    }

    /** `name` in [dir], or `name (1)`, `name (2)`… when it is already taken. */
    fun unique(dir: File, name: String): File {
        val safe = sanitize(name)
        var target = File(dir, safe)
        if (!target.exists()) return target
        val stem = safe.substringBeforeLast('.', safe)
        val extension = safe.substringAfterLast('.', "")
        val suffix = if (extension.isEmpty()) "" else ".$extension"
        var index = 1
        while (target.exists()) {
            target = File(dir, "$stem (${index++})$suffix")
        }
        return target
    }
}
