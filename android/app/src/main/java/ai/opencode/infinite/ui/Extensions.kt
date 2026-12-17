package ai.opencode.infinite.ui

import ai.opencode.infinite.runtime.ServerService
import android.content.SharedPreferences
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.Alignment
import ai.opencode.infinite.runtime.Assist
import ai.opencode.infinite.runtime.AgentWatch
import ai.opencode.infinite.runtime.ServerManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import org.json.JSONArray
import org.json.JSONObject

private fun entries(s: String) = s.lines().map { it.trim() }.filter { it.isNotEmpty() }.distinct()

internal fun extensions(paths: String, plugins: String, servers: String): JSONObject {
    require(paths.length + plugins.length + servers.length < 16000)
    val result = JSONObject()
    val dirs = entries(paths)
    require(dirs.all { it.startsWith("/") })
    if (dirs.isNotEmpty()) result.put("skills", JSONObject().put("paths", JSONArray(dirs)))
    val packages = entries(plugins)
    require(packages.all { it.matches(Regex("""(@[a-z0-9._-]+/)?[a-z0-9][a-z0-9._-]*(@[a-zA-Z0-9._-]+)?""")) })
    if (packages.isNotEmpty()) result.put("plugin", JSONArray(packages))
    val mcp = JSONObject()
    for (line in entries(servers)) {
        val name = line.substringBefore('=').trim()
        val url = line.substringAfter('=', "").trim()
        val uri = java.net.URI(url)
        require(name.matches(Regex("[a-zA-Z0-9_-]+")) && name !in listOf("vision","rustudio") && !mcp.has(name))
        require(uri.scheme == "https" && uri.host != null && uri.userInfo == null)
        mcp.put(name, JSONObject().put("type","remote").put("url",url).put("enabled",true))
    }
    return result.put("mcp",mcp)
}

internal fun applyExtensions(p: SharedPreferences, config: JSONObject, mcp: JSONObject) {
    val extra = runCatching {
        extensions(p.getString("paths","").orEmpty(), p.getString("plugins","").orEmpty(), p.getString("servers","").orEmpty())
    }.getOrNull() ?: return
    for (key in listOf("skills","plugin")) if (extra.has(key)) config.put(key,extra.get(key))
    val disabled = p.getStringSet("disabledMcp",emptySet()).orEmpty()
    val servers = extra.getJSONObject("mcp")
    for (key in servers.keys()) mcp.put(key,servers.getJSONObject(key).put("enabled",key !in disabled))
}

internal var initialExtensionTab=0
private val categories=listOf("MCP","Plugins","Skills")
private val keys=listOf("servers","plugins","paths")

private fun fetchRegistered(tab:Int):List<String> {
    val route=listOf("mcp","plugin","skill")[tab]
    val root=AgentWatch.get(ServerManager.state.value,route)
    val data=root.optJSONArray("data") ?: if(tab==0) {
        val map=root.optJSONObject("data") ?: root
        return map.keys().asSequence().mapNotNull { name ->
            map.optJSONObject(name)?.optString("status")?.let { "$name · $it" }
        }.sorted().toList()
    } else error("format")
    return List(data.length()) { i ->
        val entry=data.getJSONObject(i)
        val name=entry.optString("name").ifBlank { entry.optString("id") }
            .ifBlank { entry.optJSONObject("source")?.optString("target").orEmpty() }
        val status=entry.optJSONObject("status")?.optString("status")
            ?: entry.optJSONObject("state")?.optString("status") ?: entry.optString("status")
        listOf(name,status).filter { it.isNotBlank() }.joinToString(" · ")
    }.filter { it.isNotEmpty() }.sorted()
}

@Composable
internal fun ExtensionSettings(visible:Boolean) {
    val ctx=LocalContext.current
    val p=Vision.prefs(ctx)
    var values by remember { mutableStateOf(keys.map { p.getString(it,"").orEmpty() }) }
    var disabled by remember { mutableStateOf(p.getStringSet("disabledMcp",emptySet()).orEmpty().toSet()) }
    var tab by remember { mutableStateOf(initialExtensionTab) }
    var manual by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    var fields by remember { mutableStateOf(listOf("","","")) }
    var notice by remember { mutableStateOf("") }
    var revision by remember { mutableStateOf(0) }
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if(uri!=null) {
            val doc=runCatching { android.provider.DocumentsContract.getTreeDocumentId(uri) }.getOrNull()
            if(doc!=null && doc.startsWith("primary:") && doc.length>8) {
                val path=java.io.File(android.os.Environment.getExternalStorageDirectory(),doc.substringAfter(':')).path
                fields=fields.toMutableList().apply { set(2,path) }
                notice=if(java.io.File(path).canRead()) "" else "ตรวจสิทธิ์อ่านใน ไฟล์และเครื่องมือ"
            } else notice="เลือกโฟลเดอร์ในพื้นที่จัดเก็บหลัก หรือใส่พาธเอง"
        }
    }
    if(!visible) return
    fun put(value:String) { values=values.toMutableList().apply { set(tab,value) } }
    fun input(value:String) { fields=fields.toMutableList().apply { set(tab,value) } }
    val items=entries(values[tab])
    val currentTab=tab
    val registered by produceState<List<String>?>(null,currentTab,revision) {
        value=null
        value=withContext(Dispatchers.IO) {
            runCatching { fetchRegistered(currentTab) }.getOrElse { listOf("อ่านสถานะไม่ได้ ลองรีเฟรชหลังเซิร์ฟเวอร์พร้อม") }
        }
    }
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
        categories.forEachIndexed { i,label ->
            Surface(onClick={ tab=i; manual=false; notice="" },shape=RoundedCornerShape(20.dp),
                color=if(tab==i) Pal.accent else Pal.layer2,modifier=Modifier.weight(1f)) {
                Box(Modifier.padding(vertical=10.dp),contentAlignment=Alignment.Center) {
                    Text(label,color=if(tab==i) Pal.bgDeep else Pal.text,fontSize=14.sp)
                }
            }
        }
    }
    Spacer(Modifier.height(14.dp))
    Text(listOf("เชื่อมต่อเซิร์ฟเวอร์ HTTPS","ปลั๊กอิน npm รันโค้ดด้วยสิทธิ์แอป เลือกเฉพาะแหล่งที่ไว้ใจ",
        "เลือกโฟลเดอร์ที่เก็บทักษะ SKILL.md")[tab],color=Pal.muted)
    if(!manual) {
        if(tab==0) OutlinedTextField(name,{ name=it },Modifier.fillMaxWidth(),singleLine=true,label={ Text("ชื่อ MCP เช่น studio2") })
        OutlinedTextField(fields[tab],{ input(it) },Modifier.fillMaxWidth(),singleLine=true,
            label={ Text(listOf("https://host/mcp","ชื่อแพ็กเกจ เช่น @scope/name","พาธโฟลเดอร์")[tab]) })
        if(tab==2) TextButton(onClick={
            runCatching { picker.launch(null) }.onFailure { notice="เปิดตัวเลือกไม่ได้ กรุณาใส่พาธ" }
        }) { Text("เลือกโฟลเดอร์…") }
        Row(verticalAlignment=Alignment.CenterVertically) {
            ActionButton("+ เพิ่ม "+categories[tab], enabled=fields[tab].isNotBlank()) {
                val raw=fields[tab].trim()
                val key=name.trim()
                val next=if(tab==0) "$key=$raw" else raw
                val updated=values.toMutableList().apply { set(tab,(items+next).joinToString("\n")) }
                notice=when {
                    next in items -> "รายการนี้มีอยู่แล้ว"
                    !Assist.accepts(tab+1,if(tab==0) key else raw) -> "ตรวจชื่อหรือพาธอีกครั้ง"
                    runCatching { extensions(updated[2],updated[1],updated[0]) }.isFailure -> "รูปแบบไม่ถูกต้องหรือชื่อซ้ำ"
                    else -> {
                        values=updated
                        input("")
                        if(tab==0) name=""
                        "เพิ่มในรายการแล้ว กดบันทึกเพื่อใช้งาน"
                    }
                }
            }
            TextButton(onClick={ manual=true; notice="" }) { Text("แก้หลายรายการ") }
        }
    } else {
        OutlinedTextField(values[tab],{ put(it) },Modifier.fillMaxWidth(),minLines=3,
            label={ Text(if(tab==0) "ชื่อ=https://host/mcp ทีละบรรทัด" else "หนึ่งรายการต่อบรรทัด") })
        TextButton(onClick={ manual=false }) { Text("กลับไปเพิ่มทีละรายการ") }
    }
    if(notice.isNotBlank()) Text(notice,color=Pal.accent)
    if(!manual) items.forEach { line ->
        val key=if(tab==0) line.substringBefore('=').trim() else line
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            Text(key,Modifier.weight(1f),color=Pal.text,fontSize=13.sp)
            if(tab==0) Switch(checked=key !in disabled,onCheckedChange={ on ->
                disabled=if(on) disabled-key else disabled+key
            })
            TextButton(onClick={ put((items-line).joinToString("\n")); notice="ลบจากร่างแล้ว" }) { Text("ลบ",color=Pal.danger) }
        }
    }
    val valid=runCatching { extensions(values[2],values[1],values[0]) }.isSuccess
    if(!valid) Text("ตรวจพาธ ชื่อแพ็กเกจ และ URL ห้ามใช้ชื่อ vision หรือ rustudio ซ้ำ",color=Pal.warning)
    var confirming by remember { mutableStateOf(false) }
    ActionButton("บันทึกและเริ่มเซิร์ฟเวอร์ใหม่",enabled=valid) { confirming=true }
    if(confirming) AlertDialog(onDismissRequest={ confirming=false },
        title={ Text("เริ่มเซิร์ฟเวอร์ใหม่หรือไม่") },
        text={ Text("งานที่กำลังรันอาจสะดุด การบันทึกจะใช้รายการที่เพิ่มแล้วทั้ง 3 แท็บ") },
        dismissButton={ TextButton(onClick={ confirming=false }) { Text("ยกเลิก") } },
        confirmButton={ TextButton(onClick={
            val editor=p.edit()
            keys.forEachIndexed { i,key -> editor.putString(key,values[i]) }
            editor.putStringSet("disabledMcp",disabled.intersect(entries(values[0]).map { it.substringBefore('=').trim() }.toSet())).apply()
            confirming=false
            notice="บันทึกแล้ว รีเฟรชเมื่อเซิร์ฟเวอร์พร้อม"
            ServerService.restart(ctx)
        }) { Text("บันทึก") } })
    HorizontalDivider(Modifier.padding(top=16.dp),color=Pal.border)
    Row(verticalAlignment=Alignment.CenterVertically) {
        Text("จากเซิร์ฟเวอร์",Modifier.weight(1f),color=Pal.text)
        TextButton(onClick={ revision++ }) { Text("รีเฟรช") }
    }
    var query by remember(tab) { mutableStateOf("") }
    val loaded=registered
    if(loaded==null) Text("กำลังอ่าน…",color=Pal.muted)
    else if(loaded.isEmpty()) Text("ยังไม่มีรายการ",color=Pal.muted)
    else {
        if(loaded.size>5) OutlinedTextField(query,{ query=it },Modifier.fillMaxWidth(),singleLine=true,label={Text("ค้นหา")})
        loaded.filter { it.contains(query,true) }.forEach {
            Text(it,color=when(it.substringAfterLast(" · ")) {
                "connected","active" -> Pal.success
                "failed","needs_auth" -> Pal.warning
                else -> Pal.muted
            },fontSize=13.sp,modifier=Modifier.padding(vertical=5.dp))
        }
    }
}
