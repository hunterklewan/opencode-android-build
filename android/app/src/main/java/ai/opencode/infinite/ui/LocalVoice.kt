package ai.opencode.infinite.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay

internal fun localVoice(ctx:Context) = ctx.getSharedPreferences("voice",0).getBoolean("local",false)

@Composable
internal fun VoiceSetting() {
    val ctx=LocalContext.current
    var local by remember { mutableStateOf(localVoice(ctx)) }
    ToggleRow("ไมค์ · ถอดเสียงในเครื่อง",local) {
        local=it
        ctx.getSharedPreferences("voice",0).edit().putBoolean("local",it).apply()
    }
    Text(if(local) "ภาษาไทย · ใช้โมเดลในเครื่อง ต้องมีชุดภาษาไทย ปิดเพื่อกลับไปใช้ Google"
         else "กำลังใช้ Google · เปิดเพื่อลองถอดเสียงในเครื่อง",color=Pal.muted)
}

@Composable
internal fun LocalVoiceBar(finish:(String)->Unit) {
    val ctx=LocalContext.current
    val lifecycle=LocalLifecycleOwner.current.lifecycle
    var allowed by remember { mutableStateOf(ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED) }
    var status by remember { mutableStateOf("กำลังเตรียมไมค์…") }
    var listening by remember { mutableStateOf(false) }
    var partial by remember { mutableStateOf("") }
    var results by remember { mutableStateOf(emptyList<String>()) }
    var levels by remember { mutableStateOf(List(36){0f}) }
    var recognizer by remember { mutableStateOf<SpeechRecognizer?>(null) }
    var waiting by remember { mutableStateOf(false) }
    val done by rememberUpdatedState(finish)
    val permission=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        allowed=it
        if(!it) status="ไม่ได้รับสิทธิ์ไมโครโฟน"
    }
    LaunchedEffect(Unit) { if(!allowed) permission.launch(Manifest.permission.RECORD_AUDIO) }
    BackHandler { done("") }
    DisposableEffect(allowed,lifecycle) {
        var alive=true
        var engine:SpeechRecognizer?=null
        val observer=LifecycleEventObserver { _,event ->
            if(event==Lifecycle.Event.ON_STOP && allowed) done("")
        }
        lifecycle.addObserver(observer)
        if(allowed) {
            try {
                check(Build.VERSION.SDK_INT>=31 && SpeechRecognizer.isOnDeviceRecognitionAvailable(ctx))
                val sr=SpeechRecognizer.createOnDeviceSpeechRecognizer(ctx)
                engine=sr
                recognizer=sr
                sr.setRecognitionListener(object:RecognitionListener {
                    override fun onReadyForSpeech(params:Bundle?) {
                        if(alive) { listening=true; status="กำลังฟัง · ไทย" }
                    }
                    override fun onBeginningOfSpeech() {}
                    override fun onRmsChanged(rmsdB:Float) {
                        if(alive && listening) levels=levels.drop(1)+((rmsdB+2f)/12f).coerceIn(0.05f,1f)
                    }
                    override fun onBufferReceived(buffer:ByteArray?) {}
                    override fun onEndOfSpeech() {
                        if(alive) { listening=false; status="กำลังถอดเสียง…" }
                    }
                    override fun onError(error:Int) {
                        if(!alive) return
                        waiting=false
                        listening=false
                        status=when(error) {
                            12,13 -> "ไม่มีภาษาไทยในเครื่อง ลองติดตั้งชุดภาษาไทยหรือปิดโหมดนี้ใน Settings"
                            6,7 -> "ฟังไม่ชัด ลองพูดอีกครั้ง"
                            9 -> "กรุณาอนุญาตไมโครโฟน"
                            else -> "ถอดเสียงในเครื่องไม่ได้ ($error) ลองปิดโหมดนี้ใน Settings"
                        }
                    }
                    override fun onResults(data:Bundle?) {
                        if(!alive) return
                        waiting=false
                        listening=false
                        results=data?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                            .orEmpty().map { it.trim() }.filter { it.isNotBlank() }.distinct().take(3)
                        status=if(results.isEmpty()) "ไม่ได้ยินเสียงพูด" else "แตะข้อความเพื่อใส่ในแชต"
                    }
                    override fun onPartialResults(data:Bundle?) {
                        if(alive) partial=data?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                    }
                    override fun onEvent(eventType:Int,params:Bundle?) {}
                })
                waiting=true
                sr.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE,"th-TH")
                    .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS,3)
                    .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS,true)
                    .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE,true))
            } catch(_:Exception) {
                waiting=false
                status="เครื่องนี้เปิดไมค์ออฟไลน์ไม่ได้ ปิดโหมดนี้ใน Settings เพื่อใช้ Google"
            }
        }
        onDispose {
            alive=false
            lifecycle.removeObserver(observer)
            runCatching { engine?.cancel() }
            runCatching { engine?.destroy() }
        }
    }
    LaunchedEffect(waiting,listening) {
        if(waiting) {
            delay(if(listening) 60000L else 15000L)
            if(waiting) done("")
        }
    }
    Surface(color=Pal.layer1) {
        Column(Modifier.fillMaxWidth().heightIn(max=260.dp).verticalScroll(rememberScrollState()).padding(horizontal=14.dp)) {
            Row(verticalAlignment=Alignment.CenterVertically) {
                Text(status,color=Pal.text,modifier=Modifier.weight(1f))
                if(listening) TextButton(onClick={
                    listening=false
                    status="กำลังถอดเสียง…"
                    runCatching { recognizer?.stopListening() }.onFailure { done("") }
                }) { Text("เสร็จ") }
                TextButton(onClick={ done("") }) { Text("ยกเลิก") }
            }
            if(waiting) {
                Canvas(Modifier.fillMaxWidth().height(36.dp)) {
                    val step=size.width/levels.size
                    levels.forEachIndexed { i,v ->
                        val x=step*(i+0.5f)
                        drawLine(Pal.accent,Offset(x,center.y*(1f-v*0.9f)),Offset(x,center.y*(1f+v*0.9f)),3.dp.toPx(),StrokeCap.Round)
                    }
                }
                if(partial.isNotEmpty()) Text(partial,color=Pal.muted)
            }
            results.forEach { words ->
                TextButton(onClick={ done(words) },modifier=Modifier.fillMaxWidth()) { Text(words,color=Pal.text) }
            }
        }
    }
}
