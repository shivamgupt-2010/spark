package ai.antigem.data.updater

import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import okhttp3.OkHttpClient
import okhttp3.Request

private val versionPattern = Regex("""[0-9]+\.[0-9]+\.[0-9]+(?:-(?:beta|alpha)\.[1-9][0-9]*)?""")
private val shaPattern = Regex("[a-f0-9]{64}")
private val json = Json { ignoreUnknownKeys = true }

@Serializable
private data class Asset(val size: Long, val sha256: String)

@Serializable
private data class Release(
    @SerialName("version_code") val code: Int,
    @SerialName("version_name") val name: String,
    @SerialName("published_at") val publishedAt: String,
    val changelog: List<String>,
    val assets: Map<String, Asset>,
    @SerialName("min_supported_version_code") val minimum: Int = 0,
    @SerialName("is_critical") val critical: Boolean = false
) {
    fun apk(suffix: String, repoUrl: String): PublishedApk {
        val candidates = if (suffix.isEmpty()) {
            listOf("Spark-v$name-arm64.apk", "Spark-v$name.apk", "AntiGem-v$name.apk")
        } else {
            listOf("Spark-v$name$suffix.apk", "AntiGem-v$name$suffix.apk")
        }
        for (fileName in candidates) {
            val asset = assets[fileName] ?: continue
            return PublishedApk(name, suffix, asset.size, asset.sha256, repoUrl, fileName)
        }
        throw IOException("Missing APK for v$name$suffix")
    }
}

/** Construct download URLs only from a validated tag, asset name, and the local build variant. */
class PublishedApk internal constructor(
    version: String,
    suffix: String,
    val size: Long,
    val sha256: String,
    private val repoUrl: String,
    assetName: String = if (suffix.isEmpty()) "Spark-v$version-arm64.apk" else "Spark-v$version$suffix.apk"
) {
    init {
        require(versionPattern.matches(version) && suffix in setOf("", "-chroot", "-x86_64"))
        require(size in 1..Int.MAX_VALUE.toLong() && shaPattern.matches(sha256))
        require(assetName.matches(Regex("""[A-Za-z0-9._-]+\.apk""")))
    }

    val url = "${repoUrl.trimEnd('/')}/releases/download/v$version/$assetName"

    internal suspend fun copyVerified(input: InputStream, output: OutputStream, progress: suspend (Long) -> Unit) {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(32 * 1024)
        var count = 0L
        while (true) {
            val read = input.read(buffer)
            if (read == -1) break
            count += read
            if (count > size) throw InvalidApk()
            digest.update(buffer, 0, read)
            output.write(buffer, 0, read)
            progress(count)
        }
        if (count != size || digest.digest().toHexString() != sha256) throw InvalidApk()
    }
}

internal class InvalidApk : IOException("APK does not match the published release")
internal class ReleaseHttpError(val status: Int) : IOException("Failed to fetch release metadata (HTTP $status)")

/** Discovery only reads metadata. The first APK request belongs to the user's download action. */
internal class PublishedUpdates(
    private val client: OkHttpClient,
    private val installedCode: Int,
    private val installedName: String,
    private val alpha: Boolean,
    private val installedBeta: Boolean,
    private val includeBeta: Boolean,
    private val feedUrl: String,
    private val repoUrl: String
) {
    private fun read(url: String): String {
        val request = Request.Builder().url(url)
            .header("User-Agent", "Spark-Updater/$installedName")
            .header("Cache-Control", "no-cache")
            .build()
        return client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw ReleaseHttpError(response.code)
            response.body?.string().orEmpty()
        }
    }

    private fun readJson(url: String): JsonObject = json.parseToJsonElement(read(url)).jsonObject

    private fun entry(block: JsonObject, channel: String): Release {
        val release = json.decodeFromJsonElement<Release>(block)
        val actual = release.name.substringAfter('-', "stable").substringBefore('.')
        require(versionPattern.matches(release.name) && actual == channel && release.code > 0 &&
            release.publishedAt.isNotBlank()) { "Invalid $channel release" }
        return release
    }

    private fun latestFromFeed(): Release? {
        if (feedUrl.isBlank()) return null
        val feed = readJson(feedUrl)
        // Alpha is a different app. It must never be offered a stable or beta APK.
        if (alpha) return feed["alpha"]?.let { entry(it.jsonObject, "alpha") }
        val stable = entry(feed, "stable")
        if (!installedBeta && !includeBeta) return stable
        val preview = feed["beta"]?.let { entry(it.jsonObject, "beta") } ?: return stable
        // The stable channel owns the minimum supported build and critical-update policy for both.
        return if (preview.code > stable.code) preview.copy(minimum = stable.minimum, critical = stable.critical)
        else stable
    }

    private fun latestFromGitHubReleases(suffix: String): AppUpdateInfo? {
        val apiBase = releaseApiUrl()
        val rawReleases: List<Tag> = if (alpha || installedBeta || includeBeta) {
            val arr = json.parseToJsonElement(read("$apiBase?per_page=10")).jsonArray
            arr.map { json.decodeFromJsonElement<Tag>(it.jsonObject) }
        } else {
            listOf(json.decodeFromJsonElement<Tag>(readJson("$apiBase/latest")))
        }
        val matching = rawReleases
            .filter { !it.draft && it.tag.startsWith("v") }
            .filter {
                val ver = it.tag.removePrefix("v")
                if (!versionPattern.matches(ver)) return@filter false
                val ch = ver.substringAfter('-', "stable").substringBefore('.')
                when {
                    alpha -> ch == "alpha"
                    installedBeta || includeBeta -> ch == "stable" || ch == "beta"
                    else -> ch == "stable" && !it.prerelease
                }
            }
            .sortedWith { a, b -> compareVersions(b.tag.removePrefix("v"), a.tag.removePrefix("v")) }

        for (rel in matching) {
            val ver = rel.tag.removePrefix("v")
            if (compareVersions(ver, installedName) <= 0) return null
            val apkCandidates = if (suffix.isEmpty()) {
                listOf("Spark-v$ver-arm64.apk", "Spark-v$ver.apk", "AntiGem-v$ver.apk")
            } else {
                listOf("Spark-v$ver$suffix.apk", "AntiGem-v$ver$suffix.apk")
            }
            val asset = rel.assets.firstOrNull { a -> a.state == "uploaded" && a.name in apkCandidates }
                ?: continue
            val sha = asset.digest.orEmpty().removePrefix("sha256:").lowercase().takeIf { shaPattern.matches(it) }
                ?: fetchShaFromSumsAsset(rel.assets, asset.name)
                ?: continue
            val notes = rel.body.orEmpty()
                .lineSequence()
                .map { it.trim().removePrefix("- ").removePrefix("* ").trim() }
                .filter { it.isNotBlank() && !it.startsWith("#") }
                .take(12)
                .toList()
            val syntheticCode = maxOf(installedCode + 1, semverCode(ver))
            return AppUpdateInfo(
                versionCode = syntheticCode,
                versionName = ver,
                currentVersionCode = installedCode,
                currentVersionName = installedName,
                apk = PublishedApk(ver, suffix, asset.size, sha, repoUrl, asset.name),
                changelog = notes.ifEmpty { listOf("Spark v$ver is available on GitHub Releases.") },
                isCritical = false,
                installedBeta = installedBeta
            )
        }
        return null
    }

    private fun fetchShaFromSumsAsset(assets: List<TagAsset>, targetFileName: String): String? {
        val sumsAsset = assets.firstOrNull { it.name == "SHA256SUMS.txt" && it.state == "uploaded" && !it.downloadUrl.isNullOrBlank() }
            ?: return null
        val text = runCatching { read(sumsAsset.downloadUrl!!) }.getOrNull() ?: return null
        for (line in text.lineSequence()) {
            val parts = line.trim().split(Regex("\\s+"))
            if (parts.size >= 2 && parts[1].removePrefix("*") == targetFileName && shaPattern.matches(parts[0].lowercase())) {
                return parts[0].lowercase()
            }
        }
        return null
    }

    fun checkForUpdates(suffix: String): AppUpdateInfo? {
        if (feedUrl.isNotBlank()) {
            val fromFeed = runCatching {
                val release = latestFromFeed() ?: return@runCatching null
                if (release.code <= installedCode && compareVersions(release.name, installedName) <= 0) return@runCatching null
                AppUpdateInfo(
                    versionCode = release.code,
                    versionName = release.name,
                    currentVersionCode = installedCode,
                    currentVersionName = installedName,
                    apk = release.apk(suffix, repoUrl),
                    changelog = release.changelog,
                    isCritical = release.critical || installedCode < release.minimum,
                    installedBeta = installedBeta
                )
            }
            if (fromFeed.isSuccess && fromFeed.getOrNull() != null) return fromFeed.getOrNull()
        }
        return latestFromGitHubReleases(suffix)
    }

    // Only for a user-requested switch to the chroot build. If the feed is unavailable or
    // behind the installed version, look up the same tag's metadata without probing the APK.
    fun findChrootBuild(): PublishedApk {
        val latest = runCatching { latestFromFeed()?.takeIf { it.code >= installedCode }?.apk("-chroot", repoUrl) }.getOrNull()
        if (latest != null) return latest
        require(versionPattern.matches(installedName))
        val tag = "v$installedName"
        val release = json.decodeFromJsonElement<Tag>(readJson("${releaseApiUrl()}/tags/$tag"))
        val asset = release.assets.firstOrNull {
            it.name == "Spark-$tag-chroot.apk" || it.name == "AntiGem-$tag-chroot.apk"
        }
        if (release.draft || release.tag != tag || asset == null || asset.state != "uploaded") {
            throw IOException("No published chroot APK for $tag")
        }
        val sha = asset.digest.orEmpty().removePrefix("sha256:").lowercase().takeIf { shaPattern.matches(it) }
            ?: fetchShaFromSumsAsset(release.assets, asset.name)
            ?: throw IOException("No checksum for $tag chroot APK")
        return PublishedApk(installedName, "-chroot", asset.size, sha, repoUrl, asset.name)
    }

    private fun releaseApiUrl(): String {
        val clean = repoUrl.trimEnd('/')
        return clean.replace("https://github.com/", "https://api.github.com/repos/") + "/releases"
    }

    internal companion object {
        fun semverCode(version: String): Int {
            val core = version.substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
            val major = core.getOrElse(0) { 0 }.coerceIn(0, 2000)
            val minor = core.getOrElse(1) { 0 }.coerceIn(0, 999)
            val patch = core.getOrElse(2) { 0 }.coerceIn(0, 999)
            return major * 1_000_000 + minor * 1_000 + patch
        }

        fun compareVersions(a: String, b: String): Int {
            fun parse(v: String): IntArray {
                val core = v.substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
                val pre = v.substringAfter('-', "")
                val rank = when {
                    pre.isEmpty() -> 2
                    pre.startsWith("beta.") -> 1
                    else -> 0
                }
                val preNum = pre.substringAfter('.', "0").toIntOrNull() ?: 0
                return intArrayOf(
                    core.getOrElse(0) { 0 },
                    core.getOrElse(1) { 0 },
                    core.getOrElse(2) { 0 },
                    rank,
                    preNum
                )
            }
            val pa = parse(a)
            val pb = parse(b)
            for (i in pa.indices) {
                if (pa[i] != pb[i]) return pa[i].compareTo(pb[i])
            }
            return 0
        }
    }

    @Serializable
    private data class Tag(
        @SerialName("tag_name") val tag: String,
        val draft: Boolean = false,
        val prerelease: Boolean = false,
        val body: String? = null,
        val assets: List<TagAsset> = emptyList()
    )

    @Serializable
    private data class TagAsset(
        val name: String,
        val state: String,
        val size: Long,
        val digest: String? = null,
        @SerialName("browser_download_url") val downloadUrl: String? = null
    )
}
