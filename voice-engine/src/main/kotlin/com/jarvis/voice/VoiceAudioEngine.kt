package com.jarvis.voice

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.NoiseSuppressor
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.jarvis.core.database.AuditAndUsageDao
import com.jarvis.core.database.SettingsRepository
import com.jarvis.core.model.SpeechLanguage
import com.jarvis.core.model.SttProvider
import com.jarvis.core.model.TtsProvider
import com.jarvis.core.model.VoiceEngineStage
import com.jarvis.core.model.VoicePlaybackState
import com.jarvis.core.security.SecureVault
import com.jarvis.core.security.VaultKeys
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.Calendar
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.sqrt
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Singleton
class VoiceAudioEngine @Inject constructor(
    @ApplicationContext private val context: Context,
    private val elevenLabsClient: ElevenLabsClient,
    private val settingsRepository: SettingsRepository,
    private val secureVault: SecureVault,
    private val auditAndUsageDao: AuditAndUsageDao
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val audioManager = context.getSystemService(AudioManager::class.java)

    private val _state = MutableStateFlow(VoicePlaybackState())
    val state: StateFlow<VoicePlaybackState> = _state.asStateFlow()

    private var androidTts: TextToSpeech? = null
    private var androidTtsReady = false
    private var currentAudioTrack: AudioTrack? = null
    private var captureJob: Job? = null
    private var speechRecognizer: SpeechRecognizer? = null
    private val speakCancelled = AtomicBoolean(false)
    private var focusRequest: AudioFocusRequest? = null

    init {
        initAndroidTts()
    }

    private fun initAndroidTts() {
        androidTts = TextToSpeech(context) { status ->
            androidTtsReady = (status == TextToSpeech.SUCCESS)
        }
    }

    fun updateStage(stage: VoiceEngineStage, statusMessage: String? = null) {
        _state.update {
            it.copy(
                stage = stage,
                statusMessage = statusMessage ?: it.statusMessage
            )
        }
    }

    fun toggleMute() {
        _state.update { it.copy(isMuted = !it.isMuted) }
    }

    fun setSpeakerphone(enabled: Boolean) {
        _state.update { it.copy(isSpeakerphone = enabled) }
        configureAudioRouting(preferBluetooth = !enabled)
    }

    fun isBluetoothHeadsetConnected(): Boolean {
        val devices = audioManager?.getDevices(AudioManager.GET_DEVICES_OUTPUTS).orEmpty()
        return devices.any {
            it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && it.type == AudioDeviceInfo.TYPE_BLE_HEADSET)
        }
    }

    private fun configureAudioRouting(preferBluetooth: Boolean = true) {
        val am = audioManager ?: return
        val btConnected = isBluetoothHeadsetConnected()
        _state.update { it.copy(isBluetoothConnected = btConnected) }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val devices = am.availableCommunicationDevices
            val target = if (preferBluetooth && btConnected) {
                devices.firstOrNull {
                    it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO || it.type == AudioDeviceInfo.TYPE_BLE_HEADSET
                }
            } else {
                devices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
            }
            if (target != null) am.setCommunicationDevice(target)
        } else {
            @Suppress("DEPRECATION")
            am.isSpeakerphoneOn = !preferBluetooth || !btConnected
        }
    }

    private fun requestAudioFocus() {
        val am = audioManager ?: return
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANT)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
        val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(attrs)
            .setOnAudioFocusChangeListener { change ->
                if (change == AudioManager.AUDIOFOCUS_LOSS || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
                    interruptSpeaking()
                }
            }
            .build()
        focusRequest = req
        am.requestAudioFocus(req)
    }

    private fun abandonAudioFocus() {
        val am = audioManager ?: return
        focusRequest?.let { am.abandonAudioFocusRequest(it) }
        focusRequest = null
    }

    /**
     * Immediately interrupts active speech playback (barge-in or Stop command).
     */
    fun interruptSpeaking() {
        speakCancelled.set(true)
        runCatching { currentAudioTrack?.pause(); currentAudioTrack?.flush(); currentAudioTrack?.release() }
        currentAudioTrack = null
        runCatching { androidTts?.stop() }
        abandonAudioFocus()
        _state.update { it.copy(outputLevel = 0f, stage = VoiceEngineStage.IDLE) }
    }

    /**
     * Stops active microphone capture and speech recognition cleanly.
     */
    fun stopListening() {
        captureJob?.cancel()
        captureJob = null
        scope.launch(Dispatchers.Main) {
            runCatching { speechRecognizer?.stopListening(); speechRecognizer?.cancel(); speechRecognizer?.destroy() }
            speechRecognizer = null
        }
        _state.update { it.copy(inputLevel = 0f) }
    }

    suspend fun speak(text: String) {
        if (text.isBlank()) return
        val settings = settingsRepository.current()
        speakCancelled.set(false)
        requestAudioFocus()
        configureAudioRouting(preferBluetooth = !state.value.isSpeakerphone)
        _state.update {
            it.copy(
                stage = VoiceEngineStage.SPEAKING,
                assistantCaption = text,
                statusMessage = "Speaking"
            )
        }

        val elevenKey = secureVault.getSecret(VaultKeys.ELEVENLABS_API_KEY)
        val withinBudget = checkElevenLabsBudget(settings.dailyVoiceCharBudget)
        val useElevenLabs = !elevenKey.isNullOrBlank() &&
            !settings.offlineMode &&
            !settings.privacyMode &&
            withinBudget

        var spokeWithEleven = false
        if (useElevenLabs) {
            _state.update { it.copy(activeTtsProvider = TtsProvider.ELEVENLABS_WEBSOCKET) }
            val track = createPcm24kAudioTrack()
            currentAudioTrack = track
            runCatching { track.play() }

            val res = elevenLabsClient.synthesizePcmStreaming(
                text = text,
                voiceId = settings.elevenLabsVoiceId,
                modelId = settings.elevenLabsTtsModel,
                speed = settings.voiceSpeed,
                onPcmChunk = { pcm ->
                    if (!speakCancelled.get()) {
                        val rms = computeRms16Bit(pcm, pcm.size)
                        _state.update { it.copy(outputLevel = rms) }
                        track.write(pcm, 0, pcm.size)
                    }
                },
                isCancelled = { speakCancelled.get() }
            )
            runCatching { track.stop(); track.release() }
            currentAudioTrack = null
            spokeWithEleven = res.isSuccess
        }

        if (!spokeWithEleven && !speakCancelled.get()) {
            _state.update { it.copy(activeTtsProvider = TtsProvider.ANDROID_TTS) }
            speakWithAndroidTts(text, settings.personality.primaryLanguage, settings.voiceSpeed)
        }

        abandonAudioFocus()
        if (!speakCancelled.get()) {
            _state.update { it.copy(outputLevel = 0f, stage = VoiceEngineStage.IDLE, statusMessage = "Ready") }
        }
    }

    private suspend fun speakWithAndroidTts(text: String, language: SpeechLanguage, speed: Float) {
        val tts = androidTts ?: return
        if (!androidTtsReady) return
        val done = CompletableDeferred<Unit>()
        val utteranceId = UUID.randomUUID().toString()
        tts.language = localeFor(language)
        tts.setSpeechRate(speed.coerceIn(0.6f, 1.5f))
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) {
                _state.update { it.copy(outputLevel = 0.55f) }
            }

            override fun onDone(id: String?) {
                if (id == utteranceId && !done.isCompleted) done.complete(Unit)
            }

            @Deprecated("Deprecated in Java")
            override fun onError(id: String?) {
                if (id == utteranceId && !done.isCompleted) done.complete(Unit)
            }
        })
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
        done.await()
    }

    /**
     * Captures a single spoken utterance using ElevenLabs Realtime STT if configured & online,
     * with automatic fallback to Android SpeechRecognizer (preferring on-device when available).
     */
    @SuppressLint("MissingPermission")
    suspend fun captureSingleUtterance(
        onPartial: (String) -> Unit,
        maxDurationMs: Long = 15_000L
    ): Result<String> {
        val settings = settingsRepository.current()
        val elevenKey = secureVault.getSecret(VaultKeys.ELEVENLABS_API_KEY)
        val canUseElevenStt = !elevenKey.isNullOrBlank() && !settings.offlineMode && !settings.privacyMode

        _state.update {
            it.copy(
                stage = VoiceEngineStage.LISTENING,
                partialTranscript = "",
                committedTranscript = "",
                statusMessage = "Listening..."
            )
        }

        if (canUseElevenStt) {
            val res = captureViaElevenLabsRealtime(settings.elevenLabsSttModel, settings.personality.primaryLanguage, onPartial, maxDurationMs)
            if (res.isSuccess && !res.getOrNull().isNullOrBlank()) {
                return res
            }
        }
        return captureViaAndroidSpeechRecognizer(settings.personality.primaryLanguage, onPartial)
    }

    @SuppressLint("MissingPermission")
    private suspend fun captureViaElevenLabsRealtime(
        sttModelId: String,
        language: SpeechLanguage,
        onPartial: (String) -> Unit,
        maxDurationMs: Long
    ): Result<String> = withContext(Dispatchers.IO) {
        _state.update { it.copy(activeSttProvider = SttProvider.ELEVENLABS_REALTIME) }
        val finalTranscript = CompletableDeferred<String>()
        val committed = StringBuilder()
        var lastPartial = ""

        val session = elevenLabsClient.openRealtimeSttSession(sttModelId, language) { ev ->
            when (ev) {
                is SttStreamEvent.Partial -> {
                    lastPartial = ev.text
                    _state.update { it.copy(partialTranscript = ev.text) }
                    onPartial(ev.text)
                }
                is SttStreamEvent.Committed -> {
                    if (committed.isNotEmpty()) committed.append(' ')
                    committed.append(ev.text)
                    _state.update { it.copy(committedTranscript = committed.toString(), partialTranscript = "") }
                    if (!finalTranscript.isCompleted) finalTranscript.complete(committed.toString())
                }
                is SttStreamEvent.Error -> {
                    if (!finalTranscript.isCompleted) finalTranscript.completeExceptionally(IllegalStateException(ev.message))
                }
            }
        } ?: return@withContext Result.failure(IllegalStateException("ElevenLabs STT unavailable"))

        val sampleRate = 16_000
        val minBuf = AudioRecord.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            .coerceAtLeast(3200)
        val recorder = AudioRecord(
            MediaRecorder.AudioSource.VOICE_COMMUNICATION,
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            minBuf * 2
        )
        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            session.close()
            return@withContext Result.failure(IllegalStateException("Microphone AudioRecord failed to initialize"))
        }

        val aec = if (AcousticEchoCanceler.isAvailable()) AcousticEchoCanceler.create(recorder.audioSessionId)?.apply { enabled = true } else null
        val ns = if (NoiseSuppressor.isAvailable()) NoiseSuppressor.create(recorder.audioSessionId)?.apply { enabled = true } else null
        val agc = if (AutomaticGainControl.isAvailable()) AutomaticGainControl.create(recorder.audioSessionId)?.apply { enabled = true } else null

        val result = runCatching {
            recorder.startRecording()
            val buf = ByteArray(1600) // ~50ms chunks at 16kHz 16-bit mono
            val started = System.currentTimeMillis()
            var lastVoiceMs = started

            while (!finalTranscript.isCompleted && (System.currentTimeMillis() - started) < maxDurationMs) {
                if (_state.value.isMuted) {
                    kotlinx.coroutines.delay(50)
                    continue
                }
                val read = recorder.read(buf, 0, buf.size)
                if (read > 0) {
                    val rms = computeRms16Bit(buf, read)
                    _state.update { it.copy(inputLevel = rms) }
                    if (rms > 0.08f) {
                        lastVoiceMs = System.currentTimeMillis()
                    }
                    session.sendPcmChunk(buf.copyOf(read))
                    if ((System.currentTimeMillis() - started) > 1500 && (System.currentTimeMillis() - lastVoiceMs) > 1400 && lastPartial.isNotBlank()) {
                        session.sendPcmChunk(ByteArray(0), commit = true)
                        break
                    }
                }
            }
            if (!finalTranscript.isCompleted) {
                kotlinx.coroutines.withTimeoutOrNull(1200) { finalTranscript.await() }
            }
            committed.toString().ifBlank { lastPartial }
        }

        runCatching { recorder.stop(); recorder.release() }
        runCatching { aec?.release(); ns?.release(); agc?.release() }
        session.close()
        _state.update { it.copy(inputLevel = 0f) }
        result
    }

    private suspend fun captureViaAndroidSpeechRecognizer(
        language: SpeechLanguage,
        onPartial: (String) -> Unit
    ): Result<String> = withContext(Dispatchers.Main) {
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            return@withContext Result.failure(IllegalStateException("Speech recognition unavailable on this device."))
        }

        val useOnDevice = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            SpeechRecognizer.isOnDeviceRecognitionAvailable(context)
        _state.update {
            it.copy(
                activeSttProvider = if (useOnDevice) SttProvider.ANDROID_ON_DEVICE else SttProvider.ANDROID_SPEECH_RECOGNIZER
            )
        }

        val deferred = CompletableDeferred<Result<String>>()
        val recognizer = if (useOnDevice && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
        } else {
            SpeechRecognizer.createSpeechRecognizer(context)
        }
        speechRecognizer = recognizer

        recognizer.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {
                val norm = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
                _state.update { it.copy(inputLevel = norm) }
            }
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {
                _state.update { it.copy(stage = VoiceEngineStage.TRANSCRIBING, inputLevel = 0f) }
            }
            override fun onError(error: Int) {
                recognizer.destroy()
                if (!deferred.isCompleted) {
                    deferred.complete(Result.failure(IllegalStateException("Speech recognizer error code $error")))
                }
            }
            override fun onResults(results: Bundle?) {
                val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                recognizer.destroy()
                _state.update { it.copy(committedTranscript = text, partialTranscript = "", inputLevel = 0f) }
                if (!deferred.isCompleted) deferred.complete(Result.success(text))
            }
            override fun onPartialResults(partialResults: Bundle?) {
                val partial = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                if (partial.isNotBlank()) {
                    _state.update { it.copy(partialTranscript = partial) }
                    onPartial(partial)
                }
            }
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, localeFor(language).toLanguageTag())
        }
        recognizer.startListening(intent)
        deferred.await()
    }

    private suspend fun checkElevenLabsBudget(dailyLimit: Long): Boolean {
        if (dailyLimit <= 0) return true
        val startOfDay = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val charsUsed = auditAndUsageDao.getUsageSince(startOfDay)
            .filter { it.provider == "ElevenLabs-TTS" }
            .sumOf { it.voiceChars }
        return charsUsed < dailyLimit
    }

    private fun createPcm24kAudioTrack(): AudioTrack {
        val minBuf = AudioTrack.getMinBufferSize(
            24_000,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(4800)
        return AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(24_000)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(minBuf * 2)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
    }

    private fun computeRms16Bit(bytes: ByteArray, length: Int): Float {
        if (length < 2) return 0f
        var sum = 0.0
        var samples = 0
        var i = 0
        while (i + 1 < length) {
            val sample = ((bytes[i + 1].toInt() shl 8) or (bytes[i].toInt() and 0xFF)).toShort().toDouble()
            sum += sample * sample
            samples++
            i += 2
        }
        if (samples == 0) return 0f
        val rms = sqrt(sum / samples) / 32768.0
        return (rms * 4.5).toFloat().coerceIn(0f, 1f)
    }

    private fun localeFor(language: SpeechLanguage): Locale = when (language) {
        SpeechLanguage.ENGLISH -> Locale.US
        SpeechLanguage.TAMIL -> Locale.forLanguageTag("ta-IN")
        SpeechLanguage.HINDI -> Locale.forLanguageTag("hi-IN")
        SpeechLanguage.TELUGU -> Locale.forLanguageTag("te-IN")
        SpeechLanguage.MALAYALAM -> Locale.forLanguageTag("ml-IN")
        SpeechLanguage.KANNADA -> Locale.forLanguageTag("kn-IN")
        SpeechLanguage.HINGLISH -> Locale.forLanguageTag("hi-IN")
        SpeechLanguage.TANGLISH -> Locale.forLanguageTag("ta-IN")
    }
}
