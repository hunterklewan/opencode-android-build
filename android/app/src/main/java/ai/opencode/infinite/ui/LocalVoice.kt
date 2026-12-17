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
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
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
    Text(if(local) "ภาษาไทย · ใช้โมเดลในเครื่อง ต้องมีชุดภาษาไทย ปิดเพื่อกลับไปใช้ บริการเสียงของระบบ"
         else "กำลังใช้ บริการเสียงของระบบ · เปิดเพื่อลองถอดเสียงในเครื่อง",color=Pal.muted)
}

@Composable
internal fun VoiceCapture(stop:Boolean,level:(Int)->Unit,update:(String,Boolean)->Unit,finish:(String)->Unit) {
    val ctx=LocalContext.current
    val offline=remember { localVoice(ctx) }
    val lifecycle=LocalLifecycleOwner.current.lifecycle
    var allowed by remember { mutableStateOf(ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED) }
    var recognizer by remember { mutableStateOf<SpeechRecognizer?>(null) }
    var listening by remember { mutableStateOf(false) }
    var finished by remember { mutableStateOf(false) }
    var turn by remember { mutableIntStateOf(0) }
    var restarting by remember { mutableStateOf(false) }
    var partial by remember { mutableStateOf("") }
    var busyCount by remember { mutableIntStateOf(0) }
    val stopping by rememberUpdatedState(stop)
    val publish by rememberUpdatedState(update)
    val done by rememberUpdatedState(finish)
    val meter by rememberUpdatedState(level)
    fun complete(words:String="",error:String="") {
        if(finished) return
        finished=true
        if(error.isNotEmpty()) android.widget.Toast.makeText(ctx,error,android.widget.Toast.LENGTH_SHORT).show()
        done(words)
    }
    fun next(words:String="") {
        if(finished || restarting) return
        listening=false
        meter(0)
        val text=words.ifBlank { partial }
        partial=""
        if(text.isNotBlank()) publish(text,true)
        if(stopping) complete() else restarting=true
    }
    val permission=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        allowed=it
        if(!it) complete(error="กรุณาอนุญาตไมโครโฟน")
    }
    LaunchedEffect(Unit) { if(!allowed) permission.launch(Manifest.permission.RECORD_AUDIO) }
    BackHandler { complete() }
    LaunchedEffect(restarting) {
        if(restarting) {
            delay(if(busyCount>0) 700L else 180L)
            if(!finished && !stopping) { turn++; restarting=false }
        }
    }
    DisposableEffect(allowed,lifecycle,turn) {
        var alive=true
        var engine:SpeechRecognizer?=null
        val observer=LifecycleEventObserver { _,event ->
            if(event==Lifecycle.Event.ON_STOP && allowed) complete()
        }
        lifecycle.addObserver(observer)
        if(allowed && !finished) {
            try {
                val sr=if(offline) {
                    check(Build.VERSION.SDK_INT>=31 && SpeechRecognizer.isOnDeviceRecognitionAvailable(ctx))
                    SpeechRecognizer.createOnDeviceSpeechRecognizer(ctx)
                } else {
                    check(SpeechRecognizer.isRecognitionAvailable(ctx))
                    SpeechRecognizer.createSpeechRecognizer(ctx)
                }
                engine=sr
                recognizer=sr
                var last=0L
                sr.setRecognitionListener(object:RecognitionListener {
                    override fun onReadyForSpeech(params:Bundle?) {
                        if(alive && !finished && !restarting) { busyCount=0; listening=true; meter(1) }
                    }
                    override fun onBeginningOfSpeech() {}
                    override fun onRmsChanged(rmsdB:Float) {
                        val now=android.os.SystemClock.elapsedRealtime()
                        if(alive && listening && !finished && now-last>=60) {
                            last=now
                            meter((rmsdB+2).toInt().coerceIn(1,12))
                        }
                    }
                    override fun onBufferReceived(buffer:ByteArray?) {}
                    override fun onEndOfSpeech() {
                        if(alive && !finished) { listening=false; meter(0) }
                    }
                    override fun onError(error:Int) {
                        if(!alive || finished || restarting) return
                        if(error==6 || error==7 || (error==8 && ++busyCount<=3)) {
                            next()
                            return
                        }
                        complete(error=when(error) {
                            12,13 -> "ไม่พบชุดภาษาไทย ตรวจการตั้งค่าเสียง"
                            9 -> "กรุณาอนุญาตไมโครโฟน"
                            else -> "ถอดเสียงไม่ได้ ($error) ตรวจบริการเสียงของระบบ"
                        })
                    }
                    override fun onResults(data:Bundle?) {
                        if(!alive) return
                        val words=data?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                            ?.firstOrNull { it.isNotBlank() }?.trim().orEmpty()
                        next(words)
                    }
                    override fun onPartialResults(data:Bundle?) {
                        if(!alive || finished || restarting) return
                        val text=data?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                            ?.firstOrNull { it.isNotBlank() }?.trim() ?: return
                        if(text!=partial) { partial=text; publish(text,false) }
                    }
                    override fun onEvent(eventType:Int,params:Bundle?) {}
                })
                sr.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE,"th-TH")
                    .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS,true)
                    .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS,1)
                    .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE,offline))
            } catch(_:Exception) {
                complete(error=if(offline) "เปิดไมค์ออฟไลน์ไม่ได้ ตรวจชุดภาษาไทย" else "เปิดบริการเสียงของระบบไม่ได้")
            }
        }
        onDispose {
            alive=false
            lifecycle.removeObserver(observer)
            runCatching { engine?.cancel() }
            runCatching { engine?.destroy() }
        }
    }
    LaunchedEffect(stop) {
        if(stop && !finished) {
            if(restarting || !allowed) complete()
            else {
                if(listening) runCatching { recognizer?.stopListening() }
                delay(1400)
                complete()
            }
        }
    }
    LaunchedEffect(allowed,turn,listening) {
        if(allowed) {
            delay(if(listening) 60000L else 15000L)
            if(!finished && !restarting) {
                runCatching { recognizer?.stopListening() }
                delay(1500)
                next()
            }
        }
    }
}
