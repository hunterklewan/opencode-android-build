package ai.opencode.infinite.ui

import ai.opencode.infinite.Diagnostics
import ai.opencode.infinite.runtime.ServerService
import android.content.Context
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import java.io.File
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject

internal object Vision {
    fun prefs(ctx: Context) = ctx.getSharedPreferences("vision", Context.MODE_PRIVATE)
    fun dir(ctx: Context) = File(ctx.filesDir, "vision")
    fun valid(url: String) = url.matches(Regex("https://web[.]rustudio[.]org/__mcp/[A-Za-z0-9_-]{6,128}"))
    fun configure(ctx: Context, env: MutableMap<String,String>) {
        runCatching {
            val p = prefs(ctx)
            val folder = dir(ctx)
            folder.mkdirs()
            val script = File(folder, "vision.py")
            val next = File(folder, "vision.next")
            ctx.assets.open("vision.py").use { input -> next.outputStream().use { input.copyTo(it) } }
            check(next.renameTo(script))
            val config = JSONObject(env["OPENCODE_CONFIG_CONTENT"] ?: "{}")
            val mcp = config.optJSONObject("mcp") ?: JSONObject()
            val python = env.getValue("PATH").split(':').map { File(it, "python3") }
                .firstOrNull { it.parentFile?.parentFile?.name?.startsWith("python-") == true && it.canExecute() }
            if (python != null && p.getBoolean("preview", true)) {
                val show = File(folder,"oc-show")
                show.writeText("#!/system/bin/sh\n[ \"\$#\" -eq 1 ] || exit 2\nexec $python -s -P $script --show \"\$1\"\n")
                check(show.setExecutable(true))
                env["PATH"] = "$folder:${env["PATH"]}"
                val args = JSONArray().put(python.path).put("-s").put("-P").put(script.path)
                if (p.getBoolean("screen", false)) args.put("--screen")
                if (p.getBoolean("control", false)) args.put("--control")
                mcp.put("vision", JSONObject().put("type","local").put("command",args).put("enabled",true).put("timeout",30000))
            }
            val url = p.getString("studio","").orEmpty()
            val token = p.getString("token","").orEmpty()
            val auth = File(folder,"studio.json")
            if (python != null && valid(url) && token.isNotEmpty()) {
                val tmp = File(folder,"studio.next")
                tmp.writeText(JSONObject().put("url",url).put("token",token).toString())
                check(tmp.renameTo(auth))
                val args = JSONArray().put(python.path).put("-s").put("-P").put(script.path).put("--studio")
                if (p.getBoolean("preview",true)) args.put("--preview")
                mcp.put("rustudio",JSONObject().put("type","local").put("command",args)
                    .put("enabled",true).put("timeout",100000))
            } else auth.delete()
            config.put("mcp", mcp)
            env["OPENCODE_CONFIG_CONTENT"] = config.toString()
            Diagnostics.log("vision","MCP configured: vision=${mcp.has("vision")} studio=${mcp.has("rustudio")}")
        }.onFailure { Diagnostics.log("vision", "Setup failed: ${it.javaClass.simpleName}") }
    }
}

@Composable
internal fun VisionSettings() {
    val ctx = LocalContext.current
    val prefs = Vision.prefs(ctx)
    var preview by remember { mutableStateOf(prefs.getBoolean("preview", true)) }
    var screen by remember { mutableStateOf(prefs.getBoolean("screen", false)) }
    var control by remember { mutableStateOf(prefs.getBoolean("control", false)) }
    var url by remember { mutableStateOf(prefs.getString("studio","").orEmpty()) }
    var token by remember { mutableStateOf(prefs.getString("token","").orEmpty()) }
    Text("ภาพระหว่างทำงาน · MCP", color = Pal.text)
    ToggleRow("แสดงภาพจากเครื่องมือ", preview) { preview = it }
    if (preview) {
        ToggleRow("จับจอผ่าน Shizuku", screen) { screen = it }
        ToggleRow("เปิดแอป แตะ ปัด และย้อนกลับ", control) { control = it }
    }
    Text("ภาพที่เรียกใช้จะส่งให้โมเดลและอาจอยู่ในประวัติแชต หลีกเลี่ยงหน้าที่มีข้อมูลส่วนตัว สวิตช์นี้ควบคุมเฉพาะ MCP ไม่ได้เพิกถอนสิทธิ์ rish", color = Pal.muted)
    OutlinedTextField(value=url, onValueChange={url=it.trim()}, singleLine=true,
        label={ Text("RuStudio MCP URL") }, visualTransformation=PasswordVisualTransformation(),
        modifier=Modifier.fillMaxWidth())
    OutlinedTextField(value=token, onValueChange={token=it.trim().removePrefix("Bearer ").trim()}, singleLine=true,
        label={ Text("RuStudio Bearer Token") }, visualTransformation=PasswordVisualTransformation(),
        modifier=Modifier.fillMaxWidth())
    Text("ใช้ค่า MCP จาก RuStudio เก็บในพื้นที่แอปเท่านั้น เครื่องมือ Shell ของแอปเข้าถึงได้",color=Pal.muted)
    if (url.isNotBlank() && !Vision.valid(url)) Text("ใช้ลิงก์ https://web.rustudio.org/__mcp/…", color=Pal.muted)
    Text("เว้นว่างเพื่อยกเลิกการเชื่อมต่อ บันทึกเมื่อไม่มีงานค้าง",color=Pal.muted)
    ActionButton("บันทึกและเริ่มเซิร์ฟเวอร์ใหม่", enabled=url.isBlank() || (Vision.valid(url) && token.isNotBlank() && token.none { it.isWhitespace() })) {
        if (url.isBlank()) token = ""
        prefs.edit().putString("token",token).putString("studio",url).putBoolean("preview",preview)
            .putBoolean("screen",preview && screen).putBoolean("control",preview && control).apply()
        File(Vision.dir(ctx),"preview").delete()
        ServerService.restart(ctx)
    }
    Spacer(Modifier.height(12.dp))
}

@Composable
internal fun ProgressImage() {
    val ctx = LocalContext.current
    val file = remember { File(Vision.dir(ctx),"preview") }
    var image by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
    var large by remember { mutableStateOf(false) }
    LaunchedEffect(file) {
        var previous = 0L
        while (kotlinx.coroutines.currentCoroutineContext().isActive) {
            val stamp = file.lastModified()
            if (previous != stamp) {
                previous = stamp
                image = withContext(Dispatchers.IO) {
                    if (stamp == 0L) null else {
                        runCatching {
                            val opts = BitmapFactory.Options().apply {
                                inJustDecodeBounds = true
                                inSampleSize = 1
                            }
                            BitmapFactory.decodeFile(file.path, opts)
                            val largest = maxOf(opts.outWidth, opts.outHeight)
                            if (largest <= 0) {
                                null
                            } else {
                                while (largest / opts.inSampleSize > 1440) opts.inSampleSize *= 2
                                opts.inJustDecodeBounds = false
                                BitmapFactory.decodeFile(file.path, opts)
                            }
                        }.getOrNull()
                    }
                }
            }
            delay(850)
        }
    }
    image?.let { bitmap ->
        Row(Modifier.fillMaxWidth(), verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {
            Image(bitmap.asImageBitmap(), "ภาพล่าสุด", Modifier.weight(1f).height(100.dp).clickable { large=true })
            TextButton(onClick={ large=true }) { Text("ขยาย") }
            TextButton(onClick={ file.delete(); large=false; image=null }) { Text("ปิด") }
        }
        if (large) androidx.compose.ui.window.Dialog(onDismissRequest={large=false}) {
            Image(bitmap.asImageBitmap(),"ภาพล่าสุด",Modifier.fillMaxWidth().clickable { large=false })
        }
    }
}
