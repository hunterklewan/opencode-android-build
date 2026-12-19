package ai.opencode.infinite.runtime

import android.content.Context
import android.os.SystemClock
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

internal data class AgentRow(val id:String, val label:String, val status:String,
    val alert:Boolean=false, val retryAt:Long=0, val answer:String="", val recoverable:Boolean=false, val target:WatchTarget?=null)
internal data class WatchState(val rows:List<AgentRow> = emptyList(), val note:String="กำลังรอเซิร์ฟเวอร์",
    val checked:Long=0, val busy:Boolean=false)

internal object AgentWatch {
    val mode = MutableStateFlow("Safe")
    val state = MutableStateFlow(WatchState())
    val lastAction = MutableStateFlow("")
    private val attempts = mutableSetOf<String>()
    val expanded = MutableStateFlow(false)
    private val signal = Channel<WatchCommand>(Channel.UNLIMITED)
    fun refresh(id:String="") { signal.trySend(WatchCommand(id)) }
    fun select(ctx:Context, value:String) {
        ctx.getSharedPreferences("watch",0).edit().putString("mode",value).apply()
        mode.value=value
        state.value=WatchState()
        refresh()
    }
    fun execute(targets:List<WatchTarget>,force:Boolean) {
        signal.trySend(WatchCommand(targets=targets,force=force))
    }
    private data class Seen(val key:String,val since:Long,val count:Int)
    suspend fun run(ctx:Context, notify:(Int)->Unit) {
        mode.value=ctx.getSharedPreferences("watch",0).getString("mode","Safe") ?: "Safe"
        val prefs=ctx.getSharedPreferences("watch",0)
        val seen=mutableMapOf<String,Seen>()
        var generation=-1
        var alerts=0
        var command=WatchCommand()
        while(currentCoroutineContext().isActive) {
            val server=ServerManager.state.value
            val selected=mode.value
            if (generation!=server.generation || selected=="Off" || !server.running) {
                seen.clear()
                generation=server.generation
                state.value=WatchState(note=if(selected=="Off") "ปิดการตรวจแล้ว" else "รอเซิร์ฟเวอร์")
            }
            if (selected!="Off" && server.running) {
                state.value=state.value.copy(busy=true)
                val result=try {
                    scan(server,seen,selected,command,prefs)
                } catch(e:CancellationException) { throw e }
                catch(_:Exception) {
                    seen.clear()
                    WatchState(note="อ่านสถานะไม่ได้ ลองตรวจอีกครั้ง")
                }
                if (selected==mode.value && ServerManager.state.value.generation==generation) state.value=result
            }
            val count=state.value.rows.count { it.alert }
            if (alerts!=count) {
                alerts=count
                runCatching { notify(count) }
            }
            command=if(selected=="Off") signal.receive() else
                withTimeoutOrNull(if(server.running) 60000L else 5000L) { signal.receive() } ?: WatchCommand()
        }
    }

    fun get(server:ServerState, path:String):JSONObject {
        check(server.running && server.port>0 && ServerManager.state.value.generation==server.generation)
        val c=URL("http://127.0.0.1:${server.port}/api/$path").openConnection() as HttpURLConnection
        try {
            c.instanceFollowRedirects=false
            c.connectTimeout=1500
            c.readTimeout=3500
            c.setRequestProperty("Authorization","Basic ${ServerManager.authToken()}")
            check(c.responseCode==200)
            return c.inputStream.bufferedReader().use { reader ->
                val buf=CharArray(8192)
                val body=StringBuilder()
                while(true) {
                    val n=reader.read(buf)
                    if(n<0) break
                    check(body.length+n<=512*1024)
                    body.append(buf,0,n)
                }
                JSONObject(body.toString())
            }
        } finally { c.disconnect() }
    }
    private fun JSONArray.items()=List(length()) { getJSONObject(it) }
    private fun stopProbe(server:ServerState, shell:JSONObject, size:Long, limit:Int,
                          prefs:android.content.SharedPreferences):String {
        val id=shell.getString("shellID")
        val owner=shell.getString("sessionID")
        val job=shell.getString("id")
        val cmd=shell.getString("command")
        val started=shell.getJSONObject("time").getLong("started")
        val token="$owner/$cmd"
        if(token in attempts) return "เคยขอหยุดแล้ว ตรวจงานด้วยตนเอง"
        if(!job.matches(Regex("[A-Za-z0-9_-]+"))) return "รอตรวจสอบ"
        val current=get(server,"experimental/job?status=running").getJSONArray("data").items()
        val same=current.singleOrNull { it.optString("id")==job } ?: return "งานเปลี่ยนแล้ว"
        if(same.optString("kind")!="shell" || same.optString("shellID")!=id ||
            same.optString("sessionID")!=owner || same.optString("command")!=cmd ||
            same.getJSONObject("time").getLong("started")!=started) return "งานเปลี่ยนแล้ว"
        if(get(server,"session/active").getJSONObject("data").has(owner)) return "เจ้าของงานกลับมาทำงาน"
        val info=get(server,"shell/$id").getJSONObject("data")
        if(info.getString("id")!=id || info.getString("status")!="running" || info.getString("command")!=cmd ||
            get(server,"shell/$id/output?limit=1").getJSONObject("data").getLong("size")!=size) return "สถานะเปลี่ยนแล้ว"
        val c=URL("http://127.0.0.1:${server.port}/api/experimental/job/$job/cancel").openConnection() as HttpURLConnection
        return try {
            c.instanceFollowRedirects=false
            c.connectTimeout=1500
            c.readTimeout=5000
            c.requestMethod="POST"
            c.setRequestProperty("Authorization","Basic ${ServerManager.authToken()}")
            if(mode.value!="Auto Recovery" || !prefs.getBoolean("godotStop",false) ||
                prefs.getInt("godotLimit",10)!=limit || ServerManager.state.value.generation!=server.generation ||
                !ServerManager.isRunning()) return "ข้ามการหยุด"
            if(!attempts.add(token)) return "เคยขอหยุดแล้ว"
            lastAction.value="ขอหยุด $id · ยังไม่ยืนยันผล"
            val result=if(c.responseCode in 200..299) "เซิร์ฟเวอร์รับคำขอหยุดแล้ว" else "หยุดไม่ได้ (HTTP ${c.responseCode})"
            lastAction.value="$id · $result"
            result
        } finally { c.disconnect() }
    }

    private suspend fun scan(server:ServerState,seen:MutableMap<String,Seen>,selected:String,command:WatchCommand,prefs:android.content.SharedPreferences):WatchState {
        val jobs=get(server,"experimental/job?status=running").getJSONArray("data").items()
        val active=get(server,"session/active").getJSONObject("data")
        val children=jobs.filter { it.optString("kind")=="subagent" }.associateBy { it.getString("childSessionID") }
        val ids=(children.keys + active.keys().asSequence().toList()).filter { it.matches(Regex("[a-zA-Z0-9_-]+")) }
        val shells=jobs.filter { it.optString("kind")=="shell" }
        val limit=prefs.getInt("godotLimit",10)
        seen.keys.retainAll(ids.toSet()+shells.map { it.optString("shellID") })
        val shellRows=shells.map { shell ->
            currentCoroutineContext().ensureActive()
            val id=shell.getString("shellID")
            val owner=shell.getString("sessionID")
            val started=shell.getJSONObject("time").getLong("started")
            val age=((System.currentTimeMillis()-started)/60000).coerceAtLeast(0)
            val size=runCatching {
                require(id.matches(Regex("[a-zA-Z0-9_-]+")))
                get(server,"shell/$id/output?limit=1").getJSONObject("data").getLong("size")
            }.getOrNull()
            val now=SystemClock.elapsedRealtime()
            val probe=Assist.accepts(0,shell.optString("command"))
            val key="$started/$size/$owner"
            val prev=seen[id]
            val entry=if(prev!=null && prev.key==key) prev.copy(count=prev.count+1) else Seen(key,now,1)
            seen[id]=entry
            val quiet=(now-entry.since)/60000
            val idle=!active.has(owner)
            val progress=if(size==null) "ไม่ทราบความคืบหน้า" else "ขนาด output คงที่ $quiet นาที"
            val ownerState=if(idle) "เจ้าของงาน Idle" else "เจ้าของงานยังทำงาน"
            val kind=if(probe) "Godot Test" else if(shell.optString("command").contains("godot",true)) "Godot" else "Shell"
            val action=if(probe && size!=null && eligibleProbe(selected,prefs.getBoolean("godotStop",false),
                    idle,age,quiet,limit,size,entry.count)) {
                runCatching { stopProbe(server,shell,size,limit,prefs) }.getOrDefault("ตรวจยืนยันไม่ได้")
            } else ""
            AgentRow(id,"$kind · ${owner.takeLast(8)}","$id\n$ownerState · รันมา $age นาที · $progress $action",
                shellWarning(age,quiet,size!=null,idle))
        }
        val rows=ids.map { id ->
            currentCoroutineContext().ensureActive()
            val job=children[id]
            val label=(job?.optString("agent") ?: "Session")+" · "+id.takeLast(8)+
                (job?.optString("description")?.take(60)?.let { " · $it" } ?: "")
            val background=jobs.any { it.optString("sessionID")==id }
            try {
                val msg=get(server,"session/$id/message?limit=1&order=desc").getJSONArray("data").getJSONObject(0)
                val retry=msg.optJSONObject("retry")
                val at=retry?.optLong("at") ?: 0L
                val tool=msg.optJSONArray("content")?.items()?.any {
                    it.optJSONObject("state")?.optString("status") in listOf("running","streaming")
                }==true || (msg.optString("type")=="shell" && msg.optString("status")=="running")
                val idle=msg.optString("type")=="idle"
                val outcome=msg.optString("outcome")
                val started=job?.optJSONObject("time")?.optLong("started") ?: 0L
                val created=msg.optJSONObject("time")?.optLong("created") ?: 0L
                val key="$started/${active.has(id)}/$background/${msg.toString().hashCode()}"
                val now=SystemClock.elapsedRealtime()
                val prev=seen[id]
                val entry=if(prev!=null && prev.key==key) prev.copy(count=prev.count+1) else Seen(key,now,1)
                seen[id]=entry
                val minutes=(now-entry.since)/60000
                val confirmed=canRecover(job!=null,active.has(id),background||tool,retry!=null,
                    if(idle) outcome else "",started,created,entry.count,now-entry.since)
                val warning=job!=null && !tool && !background && retry==null &&
                    (confirmed || minutes>=10)
                val status=when {
                    retry!=null && at>System.currentTimeMillis() -> "รอ Reset"
                    retry!=null -> "กำลังลองใหม่"
                    background && !active.has(id) -> "Idle · มีงานเบื้องหลัง"
                    background || tool -> "มีเครื่องมือหรืองานลูกกำลังทำงาน"
                    active.has(id) -> "กำลังทำงาน"
                    idle && outcome=="failed" -> "จบรอบด้วยข้อผิดพลาด"
                    idle && outcome=="interrupted" -> "ถูกหยุด"
                    confirmed -> "จบแล้ว แต่ Job ยังแสดงว่าทำงาน"
                    else -> "รอตรวจสถานะอีกครั้ง"
                }
                val answer=if(confirmed && (selected=="Auto Recovery" || command.read==id)) {
                    runCatching {
                        val last=get(server,"session/$id/message?limit=2&order=desc").getJSONArray("data")
                        val a=last.getJSONObject(1)
                        check(last.getJSONObject(0).getString("id")==msg.getString("id") &&
                            a.getString("type")=="assistant" && a.getJSONObject("time").getLong("created")>=started)
                        a.getJSONArray("content").items().filter { it.optString("type")=="text" }
                            .joinToString("\n") { it.optString("text") }.take(4000).ifBlank { "ไม่มีข้อความสรุป" }
                    }.getOrDefault("ดึงข้อความไม่ได้ กรุณาเปิดแชตงานลูก")
                } else ""
                AgentRow(id,label,status+" · ข้อมูลล่าสุดไม่เปลี่ยน $minutes นาที",warning,at,answer,confirmed,
                    WatchTarget(server.generation,id,job?.getString("id"),started,msg.getString("id"),
                        job?.getString("sessionID"),created))
            } catch(_:Exception) {
                seen.remove(id)
                AgentRow(id,label,"ข้อมูลไม่ครบ ยังสรุปไม่ได้")
            }
        }
        val auto=selected=="Auto Recovery" && prefs.getBoolean("cleanup",false)
        val chosen=rows.filter { row ->
            val target=row.target ?: return@filter false
            val manual=target in command.targets
            shouldClose(command.force,manual,row.recoverable,auto)
        }
        val results=mutableListOf<String>()
        for(row in chosen) {
            currentCoroutineContext().ensureActive()
            val target=checkNotNull(row.target)
            val manual=target in command.targets
            if(mode.value!=selected || (!manual && !prefs.getBoolean("cleanup",false))) break
            val result=try {
                WatchActions.apply(server,target,command.force,prefs,selected,manual)
            } catch(e:CancellationException) { throw e }
              catch(_:Exception) { "ยังยืนยันผลไม่ได้ ตรวจอีกครั้ง" }
            results.add(row.label+" · "+result)
        }
        if(results.isNotEmpty()) {
            lastAction.value=results.joinToString("\n")
            if(command.targets.isNotEmpty() || results.any { it.contains("ปิดแล้ว") || it.contains("ปิด Job แล้ว") }) refresh()
        } else if(command.targets.isNotEmpty()) lastAction.value="สถานะเปลี่ยนแล้ว ข้ามคำสั่ง"
        return WatchState(shellRows+rows,"เซสชัน ${rows.size} · Shell เบื้องหลัง ${shellRows.size}",System.currentTimeMillis())
    }
}
