package ai.antigem.data.jarvis.voice

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Log
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import com.k2fsa.sherpa.onnx.OfflineWhisperModelConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Offline on-device neural STT (Whisper multilingual EN+HI+Hinglish) and TTS (Piper EN+HI int8)
 * powered by sherpa-onnx. Zero mobile SpeechRecognizer, zero mobile TextToSpeech, zero OS beeps.
 */
object SherpaVoiceEngine {
    private const val TAG = "SherpaVoiceEngine"
    const val SAMPLE_RATE = 16000

    private val sttMutex = Mutex()
    private val ttsMutex = Mutex()

    private var loadedSttId: String = ""
    private var loadedSttLang: String = ""
    private var recognizer: OfflineRecognizer? = null

    private var loadedTtsId: String = ""
    private var tts: OfflineTts? = null

    @Volatile private var activeTrack: AudioTrack? = null

    private val devanagariRegex = Regex("[\\u0900-\\u097F]")
    private val hallucinationRegex = Regex(
        """^\s*(\[[^\]]*]|\([^)]*\)|♪+|thanks for watching\.?|thank you for watching\.?|subtitles by.*|\.+)\s*$""",
        RegexOption.IGNORE_CASE
    )

    private fun threads(): Int = min(4, max(2, Runtime.getRuntime().availableProcessors() / 2))

    fun hasDevanagari(text: String): Boolean = devanagariRegex.containsMatchIn(text)

    /** Resolves which Piper TTS model should speak [text] (auto-switches EN ↔ HI for Hinglish responses). */
    fun pickTtsModelId(
        context: Context,
        text: String,
        enVoiceId: String,
        hiVoiceId: String,
        autoHindi: Boolean
    ): String? {
        val wantHi = autoHindi && hasDevanagari(text)
        if (wantHi && JarvisVoiceModels.isInstalled(context, hiVoiceId)) return hiVoiceId
        if (!wantHi && JarvisVoiceModels.isInstalled(context, enVoiceId)) return enVoiceId
        if (wantHi) {
            JarvisVoiceModels.firstInstalled(context, JarvisVoiceModels.Kind.TTS_PIPER, "hi")?.let { return it }
        }
        return JarvisVoiceModels.firstInstalled(context, JarvisVoiceModels.Kind.TTS_PIPER, "en")
            ?: JarvisVoiceModels.firstInstalled(context, JarvisVoiceModels.Kind.TTS_PIPER, null)
    }

    /** Transcribes a 16 kHz mono float PCM utterance ([-1f..1f]) via offline Whisper. */
    suspend fun transcribe(
        context: Context,
        modelId: String,
        pcm16k: FloatArray,
        language: String
    ): Result<String> = withContext(Dispatchers.Default) {
        if (pcm16k.size < SAMPLE_RATE / 4) return@withContext Result.success("")
        val normalizedLang = when (language.trim().lowercase()) {
            "", "auto", "multi", "hinglish" -> ""
            else -> language.trim().lowercase().substringBefore('-').substringBefore('_')
        }
        sttMutex.withLock {
            try {
                val rec = ensureRecognizer(context, modelId, normalizedLang)
                    ?: return@withLock Result.failure(IllegalStateException("Offline Whisper model is not downloaded. Download it in Settings → Jarvis → Listening → Speech recognition."))
                val stream = rec.createStream()
                try {
                    stream.acceptWaveform(pcm16k, SAMPLE_RATE)
                    rec.decode(stream)
                    val raw = rec.getResult(stream).text.trim()
                    Result.success(cleanTranscript(raw))
                } finally {
                    runCatching { stream.release() }
                }
            } catch (e: UnsatisfiedLinkError) {
                Log.e(TAG, "sherpa-onnx native library missing: ${e.message}")
                Result.failure(IllegalStateException("Offline voice runtime is unavailable in this build."))
            } catch (e: Exception) {
                Log.w(TAG, "Whisper decode failed: ${e.message}")
                Result.failure(e)
            }
        }
    }

    private fun ensureRecognizer(context: Context, modelId: String, lang: String): OfflineRecognizer? {
        val resolvedId = if (JarvisVoiceModels.isInstalled(context, modelId)) modelId
        else JarvisVoiceModels.firstInstalled(context, JarvisVoiceModels.Kind.STT_WHISPER) ?: return null
        recognizer?.let {
            if (loadedSttId == resolvedId && loadedSttLang == lang) return it
        }
        runCatching { recognizer?.release() }
        recognizer = null
        val dir = JarvisVoiceModels.installedDir(context, resolvedId) ?: return null
        val (enc, dec, tok) = JarvisVoiceModels.pickWhisperFiles(dir) ?: return null
        val config = OfflineRecognizerConfig(
            featConfig = FeatureConfig(sampleRate = SAMPLE_RATE, featureDim = 80),
            modelConfig = OfflineModelConfig(
                whisper = OfflineWhisperModelConfig(
                    encoder = enc.absolutePath,
                    decoder = dec.absolutePath,
                    language = lang,
                    task = "transcribe"
                ),
                tokens = tok.absolutePath,
                numThreads = threads(),
                debug = false,
                provider = "cpu"
            ),
            decodingMethod = "greedy_search"
        )
        return OfflineRecognizer(null, config).also {
            recognizer = it
            loadedSttId = resolvedId
            loadedSttLang = lang
            Log.i(TAG, "Loaded offline Whisper $resolvedId (lang='${lang.ifEmpty { "auto" }}')")
        }
    }

    /** Synthesizes [text] into mono PCM float samples + sampleRate using offline Piper VITS. */
    suspend fun synthesize(
        context: Context,
        voiceId: String,
        text: String,
        speed: Float
    ): Result<Pair<FloatArray, Int>> = withContext(Dispatchers.Default) {
        ttsMutex.withLock {
            try {
                val engine = ensureTts(context, voiceId)
                    ?: return@withLock Result.failure(IllegalStateException("Offline Jarvis voice is not downloaded. Download an English or Hindi voice in Settings → Jarvis → Voice output → Voice engine."))
                val generated = engine.generate(text, 0, speed.coerceIn(0.5f, 2.0f))
                val samples = generated.samples
                val rate = generated.sampleRate
                if (samples.isEmpty() || rate <= 0) {
                    return@withLock Result.failure(IllegalStateException("Offline voice produced empty audio."))
                }
                Result.success(samples to rate)
            } catch (e: UnsatisfiedLinkError) {
                Log.e(TAG, "sherpa-onnx native library missing: ${e.message}")
                Result.failure(IllegalStateException("Offline voice runtime is unavailable in this build."))
            } catch (e: Exception) {
                Log.w(TAG, "Piper synthesize failed: ${e.message}")
                Result.failure(e)
            }
        }
    }

    private fun ensureTts(context: Context, voiceId: String): OfflineTts? {
        val dir = JarvisVoiceModels.installedDir(context, voiceId) ?: return null
        tts?.let {
            if (loadedTtsId == voiceId) return it
        }
        runCatching { tts?.release() }
        tts = null
        val (model, tokens, dataDir) = JarvisVoiceModels.pickPiperFiles(dir) ?: return null
        val config = OfflineTtsConfig(
            model = OfflineTtsModelConfig(
                vits = OfflineTtsVitsModelConfig(
                    model = model.absolutePath,
                    tokens = tokens.absolutePath,
                    dataDir = dataDir.absolutePath,
                    lengthScale = 1f
                ),
                numThreads = threads(),
                debug = false,
                provider = "cpu"
            )
        )
        return OfflineTts(null, config).also {
            tts = it
            loadedTtsId = voiceId
            Log.i(TAG, "Loaded offline Piper TTS $voiceId (rate=${it.sampleRate()} Hz)")
        }
    }

    /** Plays mono float PCM directly through AudioTrack (no temp files, no OS TTS cues) with live RMS callback. */
    suspend fun playPcm(
        samples: FloatArray,
        sampleRate: Int,
        usage: Int = AudioAttributes.USAGE_ASSISTANT,
        onLevel: (Float) -> Unit = {}
    ) = withContext(Dispatchers.IO) {
        val pcm16 = ShortArray(samples.size) { i ->
            (samples[i].coerceIn(-1f, 1f) * 32767f).toInt().toShort()
        }
        val minBuf = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(usage)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(sampleRate)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setBufferSizeInBytes(max(minBuf, sampleRate / 2))
            .build()
        activeTrack = track
        try {
            track.play()
            val slice = max(512, sampleRate / 20) // ~50 ms slices for snappy cancellation + live pulse
            var offset = 0
            while (offset < pcm16.size) {
                coroutineContext.ensureActive()
                val len = min(slice, pcm16.size - offset)
                var sum = 0.0
                for (i in offset until offset + len) {
                    val v = pcm16[i].toDouble()
                    sum += v * v
                }
                val rms = (sqrt(sum / len) / 32768.0 * 4.5).toFloat().coerceIn(0f, 1f)
                onLevel(rms)
                val written = track.write(pcm16, offset, len, AudioTrack.WRITE_BLOCKING)
                if (written <= 0) break
                offset += written
            }
            // Let the tail drain gracefully unless cancelled
            val waitFrames = (pcm16.size.toLong() - (runCatching { track.playbackHeadPosition.toLong() and 0xffffffffL }.getOrDefault(pcm16.size.toLong()))).coerceAtLeast(0L)
            val tailMs = (waitFrames * 1000L / sampleRate.coerceAtLeast(1)).coerceAtMost(600L)
            if (tailMs > 0) kotlinx.coroutines.delay(tailMs)
        } catch (e: CancellationException) {
            runCatching { track.pause(); track.flush() }
            throw e
        } finally {
            onLevel(0f)
            if (activeTrack === track) activeTrack = null
            runCatching { track.stop() }
            runCatching { track.release() }
        }
    }

    fun stopPlayback() {
        activeTrack?.let { t ->
            runCatching { t.pause(); t.flush() }
        }
    }

    fun releaseModel(id: String) {
        if (loadedSttId == id) {
            runCatching { recognizer?.release() }
            recognizer = null
            loadedSttId = ""
            loadedSttLang = ""
        }
        if (loadedTtsId == id) {
            runCatching { tts?.release() }
            tts = null
            loadedTtsId = ""
        }
    }

    private fun cleanTranscript(text: String): String {
        val t = text.replace(Regex("\\s+"), " ").trim()
        if (t.isEmpty() || hallucinationRegex.matches(t)) return ""
        return t
    }
}
