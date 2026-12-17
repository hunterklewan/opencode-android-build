package ai.opencode.infinite.ui

import ai.opencode.infinite.runtime.CleanupAudit
import ai.opencode.infinite.engine.InfiniteController
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun CleanupPanel(controller:InfiniteController) {
    val audit by CleanupAudit.state.collectAsState()
    LaunchedEffect(Unit) {
        if(!audit.busy && audit.status.isBlank()) CleanupAudit.prepare()
    }
    Text("ตรวจจากบริบทแชตที่เซิร์ฟเวอร์เข้าถึงได้ โดยไม่เขียนลงแชตเดิม",color=Pal.text)
    Spacer(Modifier.height(8.dp))
    Text("ใช้โมเดลของแต่ละแชตและส่งพาธกับเหตุผลให้โมเดลสรุปในแชตใหม่ อาจใช้โควตาหรือมีค่าบริการตามผู้ให้บริการ ตรวจเฉพาะเมื่อยอมรับการส่งข้อมูลข้ามแชต",color=Pal.warning,fontSize=13.sp)
    Spacer(Modifier.height(12.dp))
    Text(audit.status,color=Pal.accent)
    if(audit.busy) {
        if(audit.total>0) LinearProgressIndicator(progress=audit.done.toFloat()/audit.total,modifier=Modifier.fillMaxWidth())
        else LinearProgressIndicator(modifier=Modifier.fillMaxWidth())
        TextButton(onClick={ CleanupAudit.cancel() }) { Text("หยุดหลังคำขอปัจจุบัน") }
    } else {
        if(audit.total>0 && !audit.reviewing) {
            Spacer(Modifier.height(12.dp))
            ActionButton("ถาม ${audit.total} แชตและเปิดสรุป") { CleanupAudit.review(controller::openAudit) }
        }
        if(audit.session.isNotEmpty()) TextButton(onClick={controller.openAudit(audit.session)}) { Text("เปิดเซสชันรายงาน") }
        TextButton(onClick={CleanupAudit.prepare()}) { Text("นับแชตใหม่") }
    }
    Text("ไม่มีการลบอัตโนมัติ หากคำตอบขัดกันหรือข้อมูลไม่ครบ ให้เก็บไว้ก่อน",color=Pal.muted)
    if(audit.report.isNotBlank()) {
        HorizontalDivider(Modifier.padding(vertical=12.dp),color=Pal.border)
        SelectionContainer { Text(audit.report,color=Pal.text,fontSize=13.sp) }
    }
}
