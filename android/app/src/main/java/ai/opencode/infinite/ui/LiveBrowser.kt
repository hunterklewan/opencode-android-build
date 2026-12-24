package ai.opencode.infinite.ui

import ai.opencode.infinite.Diagnostics
import ai.opencode.infinite.runtime.ServerService
import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.io.File
import org.json.JSONArray
import org.json.JSONObject

/**
 * Yhoanes Chrome DevTools + Live Browser MCP port.
 *
 * The plugin is installed under $HOME/.gemini/config/plugins/chrome-devtools-plugin
 * because its shell wrappers derive HOME/PREFIX from that path. Chromium keeps its
 * cookies, login sessions and cache in the persistent profile directory
 * ($HOME/.gemini/antigravity-app/plugin_data/chrome-devtools-plugin/profile).
 */
internal object LiveBrowser {
    const val VERSION = "2.0.0-android-4"
    const val ASSET = "chrome-devtools-plugin"
    const val PROFILE_NOTE = "คุกกี้ แคช และโปรไฟล์เว็บถูกเก็บถาวรในเครื่อง"

    fun prefs(ctx: Context) = ctx.getSharedPreferences("live_browser", Context.MODE_PRIVATE)
    fun home(ctx: Context) = File(ctx.filesDir, "home")
    fun prefix(ctx: Context) = File(ctx.filesDir, "usr")
    fun pluginDir(ctx: Context) = File(home(ctx), ".gemini/config/plugins/chrome-devtools-plugin")
    fun profileDir(ctx: Context) = File(home(ctx), ".gemini/antigravity-app/plugin_data/chrome-devtools-plugin/profile")
    fun triggerFile(ctx: Context) = File(home(ctx), ".gemini/antigravity-app/plugin_data/chrome-devtools-plugin/show.trigger")
    fun script(ctx: Context) = File(pluginDir(ctx), "mcp/bin/start-live-browser.sh")
    fun node(ctx: Context) = File(prefix(ctx), "bin/node")
    fun npx(ctx: Context): File? =
        listOf(File(prefix(ctx), "bin/npx"), File(home(ctx), "runtime/bin/npx"))
            .firstOrNull { it.isFile }
    fun chromium(ctx: Context): File? =
        listOf("chromium", "chromium-browser", "google-chrome")
            .map { File(prefix(ctx), "bin/$it") }
            .firstOrNull { it.canExecute() }

    private fun chmodExecutable(file: File) {
        runCatching { android.system.Os.chmod(file.absolutePath, 0b111_101_101) }
        runCatching { file.setExecutable(true, false) }
    }

    private fun copyAssetTree(ctx: Context, assetPath: String, dest: File) {
        val children = ctx.assets.list(assetPath).orEmpty()
        if (children.isEmpty()) {
            dest.parentFile?.mkdirs()
            ctx.assets.open(assetPath).use { input ->
                dest.outputStream().use { output -> input.copyTo(output) }
            }
            if (assetPath.endsWith(".sh") || assetPath.endsWith(".mjs")) chmodExecutable(dest)
            return
        }
        dest.mkdirs()
        for (name in children) {
            val child = if (assetPath.isEmpty()) name else "$assetPath/$name"
            copyAssetTree(ctx, child, File(dest, name))
        }
    }

    fun install(ctx: Context) {
        runCatching {
            val p = prefs(ctx)
            val folder = pluginDir(ctx)
            val installed = File(folder, "plugin.json")
            if (p.getString("installed", "") == VERSION && installed.isFile && script(ctx).isFile) return
            val next = File(ctx.filesDir, "home/.gemini/config/plugins/chrome-devtools-plugin.next")
            next.deleteRecursively()
            copyAssetTree(ctx, ASSET, next)
            folder.deleteRecursively()
            folder.parentFile?.mkdirs()
            check(next.renameTo(folder)) { "Could not install browser plugin" }
            p.edit().putString("installed", VERSION).apply()
        }.onFailure { Diagnostics.log("browser", "Plugin install failed: ${it.javaClass.simpleName}") }
    }

    fun html(ctx: Context): String =
        ctx.assets.open("$ASSET/mcp/ui/live-browser.html").bufferedReader().use { it.readText() }

    fun configure(ctx: Context, env: MutableMap<String, String>) {
        runCatching {
            install(ctx)
            val p = prefs(ctx)
            val folder = pluginDir(ctx)
            val config = JSONObject(env["OPENCODE_CONFIG_CONTENT"] ?: "{}")
            val mcp = config.optJSONObject("mcp") ?: JSONObject()
            val liveOn = p.getBoolean("browser", true)
            val devtoolsWanted = p.getBoolean("devtools", false)
            val hasNpx = npx(ctx) != null
            val devtoolsOn = devtoolsWanted && hasNpx
            if (liveOn && script(ctx).isFile) {
                val args = JSONArray().put("/system/bin/sh").put(script(ctx).absolutePath)
                mcp.put("live-browser", JSONObject().put("type", "local").put("command", args)
                    .put("enabled", true).put("timeout", 60000))
            } else if (!liveOn) {
                mcp.remove("live-browser")
            }
            if (devtoolsOn && File(folder, "mcp/bin/start-mcp.sh").isFile) {
                val args = JSONArray().put("/system/bin/sh").put(File(folder, "mcp/bin/start-mcp.sh").absolutePath)
                mcp.put("chrome-devtools", JSONObject().put("type", "local").put("command", args)
                    .put("enabled", true).put("timeout", 120000))
            } else {
                mcp.remove("chrome-devtools")
            }
            config.put("mcp", mcp)
            env["OPENCODE_CONFIG_CONTENT"] = config.toString()
            Diagnostics.log("browser", "MCP configured: live=${mcp.has("live-browser")} devtools=${mcp.has("chrome-devtools")} npx=$hasNpx node=${node(ctx).canExecute()} chromium=${chromium(ctx) != null}")
        }.onFailure { Diagnostics.log("browser", "Setup failed: ${it.javaClass.simpleName}") }
    }

    fun environment(ctx: Context): Map<String, String> {
        val env = System.getenv().toMutableMap()
        val home = home(ctx)
        val prefix = prefix(ctx)
        val tmp = File(prefix, "tmp")
        tmp.mkdirs()
        env["HOME"] = home.absolutePath
        env["PREFIX"] = prefix.absolutePath
        env["TMPDIR"] = tmp.absolutePath
        env["TMP"] = tmp.absolutePath
        env["TEMP"] = tmp.absolutePath
        env["PATH"] = "${prefix.absolutePath}/bin:${home.absolutePath}/.local/bin:/system/bin:/system/xbin:/product/bin:/vendor/bin"
        env["LD_LIBRARY_PATH"] = "${prefix.absolutePath}/lib"
        env["SSL_CERT_FILE"] = "${prefix.absolutePath}/etc/tls/cert.pem"
        env["CURL_CA_BUNDLE"] = "${prefix.absolutePath}/etc/tls/cert.pem"
        env["NODE_EXTRA_CA_CERTS"] = "${prefix.absolutePath}/etc/tls/cert.pem"
        env["OPENSSL_CONF"] = "${prefix.absolutePath}/etc/tls/openssl.cnf"
        return env
    }

    fun clearProfile(ctx: Context): Boolean = runCatching {
        profileDir(ctx).deleteRecursively()
    }.getOrDefault(false)
}

@Composable
internal fun LiveBrowserSettings(visible: Boolean) {
    val ctx = LocalContext.current
    val prefs = LiveBrowser.prefs(ctx)
    var browser by remember { mutableStateOf(prefs.getBoolean("browser", true)) }
    var devtools by remember { mutableStateOf(prefs.getBoolean("devtools", false)) }
    var status by remember { mutableStateOf("") }
    var cleared by remember { mutableStateOf(false) }
    if (!visible) return
    LaunchedEffect(browser, devtools, cleared) {
        val node = LiveBrowser.node(ctx).canExecute()
        val chromium = LiveBrowser.chromium(ctx)
        val npx = LiveBrowser.npx(ctx) != null
        status = when {
            !node -> "ต้องติดตั้งก่อน: pkg update && pkg install nodejs chromium"
            chromium == null -> "มี Node.js แล้ว • ยังไม่มี Chromium: pkg update && pkg install chromium"
            !npx -> "Live Browser พร้อมใช้งาน • Chrome DevTools MCP ต้องติดตั้ง npx เพิ่ม"
            else -> "พร้อมใช้งาน • Node.js, npx และ ${chromium.name} ติดตั้งแล้ว"
        }
    }
    Spacer(Modifier.height(16.dp))
    Text("เบราว์เซอร์ Live · Chrome DevTools MCP", color = Pal.text)
    ToggleRow("Live Browser (Chromium headless + CDP)", browser) { browser = it }
    ToggleRow("Chrome DevTools MCP (ต้องมี npx)", devtools) { devtools = it }
    Text(status, color = Pal.muted)
    Text("AI อ่าน/คลิก/กรอกผ่าน DOM โดยไม่แคปหน้าจอ ส่วนคุณแตะและพิมพ์เองได้ในแผง Live Browser ที่เปิดขึ้นมาอัตโนมัติ คุกกี้และเซสชันเว็บถูกเก็บในโปรไฟล์ถาวรของ Chromium", color = Pal.muted)
    if (cleared) Text("ล้างคุกกี้และแคชของเบราว์เซอร์แล้ว", color = Pal.muted)
    ActionButton("ล้างคุกกี้และแคช") {
        cleared = LiveBrowser.clearProfile(ctx)
    }
    ActionButton("บันทึกและเริ่มเซิร์ฟเวอร์ใหม่") {
        prefs.edit().putBoolean("browser", browser).putBoolean("devtools", devtools).apply()
        ServerService.restart(ctx)
    }
    Spacer(Modifier.height(12.dp))
}
