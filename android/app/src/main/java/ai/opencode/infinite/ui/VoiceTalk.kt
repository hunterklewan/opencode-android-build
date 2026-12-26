package ai.opencode.infinite.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import android.webkit.WebView
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume

/** Shared open/close flag for the voice talk mode (menu entry + panel). */
object TalkState {
    var open by mutableStateOf(false)
}

enum class TalkPhase {
    Preparing,
    Reading,
    Listening,
    Thinking,
    Paused,
    Error,
}

data class TalkUi(
    val phase: TalkPhase = TalkPhase.Preparing,
    val status: String = "กำลังเตรียม…",
    val answer: String = "",
    val heard: String = "",
    val error: String = "",
)

private sealed interface AsrOutcome {
    data class Text(val text: String) : AsrOutcome
    data class Retry(val code: Int) : AsrOutcome
    data class Fatal(val message: String) : AsrOutcome
}

/** Common surface for the Android TTS/ASR backend and the Gemini Live backend. */
interface VoiceTalkSession {
    val state: StateFlow<TalkUi>
    fun start()
    fun onForeground(active: Boolean)
    fun pauseByUser()
    fun resumeByUser()
    fun retry()
    fun close()
}

/**
 * Voice conversation loop: reads the newest assistant answer aloud with Android TTS, then opens the
 * microphone only after TTS finished, recognizes Thai speech, inserts the text into the composer and
 * submits it. Half-duplex so the recognizer never hears our own TTS.
 */
private class TalkController(
    private val appContext: Context,
    private val view: WebView,
    private val viewAlive: AtomicBoolean,
) : VoiceTalkSession {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val _state = MutableStateFlow(TalkUi())
    override val state: StateFlow<TalkUi> = _state.asStateFlow()

    private var loopJob: Job? = null
    private var activeRecognizer: SpeechRecognizer? = null

    private var started = false
    private var foreground = false
    private var userPaused = false
    @Volatile
    private var closed = false

    private var lastSpokenKey = ""

    // TTS state
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    @Volatile
    private var currentSpeechGen = 0L
    @Volatile
    private var lastUtteranceId: String? = null
    private var speakCont: kotlinx.coroutines.CancellableContinuation<Boolean>? = null

    private val ttsListener = object : UtteranceProgressListener() {
        override fun onStart(utteranceId: String?) {}

        override fun onDone(utteranceId: String?) {
            if (utteranceId == null || utteranceId != lastUtteranceId) return
            mainHandler.post {
                if (utteranceId == lastUtteranceId) finishSpeak(true)
            }
        }

        @Deprecated("Deprecated in Java")
        override fun onError(utteranceId: String?) {
            finishIfCurrent(utteranceId)
        }

        override fun onError(utteranceId: String?, errorCode: Int) {
            finishIfCurrent(utteranceId)
        }

        override fun onStop(utteranceId: String?, interrupted: Boolean) {
            finishIfCurrent(utteranceId)
        }
    }

    private fun finishIfCurrent(utteranceId: String?) {
        if (utteranceId == null) return
        val gen = currentSpeechGen
        if (!utteranceId.startsWith("talk:$gen:")) return
        mainHandler.post {
            if (utteranceId.startsWith("talk:$currentSpeechGen:")) finishSpeak(false)
        }
    }

    private fun finishSpeak(ok: Boolean) {
        val cont = speakCont
        speakCont = null
        if (cont != null && cont.isActive) {
            cont.resume(ok)
        }
    }

    override fun start() {
        if (closed || started) return
        started = true
        ensureRunning()
    }

    override fun onForeground(active: Boolean) {
        if (closed) return
        foreground = active
        if (!active) {
            if (loopJob?.isActive == true) pauseNow()
        } else {
            ensureRunning()
        }
    }

    override fun pauseByUser() {
        if (closed) return
        if (_state.value.phase == TalkPhase.Error) return
        userPaused = true
        pauseNow()
    }

    override fun resumeByUser() {
        if (closed) return
        if (_state.value.phase == TalkPhase.Error) {
            userPaused = false
            retry()
            return
        }
        userPaused = false
        ensureRunning()
    }

    override fun retry() {
        if (closed) return
        userPaused = false
        _state.value = TalkUi(phase = TalkPhase.Preparing, status = "กำลังลองใหม่…")
        ensureRunning()
    }

    private fun ensureRunning() {
        if (closed || !started || !foreground || userPaused) return
        if (_state.value.phase == TalkPhase.Error) return
        if (loopJob?.isActive == true) return
        loopJob = scope.launch {
            try {
                conversationLoop()
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                if (!closed) fail("เกิดข้อผิดพลาด: ${t.message ?: t.javaClass.simpleName}")
            }
        }
    }

    private fun pauseNow() {
        if (closed) return
        loopJob?.cancel()
        loopJob = null
        stopSpeaking()
        cancelRecognizer()
        _state.update {
            it.copy(
                phase = TalkPhase.Paused,
                status = "หยุดชั่วคราว — แตะ “เล่นต่อ” เพื่อคุยต่อ",
                error = "",
            )
        }
    }

    private fun fail(message: String) {
        if (closed) return
        log("fail: $message")
        stopSpeaking()
        cancelRecognizer()
        _state.update {
            it.copy(
                phase = TalkPhase.Error,
                status = "หยุดชั่วคราวเพราะข้อผิดพลาด",
                error = message,
            )
        }
    }

    override fun close() {
        if (closed) return
        closed = true
        loopJob?.cancel()
        loopJob = null
        stopSpeaking()
        cancelRecognizer()
        runCatching { tts?.stop() }
        runCatching { tts?.shutdown() }
        tts = null
        ttsReady = false
        scope.cancel()
    }

    // ---------------------------------------------------------------------------------------------
    // Conversation state machine
    // ---------------------------------------------------------------------------------------------

    private suspend fun conversationLoop() {
        _state.value = TalkUi(phase = TalkPhase.Preparing, status = "กำลังเตรียมเสียงอ่าน…")
        if (!initTts()) {
            fail("เปิดระบบอ่านออกเสียง (Text-to-Speech) ไม่ได้ — ตรวจการตั้งค่าภาษา/เสียงของเครื่องแล้วลองใหม่")
            return
        }
        ensureTalkJs()

        val readyDeadline = SystemClock.elapsedRealtime() + 12_000L
        while (!closed && viewAlive.get()) {
            val st = fetchState()
            if (st != null && st.optBoolean("editorReady", false)) break
            if (SystemClock.elapsedRealtime() > readyDeadline) {
                fail("ไม่พบช่องพิมพ์แชท — เปิดหน้าแชทก่อนใช้โหมดพูดคุย")
                return
            }
            delay(350)
        }

        while (!closed && viewAlive.get()) {
            val st = fetchState()
            if (st == null) {
                delay(400)
                continue
            }
            if (!st.optBoolean("ok", true)) {
                fail("หน้าแชทมีปัญหา: ${st.optString("error")}")
                return
            }
            if (!st.optBoolean("editorReady", false)) {
                delay(400)
                continue
            }
            val busy = st.optBoolean("busy", false)
            val key = st.optString("assistantKey", "")
            val text = st.optString("assistantText", "")
            if (busy) {
                _state.update {
                    if (it.phase == TalkPhase.Thinking || it.phase == TalkPhase.Listening) {
                        it.copy(phase = TalkPhase.Thinking, status = "AI กำลังทำงาน — รอคำตอบ…")
                    } else it
                }
                delay(450)
                continue
            }
            if (text.isNotBlank() && key.isNotEmpty() && key != lastSpokenKey) {
                _state.value = TalkUi(
                    phase = TalkPhase.Reading,
                    status = "กำลังอ่านคำตอบ…",
                    answer = preview(text),
                )
                val ok = speak(speechText(text))
                if (closed) return
                if (!ok) {
                    if (_state.value.phase != TalkPhase.Error) {
                        fail("อ่านออกเสียงไม่สำเร็จ — ลองกดลองใหม่อีกครั้ง")
                    }
                    return
                }
                lastSpokenKey = key
                if (!awaitUserAndReply()) return
                continue
            }
            // Nothing new to read: listen for the user's next spoken turn.
            if (!awaitUserAndReply()) return
        }
    }

    private suspend fun awaitUserAndReply(): Boolean {
        val heard = runListenLoop() ?: return false
        return sendAndAwait(heard, lastSpokenKey)
    }

    private suspend fun runListenLoop(): String? {
        _state.update {
            it.copy(
                phase = TalkPhase.Listening,
                status = "กำลังฟังเสียงคุณ… พูดภาษาไทยได้เลย",
                heard = "",
                error = "",
            )
        }
        var busyErrors = 0
        var networkErrors = 0
        while (!closed && viewAlive.get()) {
            when (val out = recognizeOnce()) {
                is AsrOutcome.Text -> {
                    val text = out.text.trim()
                    if (text.isNotEmpty()) {
                        _state.update {
                            it.copy(phase = TalkPhase.Thinking, status = "ได้ยินแล้ว — กำลังส่งข้อความ…", heard = text)
                        }
                        return text
                    }
                    delay(180)
                }
                is AsrOutcome.Retry -> {
                    val code = out.code
                    if (code == 8) {
                        busyErrors++
                        if (busyErrors > 4) {
                            fail("ตัวถอดเสียงยังไม่พร้อม (busy) — ปิดแอปอื่นที่ใช้ไมค์แล้วลองใหม่")
                            return null
                        }
                    } else {
                        busyErrors = 0
                    }
                    if (code == 11) {
                        networkErrors++
                        if (networkErrors > 4) {
                            fail("บริการถอดเสียงขาดการเชื่อมต่อ — ตรวจอินเทอร์เน็ตหรือเปิดใช้โหมดถอดเสียงในเครื่อง")
                            return null
                        }
                    } else {
                        networkErrors = 0
                    }
                    delay(if (code == 8) 650L else if (code == 11) 600L else 180L)
                }
                is AsrOutcome.Fatal -> {
                    fail(out.message)
                    return null
                }
            }
        }
        return null
    }

    private suspend fun sendAndAwait(text: String, baselineKey: String): Boolean {
        _state.update {
            it.copy(phase = TalkPhase.Thinking, status = "กำลังส่งข้อความ…", heard = text, error = "")
        }
        val before = fetchState()
        val baselineUser = before?.optInt("userCount", 0) ?: 0
        val quoted = JSONObject.quote(text)
        var sentAt = 0L
        val sendDeadline = SystemClock.elapsedRealtime() + 8_000L
        while (!closed && viewAlive.get() && SystemClock.elapsedRealtime() <= sendDeadline) {
            val st = fetchState()
            if (st != null && st.optBoolean("editorReady", false) &&
                st.optBoolean("submitReady", false) && !st.optBoolean("busy", false)
            ) {
                val raw = withTimeoutOrNull(2_500L) {
                    evalJs("(typeof window.ocTalkSend === 'function') ? window.ocTalkSend($quoted) : false")
                }
                if (raw == "true") {
                    sentAt = SystemClock.elapsedRealtime()
                    break
                }
            }
            delay(250)
        }
        if (sentAt == 0L) {
            fail("ส่งข้อความเสียงไม่สำเร็จ (ไม่พบช่องพิมพ์/ปุ่มส่ง หรือหน้าแชทไม่พร้อม)")
            return false
        }
        _state.update { it.copy(phase = TalkPhase.Thinking, status = "กำลังรอ AI ตอบ…") }

        var sawActivity = false
        var stableKey = ""
        var stableCount = 0
        var lastUiTick = 0L
        while (!closed && viewAlive.get()) {
            val now = SystemClock.elapsedRealtime()
            if (now - sentAt > 300_000L) {
                fail("รอคำตอบนานเกิน 5 นาที — หยุดโหมดพูดคุย")
                return false
            }
            val st = fetchState()
            if (st == null) {
                delay(400)
                continue
            }
            if (!st.optBoolean("ok", true)) {
                fail("หน้าแชทมีปัญหา: ${st.optString("error")}")
                return false
            }
            val busy = st.optBoolean("busy", false)
            val key = st.optString("assistantKey", "")
            val resp = st.optString("assistantText", "")
            val userCount = st.optInt("userCount", 0)
            if (busy || userCount > baselineUser || (key.isNotEmpty() && key != baselineKey)) {
                sawActivity = true
            }
            if (!busy && sawActivity && key.isNotEmpty() && key != baselineKey && resp.isNotBlank()) {
                if (key == stableKey) stableCount++ else {
                    stableKey = key
                    stableCount = 1
                }
                if (stableCount >= 4) return true
            } else {
                stableKey = ""
                stableCount = 0
            }
            if (now - lastUiTick >= 1_000L) {
                lastUiTick = now
                val secs = ((now - sentAt) / 1_000L).toInt()
                _state.update {
                    if (it.phase == TalkPhase.Thinking) {
                        it.copy(
                            status = if (busy || sawActivity) "AI กำลังตอบ… ($secs วิ)"
                            else "กำลังรอ AI เริ่มตอบ… ($secs วิ)",
                        )
                    } else it
                }
            }
            delay(400)
        }
        return false
    }

    // ---------------------------------------------------------------------------------------------
    // Text-to-Speech
    // ---------------------------------------------------------------------------------------------

    private suspend fun initTts(): Boolean {
        if (ttsReady && tts != null) return true
        runCatching { tts?.shutdown() }
        tts = null
        ttsReady = false
        val ok = withTimeoutOrNull(6_000L) {
            suspendCancellableCoroutine<Boolean> { cont ->
                val engine = TextToSpeech(appContext) { status ->
                    val ready = status == TextToSpeech.SUCCESS
                    val current = tts
                    if (ready && current != null) {
                        val lang = runCatching { current.setLanguage(Locale("th", "TH")) }
                            .getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED)
                        if (lang == TextToSpeech.LANG_MISSING_DATA || lang == TextToSpeech.LANG_NOT_SUPPORTED) {
                            runCatching { current.setLanguage(Locale.getDefault()) }
                        }
                        runCatching { current.setSpeechRate(1.02f) }
                        runCatching { current.setOnUtteranceProgressListener(ttsListener) }
                    }
                    ttsReady = ready && current != null
                    if (cont.isActive) cont.resume(ttsReady)
                }
                tts = engine
                cont.invokeOnCancellation {
                    runCatching { engine.shutdown() }
                    if (tts === engine) tts = null
                    ttsReady = false
                }
            }
        } ?: false
        if (!ok) {
            runCatching { tts?.shutdown() }
            tts = null
            ttsReady = false
        }
        return ok && ttsReady
    }

    private fun splitSpeech(text: String, maxLen: Int): List<String> {
        if (text.length <= maxLen) return listOf(text)
        val chunks = ArrayList<String>()
        var rest = text
        while (rest.length > maxLen) {
            var cut = rest.lastIndexOfAny(charArrayOf('\n', '。', '！', '？', '!', '?', '.', ' ', '，', ','), maxLen)
            if (cut < maxLen / 2) cut = maxLen
            val part = rest.substring(0, cut).trim()
            if (part.isNotEmpty()) chunks.add(part)
            rest = rest.substring(cut).trimStart()
        }
        if (rest.isNotEmpty()) chunks.add(rest)
        return chunks
    }

    private suspend fun speak(text: String): Boolean {
        val engine = tts ?: return false
        if (!ttsReady) return false
        val chunks = splitSpeech(text, 3_400)
        if (chunks.isEmpty()) return true
        return suspendCancellableCoroutine { cont ->
            if (closed) {
                cont.resume(false)
                return@suspendCancellableCoroutine
            }
            currentSpeechGen += 1
            val gen = currentSpeechGen
            speakCont = cont
            lastUtteranceId = "talk:$gen:${chunks.lastIndex}"
            cont.invokeOnCancellation {
                if (gen == currentSpeechGen) {
                    speakCont = null
                    lastUtteranceId = null
                    runCatching { engine.stop() }
                }
            }
            for ((index, chunk) in chunks.withIndex()) {
                val id = "talk:$gen:$index"
                val mode = if (index == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
                val result = runCatching { engine.speak(chunk, mode, null, id) }
                    .getOrDefault(TextToSpeech.ERROR)
                if (result == TextToSpeech.ERROR) {
                    if (gen == currentSpeechGen) {
                        speakCont = null
                        lastUtteranceId = null
                        if (cont.isActive) cont.resume(false)
                    }
                    return@suspendCancellableCoroutine
                }
            }
        }
    }

    private fun stopSpeaking() {
        currentSpeechGen += 1
        lastUtteranceId = null
        val cont = speakCont
        speakCont = null
        if (cont != null && cont.isActive) cont.cancel()
        runCatching { tts?.stop() }
    }

    private fun speechText(raw: String): String {
        var s = raw.replace(Regex("```[\\s\\S]*?```"), " (มีโค้ดในคำตอบ) ")
        s = s.replace(Regex("`([^`]+)`"), "$1")
        s = s.replace(Regex("!?\\[([^\\]]+)\\]\\([^)]*\\)"), "$1")
        s = s.replace(Regex("[#*_>~|]+"), " ")
        s = s.replace(Regex("\\s+"), " ").trim()
        if (s.isEmpty()) return "มีคำตอบใหม่แต่ไม่มีข้อความให้อ่าน"
        return if (s.length > 8_000) {
            s.take(8_000) + " ... คำตอบยาวเกินไป อ่านเฉพาะตอนต้น"
        } else s
    }

    // ---------------------------------------------------------------------------------------------
    // Speech recognition (one turn at a time, recognizer destroyed while TTS speaks)
    // ---------------------------------------------------------------------------------------------

    private fun cancelRecognizer() {
        val recognizer = activeRecognizer
        activeRecognizer = null
        if (recognizer != null) {
            runCatching { recognizer.cancel() }
            runCatching { recognizer.destroy() }
        }
    }

    private fun createRecognizer(): SpeechRecognizer? {
        val local = localVoice(appContext)
        if (local && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (SpeechRecognizer.isOnDeviceRecognitionAvailable(appContext)) {
                runCatching { return SpeechRecognizer.createOnDeviceSpeechRecognizer(appContext) }
            }
        }
        if (SpeechRecognizer.isRecognitionAvailable(appContext)) {
            return runCatching { SpeechRecognizer.createSpeechRecognizer(appContext) }.getOrNull()
        }
        return null
    }

    private suspend fun recognizeOnce(): AsrOutcome = suspendCancellableCoroutine { cont ->
        if (closed || !viewAlive.get()) {
            cont.resume(AsrOutcome.Fatal("ปิดโหมดพูดคุยแล้ว"))
            return@suspendCancellableCoroutine
        }
        val recognizer = createRecognizer()
        if (recognizer == null) {
            cont.resume(AsrOutcome.Fatal("ไม่พบบริการถอดเสียงในเครื่อง — ติดตั้ง/เปิดบริการSpeech Recognition"))
            return@suspendCancellableCoroutine
        }
        activeRecognizer = recognizer
        var finished = false

        fun finish(outcome: AsrOutcome) {
            if (finished) return
            finished = true
            if (activeRecognizer === recognizer) activeRecognizer = null
            runCatching { recognizer.cancel() }
            runCatching { recognizer.destroy() }
            if (cont.isActive) cont.resume(outcome)
        }

        cont.invokeOnCancellation {
            finished = true
            if (activeRecognizer === recognizer) activeRecognizer = null
            runCatching { recognizer.cancel() }
            runCatching { recognizer.destroy() }
        }

        recognizer.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                if (closed) return
                _state.update {
                    if (it.phase == TalkPhase.Listening) it.copy(status = "กำลังฟังเสียงคุณ… พูดภาษาไทยได้เลย")
                    else it
                }
            }

            override fun onBeginningOfSpeech() {}

            override fun onRmsChanged(rmsdB: Float) {}

            override fun onBufferReceived(buffer: ByteArray?) {}

            override fun onEndOfSpeech() {
                if (closed) return
                _state.update {
                    if (it.phase == TalkPhase.Listening) it.copy(status = "กำลังถอดเสียง…")
                    else it
                }
            }

            override fun onError(error: Int) {
                if (closed) return
                log("speech error $error")
                when (error) {
                    SpeechRecognizer.ERROR_NO_MATCH,
                    SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> finish(AsrOutcome.Retry(error))
                    SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> finish(AsrOutcome.Retry(error))
                    11 -> finish(AsrOutcome.Retry(error))
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS ->
                        finish(AsrOutcome.Fatal("ต้องอนุญาตไมโครโฟนก่อนใช้โหมดพูดคุย"))
                    SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED,
                    SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE ->
                        finish(AsrOutcome.Fatal("ไม่พบชุดภาษาไทยสำหรับถอดเสียง — ตรวจการตั้งค่าภาษาเสียงของเครื่อง"))
                    else -> finish(AsrOutcome.Fatal("ถอดเสียงไม่ได้ ($error) — ตรวจบริการเสียงของระบบ"))
                }
            }

            override fun onResults(results: Bundle?) {
                if (closed) return
                val words = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull { !it.isNullOrBlank() }?.trim().orEmpty()
                if (words.isBlank()) {
                    finish(AsrOutcome.Retry(7))
                } else {
                    finish(AsrOutcome.Text(words))
                }
            }

            override fun onPartialResults(partialResults: Bundle?) {
                if (closed) return
                val text = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull { !it.isNullOrBlank() }?.trim().orEmpty()
                if (text.isNotBlank()) {
                    _state.update {
                        if (it.phase == TalkPhase.Listening || it.phase == TalkPhase.Thinking) {
                            it.copy(heard = text.take(300), phase = TalkPhase.Listening, status = "กำลังฟังเสียงคุณ…")
                        } else it
                    }
                }
            }

            override fun onEvent(eventType: Int, params: Bundle?) {}
        })

        try {
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "th-TH")
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "th-TH")
                .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, localVoice(appContext))
                .putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, appContext.packageName)
            recognizer.startListening(intent)
        } catch (t: Throwable) {
            finish(AsrOutcome.Fatal("เริ่มไมค์ไม่ได้: ${t.message ?: t.javaClass.simpleName}"))
        }
    }

    // ---------------------------------------------------------------------------------------------
    // WebView bridge
    // ---------------------------------------------------------------------------------------------

    private suspend fun evalJs(script: String): String? = suspendCancellableCoroutine { cont ->
        if (closed || !viewAlive.get()) {
            cont.resume(null)
            return@suspendCancellableCoroutine
        }
        try {
            view.evaluateJavascript(script) { value ->
                if (cont.isActive) cont.resume(value)
            }
        } catch (t: Throwable) {
            if (cont.isActive) cont.resume(null)
        }
    }

    private suspend fun ensureTalkJs() {
        val has = withTimeoutOrNull(2_000L) {
            evalJs("(typeof window.ocTalkState === 'function')")
        } == "true"
        if (has) return
        val script = withContext(Dispatchers.IO) {
            runCatching {
                appContext.assets.open("chat-talk.js").bufferedReader().use { it.readText() }
            }.getOrDefault("")
        }
        if (script.isNotEmpty()) {
            withTimeoutOrNull(2_500L) { evalJs(script) }
            delay(120)
        }
    }

    private suspend fun fetchState(): JSONObject? {
        var raw = withTimeoutOrNull(2_500L) {
            evalJs("(typeof window.ocTalkState === 'function') ? window.ocTalkState() : null")
        }
        if (raw == null || raw == "null") {
            ensureTalkJs()
            raw = withTimeoutOrNull(2_500L) {
                evalJs("(typeof window.ocTalkState === 'function') ? window.ocTalkState() : null")
            }
        }
        if (raw == null || raw == "null") return null
        return runCatching { JSONObject(raw) }.getOrNull()
    }

    private fun preview(text: String): String = text.replace(Regex("\\s+"), " ").trim().take(220)

    private fun log(message: String) {
        runCatching { Log.d("OcVoiceTalk", message) }
    }
}

@Composable
fun TalkPanel(view: WebView, viewAlive: AtomicBoolean, onClose: () -> Unit) {
    val context = LocalContext.current
    val appContext = context.applicationContext
    val lifecycleOwner = LocalLifecycleOwner.current
    var micGranted by remember {
        mutableStateOf(
            context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        )
    }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        micGranted = it
    }
    LaunchedEffect(Unit) {
        if (!micGranted) permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
    }

    var backend by remember { mutableStateOf(GeminiLivePrefs.backend(appContext)) }
    var apiKey by remember { mutableStateOf(GeminiLivePrefs.apiKey(appContext)) }
    var model by remember { mutableStateOf(GeminiLivePrefs.model(appContext)) }
    var keyDraft by remember { mutableStateOf(apiKey) }
    var modelDraft by remember { mutableStateOf(model) }
    var editingKey by remember { mutableStateOf(apiKey.isBlank()) }

    fun saveGeminiSettings() {
        val cleanKey = keyDraft.trim()
        if (cleanKey.isEmpty()) return
        val cleanModel = modelDraft.trim().removePrefix("models/")
            .ifBlank { GeminiLivePrefs.DEFAULT_MODEL }
        GeminiLivePrefs.setApiKey(appContext, cleanKey)
        GeminiLivePrefs.setModel(appContext, cleanModel)
        apiKey = cleanKey
        model = cleanModel
        keyDraft = cleanKey
        modelDraft = cleanModel
        editingKey = false
    }

    val controller: VoiceTalkSession? = remember(view, micGranted, backend, apiKey, model) {
        if (!micGranted) {
            null
        } else if (backend == GeminiLivePrefs.BACKEND_GEMINI) {
            if (apiKey.isNotBlank()) GeminiLiveController(appContext, apiKey, model) else null
        } else {
            TalkController(appContext, view, viewAlive)
        }
    }
    val fallbackMessage = when {
        !micGranted -> "ต้องอนุญาตไมโครโฟนก่อนใช้โหมดพูดคุย"
        backend == GeminiLivePrefs.BACKEND_GEMINI && apiKey.isBlank() ->
            "ใส่ Gemini API Key เพื่อเริ่มคุยกับ Gemini Live"
        else -> "กำลังเตรียมโหมดพูดคุย…"
    }
    val fallbackFlow = remember(fallbackMessage) {
        MutableStateFlow(TalkUi(phase = TalkPhase.Preparing, status = fallbackMessage))
    }
    val stateFlow = controller?.state ?: fallbackFlow
    val ui by stateFlow.collectAsState()

    DisposableEffect(controller, lifecycleOwner) {
        if (controller == null) {
            onDispose { }
        } else {
            val observer = LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_START -> controller.onForeground(true)
                    Lifecycle.Event.ON_STOP -> controller.onForeground(false)
                    else -> {}
                }
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            controller.onForeground(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
            controller.start()
            onDispose {
                lifecycleOwner.lifecycle.removeObserver(observer)
                controller.close()
            }
        }
    }

    BackHandler { onClose() }

    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Box(
            modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 18.dp),
            contentAlignment = Alignment.BottomCenter,
        ) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = Pal.bgDeep,
                contentColor = Pal.text,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, Pal.border),
                shadowElevation = 12.dp,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(14.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TextButton(onClick = {
                            if (backend != GeminiLivePrefs.BACKEND_ANDROID) {
                                backend = GeminiLivePrefs.BACKEND_ANDROID
                                GeminiLivePrefs.setBackend(appContext, GeminiLivePrefs.BACKEND_ANDROID)
                                editingKey = false
                            }
                        }) {
                            Text(
                                "Android ฟรี",
                                color = if (backend == GeminiLivePrefs.BACKEND_ANDROID) Pal.accent else Pal.muted,
                                fontSize = 11.sp,
                                fontWeight = if (backend == GeminiLivePrefs.BACKEND_ANDROID) FontWeight.Bold else FontWeight.Normal,
                            )
                        }
                        TextButton(onClick = {
                            if (backend != GeminiLivePrefs.BACKEND_GEMINI) {
                                backend = GeminiLivePrefs.BACKEND_GEMINI
                                GeminiLivePrefs.setBackend(appContext, GeminiLivePrefs.BACKEND_GEMINI)
                                keyDraft = apiKey
                                modelDraft = model
                                editingKey = apiKey.isBlank()
                            }
                        }) {
                            Text(
                                "Gemini 4 Live",
                                color = if (backend == GeminiLivePrefs.BACKEND_GEMINI) Pal.accent else Pal.muted,
                                fontSize = 11.sp,
                                fontWeight = if (backend == GeminiLivePrefs.BACKEND_GEMINI) FontWeight.Bold else FontWeight.Normal,
                            )
                        }
                        Spacer(Modifier.weight(1f))
                        if (backend == GeminiLivePrefs.BACKEND_GEMINI && apiKey.isNotBlank() && !editingKey) {
                            TextButton(onClick = {
                                keyDraft = apiKey
                                modelDraft = model
                                editingKey = true
                            }) {
                                Text("⚙ คีย์/รุ่น", color = Pal.muted, fontSize = 10.sp)
                            }
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("🎙 พูดคุยกับ AI", color = Pal.text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            phaseLabel(ui.phase, micGranted),
                            color = phaseColor(ui.phase, micGranted),
                            fontSize = 11.sp,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = onClose) {
                            Text("✕ ปิด", color = Pal.muted, fontSize = 12.sp)
                        }
                    }

                    if (controller == null) {
                        Spacer(Modifier.height(6.dp))
                        if (micGranted && backend == GeminiLivePrefs.BACKEND_GEMINI) {
                            GeminiKeyForm(
                                keyDraft = keyDraft,
                                modelDraft = modelDraft,
                                onKeyChange = { keyDraft = it },
                                onModelChange = { modelDraft = it },
                                onSave = { saveGeminiSettings() },
                                onCancel = null,
                            )
                        } else {
                            Text(
                                if (micGranted) "กำลังเตรียมโหมดพูดคุย…" else "ต้องอนุญาตไมโครโฟนก่อน ระบบจึงจะฟังเสียงคุณได้",
                                color = Pal.text,
                                fontSize = 13.sp,
                            )
                            Spacer(Modifier.height(10.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = { permissionLauncher.launch(Manifest.permission.RECORD_AUDIO) },
                                    colors = ButtonDefaults.buttonColors(containerColor = Pal.accent, contentColor = Color(0xFF0A0A0A)),
                                ) {
                                    Text("ขออนุญาตไมโครโฟน", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                }
                                TextButton(onClick = onClose) { Text("ปิด", color = Pal.muted) }
                            }
                        }
                    } else {
                        Spacer(Modifier.height(6.dp))
                        if (backend == GeminiLivePrefs.BACKEND_GEMINI && editingKey) {
                            GeminiKeyForm(
                                keyDraft = keyDraft,
                                modelDraft = modelDraft,
                                onKeyChange = { keyDraft = it },
                                onModelChange = { modelDraft = it },
                                onSave = { saveGeminiSettings() },
                                onCancel = if (apiKey.isNotBlank()) {
                                    {
                                        keyDraft = apiKey
                                        modelDraft = model
                                        editingKey = false
                                    }
                                } else null,
                            )
                            Spacer(Modifier.height(8.dp))
                        }
                        Text(ui.status, color = phaseColor(ui.phase, true), fontSize = 12.sp)
                        if (ui.error.isNotBlank()) {
                            Spacer(Modifier.height(8.dp))
                            Surface(
                                color = Pal.danger.copy(alpha = 0.14f),
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(1.dp, Pal.danger.copy(alpha = 0.5f)),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    ui.error,
                                    color = Pal.danger,
                                    fontSize = 12.sp,
                                    modifier = Modifier.padding(8.dp),
                                )
                            }
                        }
                        if (ui.heard.isNotBlank()) {
                            Spacer(Modifier.height(8.dp))
                            Text("เสียงที่ได้ยิน", color = Pal.faint, fontSize = 10.sp)
                            Text(
                                ui.heard,
                                color = Pal.text,
                                fontSize = 13.sp,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        } else if (ui.phase == TalkPhase.Listening) {
                            Spacer(Modifier.height(8.dp))
                            Text(
                                "🎤 กำลังเปิดไมค์ฟัง… พูดเป็นภาษาไทยได้เลย",
                                color = Pal.accent,
                                fontSize = 13.sp,
                            )
                        }
                        if (ui.answer.isNotBlank()) {
                            Spacer(Modifier.height(8.dp))
                            Text("คำตอบล่าสุดที่อ่านออกเสียงแล้ว", color = Pal.faint, fontSize = 10.sp)
                            Text(
                                ui.answer,
                                color = Pal.muted,
                                fontSize = 12.sp,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            when (ui.phase) {
                                TalkPhase.Error -> {
                                    Button(
                                        onClick = { controller.retry() },
                                        colors = ButtonDefaults.buttonColors(containerColor = Pal.accent, contentColor = Color(0xFF0A0A0A)),
                                    ) { Text("ลองใหม่", fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                                }
                                TalkPhase.Paused -> {
                                    Button(
                                        onClick = { controller.resumeByUser() },
                                        colors = ButtonDefaults.buttonColors(containerColor = Pal.accent, contentColor = Color(0xFF0A0A0A)),
                                    ) { Text("▶ เล่นต่อ", fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                                }
                                else -> {
                                    var manualPaused by remember { mutableStateOf(false) }
                                    TextButton(onClick = {
                                        if (manualPaused) {
                                            manualPaused = false
                                            controller.resumeByUser()
                                        } else {
                                            manualPaused = true
                                            controller.pauseByUser()
                                        }
                                    }) {
                                        Text(
                                            if (manualPaused) "▶ เล่นต่อ" else "⏸ หยุดชั่วคราว",
                                            color = Pal.accent,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold,
                                        )
                                    }
                                }
                            }
                            Spacer(Modifier.weight(1f))
                            TextButton(onClick = onClose) { Text("ปิด", color = Pal.muted, fontSize = 12.sp) }
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            if (backend == GeminiLivePrefs.BACKEND_GEMINI) {
                                "Gemini Live คุยเสียงสองทางกับ Gemini โดยตรง (ไม่ผ่านเอเจนต์/บริบทแชตของ OpenCode) · ใช้ไมค์และลำโพงพร้อมตัดเสียงสะท้อน และเก็บคีย์ไว้ในเครื่องเท่านั้น"
                            } else {
                                "อ่านคำตอบด้วยเสียงไทย แล้วค่อยเปิดไมค์ฟังหลังอ่านจบ (ไม่ฟังเสียงตัวเอง) · ระบบถอดเสียงของ Android ไม่สามารถแยกเจ้าของเสียงจากคนอื่นได้ จึงฟังเฉพาะช่วงที่คุณพูดคนเดียว"
                            },
                            color = Pal.faint,
                            fontSize = 10.sp,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun GeminiKeyForm(
    keyDraft: String,
    modelDraft: String,
    onKeyChange: (String) -> Unit,
    onModelChange: (String) -> Unit,
    onSave: () -> Unit,
    onCancel: (() -> Unit)?,
) {
    Text(
        "ใช้ Gemini API Key ของคุณกับ Gemini Live โดยตรง — คีย์เก็บใน private storage ของแอป",
        color = Pal.text,
        fontSize = 12.sp,
    )
    Spacer(Modifier.height(8.dp))
    OutlinedTextField(
        value = keyDraft,
        onValueChange = onKeyChange,
        label = { Text("Gemini API Key", fontSize = 11.sp) },
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        modifier = Modifier.fillMaxWidth(),
    )
    Spacer(Modifier.height(6.dp))
    OutlinedTextField(
        value = modelDraft,
        onValueChange = onModelChange,
        label = { Text("โมเดล (ค่าเริ่มต้น ${GeminiLivePrefs.DEFAULT_MODEL})", fontSize = 11.sp) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
    Spacer(Modifier.height(8.dp))
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Button(
            onClick = onSave,
            enabled = keyDraft.trim().isNotEmpty(),
            colors = ButtonDefaults.buttonColors(containerColor = Pal.accent, contentColor = Color(0xFF0A0A0A)),
        ) {
            Text("บันทึกแล้วเชื่อมต่อ", fontSize = 12.sp, fontWeight = FontWeight.Bold)
        }
        val cancel = onCancel
        if (cancel != null) {
            TextButton(onClick = cancel) { Text("ยกเลิก", color = Pal.muted, fontSize = 12.sp) }
        }
    }
    Spacer(Modifier.height(4.dp))
    Text(
        "คีย์ถูกส่งตรงไปยัง Google Generative Language API ผ่าน WSS เท่านั้น ไม่ถูกพิมพ์ในบันทึกระบบ",
        color = Pal.faint,
        fontSize = 10.sp,
    )
}

private fun phaseLabel(phase: TalkPhase, micGranted: Boolean): String {
    if (!micGranted) return "รออนุญาตไมค์"
    return when (phase) {
        TalkPhase.Preparing -> "กำลังเตรียม"
        TalkPhase.Reading -> "กำลังอ่าน"
        TalkPhase.Listening -> "กำลังฟัง"
        TalkPhase.Thinking -> "กำลังคิด/ส่ง"
        TalkPhase.Paused -> "หยุดชั่วคราว"
        TalkPhase.Error -> "มีข้อผิดพลาด"
    }
}

private fun phaseColor(phase: TalkPhase, micGranted: Boolean): Color {
    if (!micGranted) return Pal.warning
    return when (phase) {
        TalkPhase.Reading -> Pal.accent
        TalkPhase.Listening -> Pal.success
        TalkPhase.Thinking, TalkPhase.Preparing -> Pal.warning
        TalkPhase.Paused -> Pal.muted
        TalkPhase.Error -> Pal.danger
    }
}
