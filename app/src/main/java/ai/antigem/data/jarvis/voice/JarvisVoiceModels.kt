package ai.antigem.data.jarvis.voice

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Downloadable offline speech models for Jarvis (official k2-fsa/sherpa-onnx releases).
 * Everything lives under app-private filesDir/jarvis_voice/models/<id>/.
 * AndroidManifest already sets allowBackup=false, and extraction guards against zip-slip and symlinks.
 */
object JarvisVoiceModels {
    private const val TAG = "JarvisVoiceModels"
    private const val MAX_ARCHIVE_BYTES = 450L * 1024L * 1024L
    private const val MAX_EXTRACTED_BYTES = 900L * 1024L * 1024L

    enum class Kind { STT_WHISPER, TTS_PIPER }

    data class ModelSpec(
        val id: String,
        val kind: Kind,
        val language: String,
        val title: String,
        val subtitle: String,
        val sizeMb: Int,
        val url: String,
        val sha256: String? = null
    )

    sealed class DownloadState {
        data object Idle : DownloadState()
        data class Downloading(val progress: Float, val bytesRead: Long, val totalBytes: Long) : DownloadState()
        data object Extracting : DownloadState()
        data object Installed : DownloadState()
        data class Error(val message: String) : DownloadState()
    }

    val STT_MODELS = listOf(
        ModelSpec(
            id = "whisper_tiny",
            kind = Kind.STT_WHISPER,
            language = "multi",
            title = "Whisper Tiny (EN + HI)",
            subtitle = "Fast offline recognition for English, Hindi & Hinglish · great for wake phrase",
            sizeMb = 111,
            url = "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/sherpa-onnx-whisper-tiny.tar.bz2"
        ),
        ModelSpec(
            id = "whisper_base",
            kind = Kind.STT_WHISPER,
            language = "multi",
            title = "Whisper Base (EN + HI)",
            subtitle = "Higher accuracy offline recognition for English, Hindi & Hinglish",
            sizeMb = 198,
            url = "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/sherpa-onnx-whisper-base.tar.bz2"
        )
    )

    val TTS_MODELS = listOf(
        ModelSpec(
            id = "piper_en_amy",
            kind = Kind.TTS_PIPER,
            language = "en",
            title = "Amy · English (US)",
            subtitle = "Warm natural female neural voice (int8 offline)",
            sizeMb = 20,
            url = "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/vits-piper-en_US-amy-medium-int8.tar.bz2",
            sha256 = "bd23c0aa629eb3719448582f45ede49e8fa6a679061fed5eab16a6a6fd8e7e82"
        ),
        ModelSpec(
            id = "piper_en_lessac",
            kind = Kind.TTS_PIPER,
            language = "en",
            title = "Lessac · English (US)",
            subtitle = "Crisp clear assistant neural voice (int8 offline)",
            sizeMb = 20,
            url = "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/vits-piper-en_US-lessac-medium-int8.tar.bz2",
            sha256 = "f1c6d0295cf16087b05f80fdca5b44daca5cd78e2c425d419a42ba34929805f9"
        ),
        ModelSpec(
            id = "piper_hi_priyamvada",
            kind = Kind.TTS_PIPER,
            language = "hi",
            title = "Priyamvada · Hindi (India)",
            subtitle = "Clear natural Hindi female neural voice (int8 offline)",
            sizeMb = 20,
            url = "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/vits-piper-hi_IN-priyamvada-medium-int8.tar.bz2",
            sha256 = "2997c7bbc211e524af83dfdffe7712942f10bd76c079a526af2e09d1f36a92f2"
        ),
        ModelSpec(
            id = "piper_hi_rohan",
            kind = Kind.TTS_PIPER,
            language = "hi",
            title = "Rohan · Hindi (India)",
            subtitle = "Clear natural Hindi male neural voice (int8 offline)",
            sizeMb = 20,
            url = "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/vits-piper-hi_IN-rohan-medium-int8.tar.bz2",
            sha256 = "b306822fe16516d3c882e070a7205d781524bd9e8f2d121c3da3e504afe20e05"
        ),
        ModelSpec(
            id = "piper_hi_pratham",
            kind = Kind.TTS_PIPER,
            language = "hi",
            title = "Pratham · Hindi (India)",
            subtitle = "Deep Hindi male neural voice (int8 offline)",
            sizeMb = 20,
            url = "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/vits-piper-hi_IN-pratham-medium-int8.tar.bz2",
            sha256 = "20f568c56207c13b9a0d9478aec8b7d1449122e618aeebc7211f6abc942b58b7"
        )
    )

    val ALL_MODELS = STT_MODELS + TTS_MODELS

    private val http by lazy {
        OkHttpClient.Builder()
            .followRedirects(true)
            .followSslRedirects(false)
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(120, TimeUnit.SECONDS)
            .build()
    }

    private val _states = MutableStateFlow<Map<String, DownloadState>>(emptyMap())
    val states: StateFlow<Map<String, DownloadState>> = _states.asStateFlow()

    private val downloadMutex = Mutex()
    private val activeCalls = ConcurrentHashMap<String, okhttp3.Call>()
    private val safeId = Regex("^[a-z0-9_]+$")

    fun cancel(id: String) {
        activeCalls.remove(id)?.cancel()
    }

    fun spec(id: String): ModelSpec? = ALL_MODELS.firstOrNull { it.id == id }

    private fun rootDir(context: Context): File = File(context.applicationContext.filesDir, "jarvis_voice/models")

    fun modelDir(context: Context, id: String): File {
        require(safeId.matches(id)) { "Invalid model id" }
        return File(rootDir(context), id)
    }

    /** Returns the extracted inner directory holding the model files, or null if not yet installed. */
    fun installedDir(context: Context, id: String): File? {
        val spec = spec(id) ?: return null
        val dir = modelDir(context, id)
        if (!dir.isDirectory) return null
        return findModelPayloadDir(dir, spec.kind)
    }

    fun isInstalled(context: Context, id: String): Boolean = installedDir(context, id) != null

    fun firstInstalled(context: Context, kind: Kind, language: String? = null): String? =
        ALL_MODELS.firstOrNull { m ->
            m.kind == kind && (language == null || m.language == language) && isInstalled(context, m.id)
        }?.id

    fun refreshStates(context: Context) {
        val next = LinkedHashMap<String, DownloadState>()
        for (m in ALL_MODELS) {
            val existing = _states.value[m.id]
            next[m.id] = when {
                existing is DownloadState.Downloading || existing is DownloadState.Extracting -> existing
                isInstalled(context, m.id) -> DownloadState.Installed
                existing is DownloadState.Error -> existing
                else -> DownloadState.Idle
            }
        }
        _states.value = next
    }

    private fun setState(id: String, state: DownloadState) {
        _states.value = _states.value.toMutableMap().apply { put(id, state) }
    }

    suspend fun download(context: Context, id: String): Result<Unit> = withContext(Dispatchers.IO) {
        val spec = spec(id) ?: return@withContext Result.failure(IllegalArgumentException("Unknown model: $id"))
        if (isInstalled(context, id)) {
            setState(id, DownloadState.Installed)
            return@withContext Result.success(Unit)
        }
        downloadMutex.withLock {
            if (isInstalled(context, id)) {
                setState(id, DownloadState.Installed)
                return@withLock Result.success(Unit)
            }
            val app = context.applicationContext
            val targetDir = modelDir(app, id)
            val stagingDir = File(rootDir(app), ".staging_$id")
            val archiveFile = File(rootDir(app), ".download_$id.tar.bz2.part")
            try {
                rootDir(app).mkdirs()
                stagingDir.deleteRecursively()
                archiveFile.delete()
                setState(id, DownloadState.Downloading(0f, 0L, spec.sizeMb * 1024L * 1024L))

                val req = Request.Builder().url(spec.url).header("User-Agent", "Spark-Android").build()
                val call = http.newCall(req)
                activeCalls[id] = call
                val digest = MessageDigest.getInstance("SHA-256")
                try {
                    call.execute().use { resp ->
                        if (!resp.isSuccessful) error("Download failed (HTTP ${resp.code})")
                        val body = resp.body ?: error("Empty response body")
                        val total = body.contentLength().takeIf { it > 0 } ?: (spec.sizeMb * 1024L * 1024L)
                        if (total > MAX_ARCHIVE_BYTES) error("Archive exceeds safety limit")
                        body.byteStream().use { input ->
                            FileOutputStream(archiveFile).use { out ->
                                val buf = ByteArray(32 * 1024)
                                var readTotal = 0L
                                var lastEmit = 0L
                                while (true) {
                                    val r = input.read(buf)
                                    if (r <= 0) break
                                    readTotal += r
                                    if (readTotal > MAX_ARCHIVE_BYTES) error("Archive exceeds safety limit")
                                    digest.update(buf, 0, r)
                                    out.write(buf, 0, r)
                                    val now = System.currentTimeMillis()
                                    if (now - lastEmit > 150) {
                                        lastEmit = now
                                        setState(id, DownloadState.Downloading((readTotal.toFloat() / total.coerceAtLeast(1L)).coerceIn(0f, 1f), readTotal, total))
                                    }
                                }
                            }
                        }
                    }
                } finally {
                    activeCalls.remove(id)
                }

                // Verify pinned SHA-256 checksum when available (all official Piper voices are pinned)
                val expectedSha = spec.sha256
                if (!expectedSha.isNullOrBlank()) {
                    val actualSha = digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
                    if (!actualSha.equals(expectedSha, ignoreCase = true)) {
                        error("Checksum verification failed — please retry the download.")
                    }
                }

                setState(id, DownloadState.Extracting)
                stagingDir.mkdirs()
                extractTarBz2Safe(archiveFile, stagingDir)
                archiveFile.delete()

                val payload = findModelPayloadDir(stagingDir, spec.kind)
                    ?: error("Downloaded archive is missing expected ONNX model files")

                targetDir.deleteRecursively()
                if (!stagingDir.renameTo(targetDir)) {
                    stagingDir.copyRecursively(targetDir, overwrite = true)
                    stagingDir.deleteRecursively()
                }
                if (findModelPayloadDir(targetDir, spec.kind) == null) {
                    error("Failed to finalize model files")
                }
                Log.i(TAG, "Installed offline voice model $id (${payload.name})")
                setState(id, DownloadState.Installed)
                Result.success(Unit)
            } catch (e: CancellationException) {
                archiveFile.delete()
                stagingDir.deleteRecursively()
                setState(id, DownloadState.Idle)
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Failed to install $id: ${e.message}")
                archiveFile.delete()
                stagingDir.deleteRecursively()
                setState(id, DownloadState.Error(e.message ?: "Download failed"))
                Result.failure(e)
            }
        }
    }

    fun delete(context: Context, id: String) {
        if (!safeId.matches(id)) return
        SherpaVoiceEngine.releaseModel(id)
        modelDir(context, id).deleteRecursively()
        setState(id, DownloadState.Idle)
    }

    private fun extractTarBz2Safe(archive: File, destDir: File) {
        val canonicalRoot = destDir.canonicalFile
        var totalWritten = 0L
        FileInputStream(archive).use { fis ->
            BufferedInputStream(fis, 32 * 1024).use { bis ->
                BZip2CompressorInputStream(bis, true).use { bzis ->
                    TarArchiveInputStream(bzis).use { tis ->
                        val buf = ByteArray(32 * 1024)
                        while (true) {
                            val entry = tis.nextEntry ?: break
                            if (entry.isSymbolicLink || entry.isLink) continue
                            val name = entry.name.replace('\\', '/').trimStart('/')
                            if (name.isBlank() || name.contains("..")) continue
                            val outFile = File(canonicalRoot, name).canonicalFile
                            if (!outFile.path.startsWith(canonicalRoot.path + File.separator) && outFile != canonicalRoot) {
                                error("Unsafe archive path rejected")
                            }
                            if (entry.isDirectory) {
                                outFile.mkdirs()
                                continue
                            }
                            outFile.parentFile?.mkdirs()
                            FileOutputStream(outFile).use { fos ->
                                while (true) {
                                    val r = tis.read(buf)
                                    if (r <= 0) break
                                    totalWritten += r
                                    if (totalWritten > MAX_EXTRACTED_BYTES) error("Extracted size exceeds limit")
                                    fos.write(buf, 0, r)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    internal fun findModelPayloadDir(root: File, kind: Kind): File? {
        val candidates = ArrayList<File>()
        candidates += root
        root.listFiles()?.filter { it.isDirectory }?.forEach { candidates += it }
        return candidates.firstOrNull { dir ->
            val files = dir.listFiles()?.map { it.name }.orEmpty()
            when (kind) {
                Kind.STT_WHISPER -> {
                    val hasEnc = files.any { it.endsWith("encoder.int8.onnx") || it.endsWith("encoder.onnx") }
                    val hasDec = files.any { it.endsWith("decoder.int8.onnx") || it.endsWith("decoder.onnx") }
                    val hasTok = files.any { it.endsWith("tokens.txt") }
                    hasEnc && hasDec && hasTok
                }
                Kind.TTS_PIPER -> {
                    val hasOnnx = files.any { it.endsWith(".onnx") }
                    val hasTok = "tokens.txt" in files
                    hasOnnx && hasTok
                }
            }
        }
    }

    internal fun pickWhisperFiles(dir: File): Triple<File, File, File>? {
        val files = dir.listFiles().orEmpty()
        val enc = files.firstOrNull { it.name.endsWith("encoder.int8.onnx") }
            ?: files.firstOrNull { it.name.endsWith("encoder.onnx") }
            ?: return null
        val dec = files.firstOrNull { it.name.endsWith("decoder.int8.onnx") }
            ?: files.firstOrNull { it.name.endsWith("decoder.onnx") }
            ?: return null
        val tok = files.firstOrNull { it.name.endsWith("tokens.txt") } ?: return null
        return Triple(enc, dec, tok)
    }

    internal fun pickPiperFiles(dir: File): Triple<File, File, File>? {
        val files = dir.listFiles().orEmpty()
        val model = files.firstOrNull { it.name.endsWith(".onnx") } ?: return null
        val tokens = files.firstOrNull { it.name == "tokens.txt" } ?: return null
        val dataDir = files.firstOrNull { it.isDirectory && it.name == "espeak-ng-data" } ?: return null
        return Triple(model, tokens, dataDir)
    }
}
