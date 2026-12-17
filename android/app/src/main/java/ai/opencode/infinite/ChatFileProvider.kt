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

internal fun openChatFile(context: Context, path: String, directory: String, video:((File)->Unit)?=null) {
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
                val requested=resolve(name)
                val root=resolve(directory).takeIf { it.isAbsolute }?.canonicalFile?.takeIf { permitted(it) } ?: workspace
                val target=if(requested.isAbsolute) requested else File(root,name)
                target.canonicalFile
            }.getOrNull()
        } ?: return@launch note("อ่านพาธไม่ได้ · $name")
        if(!permitted(file)) return@launch note("พาธนี้อยู่นอกพื้นที่ที่เปิดได้ · $file")
        if(!file.exists()) return@launch note("ไม่พบไฟล์หรือเข้าโฟลเดอร์ไม่ได้ · $file")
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
        if(preview==null && shareable) { external(); return@launch }
        val panel=AlertDialog.Builder(activity).setTitle(file.name).setPositiveButton("ปิด",null)
            .setNeutralButton("คัดลอกพาธ") { _,_ ->
                context.getSystemService(android.content.ClipboardManager::class.java)
                    ?.setPrimaryClip(android.content.ClipData.newPlainText("path",file.path))
            }
        if(shareable) panel.setNegativeButton("เปิดด้วย") { _,_ -> external() }
        when(preview) {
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
        panel.show()
    }
}
