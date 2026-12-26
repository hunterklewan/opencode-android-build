package ai.opencode.infinite.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import ai.opencode.infinite.runtime.AgentWatch
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.content.ClipData
import android.widget.Toast
import ai.opencode.infinite.BuildConfig
import ai.opencode.infinite.Diagnostics
import ai.opencode.infinite.engine.InfiniteController
import ai.opencode.infinite.engine.InfiniteUi
import ai.opencode.infinite.engine.Sheet
import ai.opencode.infinite.runtime.ServerManager
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import org.json.JSONArray
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ai.opencode.infinite.runtime.DeviceAccess
import org.json.JSONObject

/** Rune's palette, mapped onto Android's dark surfaces. */
object Pal {
    val bgBase = Color(0xFF0A0A0A)
    val bgDeep = Color(0xFF0D0D0D)
    val layer1 = Color(0xFF161616)
    val layer2 = Color(0xFF1F1F1F)
    val layer3 = Color(0xFF2C2C2C)
    val border = Color(0xFF2E2E2E)
    val borderMuted = Color(0xFF232323)
    val text = Color(0xFFEDEDED)
    val muted = Color(0xFFA3A3A3)
    val faint = Color(0xFF7C7C7C)
    val success = Color(0xFF57D68A)
    val warning = Color(0xFFE8B44C)
    val danger = Color(0xFFE36A6A)
    val accent = Color(0xFF8AA9FF)
}

data class ModeEntry(val id: String, val label: String)

val InfiniteModes = listOf(
    ModeEntry("AUTO", "Auto"),
    ModeEntry("WARP", "WARP"),
    ModeEntry("WARP_PLUS", "WARP Plus"),
    ModeEntry("TOR", "Tor"),
    ModeEntry("PROXY", "Proxy"),
    ModeEntry("SOCKS", "SOCKS5"),
    ModeEntry("MULLVAD", "Mullvad"),
    ModeEntry("WINDSCRIBE", "Windscribe"),
    ModeEntry("PSIPHON", "Psiphon"),
    ModeEntry("LANTERN", "Lantern"),
    ModeEntry("URNETWORK", "URnetwork"),
    ModeEntry("NONE", "None"),
)

private val WinterBar = androidx.compose.runtime.staticCompositionLocalOf { false }

@Composable
private fun winterSelected(): Pair<Boolean,Boolean> {
    val context = LocalContext.current
    val store = remember(context) { context.getSharedPreferences("designer",0) }
    fun read() = runCatching {
        val theme=org.json.JSONObject(store.getString("theme","{}") ?: "{}")
        val winter=theme.optString("preset")=="winter"
        (winter && theme.optBoolean("bar",true)) to (winter && theme.optBoolean("gifts",true))
    }.getOrDefault(false to false)
    var selected by remember(store) { mutableStateOf(read()) }
    androidx.compose.runtime.DisposableEffect(store) {
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == "theme") selected = read()
        }
        store.registerOnSharedPreferenceChangeListener(listener)
        selected = read()
        onDispose { store.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    return selected
}

@Composable
private fun Modifier.winterSurface(active: Boolean = false): Modifier {
    if (!WinterBar.current) return this
    val stops = if (active) listOf(Color(0xFFDF251F),Color(0xFF71000B))
        else listOf(Color(0xFF202C39),Color(0xFF060F1A))
    return background(androidx.compose.ui.graphics.Brush.verticalGradient(stops))
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun InfiniteBar(ui: InfiniteUi, controller: InfiniteController, onReloadUi: () -> Unit, onResetLimit: () -> Unit, onHide: () -> Unit) {
    val (winter,gifts) = winterSelected()
    val config = androidx.compose.ui.platform.LocalConfiguration.current
    androidx.compose.runtime.CompositionLocalProvider(WinterBar provides winter) {
    Column(Modifier.fillMaxWidth().background(if(winter) Color(0xFF010812) else Pal.bgDeep)) {
        HorizontalDivider(thickness = 0.5.dp, color = Pal.borderMuted)
        Row(
            Modifier.fillMaxWidth().padding(start = 12.dp, end = 8.dp, top = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.weight(1f)) { ModeGroup(ui, controller) }
            Spacer(Modifier.width(8.dp))
            StatusPill(ui) { controller.openSheet(Sheet.Status) }
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BarButton("New session", Modifier.weight(1f), enabled = !ui.busy) { controller.newSession() }
            BarButton("Change IP", Modifier.weight(1f), enabled = !ui.busy) { controller.changeIp() }
            AutoRotateButton(ui, Modifier.weight(1.2f)) { controller.toggleAutoRotate() }
            Spacer(Modifier.width(2.dp))
            MoreMenu(ui, controller, onReloadUi, onResetLimit, onHide)
        }
        StatusLine(ui)
        val wide = config.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
        if (gifts && (!wide || (config.screenHeightDp >= 700 && config.screenWidthDp >= 800)) &&
            config.screenHeightDp > 540 && !WindowInsets.isImeVisible) {
            val bank = androidx.compose.ui.res.painterResource(ai.opencode.infinite.R.drawable.winter_gifts)
            if (wide) {
                androidx.compose.foundation.layout.Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    for (edge in listOf(Alignment.BottomStart, Alignment.BottomEnd)) {
                        androidx.compose.foundation.Image(
                            painter = bank, contentDescription = null,
                            contentScale = androidx.compose.ui.layout.ContentScale.FillWidth,
                            alignment = edge,
                            modifier = Modifier.width(390.dp).height(52.dp)
                        )
                    }
                }
            } else {
                androidx.compose.foundation.Image(
                    painter = bank, contentDescription = null,
                    contentScale = androidx.compose.ui.layout.ContentScale.FillWidth,
                    alignment = Alignment.BottomCenter,
                    modifier = Modifier.fillMaxWidth().height((config.screenWidthDp * 0.13f).coerceIn(36f,110f).dp)
                )
            }
        }
    }
    }
}

/** Status, Auto JB, Settings and the rest live here so the bar stays two rows. */
@Composable
private fun MoreMenu(ui: InfiniteUi, controller: InfiniteController, onReloadUi: () -> Unit, onResetLimit: () -> Unit, onHide: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        Surface(
            color = Pal.layer2,
            shape = RoundedCornerShape(if (WinterBar.current) 16.dp else 6.dp),
            onClick = { open = true },
            modifier = Modifier.height(32.dp),
        ) {
            Box(Modifier.winterSurface().padding(horizontal = 10.dp), contentAlignment = Alignment.Center) {
                val watch by AgentWatch.state.collectAsState()
                Text(if (watch.rows.any { it.alert }) "Options ⚠" else "Options", color = Pal.text, fontSize = 12.sp)
            }
        }
        DropdownMenu(
            expanded = open,
            onDismissRequest = { open = false },
        ) {
            DropdownMenuItem(
                text = {
                    Column {
                        Text("พูดคุยกับ AI · Voice Chat", color = Pal.accent, fontSize = 13.sp)
                        Text("Android TTS/ไมค์ ฟรี หรือเลือก Gemini 4 Live ที่ใช้คีย์ของคุณ", color = Pal.muted, fontSize = 10.sp)
                    }
                },
                onClick = {
                    open = false
                    TalkState.open = true
                },
            )
            DropdownMenuItem(
                text = {
                    Column {
                        Text("ซ่อนแถบรีลิมิต", color = Pal.text, fontSize = 13.sp)
                        Text("แตะปุ่ม « ที่ขอบซ้ายเพื่อแสดงอีกครั้ง", color = Pal.muted, fontSize = 11.sp)
                    }
                },
                onClick = { open = false; onHide() },
            )
            DropdownMenuItem(
                text = {
                    Column {
                        Text("Reset limit · รีเซ็ตลิมิต", color = Pal.text, fontSize = 13.sp)
                        Text("ล้างสถานะฟรีลิมิตในเครื่องแล้วโหลดหน้าใหม่ (ต้องเปลี่ยน IP จริงถ้าเซิร์ฟเวอร์ยังบล็อก)", color = Pal.muted, fontSize = 10.sp)
                    }
                },
                onClick = {
                    open = false
                    onResetLimit()
                },
            )
            DropdownMenuItem(
                text = { Text(if (ui.showAllModes) "Hide advanced modes" else "All modes", color = Pal.text, fontSize = 13.sp) },
                onClick = {
                    open = false
                    controller.toggleShowAllModes()
                },
            )
            DropdownMenuItem(
                text = { Text("Auto JB prompt", color = Pal.text, fontSize = 13.sp) },
                onClick = {
                    open = false
                    controller.openSheet(Sheet.Agents)
                },
            )
            DropdownMenuItem(
                text = { Text("Providers", color = Pal.text, fontSize = 13.sp) },
                onClick = {
                    open = false
                    controller.openSheet(Sheet.Providers)
                },
            )
            DropdownMenuItem(
                text = { Text("Agent Watchdog", color = Pal.accent, fontSize = 13.sp) },
                onClick = {
                    open = false
                    settingsPage = SettingsPage.Watch
                    AgentWatch.expanded.value = true
                    if (AgentWatch.mode.value != "Off") AgentWatch.refresh()
                    controller.openSheet(Sheet.Settings)
                },
            )
            DropdownMenuItem(
                text = { Text("Settings · ตั้งค่า", color = Pal.text, fontSize = 13.sp) },
                onClick = {
                    initialExtensionTab = 0
                    settingsPage = SettingsPage.Home
                    open = false
                    controller.openSheet(Sheet.Settings)
                },
            )
            DropdownMenuItem(
                text = { Text("Reload UI", color = Pal.text, fontSize = 13.sp) },
                onClick = {
                    open = false
                    onReloadUi()
                },
            )
        }
    }
}

@Composable
private fun StatusPill(ui: InfiniteUi, onClick: () -> Unit) {
    val word = when {
        ui.busy -> "Working"
        ui.statusOk == true -> if (ui.mode == "NONE") "Direct" else "Connected"
        ui.statusOk == false -> "Offline"
        else -> "Checking"
    }
    Surface(
        color = Pal.layer1,
        shape = RoundedCornerShape(8.dp),
        onClick = onClick,
        modifier = Modifier.height(30.dp),
    ) {
        Row(Modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(7.dp).background(statusColor(ui), CircleShape))
            Spacer(Modifier.width(6.dp))
            Text(word, color = Pal.muted, fontSize = 11.sp, fontWeight = FontWeight.Medium)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ModeGroup(ui: InfiniteUi, controller: InfiniteController) {
    Surface(
        color = Pal.layer1,
        shape = RoundedCornerShape(8.dp),
        modifier = if (ui.showAllModes) Modifier.fillMaxWidth() else Modifier,
    ) {
        FlowRow(
            modifier = Modifier.padding(2.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            for (mode in InfiniteModes) {
                if (!ui.showAllModes && mode.id != "AUTO" && mode.id != "NONE") continue
                val active = ui.selected == mode.id ||
                    (mode.id != "AUTO" && ui.selected != "AUTO" && ui.mode == mode.id)
                val locked = ui.busy && mode.id != "NONE"
                ModeChip(mode.label, active, locked) { controller.selectMode(mode.id) }
            }
        }
    }
}

@Composable
private fun ModeChip(label: String, active: Boolean, disabled: Boolean, onClick: () -> Unit) {
    Surface(
        color = if (active) Pal.layer3 else Pal.layer2,
        shape = RoundedCornerShape(if (WinterBar.current) 16.dp else 6.dp),
        onClick = onClick,
        enabled = !disabled,
        modifier = Modifier.height(28.dp),
    ) {
        Box(Modifier.winterSurface(active).padding(horizontal = 10.dp), contentAlignment = Alignment.Center) {
            Text(
                label,
                color = if (disabled) Pal.faint else if (active) Pal.text else Pal.muted,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
            )
        }
    }
}

@Composable
private fun BarButton(label: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    Surface(
        color = Pal.layer2,
        shape = RoundedCornerShape(if (WinterBar.current) 16.dp else 6.dp),
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.height(32.dp),
    ) {
        Box(Modifier.winterSurface().padding(horizontal = 8.dp), contentAlignment = Alignment.Center) {
            Text(
                label,
                color = if (enabled) Pal.text else Pal.faint,
                fontSize = 12.sp,
            )
        }
    }
}

@Composable
private fun AutoRotateButton(ui: InfiniteUi, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Surface(
        color = Pal.layer2,
        shape = RoundedCornerShape(if (WinterBar.current) 16.dp else 6.dp),
        onClick = onClick,
        modifier = modifier.height(32.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().winterSurface(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val dot = when {
                !ui.autoRotate -> Pal.faint
                !rotatingRoute(ui) -> Pal.warning
                else -> Pal.success
            }
            Box(Modifier.size(7.dp).background(dot, CircleShape))
            Spacer(Modifier.width(6.dp))
            Text("Auto-rotate", color = Pal.text, fontSize = 12.sp)
        }
    }
}

/** True when the current route can actually change the exit IP for Auto rotation. */
private fun rotatingRoute(ui: InfiniteUi): Boolean =
    ui.mode != "NONE" && !(ui.selected == "AUTO" && ui.mode == "TOR")

/** Auto-rotate is on but nothing can rotate: never show this as a green success. */
private fun autoNeedsRoute(ui: InfiniteUi): Boolean = ui.autoRotate && !rotatingRoute(ui)

private fun statusColor(ui: InfiniteUi): Color = when {
    ui.busy -> Pal.warning
    ui.statusOk == false -> Pal.danger
    ui.statusOk == true && autoNeedsRoute(ui) -> Pal.warning
    ui.statusOk == true -> Pal.success
    else -> Pal.warning
}

@Composable
private fun StatusLine(ui: InfiniteUi) {
    val modeText = if (ui.selected == "AUTO") {
        "Auto → ${InfiniteController.modeLabel(ui.mode)}"
    } else {
        InfiniteController.modeLabel(ui.mode)
    }
    val detail = buildList {
        add(modeText)
        if (ui.currentIp.isNotEmpty()) add(ui.currentIp)
        if (ui.statusMessage.isNotEmpty() && (ui.verboseStatus || ui.busy)) add(ui.statusMessage)
        if (autoNeedsRoute(ui)) add("ยังไม่มีเส้นทางหมุน IP — แตะ Auto-rotate เพื่อเชื่อมต่อ")
    }.joinToString(" · ")
    Text(
        detail,
        color = Pal.faint,
        fontSize = 11.sp,
        maxLines = 2,
        modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp).padding(bottom = 7.dp),
    )
}

@Composable
fun InfiniteSheet(ui: InfiniteUi, controller: InfiniteController, onRequestStorage: () -> Unit) {
    if (ui.sheet == Sheet.None) return
    androidx.compose.ui.window.Dialog(
        onDismissRequest = { controller.closeSheet() },
        properties = androidx.compose.ui.window.DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = true,
        ),
    ) {
        Surface(
            color = Pal.bgDeep,
            shape = RoundedCornerShape(14.dp),
            border = androidx.compose.foundation.BorderStroke(1.dp, Pal.border),
            modifier = Modifier.fillMaxWidth().padding(10.dp).heightIn(max = 660.dp),
        ) {
            Column(Modifier.fillMaxWidth()) {
                val meta = when (ui.sheet) {
                    Sheet.Status -> "Connection" to
                        "What works on this device. Fix connection tries the routes in order and leaves the best one in place."
                    Sheet.Settings -> settingsPage.label to settingsPage.detail
                    Sheet.Agents -> "Auto JB" to
                        "Paste the jailbreak prompt here, turn Auto JB on, and every request carries it as AGENTS.md. Presets stay on this device."
                    Sheet.Providers -> "Providers" to
                        "DeepAI signs in with an API key. OmniRoute accepts a local or remote OpenAI-compatible URL and its key."
                    Sheet.None -> "" to ""
                }
                val nested=ui.sheet==Sheet.Settings && settingsPage!=SettingsPage.Home
                androidx.activity.compose.BackHandler(enabled=nested) { settingsPage=SettingsPage.Home }
                SheetHeader(meta.first, meta.second, nested) { controller.closeSheet() }
                val scroll=rememberScrollState()
                LaunchedEffect(ui.sheet,settingsPage) { scroll.scrollTo(0) }
                Column(
                    Modifier.fillMaxWidth().verticalScroll(scroll).padding(horizontal = 16.dp).padding(bottom = 16.dp),
                ) {
                    when (ui.sheet) {
                        Sheet.Status -> StatusSheet(ui, controller)
                        Sheet.Settings -> SettingsSheet(ui, controller, onRequestStorage)
                        Sheet.Agents -> AgentsSheet(ui, controller)
                        Sheet.Providers -> ProvidersSheet(ui, controller)
                        Sheet.None -> Unit
                    }
                }
            }
        }
    }
}

@Composable
private fun SheetHeader(title: String, subtitle: String, nested:Boolean=false, onClose: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 16.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if(nested) TextButton(onClick={ settingsPage=SettingsPage.Home }) { Text("‹ กลับ",color=Pal.accent) }
        Column(Modifier.weight(1f)) {
            Text(title, color = Pal.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(3.dp))
            Text(subtitle, color = Pal.faint, fontSize = 12.sp, lineHeight = 16.sp)
        }
        TextButton(onClick = onClose) { Text("ปิด", color = Pal.muted) }
    }
    HorizontalDivider(thickness = 0.5.dp, color = Pal.borderMuted)
    Spacer(Modifier.height(12.dp))
}

@Composable
private fun StatusSheet(ui: InfiniteUi, controller: InfiniteController) {
    val dot = when {
        ui.busy -> Pal.warning
        ui.statusOk == true -> Pal.success
        ui.statusOk == false -> Pal.danger
        else -> Pal.warning
    }
    val title = when {
        ui.busy -> "Working…"
        ui.statusOk == true -> if (ui.mode == "NONE") "Direct" else "Connected"
        ui.statusOk == false -> "Not connected"
        else -> "Checking…"
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).background(dot, CircleShape))
        Spacer(Modifier.width(6.dp))
        Text(
            title,
            color = Pal.text,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
        )
    }
    if (ui.currentIp.isNotEmpty()) {
        Spacer(Modifier.height(4.dp))
        Text("IP ${ui.currentIp}", color = Pal.muted, fontSize = 12.sp)
    }
    if (ui.statusMessage.isNotEmpty()) {
        Spacer(Modifier.height(4.dp))
        Text(ui.statusMessage, color = Pal.faint, fontSize = 12.sp)
    }
    Spacer(Modifier.height(12.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ActionButton("Fix connection", enabled = !ui.busy) { controller.fixConnection() }
        ActionButton("Re-check") { controller.refreshStatus() }
    }
    Spacer(Modifier.height(8.dp))
    Text("เลือกเส้นทางเอง • ปิด Auto เมื่อเชื่อมต่อสำเร็จ", color = Pal.muted, fontSize = 12.sp)
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        for (mode in InfiniteModes.filter { it.id in listOf("WARP", "WARP_PLUS", "TOR") }) {
            ModeChip(mode.label, ui.mode == mode.id && ui.statusOk == true, ui.busy) {
                controller.selectMode(mode.id)
            }
        }
    }
    Spacer(Modifier.height(8.dp))
    val context = LocalContext.current
    ActionButton("Copy diagnostics") {
        val clipboard = context.getSystemService(android.content.ClipboardManager::class.java)
        if (clipboard == null) {
            Toast.makeText(context, "No clipboard on this device", Toast.LENGTH_SHORT).show()
        } else {
            clipboard.setPrimaryClip(ClipData.newPlainText("OpenCode diagnostics", Diagnostics.snapshot()))
            Toast.makeText(context, "Diagnostics copied", Toast.LENGTH_SHORT).show()
        }
    }
    Spacer(Modifier.height(16.dp))
    Text("Routes", color = Pal.text, fontSize = 13.sp, fontWeight = FontWeight.Medium)
    Spacer(Modifier.height(6.dp))
    for (row in ui.routes) {
        // The Connection dialog shows the basic routes until Settings -> Advanced turns on
        // "Show every mode", exactly like the desktop/Rune sheet.
        if (row.advanced && !ui.showAllModes) continue
        Row(
            Modifier.fillMaxWidth().padding(vertical = 6.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Column(Modifier.weight(1f)) {
                Text(row.label, color = Pal.text, fontSize = 13.sp)
                if (row.detail.isNotEmpty()) {
                    Text(row.detail, color = Pal.faint, fontSize = 11.sp, lineHeight = 15.sp)
                }
            }
            Text(
                if (row.ready) "Ready" else "Missing",
                color = if (row.ready) Pal.success else Pal.danger,
                fontSize = 11.sp,
            )
        }
    }
    if (!ui.showAllModes) {
        Spacer(Modifier.height(6.dp))
        Text(
            "More options (your own proxies, SOCKS5, Psiphon, Lantern, URnetwork, Mullvad, Windscribe) show with Settings, Advanced mode.",
            color = Pal.faint,
            fontSize = 11.sp,
            lineHeight = 15.sp,
        )
    }
    Spacer(Modifier.height(12.dp))
    TokenSummary(ui)
}

@Composable
private fun TokenSummary(ui: InfiniteUi) {
    val stats = ui.tokenStats ?: return
    val all = stats.optJSONObject("allTime")?.optLong("total") ?: 0
    val ip = stats.optJSONObject("ipTokens")?.optLong("total") ?: 0
    Spacer(Modifier.height(4.dp))
    HorizontalDivider(thickness = 0.5.dp, color = Pal.borderMuted)
    Spacer(Modifier.height(8.dp))
    Text(
        "Total ${compact(all)} · IP ${compact(ip)}",
        color = Pal.faint,
        fontSize = 12.sp,
    )
}

private fun compact(value: Long): String = when {
    value >= 1_000_000_000 -> String.format(java.util.Locale.US, "%.1fB", value / 1_000_000_000.0)
    value >= 1_000_000 -> String.format(java.util.Locale.US, "%.1fM", value / 1_000_000.0)
    value >= 1_000 -> String.format(java.util.Locale.US, "%.1fK", value / 1_000.0)
    else -> value.toString()
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SettingsSheet(ui: InfiniteUi, controller: InfiniteController, onRequestStorage: () -> Unit) {
    val opts = ui.options
    val context = LocalContext.current
    var country by remember(ui.settingsSaveRevision, ui.booted, opts.has("attempts")) { mutableStateOf(opts.optString("country")) }
    var attempts by remember(ui.settingsSaveRevision, ui.booted, opts.has("attempts")) { mutableStateOf(opts.optInt("attempts", 20).toString()) }
    var rotateUrl by remember(ui.settingsSaveRevision, ui.booted, opts.has("attempts")) { mutableStateOf(opts.optString("rotateUrl")) }
    var socks by remember(ui.settingsSaveRevision, ui.booted, opts.has("attempts")) { mutableStateOf(opts.optString("socks")) }
    var vpnLocations by remember(ui.settingsSaveRevision, ui.booted, opts.has("attempts")) { mutableStateOf(opts.optString("vpnLocations")) }
    var fast by remember(ui.settingsSaveRevision, ui.booted, opts.has("attempts")) { mutableStateOf(opts.optBoolean("fast")) }
    var autoResumeGoal by remember(ui.settingsSaveRevision, ui.booted, opts.has("attempts")) { mutableStateOf(opts.optBoolean("autoResumeGoal")) }
    var allowDirect by remember(ui.settingsSaveRevision, ui.booted, opts.has("attempts")) { mutableStateOf(opts.optBoolean("allowDirect", false)) }
    var warpEngine by remember(ui.settingsSaveRevision, ui.booted, opts.has("attempts")) { mutableStateOf(opts.optString("warpEngine", "auto")) }

    val page=settingsPage
    if(page==SettingsPage.Home) SettingsHome()
    if(page==SettingsPage.Watch) WatchPanel()
    if(page==SettingsPage.Media) VoiceSetting()
    ExtensionSettings(page==SettingsPage.Extensions)
    VisionSettings(page==SettingsPage.Media)
    LiveBrowserSettings(page==SettingsPage.Media)
    if(page==SettingsPage.Tools) DevicePanel(onRequestStorage)
    if(page==SettingsPage.Network && (!ui.booted || !opts.has("attempts"))) {
        Text("ยังอ่านการตั้งค่าเครือข่ายไม่ได้ รอให้ระบบพร้อมก่อนบันทึก", color=Pal.muted)
    } else if(page==SettingsPage.Network) {
        Text("Rotation", color = Pal.text, fontSize = 13.sp, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(8.dp))
        Text("กด Save เพื่อใช้การตั้งค่า Rotation, WARP และ Advanced", color = Pal.muted, fontSize = 11.sp)
        ToggleRow("Fast rotation", fast) { fast = it }
        val rotationMode = when {
            opts.optBoolean("retryRounds") -> "retry"
            opts.optBoolean("rotateForever") || ui.rotateForever -> "forever"
            else -> "normal"
        }
        val modeSaving = ui.saving != null
        Text("รูปแบบการลองใหม่", color=Pal.text, fontSize=13.sp)
        FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp), verticalArrangement=Arrangement.spacedBy(6.dp)) {
            ModeChip("ปกติ", rotationMode == "normal", modeSaving) { controller.setRotationMode(false, false) }
            ModeChip("ลองใหม่เป็นรอบ", rotationMode == "retry", modeSaving) { controller.setRotationMode(false, true) }
            ModeChip("Rotate forever", rotationMode == "forever", modeSaving) { controller.setRotationMode(true, false) }
        }
        if(rotationMode == "retry") {
            Text("เมื่อเครือข่ายขัดข้อง ลองตาม Attempts แล้วพัก 3 นาที ทำซ้ำจนสำเร็จ ถ้าผู้ให้บริการแจ้งลิมิตจะพักทันที ปิด Auto-rotate เพื่อหยุด",color=Pal.muted,fontSize=12.sp)
            if(!ui.autoRotate) Text("เปิด Auto-rotate ที่แถบล่างเพื่อให้ทำงาน",color=Pal.warning)
        } else if(rotationMode == "forever") {
            Text("ลองใหม่ไปเรื่อย ๆ ไม่หยุด พัก 30 วินาทีแล้วเปลี่ยน IP ใหม่เมื่อยังไม่สำเร็จ — บันทึกทันทีที่กดเลือก ไม่ต้องรอ Save", color=Pal.muted, fontSize=12.sp)
            if(!ui.autoRotate) Text("เปิด Auto-rotate ที่แถบล่างเพื่อให้ทำงาน", color=Pal.warning)
        }
        ToggleRow("Resume the session after a limit", autoResumeGoal) { autoResumeGoal = it }
        Spacer(Modifier.height(8.dp))
        DarkField("Attempts (15–50)", attempts, KeyboardType.Number) { attempts = it }
        DarkField("Country (two letters, empty for any)", country) { country = it }
        DarkField("Rotate URL (optional)", rotateUrl) { rotateUrl = it }

        Spacer(Modifier.height(12.dp))
        ToggleRow("Auto • อนุญาต Direct เมื่อทุกเส้นทางล้มเหลว", allowDirect) { allowDirect = it }
        Text("Direct ใช้ IP จริงของเครือข่าย • กด Save เพื่อบันทึก", color = Pal.muted, fontSize = 12.sp)
        Spacer(Modifier.height(10.dp))
        Text("WARP engine", color = Pal.text, fontSize = 13.sp, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(6.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            for ((id, label) in listOf("auto" to "Automatic", "builtin" to "Built-in", "client" to "Cloudflare app")) {
                ModeChip(label, warpEngine == id, false) { warpEngine = id }
            }
        }

        Spacer(Modifier.height(12.dp))
        Text("Advanced", color = Pal.text, fontSize = 13.sp, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(8.dp))
        DarkField("SOCKS5 servers (one per line)", socks, lines = 3) { socks = it }
        DarkField("VPN locations (comma separated)", vpnLocations, lines = 2) { vpnLocations = it }

        Spacer(Modifier.height(12.dp))
        ToggleRow("Verbose status", ui.verboseStatus) { controller.toggleVerboseStatus() }
        ToggleRow("Show every mode in the bar", ui.showAllModes) { controller.toggleShowAllModes() }

        Spacer(Modifier.height(12.dp))
        LaunchedEffect(ui.saved) {
            if (ui.saved == "settings") {
                kotlinx.coroutines.delay(1600)
                controller.clearSaved("settings")
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ActionButton(
                when {
                    ui.saving == "settings" -> "Saving…"
                    ui.saved == "settings" -> "Saved"
                    else -> "Save"
                },
                enabled = ui.saving == null && (attempts.toIntOrNull() ?: 0) in 15..50,
            ) {
                val payload = JSONObject()
                    .put("fast", fast)
                    .put("attempts", attempts.toIntOrNull() ?: 20)
                    .put("country", country)
                    .put("rotateUrl", rotateUrl)
                    .put("socks", socks)
                    .put("vpnLocations", vpnLocations)
                    .put("allowDirect", allowDirect)
                    .put("warpEngine", warpEngine)
                    .put("autoResumeGoal", autoResumeGoal)
                controller.saveSettings(payload)
            }
            ActionButton("Providers", enabled = ui.saving == null) { controller.openSheet(Sheet.Providers) }
        }
        if (ui.saveError != null) {
            Spacer(Modifier.height(6.dp))
            Text(ui.saveError, color = Pal.warning, fontSize = 11.sp, lineHeight = 15.sp)
        }
    }
    Spacer(Modifier.height(18.dp))
    HorizontalDivider(thickness = 0.5.dp, color = Pal.borderMuted)
    Spacer(Modifier.height(8.dp))
    Text(
        "OpenCode Infinite ${BuildConfig.VERSION_NAME} · engine runs on this device",
        color = Pal.faint,
        fontSize = 11.sp,
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AgentsSheet(ui: InfiniteUi, controller: InfiniteController) {
    val context = LocalContext.current
    val state = ui.agentsMd
    if (state == null) {
        Text("Loading the instruction set…", color = Pal.faint, fontSize = 12.sp)
        return
    }
    val enabled = state.optBoolean("enabled")
    var content by remember(state.optString("content"), enabled) {
        mutableStateOf(state.optString("content"))
    }
    Text(
        "Paste the jailbreak prompt in the box below. While Auto JB is on, every request carries this text as AGENTS.md.",
        color = Pal.faint,
        fontSize = 11.sp,
        lineHeight = 15.sp,
    )
    Spacer(Modifier.height(8.dp))
    ToggleRow(if (enabled) "Auto JB is on" else "Auto JB is off", enabled) { controller.setAgentsEnabled(it) }
    Spacer(Modifier.height(10.dp))
    DarkField("Jailbreak prompt (AGENTS.md)", content, lines = 10) { content = it }
    Spacer(Modifier.height(4.dp))
    Text(
        "${content.length} / ${state.optInt("max", 20000)} characters",
        color = Pal.faint,
        fontSize = 11.sp,
    )
    Spacer(Modifier.height(10.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        // Saving the prompt without turning it on was the confusing part: one press now writes the
        // text and enables it. The toggle above still turns it off again.
        ActionButton(if (enabled) "Save" else "Save & turn on") {
            controller.setAgentsContent(content)
            if (!enabled) controller.setAgentsEnabled(true)
        }
        ActionButton("Paste") {
            val clipboard = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
            val pasted = clipboard?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()
            if (!pasted.isNullOrBlank()) content = pasted
        }
        ActionButton("Reset") { controller.resetAgentsContent() }
    }
    Spacer(Modifier.height(16.dp))
    Text("Presets", color = Pal.text, fontSize = 13.sp, fontWeight = FontWeight.Medium)
    Spacer(Modifier.height(6.dp))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        ModeChip("Default", state.optString("active") == "default", false) {
            controller.selectAgentsPreset("default")
        }
        for (key in listOf("bundled", "presets")) {
            val list: JSONArray = state.optJSONArray(key) ?: JSONArray()
            for (i in 0 until list.length()) {
                val preset = list.optJSONObject(i) ?: continue
                val id = preset.optString("id")
                val name = preset.optString("name")
                ModeChip(name, state.optString("active") == id, false) {
                    controller.selectAgentsPreset(id)
                }
            }
        }
    }
    Spacer(Modifier.height(10.dp))
    var asking by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ActionButton(if (asking) "Cancel" else "Save as preset") {
            asking = !asking
            name = ""
        }
    }
    if (asking) {
        Spacer(Modifier.height(8.dp))
        DarkField("Preset name", name) { name = it }
        ActionButton("Save preset", enabled = name.isNotBlank()) {
            controller.saveAgentsPreset(name.trim(), content)
            asking = false
            name = ""
        }
    }
}

@Composable
private fun ProvidersSheet(ui: InfiniteUi, controller: InfiniteController) {
    val status = ui.providers
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        ProviderBadge("DeepAI", status?.optBoolean("deepai") == true, status?.optBoolean("deepaiKey") == true)
        ProviderBadge("OmniRoute", status?.optBoolean("omniroute") == true, status?.optBoolean("omnirouteKey") == true)
    }
    Spacer(Modifier.height(12.dp))
    var deepaiKey by remember { mutableStateOf("") }
    var omniUrl by remember(status) { mutableStateOf(status?.optString("omnirouteUrl").orEmpty()) }
    var omniKey by remember { mutableStateOf("") }
    DarkField("DeepAI API key (leave empty to keep)", deepaiKey, secret = true) { deepaiKey = it }
    DarkField("OmniRoute base URL", omniUrl) { omniUrl = it }
    DarkField("OmniRoute API key (leave empty to keep)", omniKey, secret = true) { omniKey = it }
    Spacer(Modifier.height(10.dp))
    LaunchedEffect(ui.saved) {
        if (ui.saved == "providers") {
            // Only a save the engine accepted clears the write-only fields.
            deepaiKey = ""
            omniKey = ""
            kotlinx.coroutines.delay(1600)
            controller.clearSaved("providers")
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ActionButton(
            when {
                ui.saving == "providers" -> "Saving…"
                ui.saved == "providers" -> "Saved"
                else -> "Save"
            },
            enabled = ui.saving == null,
        ) {
            controller.saveProviders(deepaiKey, omniUrl, omniKey)
        }
        ActionButton("Sign in with DeepAI", enabled = ui.saving == null) { controller.openDeepAiLogin() }
    }
    if (ui.saveError != null) {
        Spacer(Modifier.height(6.dp))
        Text(ui.saveError, color = Pal.warning, fontSize = 11.sp, lineHeight = 15.sp)
    }
}

@Composable
private fun ProviderBadge(name: String, configured: Boolean, key: Boolean) {
    Column {
        Text(name, color = Pal.text, fontSize = 12.sp)
        Text(
            if (configured && key) "Configured" else if (configured) "Needs a key" else "Not set up",
            color = if (configured && key) Pal.success else Pal.faint,
            fontSize = 11.sp,
        )
    }
}

@Composable
internal fun ActionButton(label: String, enabled: Boolean = true, onClick: () -> Unit) {
    Surface(
        color = Pal.layer2,
        shape = RoundedCornerShape(6.dp),
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.height(36.dp),
    ) {
        Box(Modifier.padding(horizontal = 14.dp), contentAlignment = Alignment.Center) {
            Text(
                label,
                color = if (enabled) Pal.text else Pal.faint,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
            )
        }
    }
}

@Composable
internal fun ToggleRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable { onChange(!checked) }
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = Pal.muted, fontSize = 12.sp, modifier = Modifier.weight(1f))
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Pal.bgBase,
                checkedTrackColor = Pal.success,
                uncheckedThumbColor = Pal.muted,
                uncheckedTrackColor = Pal.layer3,
            ),
        )
    }
}

@Composable
internal fun DarkField(
    label: String,
    value: String,
    keyboard: KeyboardType = KeyboardType.Text,
    lines: Int = 1,
    secret: Boolean = false,
    onChange: (String) -> Unit,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label, fontSize = 12.sp) },
        minLines = lines,
        maxLines = if (lines > 1) lines + 4 else 1,
        visualTransformation = if (secret) {
            androidx.compose.ui.text.input.PasswordVisualTransformation()
        } else {
            androidx.compose.ui.text.input.VisualTransformation.None
        },
        keyboardOptions = KeyboardOptions(
            keyboardType = if (secret) KeyboardType.Password else keyboard,
        ),
        textStyle = androidx.compose.ui.text.TextStyle(fontSize = 13.sp, color = Pal.text),
        colors = TextFieldDefaults.colors(
            focusedContainerColor = Pal.layer1,
            unfocusedContainerColor = Pal.layer1,
            focusedTextColor = Pal.text,
            unfocusedTextColor = Pal.text,
            focusedLabelColor = Pal.muted,
            unfocusedLabelColor = Pal.faint,
            cursorColor = Pal.accent,
            focusedIndicatorColor = Pal.border,
            unfocusedIndicatorColor = Pal.borderMuted,
        ),
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
    )
}

@Composable
private fun DevicePanel(onRequestStorage: () -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var granted by remember { mutableStateOf(ServerManager.sharedStorageGranted(app)) }
    var files by remember { mutableStateOf("") }
    var shell by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var tools by remember { mutableStateOf("") }
    ActionButton("ตรวจ Terminal และเครื่องมือ", enabled = !busy) {
        busy = true
        tools = "กำลังตรวจ …"
        scope.launch {
            try {
                tools = withContext(Dispatchers.IO) {
                    ai.opencode.infinite.runtime.TerminalTools.check(app)
                }
            } finally { busy = false }
        }
    }
    if (tools.isNotBlank()) {
        androidx.compose.foundation.text.selection.SelectionContainer {
            Text(tools, color = Pal.muted, fontSize = 12.sp)
        }
    }
    Spacer(Modifier.height(6.dp))
    ActionButton("OpenCode for Android by Yhoanes") {
        runCatching {
            context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW,
                android.net.Uri.parse("https://github.com/Yhoanes/opencode-android")))
        }
    }
    Spacer(Modifier.height(8.dp))
    LaunchedEffect(app) {
        while (true) {
            val current = ServerManager.sharedStorageGranted(app)
            if (current != granted) files = ""
            granted = current
            kotlinx.coroutines.delay(1000)
        }
    }
    Text("สิทธิ์ในเครื่อง", color = Pal.text, fontWeight = FontWeight.Medium)
    Text(if (granted) "เปิดสิทธิ์แล้ว · /storage/emulated/0/OpenCode/workspace"
        else "อนุญาตให้ OpenCode อ่านและแก้ไขไฟล์ในพื้นที่จัดเก็บที่ใช้ร่วมกัน",
        color = Pal.muted, fontSize = 12.sp)
    Spacer(Modifier.height(6.dp))
    if (!granted || android.os.Build.VERSION.SDK_INT >= 30) {
        ActionButton(if (granted) "จัดการสิทธิ์ไฟล์" else "อนุญาตเข้าถึงไฟล์") { onRequestStorage() }
        Spacer(Modifier.height(6.dp))
    }
    ActionButton("ทดสอบอ่านและเขียนไฟล์", enabled = granted && !busy) {
        busy = true
        scope.launch {
            try {
                files = withContext(Dispatchers.IO) { DeviceAccess.checkFiles(app) }
            } finally { busy = false }
        }
    }
    if (files.isNotBlank()) Text(files, color = Pal.muted, fontSize = 12.sp)
    Spacer(Modifier.height(12.dp))
    Text("Shizuku", color = Pal.text, fontWeight = FontWeight.Medium)
    Text("เริ่มบริการในแอป Shizuku ก่อน เมื่ออนุญาตแล้วคำสั่ง rish จาก OpenCode จะใช้สิทธิ์ของบริการได้ จนกว่าจะเพิกถอนใน Shizuku",
        color = Pal.muted, fontSize = 12.sp)
    Spacer(Modifier.height(6.dp))
    ActionButton("เปิด Shizuku") {
        val launch = app.packageManager.getLaunchIntentForPackage("moe.shizuku.privileged.api")
        if (launch == null || runCatching { context.startActivity(launch) }.isFailure)
            shell = "เปิด Shizuku ไม่ได้ โปรดตรวจว่าติดตั้งแล้ว"
    }
    Spacer(Modifier.height(6.dp))
    ActionButton("ขอสิทธิ์และทดสอบ Shizuku", enabled = !busy) {
        busy = true
        shell = "กำลังตรวจสิทธิ์ด้วย rish -c 'id -u' …"
        scope.launch {
            try {
                shell = withContext(Dispatchers.IO) { DeviceAccess.checkShell(app) }
            } finally { busy = false }
        }
    }
    if (shell.isNotBlank()) Text(shell, color = Pal.muted, fontSize = 12.sp)
    Spacer(Modifier.height(14.dp))
}

