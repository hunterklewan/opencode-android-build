package ai.opencode.infinite

import ai.opencode.infinite.runtime.ServerManager
import android.content.Context
import android.os.Environment
import android.widget.*
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

internal fun openInlineMedia(context: Context, path: String, directory: String, page:String, video:(File)->Unit) {
    val activity = context as? ComponentActivity ?: return
    fun note(message: String) = Toast.makeText(context, message, Toast.LENGTH_LONG).show()
    activity.lifecycleScope.launch {
        val shared = Environment.getExternalStorageDirectory().canonicalFile
        val workspace = ServerManager.workspace(context).canonicalFile
        val home = File(context.filesDir,"home")
        val tmp = File(context.filesDir,"usr/tmp")
        val allowed = listOf(workspace,home,tmp,File(context.cacheDir,"tmp"))
        fun inside(file:File, root:File) = file.toPath().startsWith(root.toPath())
        fun permitted(f:File) = allowed.any { inside(f,it) } ||
            (inside(f,shared) && !inside(f,File(shared,"Android")))
        fun resolve(name:String):File = when {
            name.startsWith("~/") -> File(home,name.drop(2))
            name.startsWith("/sdcard/") -> File(shared,name.drop(8))
            name.startsWith("/storage/self/primary/") -> File(shared,name.removePrefix("/storage/self/primary/"))
            name.startsWith("/data/data/${context.packageName}/") ->
                File(context.applicationInfo.dataDir,name.removePrefix("/data/data/${context.packageName}/"))
            else -> File(name)
        }
        val name=path.trim().removePrefix("res://").removePrefix("./").replace(Regex("(?:#[Ll][0-9]+(?:-[Ll]?[0-9]+)?|:[0-9]+(?::[0-9]+)?)$"),"")
        if(name.isEmpty() || name.contains('\u0000')) return@launch note("พาธไม่ถูกต้อง")
        val file=withContext(Dispatchers.IO) {
            runCatching {
                val names=listOf(name,name.replace(Regex("[\\u200B\\uFEFF]"),"").replace(Regex("\\s*/\\s*"),"/").trim()).distinct()
                val roots=mutableListOf(directory)
                if(!resolve(name).isAbsolute) {
                    val id=Regex("/session/([a-zA-Z0-9_-]+)").find(page)?.groupValues?.get(1)
                    if(id!=null) runCatching {
                        val data=ai.opencode.infinite.runtime.AgentWatch.get(ServerManager.state.value,"session/$id").getJSONObject("data")
                        roots.add(0,data.optJSONObject("location")?.optString("directory").orEmpty().ifBlank { data.optString("directory") })
                    }
                }
                roots.add(workspace.path)
                val bases=roots.distinct().map { resolve(it) }.filter { it.isAbsolute && permitted(it.canonicalFile) }
                val options=bases.flatMap { root -> names.map { n -> resolve(n).takeIf { it.isAbsolute } ?: File(root,n) } }
                    .map { it.canonicalFile }.filter { permitted(it) }
                options.firstOrNull { it.isFile } ?: run {
                    // A workspace may contain a Godot project one level below its root.
                    if(resolve(name).isAbsolute || ".." in name.split('/')) return@run null
                    bases.asSequence().filter { it.canonicalFile!=shared && it.canonicalFile!=home.canonicalFile }
                        .flatMap { root -> root.listFiles().orEmpty().asSequence()
                            .filter { it.isDirectory && it.canonicalFile==it && permitted(it) && File(it,"project.godot").isFile }
                            .map { File(it,name).canonicalFile }
                            .filter { inside(it,root) && permitted(it) && it.isFile } }
                        .distinct().take(2).singleOrNull()
                }
            }.getOrNull()
        } ?: return@launch note("ไม่พบไฟล์เดียวที่ตรงกัน กรุณาใช้พาธเต็ม · $name")
        if(!file.isFile || !file.canRead()) return@launch note("เปิดสื่อไม่ได้ ตรวจพาธไฟล์ในโปรเจกต์")
        if(playbackMime(file.extension)==null) return@launch note("ไม่รองรับไฟล์เสียงหรือวิดีโอชนิดนี้")
        if(!activity.isFinishing && !activity.isDestroyed) video(file)
    }
}
