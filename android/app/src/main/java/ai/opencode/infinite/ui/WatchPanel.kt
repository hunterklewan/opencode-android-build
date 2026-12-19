package ai.opencode.infinite.ui

import ai.opencode.infinite.runtime.AgentWatch
import ai.opencode.infinite.runtime.AgentRow
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

@Composable
internal fun WatchPanel() {
    val ctx=LocalContext.current
    val view by AgentWatch.state.collectAsState()
    val mode by AgentWatch.mode.collectAsState()
    val expanded by AgentWatch.expanded.collectAsState()
    val alerts=view.rows.count { it.alert }
    ActionButton("Agent Watchdog · $mode"+if(alerts>0) " · ⚠ $alerts" else if(expanded) " ▴" else " ▾") {
        AgentWatch.expanded.value=!expanded
        if(!expanded && mode!="Off") AgentWatch.refresh()
    }
    if(!expanded) return
    Text("ตรวจในเครื่องทุก 60 วินาที ไม่ส่ง continue",color=Pal.muted)
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
        for(choice in listOf("Off","Safe","Auto Recovery")) {
            TextButton(onClick={ AgentWatch.select(ctx,choice) },contentPadding=PaddingValues(4.dp)) {
                Text(if(mode==choice) "✓ $choice" else choice,color=if(mode==choice) Pal.accent else Pal.muted)
            }
        }
    }
    Text(when(mode) {
        "Safe" -> "แจ้งเตือนเมื่อสถานะขัดกันหรือข้อมูลไม่เปลี่ยน 10 นาที"
        "Auto Recovery" -> "ตรวจผลที่จบสำเร็จและตั้งค่าปิดงานค้างด้านล่าง"
        else -> "หยุดตรวจงาน"
    },color=Pal.muted)
    if(mode=="Off") return
    if(mode=="Auto Recovery") GodotSettings() else Text("เลือก Auto Recovery เพื่อตั้งเวลาหยุด Godot",color=Pal.muted)
    val prefs=remember { ctx.getSharedPreferences("watch",0) }
    var cleanup by remember { mutableStateOf(prefs.getBoolean("cleanup",false)) }
    var notify by remember { mutableStateOf(prefs.getBoolean("notifyBoss",false)) }
    var stop by remember { mutableStateOf<AgentRow?>(null) }
    val finished=view.rows.filter { it.recoverable }.mapNotNull { it.target }
    if(mode=="Auto Recovery") {
        TextButton(onClick={ cleanup=!cleanup; prefs.edit().putBoolean("cleanup",cleanup).apply(); AgentWatch.refresh() }) {
            Text("ปิด Job ค้างอัตโนมัติ · "+if(cleanup) "เปิด" else "ปิด")
        }
    }
    Text("เฉพาะงานลูกที่สำเร็จและนิ่งอย่างน้อย 1 นาที ระบบจะยกเลิก Job ที่ค้าง เก็บแชทและผลเดิมไว้",color=Pal.muted)
    TextButton(onClick={ notify=!notify; prefs.edit().putBoolean("notifyBoss",notify).apply() }) {
        Text("ส่งผลให้ Boss ที่ว่างหลังปิดงาน · "+if(notify) "เปิด" else "ปิด")
    }
    if(notify) Text("ส่งคำตอบสูงสุด 4,000 ตัวอักษรเข้าแชทหลัก อาจใช้โควต้าและเริ่มทำงานต่อ",color=Pal.warning)
    ActionButton("ปิดงานที่จบแล้วทั้งหมด (${finished.size})",enabled=!view.busy && finished.isNotEmpty()) {
        AgentWatch.execute(finished,false)
    }
    stop?.let { row ->
        AlertDialog(onDismissRequest={stop=null},title={Text("บังคับหยุดงานนี้?")},
            text={Text(row.label+"\n"+row.id+"\nงานที่ทำอยู่จะถูกขัดจังหวะ ประวัติแชทยังอยู่")},
            confirmButton={TextButton(onClick={
                row.target?.let { AgentWatch.execute(listOf(it),true) }
                stop=null
            }) { Text("ยืนยันหยุด") }},
            dismissButton={TextButton(onClick={stop=null}) { Text("กลับ") }})
    }
    val action by AgentWatch.lastAction.collectAsState()
    if(action.isNotBlank()) Text(action,color=Pal.accent)
    Text("Shell เงียบ 10 นาที หรือรัน 30 นาทีขณะเจ้าของ Idle จะเตือนให้ตรวจ งานอาจยังปกติ",color=Pal.muted)
    val checked=if(view.checked>0) android.text.format.DateFormat.format("HH:mm:ss",view.checked).toString() else ""
    Text(view.note+"  "+checked,color=Pal.text)
    ActionButton(if(view.busy) "กำลังตรวจ…" else "ตรวจสถานะอีกครั้ง",enabled=!view.busy) { AgentWatch.refresh() }
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(view) {
        while(view.rows.any { it.retryAt>now }) { delay(1000); now=System.currentTimeMillis() }
    }
    for(row in view.rows.sortedByDescending { it.alert }) {
        HorizontalDivider(color=Pal.border)
        Text(row.label,color=Pal.text)
        val remaining=((row.retryAt-now+999)/1000).coerceAtLeast(0)
        val timer=if(row.retryAt>0) " · ${remaining/60}m ${remaining%60}s" else ""
        SelectionContainer { Text(row.status+timer,color=if(row.alert || row.retryAt>0) Pal.warning else Pal.muted) }
        row.target?.let { target ->
            Row {
                if(row.recoverable) TextButton(enabled=!view.busy,onClick={AgentWatch.execute(listOf(target),false)}) { Text("ปิดงานที่จบแล้ว") }
                TextButton(enabled=!view.busy,onClick={stop=row}) { Text("บังคับหยุด",color=Pal.warning) }
            }
        }
        if(row.answer.isNotEmpty()) SelectionContainer { Text(row.answer,color=Pal.text) }
        else if(row.recoverable) TextButton(onClick={ AgentWatch.refresh(row.id) }) { Text("ดึงผลล่าสุดมาอ่าน") }
    }
    Spacer(Modifier.height(12.dp))
}

@Composable
private fun GodotSettings() {
    val prefs=LocalContext.current.getSharedPreferences("watch",0)
    var on by remember { mutableStateOf(prefs.getBoolean("godotStop",false)) }
    var limit by remember { mutableStateOf(prefs.getInt("godotLimit",10).toString()) }
    ToggleRow("หยุด Godot Headless ที่ทดสอบค้าง",on) {
        on=it
        prefs.edit().putBoolean("godotStop",it).apply()
        AgentWatch.refresh()
    }
    if(on) {
        Text("เฉพาะสคริปต์ทดสอบที่เจ้าของ Idle และไม่มี output เพิ่มจนครบเวลา งานเงียบอาจยังทำงานอยู่ ระบบจะส่งคำขอยกเลิก Job เพียงครั้งเดียว",color=Pal.warning)
        Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {
            OutlinedTextField(limit,{ if(it.all(Char::isDigit) && it.length<=3) limit=it },
                Modifier.weight(1f),singleLine=true,label={Text("เวลาเงียบ 5–120 นาที")},
                keyboardOptions=androidx.compose.foundation.text.KeyboardOptions(keyboardType=androidx.compose.ui.text.input.KeyboardType.Number))
            var saved by remember { mutableStateOf(prefs.getInt("godotLimit",10)) }
            TextButton(enabled=(limit.toIntOrNull() ?: 0) in 5..120 && limit.toIntOrNull()!=saved,
                onClick={ saved=limit.toInt(); prefs.edit().putInt("godotLimit",saved).apply(); AgentWatch.refresh() }) {
                Text(if(limit.toIntOrNull()==saved) "บันทึกแล้ว" else "บันทึก")
            }
        }
    }
}
