package ai.opencode.infinite

import ai.opencode.infinite.runtime.ServerManager
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.Typeface
import android.os.Environment
import android.webkit.MimeTypeMap
import android.widget.*
import androidx.activity.ComponentActivity
import androidx.core.content.FileProvider
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class ChatFileProvider : FileProvider()

internal fun openChatFile(context: Context, path: String, directory: String, page:String="", video:((File)->Unit)?=null) {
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
        val name=path.trim().replace(Regex("(?:#[Ll][0-9]+(?:-[Ll]?[0-9]+)?|:[0-9]+(?::[0-9]+)?)$"),"")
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
                val options=roots.distinct().map { resolve(it) }.filter { it.isAbsolute && permitted(it.canonicalFile) }
                    .flatMap { root -> names.map { n -> resolve(n).takeIf { it.isAbsolute } ?: File(root,n) } }
                    .map { it.canonicalFile }.filter { permitted(it) }
                options.firstOrNull { it.exists() } ?: options.lastOrNull()
            }.getOrNull()
        } ?: return@launch note("อ่านพาธไม่ได้หรืออยู่นอกพื้นที่ที่เปิดได้ · $name")
        if(!file.exists()) {
            val leaf=file.name
            if(leaf.isBlank() || !inside(file,shared)) return@launch note("ไม่พบไฟล์ · $file")
            note("กำลังค้นหา $leaf")
            val matches=withContext(Dispatchers.IO) {
                val found=linkedSetOf<File>()
                fun add(f:File) {
                    if(found.size<40 && f.name.equals(leaf,true) && permitted(f.canonicalFile) && f.canRead()) found.add(f.canonicalFile)
                }
                runCatching {
                    context.contentResolver.query(android.provider.MediaStore.Files.getContentUri("external"),
                        arrayOf("_data"),"_display_name = ? COLLATE NOCASE",arrayOf(leaf),null)?.use { cursor ->
                        while(found.size<40 && cursor.moveToNext()) cursor.getString(0)?.let { add(File(it)) }
                    }
                }
                // Godot and other project trees often have .nomedia. Walk directories only.
                val until=android.os.SystemClock.elapsedRealtime()+12000
                val queue=java.util.ArrayDeque<File>()
                queue.add(shared)
                while(queue.isNotEmpty() && found.size<40 && android.os.SystemClock.elapsedRealtime()<until) {
                    val dir=queue.removeFirst()
                    runCatching {
                        val exact=File(dir,leaf)
                        if(exact.exists()) add(exact)
                        dir.listFiles()?.forEach { child ->
                            if(child.name !in setOf("Android",".git",".godot","node_modules") &&
                                child.isDirectory && child.canonicalFile==child) queue.add(child)
                        }
                    }
                }
                found.toList()
            }
            if(activity.isFinishing || activity.isDestroyed) return@launch
            if(matches.isEmpty()) return@launch note("หา $leaf ไม่พบในเวลาที่ค้นหา ตรวจสิทธิ์จัดการไฟล์ทั้งหมดหรือใช้พาธเต็ม")
            AlertDialog.Builder(context).setTitle("เลือกไฟล์ · $leaf")
                .setItems(matches.map { it.path }.toTypedArray()) { _, i ->
                    openChatFile(context,matches[i].path,directory,page,video)
                }.setNegativeButton("ยกเลิก",null).show()
            return@launch
        }
        if(!file.canRead()) return@launch note("ไม่มีสิทธิ์อ่าน · $file")
        val ext=file.extension.lowercase()
        if(video!=null) {
            if(!file.isFile || playbackMime(ext)==null) return@launch note("ไม่รองรับไฟล์เสียงหรือวิดีโอชนิดนี้")
            video(file)
            return@launch
        }
        val mime=MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
            ?: if(ext in listOf("gd","tscn","tres","godot","lua","luau","kt","md","py","rs")) "text/plain" else "application/octet-stream"
        fun external() {
            try {
                val uri=FileProvider.getUriForFile(context,"${context.packageName}.chat-files",file)
                val intent=Intent(Intent.ACTION_VIEW).setDataAndType(uri,mime)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                try { activity.startActivity(intent) }
                catch(_:android.content.ActivityNotFoundException) {
                    activity.startActivity(Intent.createChooser(intent.setDataAndType(uri,"*/*"),"เลือกแอปสำหรับ ${file.name}"))
                }
            } catch(_:Exception) { note("ไม่มีแอปที่เปิดไฟล์นี้ได้ · ${file.name}") }
        }
        val preview=withContext(Dispatchers.IO) {
            runCatching {
                when {
                    file.isDirectory -> file.list()?.sorted()?.take(200)?.joinToString("\n") ?: "อ่านรายการไม่ได้"
                    !file.isFile -> null
                    mime.startsWith("image/") && ext!="svg" -> {
                        val opt=BitmapFactory.Options().apply { inJustDecodeBounds=true }
                        BitmapFactory.decodeFile(file.path,opt)
                        if(opt.outWidth<=0 || opt.outHeight<=0) return@runCatching null
                        opt.inJustDecodeBounds=false
                        while(maxOf(opt.outWidth,opt.outHeight)/opt.inSampleSize.coerceAtLeast(1)>1920)
                            opt.inSampleSize=opt.inSampleSize.coerceAtLeast(1)*2
                        BitmapFactory.decodeFile(file.path,opt)
                    }
                    mime.startsWith("text/") || ext in listOf("json","js","ts","tsx","jsx","xml","yaml","yml","toml","sh","svg","log","cfg","ini","gdshader","java","css","html","sql","cpp","h","kt","kts","rs","md","py","lua","luau","gd","tscn","tres","godot") ->
                        file.bufferedReader().use { input ->
                            val buf=CharArray(65537)
                            var used=0
                            while(used<buf.size) {
                                val n=input.read(buf,used,buf.size-used)
                                if(n<=0) break
                                used+=n
                            }
                            String(buf,0,minOf(used,65536)) + if(used>65536) "\n… แสดงบางส่วน" else ""
                        }
                    else -> null
                }
            }.getOrNull()
        }
        if(activity.isFinishing || activity.isDestroyed) return@launch
        val shareable=file.isFile && (inside(file,shared) || inside(file,workspace))
        val player=if(file.isFile && (playbackMime(ext)!=null || mime.startsWith("video/") || mime.startsWith("audio/"))) VideoView(activity) else null
        val panel=AlertDialog.Builder(activity).setTitle(file.name).setPositiveButton("ปิด",null)
            .setNeutralButton("คัดลอกพาธ") { _,_ ->
                context.getSystemService(android.content.ClipboardManager::class.java)
                    ?.setPrimaryClip(android.content.ClipData.newPlainText("path",file.path))
            }
        if(shareable) panel.setNegativeButton("เปิดด้วย") { _,_ -> external() }
        if(player!=null) {
            panel.setView(FrameLayout(activity).apply {
                addView(player,FrameLayout.LayoutParams(-1,-1,android.view.Gravity.CENTER))
            })
            player.setMediaController(MediaController(activity).apply { setAnchorView(player) })
            player.setOnErrorListener { _,_,_ -> note("เล่นไม่ได้ ลองเลือกเปิดด้วย"); true }
        } else when(preview) {
            is android.graphics.Bitmap -> panel.setView(ImageView(activity).apply {
                adjustViewBounds=true
                setImageBitmap(preview)
            })
            is String -> panel.setView(ScrollView(activity).apply {
                addView(TextView(activity).apply {
                    typeface=Typeface.MONOSPACE
                    setTextIsSelectable(true)
                    setPadding(36,24,36,24)
                    text=preview
                })
            })
            else -> panel.setMessage("ไม่มีตัวแสดงตัวอย่างไฟล์นี้ในแอป\n$file")
        }
        val dialog=panel.show()
        dialog.window?.apply {
            setGravity(android.view.Gravity.END)
            val width=activity.window.decorView.width
            setLayout(if(activity.resources.configuration.screenWidthDp>=700) (width*0.52).toInt() else -1,-1)
        }
        if(player!=null) {
            dialog.setOnDismissListener { player.stopPlayback() }
            player.setVideoPath(file.path)
            player.start()
        }
    }
}
