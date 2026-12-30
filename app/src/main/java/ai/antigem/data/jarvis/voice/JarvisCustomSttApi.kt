package ai.antigem.data.jarvis.voice

import ai.antigem.data.jarvis.JarvisPreferences
import ai.antigem.data.security.BoundSecrets
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.TimeUnit

/**
 * OpenAI-compatible HTTP STT client for Jarvis (Groq Whisper, OpenAI Whisper, or self-hosted
 * faster-whisper / whisper.cpp at http://127.0.0.1:<port>/v1).
 *
 * Security:
 * - API keys are encrypted at rest with Android Keystore AES-256-GCM bound to origin.
 * - HTTPS required except loopback (localhost, 127.0.0.1, ::1).
 * - Redirects disabled; error bodies never echoed to avoid leaking credentials or speech.
 */
object JarvisCustomSttApi {
    private val secrets = BoundSecrets("antigem.speech")
    private val json = Json { ignoreUnknownKeys = true }
    private val http by lazy {
        OkHttpClient.Builder()
            .followRedirects(false)
            .followSslRedirects(false)
            .retryOnConnectionFailure(false)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .callTimeout(60, TimeUnit.SECONDS)
            .build()
    }

    const val PRESET_GROQ_URL = "https://api.groq.com/openai/v1"
    const val PRESET_GROQ_MODEL = "whisper-large-v3-turbo"
    const val PRESET_OPENAI_URL = "https://api.openai.com/v1"
    const val PRESET_OPENAI_MODEL = "whisper-1"
    const val PRESET_LOCAL_URL = "http://127.0.0.1:8000/v1"
    const val PRESET_LOCAL_MODEL = "whisper-1"

    fun normalizedOrigin(baseUrl: String): String? {
        val cleaned = baseUrl.trim().trimEnd('/')
        if (cleaned.isEmpty()) return null
        val parsed = cleaned.toHttpUrlOrNull() ?: return null
        if (parsed.username.isNotEmpty() || parsed.password.isNotEmpty() || parsed.fragment != null) return null
        val loopback = parsed.host in setOf("localhost", "127.0.0.1", "::1")
        if (!parsed.isHttps && !loopback) return null
        return parsed.newBuilder().encodedPath("/").query(null).build().toString().removeSuffix("/")
    }

    fun isLoopbackUrl(baseUrl: String): Boolean {
        val host = baseUrl.trim().toHttpUrlOrNull()?.host ?: return false
        return host in setOf("localhost", "127.0.0.1", "::1")
    }

    private fun binding(origin: String) = "jarvis/stt/$origin"

    suspend fun saveKey(baseUrl: String, key: String): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val trimmed = key.trim()
            if (trimmed.isEmpty()) {
                JarvisPreferences.sttApiEncryptedKey.set("")
                JarvisPreferences.sttApiKeyOrigin.set("")
                return@withContext Result.success(Unit)
            }
            val origin = normalizedOrigin(baseUrl) ?: return@withContext Result.failure(IllegalArgumentException("Enter a valid HTTPS (or localhost) STT URL first."))
            val encrypted = secrets.encrypt(trimmed, binding(origin))
            JarvisPreferences.sttApiKeyOrigin.set(origin)
            JarvisPreferences.sttApiEncryptedKey.set(encrypted)
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun hasValidKey(baseUrl: String): Boolean {
        val origin = normalizedOrigin(baseUrl) ?: return false
        return JarvisPreferences.sttApiEncryptedKey.value.isNotBlank() &&
            JarvisPreferences.sttApiKeyOrigin.value == origin
    }

    private suspend fun decryptKey(origin: String): String = withContext(Dispatchers.IO) {
        val enc = JarvisPreferences.sttApiEncryptedKey.value
        val boundOrigin = JarvisPreferences.sttApiKeyOrigin.value
        if (enc.isBlank() || boundOrigin != origin) return@withContext ""
        secrets.decrypt(enc, binding(origin))
    }

    suspend fun transcribe(
        pcm16k: ShortArray,
        sampleRate: Int = 16000,
        language: String = JarvisPreferences.sttLanguage.value
    ): Result<String> = withContext(Dispatchers.IO) {
        val baseUrl = JarvisPreferences.sttApiUrl.value.trim().trimEnd('/')
        val origin = normalizedOrigin(baseUrl)
            ?: return@withContext Result.failure(IllegalStateException("Set a valid HTTPS (or localhost) STT URL in Settings → Jarvis → Speech recognition."))
        val endpoint = if (baseUrl.endsWith("/audio/transcriptions")) baseUrl else "$baseUrl/audio/transcriptions"
        val model = JarvisPreferences.sttApiModel.value.trim().ifBlank { PRESET_GROQ_MODEL }
        val apiKey = try {
            decryptKey(origin)
        } catch (_: Exception) {
            return@withContext Result.failure(IllegalStateException("Saved STT API key could not be unlocked. Re-enter it in Settings."))
        }
        if (apiKey.isBlank() && !isLoopbackUrl(baseUrl)) {
            return@withContext Result.failure(IllegalStateException("Add an STT API key in Settings → Jarvis → Speech recognition."))
        }

        val wav = pcm16ToWav(pcm16k, sampleRate)
        val bodyBuilder = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("model", model)
            .addFormDataPart("response_format", "json")
            .addFormDataPart("file", "speech.wav", wav.toRequestBody("audio/wav".toMediaType()))
        val lang = language.trim().lowercase().substringBefore('-').substringBefore('_')
        if (lang.isNotEmpty() && lang != "auto" && lang != "multi" && lang != "hinglish") {
            bodyBuilder.addFormDataPart("language", lang)
        }

        val req = Request.Builder()
            .url(endpoint)
            .apply { if (apiKey.isNotBlank()) header("Authorization", "Bearer $apiKey") }
            .post(bodyBuilder.build())
            .build()

        try {
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    val msg = when (resp.code) {
                        401, 403 -> "STT API rejected the key (HTTP ${resp.code})."
                        429 -> "STT API rate limit reached (HTTP 429)."
                        else -> "STT API request failed (HTTP ${resp.code})."
                    }
                    return@withContext Result.failure(IllegalStateException(msg))
                }
                val text = resp.body?.string().orEmpty()
                val transcript = runCatching {
                    json.parseToJsonElement(text).jsonObject["text"]?.jsonPrimitive?.contentOrNull.orEmpty()
                }.getOrDefault("").trim()
                Result.success(transcript)
            }
        } catch (_: IOException) {
            Result.failure(IllegalStateException("Could not reach the STT server."))
        }
    }

    internal fun pcm16ToWav(samples: ShortArray, sampleRate: Int): ByteArray {
        val dataBytes = samples.size * 2
        val totalBytes = 44 + dataBytes
        val out = ByteArrayOutputStream(totalBytes)
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt(36 + dataBytes)
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16) // PCM chunk size
            putShort(1) // PCM format
            putShort(1) // Mono
            putInt(sampleRate)
            putInt(sampleRate * 2) // byte rate
            putShort(2) // block align
            putShort(16) // bits per sample
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(dataBytes)
        }
        out.write(header.array())
        val pcmBuf = ByteBuffer.allocate(dataBytes).order(ByteOrder.LITTLE_ENDIAN)
        for (s in samples) pcmBuf.putShort(s)
        out.write(pcmBuf.array())
        return out.toByteArray()
    }
}
