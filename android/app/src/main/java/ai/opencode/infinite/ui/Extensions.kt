package ai.opencode.infinite.ui

import ai.opencode.infinite.runtime.ServerService
import android.content.SharedPreferences
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import org.json.JSONArray
import org.json.JSONObject

private fun entries(s: String) = s.lines().map { it.trim() }.filter { it.isNotEmpty() }.distinct()

private fun extensions(paths: String, plugins: String, servers: String): JSONObject {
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
    val servers = extra.getJSONObject("mcp")
    for (key in servers.keys()) mcp.put(key,servers.get(key))
}

@Composable
internal fun ExtensionSettings() {
    val ctx = LocalContext.current
    val p = Vision.prefs(ctx)
    var expanded by remember { mutableStateOf(false) }
    var paths by remember { mutableStateOf(p.getString("paths","").orEmpty()) }
    var plugins by remember { mutableStateOf(p.getString("plugins","").orEmpty()) }
    var servers by remember { mutableStateOf(p.getString("servers","").orEmpty()) }
    TextButton(onClick = { expanded = !expanded }) { Text(if (expanded) "ย่อ Extensions" else "Extensions · Skills / Plugins / MCP") }
    if (!expanded) return
    Text("ใส่ทีละบรรทัด ลบบรรทัดเพื่อเอาออก ปลั๊กอินรันโค้ดด้วยสิทธิ์แอป ใช้เฉพาะแหล่งที่เชื่อถือได้", color=Pal.muted)
    OutlinedTextField(paths,{ paths=it },Modifier.fillMaxWidth(),label={ Text("Skills · พาธเต็มของโฟลเดอร์") })
    OutlinedTextField(plugins,{ plugins=it },Modifier.fillMaxWidth(),label={ Text("Plugins · npm เช่น @scope/name@1.0.0") })
    OutlinedTextField(servers,{ servers=it },Modifier.fillMaxWidth(),label={ Text("MCP · name=https://host/mcp") })
    val valid = runCatching { extensions(paths,plugins,servers) }.isSuccess
    if (!valid) Text("ตรวจพาธ ชื่อแพ็กเกจ และ URL ห้ามใช้ชื่อ vision หรือ rustudio ซ้ำ",color=Pal.muted)
    ActionButton("บันทึก Extensions และเริ่มเซิร์ฟเวอร์ใหม่", enabled=valid) {
        p.edit().putString("paths",paths).putString("plugins",plugins).putString("servers",servers).apply()
        ServerService.restart(ctx)
    }
}
