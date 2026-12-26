package ai.opencode.infinite.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Base64
import android.util.Log
import androidx.core.content.ContextCompat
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
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume

/** Persistent settings for the optional direct Gemini Live voice backend. */
object GeminiLivePrefs {
    const val BACKEND_ANDROID = "android"
    const val BACKEND_GEMINI = "gemini"
    const val DEFAULT_MODEL = "gemini-4-live"
    private const val PREFS = "voice_talk"
    private const val KEY_BACKEND = "backend"
    private const val KEY_API = "gemini_api_key"
    private const val KEY_MODEL = "gemini_model"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun backend(context: Context): String {
        val value = prefs(context).getString(KEY_BACKEND, BACKEND_ANDROID)
        return if (value == BACKEND_GEMINI) BACKEND_GEMINI else BACKEND_ANDROID
    }

    fun setBackend(context: Context, backend: String) {
        prefs(context).edit()
            .putString(KEY_BACKEND, if (backend == BACKEND_GEMINI) BACKEND_GEMINI else BACKEND_ANDROID)
            .apply()
    }

    fun apiKey(context: Context): String = prefs(context).getString(KEY_API, "").orEmpty().trim()

    fun setApiKey(context: Context, key: String) {
        prefs(context).edit().putString(KEY_API, key.trim()).apply()
    }

    fun model(context: Context): String {
        val value = prefs(context).getString(KEY_MODEL, DEFAULT_MODEL).orEmpty().trim()
        return value.ifEmpty { DEFAULT_MODEL }
    }

    fun setModel(context: Context, model: String) {
        val value = model.trim().removePrefix("models/").ifEmpty { DEFAULT_MODEL }
        prefs(context).edit().putString(KEY_MODEL, value).apply()
    }
}

private val geminiHttpClient: OkHttpClient by lazy {
    OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .pingInterval(20, TimeUnit.SECONDS)
        .build()
}

private sealed interface GeminiConnectResult {
    object Ready : GeminiConnectResult
    data class Next(val message: String) : GeminiConnectResult
    data class Fatal(val message: String) : GeminiConnectResult
}

/**
 * Direct Gemini Live two-way voice conversation over Bidi WebSocket.
 *
 * Microphone audio is streamed as 16 kHz mono 16-bit PCM inside `realtimeInput`; model audio is
 * received as 24 kHz mono 16-bit PCM inside `serverContent.modelTurn` and played through a small
 * streaming AudioTrack queue. Uses acoustic echo cancellation so speaking while the model talks
 * stays natural (barge-in is handled by Gemini's `interrupted` signal).
 */
class GeminiLiveController(
    appContext: Context,
    private val apiKey: String,
    private val configuredModel: String,
) : VoiceTalkSession {
    private val appContext = appContext.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val _state = MutableStateFlow(
        TalkUi(phase = TalkPhase.Preparing, status = "กำลังเตรียม Gemini Live…")
    )
    override val state: StateFlow<TalkUi> = _state.asStateFlow()

    private var started = false
    private var foreground = false
    private var userPaused = false
    @Volatile
    private var closed = false

    private var connectJob: Job? = null
    private var idleJob: Job? = null
    @Volatile
    private var socket: WebSocket? = null
    private var player: PcmPlayer? = null

    @Volatile
    private var micRunning = false
    @Volatile
    private var audioRecord: AudioRecord? = null
    private var echoCanceler: AcousticEchoCanceler? = null
    private var noiseSuppressor: NoiseSuppressor? = null
    private var micThread: Thread? = null

    private var heardBuf = ""
    private var answerBuf = ""
    private var turnFinished = true

    // -----------------------------------------------------------------------------------------
    // VoiceTalkSession lifecycle
    // -----------------------------------------------------------------------------------------

    override fun start() {
        if (closed || started) return
        started = true
        ensureRunning()
    }

    override fun onForeground(active: Boolean) {
        if (closed) return
        foreground = active
        if (!active) {
            if (socket != null || connectJob?.isActive == true || _state.value.phase == TalkPhase.Listening ||
                _state.value.phase == TalkPhase.Reading || _state.value.phase == TalkPhase.Thinking ||
                _state.value.phase == TalkPhase.Preparing
            ) {
                if (_state.value.phase != TalkPhase.Error) pauseNow()
            }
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

    override fun close() {
        if (closed) return
        closed = true
        connectJob?.cancel()
        connectJob = null
        idleJob?.cancel()
        idleJob = null
        closeSocket()
        stopMic()
        runCatching { player?.release() }
        player = null
        scope.cancel()
    }

    // -----------------------------------------------------------------------------------------
    // Connection state machine
    // -----------------------------------------------------------------------------------------

    private fun ensureRunning() {
        if (closed || !started || !foreground || userPaused) return
        if (_state.value.phase == TalkPhase.Error) return
        if (connectJob?.isActive == true || socket != null) return
        if (!hasMicPermission()) {
            fail("ไม่มีสิทธิ์ไมโครโฟน — อนุญาตไมค์ก่อนใช้ Gemini Live")
            return
        }
        connectJob = scope.launch {
            try {
                runGeminiLoop()
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                if (!closed) fail("เกิดข้อผิดพลาด: ${safeText(t.message ?: t.javaClass.simpleName)}", fromLoop = true)
            }
        }
    }

    private suspend fun runGeminiLoop() {
        val models = candidateModels()
        var lastMessage = "เชื่อมต่อ Gemini Live ไม่ได้"
        for ((index, model) in models.withIndex()) {
            if (closed || userPaused || !foreground) return
            val status = if (index == 0) {
                "กำลังเชื่อมต่อ Gemini Live ($model)…"
            } else {
                "ลองรุ่นสำรอง Gemini Live ($model)…"
            }
            _state.update {
                it.copy(phase = TalkPhase.Preparing, status = status, error = "")
            }
            when (val result = connectModel(model)) {
                GeminiConnectResult.Ready -> {
                    log("connected model=$model")
                    return
                }
                is GeminiConnectResult.Next -> {
                    lastMessage = result.message
                    log("next model after: ${result.message}")
                    delay(250L)
                }
                is GeminiConnectResult.Fatal -> {
                    fail(result.message, fromLoop = true)
                    return
                }
            }
        }
        fail(lastMessage.ifBlank { "เชื่อมต่อ Gemini Live ไม่ได้" }, fromLoop = true)
    }

    private fun candidateModels(): List<String> {
        val configured = configuredModel.trim().removePrefix("models/").ifEmpty { GeminiLivePrefs.DEFAULT_MODEL }
        val defaults = listOf(
            "gemini-4-live",
            "gemini-live-1",
            "gemini-3.8-live",
            "gemini-2.5-flash-native-audio-preview-12-2025",
            "gemini-2.5-flash-native-audio-preview-09-2025",
        )
        return listOf(configured) + defaults.filter { it != configured }
    }

    private suspend fun connectModel(model: String): GeminiConnectResult {
        val url = buildWebSocketUrl()
        val request = Request.Builder().url(url).build()
        return withTimeoutOrNull(14_000L) {
            suspendCancellableCoroutine<GeminiConnectResult> { cont ->
                val settled = AtomicBoolean(false)
                val setupDone = AtomicBoolean(false)
                fun finish(result: GeminiConnectResult) {
                    if (!settled.compareAndSet(false, true)) return
                    if (cont.isActive) cont.resume(result)
                }
                val listener = object : WebSocketListener() {
                    override fun onOpen(webSocket: WebSocket, response: Response) {
                        if (!cont.isActive) {
                            runCatching { webSocket.close(1000, "cancelled") }
                            return
                        }
                        val sent = runCatching {
                            webSocket.send(buildSetupPayload(model).toString())
                        }.getOrDefault(false)
                        if (!sent) {
                            finish(GeminiConnectResult.Next("ส่ง setup ให้ Gemini Live ไม่สำเร็จ"))
                            runCatching { webSocket.cancel() }
                        }
                    }

                    override fun onMessage(webSocket: WebSocket, text: String) {
                        val obj = runCatching { JSONObject(text) }.getOrNull() ?: return
                        if (!setupDone.get()) {
                            if (obj.has("setupComplete")) {
                                setupDone.set(true)
                                finish(GeminiConnectResult.Ready)
                                mainHandler.post {
                                    if (!closed && socket === webSocket) startLiveSession(webSocket)
                                }
                                return
                            }
                            val err = obj.optJSONObject("error")
                            if (err != null) {
                                val message = safeText(err.optString("message").ifBlank { "setup ถูกปฏิเสธ" })
                                finish(GeminiConnectResult.Next("Gemini Live setup ถูกปฏิเสธ: $message"))
                            }
                            return
                        }
                        if (socket !== webSocket || closed) return
                        handleServerMessage(webSocket, obj)
                    }

                    override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                        runCatching { webSocket.close(1000, null) }
                    }

                    override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                        if (!setupDone.get()) {
                            finish(classifyClose(code, reason, model))
                            return
                        }
                        if (socket === webSocket && !closed) {
                            mainHandler.post {
                                if (socket === webSocket && !closed) {
                                    fail(classifyClose(code, reason, model).messageOrGeneric("การเชื่อมต่อ Gemini Live ปิดลง (${code})"))
                                }
                            }
                        }
                    }

                    override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                        if (!setupDone.get()) {
                            finish(classifyThrowable(t, response, model))
                            return
                        }
                        if (socket === webSocket && !closed) {
                            mainHandler.post {
                                if (socket === webSocket && !closed) {
                                    fail("การเชื่อมต่อ Gemini Live หลุด: ${safeText(t.message ?: t.javaClass.simpleName)}")
                                }
                            }
                        }
                    }
                }
                val ws = geminiHttpClient.newWebSocket(request, listener)
                socket = ws
                cont.invokeOnCancellation {
                    if (socket === ws) socket = null
                    runCatching { ws.cancel() }
                }
            }
        } ?: run {
            val ws = socket
            socket = null
            runCatching { ws?.cancel() }
            GeminiConnectResult.Next("หมดเวลารอ Gemini Live ตอบรับ setup")
        }
    }

    private fun buildWebSocketUrl(): String {
        val encodedKey = URLEncoder.encode(apiKey, "UTF-8")
        return "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent?key=$encodedKey"
    }

    private fun buildSetupPayload(model: String): JSONObject {
        val generationConfig = JSONObject().apply {
            put("responseModalities", JSONArray().put("AUDIO"))
            put(
                "speechConfig",
                JSONObject()
                    .put("languageCode", "th-TH")
                    .put(
                        "voiceConfig",
                        JSONObject().put(
                            "prebuiltVoiceConfig",
                            JSONObject().put("voiceName", "Aoede"),
                        ),
                    ),
            )
        }
        val systemInstruction = JSONObject().put(
            "parts",
            JSONArray().put(
                JSONObject().put(
                    "text",
                    "คุณคือผู้ช่วยเสียงภาษาไทยที่พูดคุยเป็นธรรมชาติ ตอบสั้น กระชับ เป็นมิตร และตรงประเด็น เหมาะกับการฟังด้วยเสียง หลีกเลี่ยงรายการยาวหรือสัญลักษณ์ markdown",
                )
            ),
        )
        val setup = JSONObject().apply {
            put("model", "models/${model.trim().removePrefix("models/")}")
            put("generationConfig", generationConfig)
            put("systemInstruction", systemInstruction)
            put("inputAudioTranscription", JSONObject())
            put("outputAudioTranscription", JSONObject())
        }
        return JSONObject().put("setup", setup)
    }

    private fun classifyThrowable(t: Throwable, response: Response?, model: String): GeminiConnectResult {
        val raw = t.message ?: t.javaClass.simpleName
        val lower = raw.lowercase(Locale.ROOT)
        val parsedStatus = Regex("was\\s+'(\\d{3})").find(lower)?.groupValues?.getOrNull(1)?.toIntOrNull()
        val code = response?.code ?: parsedStatus
        return when {
            code == 401 || code == 403 || lower.contains("api key") || lower.contains("unauthenticated") ||
                lower.contains("permission denied") || lower.contains("forbidden") -> {
                GeminiConnectResult.Fatal("คีย์ Gemini ไม่ถูกต้องหรือไม่มีสิทธิ์ใช้ Gemini Live (HTTP ${code ?: "?"})")
            }
            code != null && code in 400..499 -> {
                GeminiConnectResult.Next("รุ่น $model ใช้ไม่ได้ (HTTP $code)")
            }
            code != null && code in 500..599 -> {
                GeminiConnectResult.Next("เซิร์ฟเวอร์ Gemini Live ขัดข้องชั่วคราว (HTTP $code)")
            }
            lower.contains("expected http 101") -> {
                GeminiConnectResult.Next("รุ่น $model ไม่รองรับ WebSocket Live บนคีย์นี้")
            }
            else -> {
                GeminiConnectResult.Fatal("เชื่อมต่อ Gemini Live ไม่ได้: ${safeText(raw)}")
            }
        }
    }

    private fun classifyClose(code: Int, reason: String, model: String): GeminiConnectResult {
        val cleanReason = safeText(reason).ifBlank { "ปิดการเชื่อมต่อ" }
        return when (code) {
            1000, 1003, 1007, 1008, 1011, 1012, 1013 -> {
                GeminiConnectResult.Next("$model: $cleanReason (รหัส $code)")
            }
            else -> GeminiConnectResult.Fatal("Gemini Live ปิดการเชื่อมต่อ: $cleanReason (รหัส $code)")
        }
    }

    private fun GeminiConnectResult.messageOrGeneric(fallback: String): String =
        when (this) {
            GeminiConnectResult.Ready -> fallback
            is GeminiConnectResult.Next -> message.ifBlank { fallback }
            is GeminiConnectResult.Fatal -> message.ifBlank { fallback }
        }

    private fun startLiveSession(ws: WebSocket) {
        if (closed || socket !== ws) return
        val p = player ?: PcmPlayer.create()?.also { player = it }
        if (p == null) {
            fail("เปิดลำโพงสำหรับเสียง Gemini Live ไม่ได้")
            return
        }
        if (!startMic(ws)) {
            fail("เปิดไมโครโฟนสำหรับ Gemini Live ไม่ได้")
            return
        }
        heardBuf = ""
        answerBuf = ""
        turnFinished = true
        _state.value = TalkUi(
            phase = TalkPhase.Listening,
            status = "🎧 พร้อมคุยกับ Gemini Live — พูดได้เลย",
        )
    }

    // -----------------------------------------------------------------------------------------
    // Server events
    // -----------------------------------------------------------------------------------------

    private fun handleServerMessage(ws: WebSocket, obj: JSONObject) {
        val err = obj.optJSONObject("error")
        if (err != null) {
            val message = safeText(err.optString("message").ifBlank { "ข้อผิดพลาดจากเซิร์ฟเวอร์" })
            mainHandler.post {
                if (socket === ws && !closed) fail("Gemini Live แจ้งข้อผิดพลาด: $message")
            }
            return
        }
        val content = obj.optJSONObject("serverContent") ?: return
        if (content.optBoolean("interrupted", false)) {
            mainHandler.post {
                if (socket !== ws || closed) return@post
                player?.flush()
                idleJob?.cancel()
                idleJob = null
                turnFinished = true
                _state.update {
                    it.copy(
                        phase = TalkPhase.Listening,
                        status = "🎧 กำลังฟัง… พูดต่อได้เลย",
                    )
                }
            }
            return
        }
        val inputText = content.optJSONObject("inputTranscription")?.optString("text").orEmpty()
        val outputText = content.optJSONObject("outputTranscription")?.optString("text").orEmpty()
        val chunks = ArrayList<ByteArray>()
        val parts = content.optJSONObject("modelTurn")?.optJSONArray("parts")
        if (parts != null) {
            for (i in 0 until parts.length()) {
                val part = parts.optJSONObject(i) ?: continue
                val inline = part.optJSONObject("inlineData") ?: continue
                val mime = inline.optString("mimeType")
                if (!mime.startsWith("audio/pcm", ignoreCase = true)) continue
                val data = inline.optString("data")
                if (data.isEmpty()) continue
                val pcm = runCatching { Base64.decode(data, Base64.DEFAULT) }.getOrNull() ?: continue
                if (pcm.isNotEmpty()) chunks.add(pcm)
            }
        }
        val turnComplete = content.optBoolean("turnComplete", false)

        mainHandler.post {
            if (socket !== ws || closed) return@post
            if (inputText.isNotEmpty()) {
                heardBuf = (heardBuf + inputText).takeLast(4000)
                _state.update { it.copy(heard = preview(heardBuf)) }
            }
            if (outputText.isNotEmpty()) {
                if (turnFinished) {
                    answerBuf = ""
                    turnFinished = false
                }
                answerBuf = (answerBuf + outputText).takeLast(8000)
                _state.update { it.copy(answer = preview(answerBuf)) }
            }
            if (chunks.isNotEmpty()) {
                if (turnFinished) {
                    answerBuf = ""
                    turnFinished = false
                }
                val p = player ?: PcmPlayer.create()?.also { player = it }
                if (p == null) {
                    fail("เปิดลำโพงสำหรับเสียง Gemini Live ไม่ได้")
                    return@post
                }
                for (chunk in chunks) p.enqueue(chunk)
                idleJob?.cancel()
                idleJob = null
                _state.update {
                    it.copy(
                        phase = TalkPhase.Reading,
                        status = "🔊 Gemini Live กำลังตอบ…",
                        error = "",
                    )
                }
            }
            if (turnComplete) {
                turnFinished = true
                scheduleListeningWhenIdle(ws)
            }
        }
    }

    private fun scheduleListeningWhenIdle(ws: WebSocket) {
        idleJob?.cancel()
        idleJob = scope.launch {
            var waited = 0L
            while (isActive && !closed && socket === ws && player?.isIdle() == false && waited < 25_000L) {
                delay(120L)
                waited += 120L
            }
            if (!closed && socket === ws) {
                _state.update {
                    it.copy(
                        phase = TalkPhase.Listening,
                        status = "🎧 กำลังฟัง… พูดต่อได้เลย",
                        error = "",
                    )
                }
            }
        }
    }

    private fun pauseNow() {
        if (closed) return
        connectJob?.cancel()
        connectJob = null
        idleJob?.cancel()
        idleJob = null
        closeSocket()
        stopMic()
        runCatching { player?.flush() }
        _state.update {
            it.copy(
                phase = TalkPhase.Paused,
                status = "หยุดชั่วคราว — แตะ “เล่นต่อ” เพื่อคุยต่อ",
                error = "",
            )
        }
    }

    private fun fail(message: String, fromLoop: Boolean = false) {
        if (closed) return
        log("fail: $message")
        if (!fromLoop) {
            connectJob?.cancel()
        }
        connectJob = null
        idleJob?.cancel()
        idleJob = null
        closeSocket()
        stopMic()
        runCatching { player?.flush() }
        _state.update {
            it.copy(
                phase = TalkPhase.Error,
                status = "หยุดชั่วคราวเพราะข้อผิดพลาด",
                error = message,
            )
        }
    }

    private fun closeSocket() {
        val ws = socket
        socket = null
        if (ws != null) {
            runCatching { ws.close(1000, "stop") }
        }
    }

    // -----------------------------------------------------------------------------------------
    // Microphone streaming (16 kHz mono PCM16)
    // -----------------------------------------------------------------------------------------

    private fun hasMicPermission(): Boolean =
        ContextCompat.checkSelfPermission(appContext, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun buildAudioRecord(): AudioRecord? {
        val minBuf = AudioRecord.getMinBufferSize(
            16000,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        ).let { if (it > 0) it else 3200 }
        val format = AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(16000)
            .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
            .build()
        val sources = intArrayOf(
            MediaRecorder.AudioSource.VOICE_COMMUNICATION,
            MediaRecorder.AudioSource.MIC,
        )
        for (source in sources) {
            val recorder = runCatching {
                AudioRecord.Builder()
                    .setAudioSource(source)
                    .setAudioFormat(format)
                    .setBufferSizeInBytes(minBuf * 2)
                    .build()
            }.getOrNull() ?: continue
            if (recorder.state == AudioRecord.STATE_INITIALIZED) return recorder
            runCatching { recorder.release() }
        }
        return null
    }

    private fun startMic(ws: WebSocket): Boolean {
        stopMic()
        val recorder = buildAudioRecord() ?: return false
        val startedRecording = runCatching { recorder.startRecording() }.isSuccess &&
            recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING
        if (!startedRecording) {
            runCatching { recorder.release() }
            return false
        }
        audioRecord = recorder
        runCatching {
            if (AcousticEchoCanceler.isAvailable()) {
                echoCanceler = AcousticEchoCanceler.create(recorder.audioSessionId)?.also { it.enabled = true }
            }
        }
        runCatching {
            if (NoiseSuppressor.isAvailable()) {
                noiseSuppressor = NoiseSuppressor.create(recorder.audioSessionId)?.also { it.enabled = true }
            }
        }
        micRunning = true
        val thread = Thread({ micLoop(ws, recorder) }, "GeminiLiveMic")
        thread.isDaemon = true
        micThread = thread
        thread.start()
        return true
    }

    private fun micLoop(ws: WebSocket, recorder: AudioRecord) {
        try {
            val buffer = ByteArray(3200)
            while (micRunning && !closed && socket === ws) {
                val read = runCatching { recorder.read(buffer, 0, buffer.size) }.getOrDefault(-1)
                if (read > 0) {
                    val encoded = Base64.encodeToString(buffer, 0, read, Base64.NO_WRAP)
                    val message = JSONObject()
                        .put(
                            "realtimeInput",
                            JSONObject().put(
                                "audio",
                                JSONObject()
                                    .put("mimeType", "audio/pcm;rate=16000")
                                    .put("data", encoded),
                            ),
                        )
                        .toString()
                    val sent = runCatching { ws.send(message) }.getOrDefault(false)
                    if (!sent) break
                } else if (read < 0) {
                    break
                }
            }
        } catch (t: Throwable) {
            log("micLoop: ${t.javaClass.simpleName}")
        } finally {
            runCatching { recorder.stop() }
            runCatching { recorder.release() }
            if (audioRecord === recorder) audioRecord = null
        }
    }

    private fun stopMic() {
        micRunning = false
        val recorder = audioRecord
        audioRecord = null
        runCatching { recorder?.stop() }
        runCatching { echoCanceler?.enabled = false }
        runCatching { echoCanceler?.release() }
        echoCanceler = null
        runCatching { noiseSuppressor?.enabled = false }
        runCatching { noiseSuppressor?.release() }
        noiseSuppressor = null
        micThread = null
    }

    // -----------------------------------------------------------------------------------------
    // Utilities
    // -----------------------------------------------------------------------------------------

    private fun safeText(value: String): String {
        val masked = if (apiKey.isNotEmpty()) value.replace(apiKey, "***") else value
        return masked.replace(Regex("\\s+"), " ").trim().take(240)
    }

    private fun preview(text: String): String =
        text.replace(Regex("\\s+"), " ").trim().take(220)

    private fun log(message: String) {
        runCatching { Log.d("OcGeminiLive", safeText(message)) }
    }
}

/**
 * Small streaming PCM16 mono 24 kHz playback queue. Keeps an estimated end time so the UI can
 * switch back to "listening" after the buffered model audio has finished playing.
 */
private class PcmPlayer private constructor(private val track: AudioTrack) {
    private val queue = LinkedBlockingQueue<ByteArray>()
    private val running = AtomicBoolean(true)
    @Volatile
    private var flushGeneration = 0L
    @Volatile
    private var endAtMs = 0L
    private val writer = Thread({ writeLoop() }, "GeminiLiveAudioOut").apply {
        isDaemon = true
        start()
    }

    fun enqueue(pcm: ByteArray) {
        if (!running.get() || pcm.isEmpty()) return
        val now = SystemClock.elapsedRealtime()
        endAtMs = maxOf(now, endAtMs) + (pcm.size / 48L).coerceAtLeast(1L)
        runCatching { if (track.playState != AudioTrack.PLAYSTATE_PLAYING) track.play() }
        queue.offer(pcm)
    }

    fun flush() {
        flushGeneration++
        queue.clear()
        endAtMs = 0L
        runCatching { track.pause() }
        runCatching { track.flush() }
        runCatching { track.play() }
    }

    fun isIdle(): Boolean = queue.isEmpty() && SystemClock.elapsedRealtime() >= endAtMs + 160L

    fun release() {
        if (!running.compareAndSet(true, false)) return
        flushGeneration++
        queue.clear()
        runCatching { track.stop() }
        runCatching { track.release() }
        writer.interrupt()
    }

    private fun writeLoop() {
        while (running.get()) {
            val chunk = try {
                queue.poll(150L, TimeUnit.MILLISECONDS)
            } catch (e: InterruptedException) {
                break
            } ?: continue
            val gen = flushGeneration
            var offset = 0
            while (running.get() && offset < chunk.size && gen == flushGeneration) {
                val written = runCatching {
                    track.write(chunk, offset, chunk.size - offset)
                }.getOrDefault(-1)
                if (written <= 0) break
                offset += written
            }
        }
    }

    companion object {
        fun create(): PcmPlayer? {
            val minBuf = AudioTrack.getMinBufferSize(
                24000,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
            )
            if (minBuf <= 0) return null
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANT)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
            val format = AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(24000)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                .build()
            val track = runCatching {
                AudioTrack.Builder()
                    .setAudioAttributes(attrs)
                    .setAudioFormat(format)
                    .setBufferSizeInBytes(maxOf(minBuf * 4, 48000))
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()
            }.getOrNull() ?: return null
            if (track.state != AudioTrack.STATE_INITIALIZED) {
                runCatching { track.release() }
                return null
            }
            return PcmPlayer(track)
        }
    }
}
