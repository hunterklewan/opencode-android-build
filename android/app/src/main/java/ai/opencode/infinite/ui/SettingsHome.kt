package ai.opencode.infinite.ui

import ai.opencode.infinite.runtime.AgentWatch
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal enum class SettingsPage(val label:String, val detail:String, val icon:ImageVector) {
    Home("ตั้งค่า", "OpenCode Infinite", Icons.Outlined.Settings),
    Extensions("Extensions", "เชื่อมต่อ MCP · เพิ่ม Plugins และ Skills", Icons.Outlined.Extension),
    Watch("Agent Watchdog", "งานเบื้องหลัง · Godot · ตั้งเวลาหยุดทดสอบ", Icons.Outlined.MonitorHeart),
    Media("เสียงและภาพ", "ไมค์ · รูปภาพและวิดีโอ · RuStudio", Icons.Outlined.Mic),
    Tools("ไฟล์และเครื่องมือ", "พื้นที่จัดเก็บ · Terminal · Shizuku", Icons.Outlined.Folder),
    Cleanup("ตรวจไฟล์ชั่วคราว", "รวมคำแนะนำทุกแชต · รอยืนยัน", Icons.Outlined.FactCheck),
    Network("การเชื่อมต่อ", "Rotation · WARP · Advanced · Providers", Icons.Outlined.Tune)
}
internal var settingsPage by mutableStateOf(SettingsPage.Home)

@Composable
internal fun SettingsHome() {
    val state by AgentWatch.state.collectAsState()
    for(page in SettingsPage.values().drop(1)) {
        Surface(onClick={
            settingsPage=page
            if(page==SettingsPage.Watch) {
                AgentWatch.expanded.value=true
                if(AgentWatch.mode.value!="Off") AgentWatch.refresh()
            }
        }, color=Pal.layer1, shape=RoundedCornerShape(14.dp),modifier=Modifier.fillMaxWidth()) {
            Row(Modifier.padding(14.dp),verticalAlignment=Alignment.CenterVertically) {
                Icon(page.icon,null,tint=if(page==SettingsPage.Watch && state.rows.any { it.alert }) Pal.warning else Pal.accent)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(page.label,color=Pal.text,fontWeight=FontWeight.Medium,fontSize=15.sp)
                    Text(page.detail,color=Pal.muted,fontSize=12.sp,lineHeight=18.sp)
                }
                Icon(Icons.Outlined.ChevronRight,null,tint=Pal.faint)
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}
