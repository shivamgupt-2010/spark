package ai.antigem.data.jarvis.voice

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.NoiseSuppressor
import android.util.Log
import ai.antigem.data.audio.SpeechTranscriber
import ai.antigem.data.jarvis.JarvisPreferences
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.ArrayDeque
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Jarvis' own beep-free speech transcriber.
 *
 * Uses raw 16 kHz mono 16-bit PCM AudioRecord + adaptive energy VAD + 500 ms pre-roll ring buffer.
 * NEVER touches Android's SpeechRecognizer, so there are zero Google/OEM start/stop beeps on any phone.
 *
 * Backends (selected dynamically from JarvisPreferences):
 * - "spark_local" -> offline Whisper multilingual EN+HI+Hinglish via SherpaVoiceEngine
 * - "spark_api"   -> OpenAI-compatible HTTP Whisper endpoint via JarvisCustomSttApi
 */
class JarvisAudioTranscriber(
    context: Context,
    private val mode: Mode
) : SpeechTranscriber {

    enum class Mode { DICTATION, WAKE }

    companion object {
        private const val TAG = "JarvisAudioStt"
        private const val SAMPLE_RATE = 16000
        private const val FRAME_SAMPLES = 1600 // 100 ms frames
        private const val PRE_ROLL_FRAMES = 5  // 500 ms pre-roll so opening syllables aren't clipped
        private const val MAX_WAKE_FRAMES = 45 // 4.5 s max burst in wake mode
        private const val MAX_DICT_FRAMES = 140 // 14 s max chunk before rolling decode in dictation mode
        private const val MIN_SPEECH_FRAMES = 4 // 400 ms min utterance
        private const val END_SILENCE_WAKE_FRAMES = 6 // 600 ms silence ends a wake burst
        private const val END_SILENCE_DICT_FRAMES = 8 // 800 ms silence finalizes a dictation segment
    }

    private val app = context.applicationContext
    private val _amp = MutableStateFlow(0.08f)
    override val latestAmplitude: StateFlow<Float> = _amp.asStateFlow()

    @Volatile private var active = false
    @Volatile private var paused = false
    private var captureJob: Job? = null
    private var onPartial: (String) -> Unit = {}
    private var onFinal: (String) -> Unit = {}
    private var onError: (String) -> Unit = {}

    private var recordScope: CoroutineScope? = null

    override fun startTranscriptionSession(
        scope: CoroutineScope,
        cascadeId: String,
        preCursorText: String,
        postCursorText: String,
        onPartialText: (String) -> Unit,
        onFinalText: (String) -> Unit,
        onError: (String) -> Unit
    ) {
        cancelTranscriptionSession()
        this.recordScope = scope
        this.onPartial = onPartialText
        this.onFinal = onFinalText
        this.onError = onError
        active = true
        paused = false
        captureJob = scope.launch(Dispatchers.IO) { runLoop() }
    }

    @SuppressLint("MissingPermission")
    private suspend fun runLoop() {
        val useApi = JarvisPreferences.sttEngine.value == "spark_api"
        // Pre-flight check so users get a clear error instead of silent listening
        if (!useApi && JarvisVoiceModels.firstInstalled(app, JarvisVoiceModels.Kind.STT_WHISPER) == null) {
            active = false
            onError("Offline Whisper model is not downloaded. Open Settings → Jarvis → Listening → Speech recognition to download EN+HI Whisper.")
            return
        }
        if (useApi && JarvisCustomSttApi.normalizedOrigin(JarvisPreferences.sttApiUrl.value) == null) {
            active = false
            onError("Configure a valid HTTPS (or localhost) STT URL in Settings → Jarvis → Listening → Speech recognition.")
            return
        }

        val minBuf = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        val bufSize = max(minBuf, FRAME_SAMPLES * 2 * 6)
        val rec = createAudioRecord(bufSize) ?: run {
            active = false
            onError("Microphone is unavailable. Check microphone permission.")
            return
        }

        val aec = if (AcousticEchoCanceler.isAvailable()) runCatching { AcousticEchoCanceler.create(rec.audioSessionId)?.apply { enabled = true } }.getOrNull() else null
        val ns = if (NoiseSuppressor.isAvailable()) runCatching { NoiseSuppressor.create(rec.audioSessionId)?.apply { enabled = true } }.getOrNull() else null
        val agc = if (AutomaticGainControl.isAvailable()) runCatching { AutomaticGainControl.create(rec.audioSessionId)?.apply { enabled = false } }.getOrNull() else null

        val preRoll = ArrayDeque<ShortArray>(PRE_ROLL_FRAMES + 1)
        val utterance = ArrayList<ShortArray>()
        var inSpeech = false
        var silenceFrames = 0
        var noiseFloor = 0.015f
        var noiseSpread = 0.008f
        var peak = 0.03f
        var consecutiveErrors = 0

        try {
            rec.startRecording()
            if (rec.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                active = false
                onError("Another app is using the microphone.")
                return
            }

            val frame = ShortArray(FRAME_SAMPLES)
            val endSilenceLimit = if (mode == Mode.WAKE) END_SILENCE_WAKE_FRAMES else END_SILENCE_DICT_FRAMES
            val maxFrames = if (mode == Mode.WAKE) MAX_WAKE_FRAMES else MAX_DICT_FRAMES

            while (active && recordScope?.isActive != false) {
                var filled = 0
                while (filled < FRAME_SAMPLES && active) {
                    val r = rec.read(frame, filled, FRAME_SAMPLES - filled)
                    if (r < 0) {
                        Log.w(TAG, "AudioRecord read error: $r")
                        return
                    }
                    filled += r
                }
                if (!active) break

                if (paused) {
                    _amp.value = 0.08f
                    if (inSpeech) {
                        inSpeech = false
                        utterance.clear()
                        silenceFrames = 0
                    }
                    preRoll.clear()
                    continue
                }

                // Compute RMS amplitude (0..1)
                var sum = 0.0
                for (i in 0 until FRAME_SAMPLES) {
                    val v = frame[i] / 32768.0
                    sum += v * v
                }
                val rms = sqrt(sum / FRAME_SAMPLES).toFloat()
                _amp.value = (rms * 5.5f).coerceIn(0.08f, 1f)

                // Adaptive noise-floor VAD (no fixed threshold that breaks in loud rooms or quiet mics)
                peak = max(rms, peak * 0.992f)
                val threshold = max(0.018f, noiseFloor + maxOf(0.012f, noiseSpread * 3.2f, (peak - noiseFloor) * 0.22f))
                val voiced = rms > threshold
                if (!inSpeech) {
                    if (rms < noiseFloor) noiseFloor += (rms - noiseFloor) * 0.25f
                    else if (!voiced) {
                        noiseFloor += (rms - noiseFloor) * 0.03f
                        noiseSpread = noiseSpread * 0.94f + abs(rms - noiseFloor) * 0.06f
                    }
                }

                val copy = frame.copyOf()
                if (!inSpeech) {
                    preRoll.addLast(copy)
                    while (preRoll.size > PRE_ROLL_FRAMES) preRoll.removeFirst()
                    if (voiced) {
                        inSpeech = true
                        silenceFrames = 0
                        utterance.clear()
                        utterance.addAll(preRoll)
                        preRoll.clear()
                    }
                } else {
                    utterance.add(copy)
                    silenceFrames = if (voiced) 0 else silenceFrames + 1
                    val shouldDecode = silenceFrames >= endSilenceLimit || utterance.size >= maxFrames
                    if (shouldDecode) {
                        val captured = flatten(utterance)
                        val count = utterance.size
                        utterance.clear()
                        inSpeech = false
                        silenceFrames = 0
                        if (count >= MIN_SPEECH_FRAMES) {
                            val result = decode(captured, useApi)
                            if (result.isSuccess) {
                                consecutiveErrors = 0
                                val text = result.getOrNull().orEmpty().trim()
                                if (text.isNotEmpty() && active && !paused) {
                                    onFinal(text)
                                }
                            } else {
                                consecutiveErrors++
                                val err = result.exceptionOrNull()?.message ?: "Speech recognition failed."
                                if (mode == Mode.DICTATION || consecutiveErrors >= 2) {
                                    active = false
                                    onError(err)
                                    return
                                }
                            }
                        }
                    }
                }
            }

            // Flush trailing speech when stopped gracefully (dictation mode)
            if (mode == Mode.DICTATION && utterance.size >= MIN_SPEECH_FRAMES) {
                val tail = decode(flatten(utterance), useApi).getOrNull().orEmpty().trim()
                if (tail.isNotEmpty()) onFinal(tail)
            }
        } catch (_: CancellationException) {
            // Normal shutdown
        } catch (e: Exception) {
            Log.w(TAG, "Capture loop failed: ${e.message}")
            if (active) {
                active = false
                onError(e.message ?: "Microphone stopped unexpectedly.")
            }
        } finally {
            _amp.value = 0.08f
            runCatching { rec.stop() }
            runCatching { rec.release() }
            runCatching { aec?.release() }
            runCatching { ns?.release() }
            runCatching { agc?.release() }
        }
    }

    @SuppressLint("MissingPermission")
    private fun createAudioRecord(bufSize: Int): AudioRecord? {
        for (source in intArrayOf(MediaRecorder.AudioSource.VOICE_RECOGNITION, MediaRecorder.AudioSource.MIC)) {
            val rec = runCatching {
                AudioRecord(
                    source,
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    bufSize
                )
            }.getOrNull()
            if (rec != null && rec.state == AudioRecord.STATE_INITIALIZED) return rec
            runCatching { rec?.release() }
        }
        return null
    }

    private fun flatten(chunks: List<ShortArray>): ShortArray {
        val total = chunks.sumOf { it.size }
        val out = ShortArray(total)
        var off = 0
        for (c in chunks) {
            c.copyInto(out, off)
            off += c.size
        }
        return out
    }

    private suspend fun decode(pcm16: ShortArray, useApi: Boolean): Result<String> {
        val lang = JarvisPreferences.sttLanguage.value
        return if (useApi) {
            JarvisCustomSttApi.transcribe(pcm16, SAMPLE_RATE, lang)
        } else {
            val floats = FloatArray(pcm16.size) { i -> pcm16[i] / 32768f }
            val modelId = JarvisPreferences.sttWhisperModel.value
            SherpaVoiceEngine.transcribe(app, modelId, floats, lang)
        }
    }

    override fun stopTranscriptionSession(onDone: ((String) -> Unit)?) {
        active = false
        captureJob?.cancel()
        captureJob = null
        onDone?.invoke("")
    }

    override fun cancelTranscriptionSession() {
        active = false
        captureJob?.cancel()
        captureJob = null
    }

    override fun pauseTranscriptionSession() {
        paused = true
        _amp.value = 0.08f
    }

    override fun resumeTranscriptionSession() {
        paused = false
    }
}
