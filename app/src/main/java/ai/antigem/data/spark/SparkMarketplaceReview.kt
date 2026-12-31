package ai.antigem.data.spark

import ai.antigem.BuildConfig
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

/**
 * All 9 publishable Shiv Marketplace asset categories.
 * Every submission enters `pending_review` first and goes live only after a server-verified admin
 * approves it via `review_marketplace_asset()`.
 */
enum class SparkAssetType(val id: String, val label: String) {
    APP("app", "Apps"),
    PLUGIN("plugin", "Plugins"),
    SKILL("skill", "Skills"),
    MCP("mcp", "MCPs"),
    MINIAPP("miniapp", "Miniapps"),
    TOOL("tool", "Tools"),
    AGENT_PERSONA("agent_persona", "Personas"),
    VOICE_PACK("voice_pack", "Voice Packs"),
    VIDEO("video", "Videos");

    companion object {
        fun fromId(id: String): SparkAssetType = entries.firstOrNull { it.id == id } ?: TOOL
    }
}

@Serializable
data class SparkMarketplaceAsset(
    val id: String,
    @SerialName("publisher_id") val publisherId: String = "",
    @SerialName("publisher_name") val publisherName: String = "",
    @SerialName("asset_type") val assetType: String = "tool",
    val title: String,
    val description: String = "",
    @SerialName("version_name") val versionName: String = "1.0.0",
    @SerialName("download_url") val downloadUrl: String,
    @SerialName("preview_url") val previewUrl: String? = null,
    @SerialName("package_name") val packageName: String? = null,
    val sha256: String? = null,
    @SerialName("signing_cert_sha256") val signingCertSha256: String? = null,
    @SerialName("size_bytes") val sizeBytes: Long = 0L,
    val status: String = "pending_review", // pending_review | approved | rejected
    val published: Boolean = false,
    @SerialName("watermark_free") val watermarkFree: Boolean = false,
    @SerialName("review_note") val reviewNote: String = "",
    @SerialName("reviewed_at") val reviewedAt: String? = null,
    @SerialName("created_at") val createdAt: String = ""
)

@Serializable
data class SparkEntitlementsDto(
    @SerialName("user_id") val userId: String = "",
    val role: String = "user",
    @SerialName("is_admin") val isAdmin: Boolean = false,
    val plan: String = "spark_free",
    @SerialName("shivai_plus_unlocked") val shivAiPlusUnlocked: Boolean = false,
    @SerialName("unlimited_usage") val unlimitedUsage: Boolean = false,
    @SerialName("watermark_free") val watermarkFree: Boolean = false
)

class SparkMarketplaceClient(
    private val endpoint: String = BuildConfig.SPARK_SUPABASE_URL,
    private val apiKey: String = BuildConfig.SPARK_SUPABASE_ANON_KEY,
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).build()
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val jsonType = "application/json".toMediaType()
    private val uuidRegex = Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$")

    private fun base(): String = endpoint.trimEnd('/')
    fun isConfigured(): Boolean = endpoint.startsWith("https://") && apiKey.isNotBlank()

    private fun Request.Builder.auth(session: SparkSession?): Request.Builder = apply {
        header("apikey", apiKey)
        header("Accept", "application/json")
        if (session != null) header("Authorization", "Bearer ${session.accessToken}")
    }

    private fun execute(req: Request): String = http.newCall(req).execute().use { res ->
        val body = res.body?.string().orEmpty()
        if (res.code == 401) error("Session expired — please sign in again.")
        if (!res.isSuccessful) error("Server error (${res.code}): ${body.take(180)}")
        body
    }

    fun fetchEntitlements(session: SparkSession): Result<SparkEntitlements> = runCatching {
        check(isConfigured()) { "Spark backend is not configured" }
        val req = Request.Builder()
            .url("${base()}/rest/v1/rpc/get_my_entitlements")
            .auth(session)
            .post("{}".toRequestBody(jsonType))
            .build()
        val dto = json.decodeFromString<SparkEntitlementsDto>(execute(req))
        SparkEntitlements(
            userId = dto.userId,
            role = dto.role,
            isAdmin = dto.isAdmin,
            plan = dto.plan,
            shivAiPlusUnlocked = dto.shivAiPlusUnlocked,
            unlimitedUsage = dto.unlimitedUsage,
            watermarkFree = dto.watermarkFree
        )
    }

    fun listApprovedAssets(session: SparkSession? = null, assetType: String? = null): Result<List<SparkMarketplaceAsset>> = runCatching {
        check(isConfigured()) { "Spark backend is not configured" }
        val filter = if (!assetType.isNullOrBlank() && SparkAssetType.entries.any { it.id == assetType }) {
            "&asset_type=eq.$assetType"
        } else ""
        val req = Request.Builder()
            .url("${base()}/rest/v1/marketplace_assets?select=*&status=eq.approved&published=eq.true$filter&order=created_at.desc&limit=100")
            .auth(session)
            .get()
            .build()
        json.decodeFromString<List<SparkMarketplaceAsset>>(execute(req))
    }

    fun listMySubmissions(session: SparkSession): Result<List<SparkMarketplaceAsset>> = runCatching {
        check(isConfigured()) { "Spark backend is not configured" }
        val uid = session.user.id.trim()
        require(uuidRegex.matches(uid)) { "Invalid user id" }
        val req = Request.Builder()
            .url("${base()}/rest/v1/marketplace_assets?select=*&publisher_id=eq.$uid&order=created_at.desc&limit=100")
            .auth(session)
            .get()
            .build()
        json.decodeFromString<List<SparkMarketplaceAsset>>(execute(req))
    }

    /** Admin-only query (enforced by Supabase RLS `profiles.role = 'admin'`). */
    fun listReviewQueue(session: SparkSession, status: String = "pending_review"): Result<List<SparkMarketplaceAsset>> = runCatching {
        check(isConfigured()) { "Spark backend is not configured" }
        val safeStatus = if (status in setOf("pending_review", "approved", "rejected")) status else "pending_review"
        val req = Request.Builder()
            .url("${base()}/rest/v1/marketplace_assets?select=*&status=eq.$safeStatus&order=created_at.asc&limit=100")
            .auth(session)
            .get()
            .build()
        json.decodeFromString<List<SparkMarketplaceAsset>>(execute(req))
    }

    fun submitAsset(
        session: SparkSession,
        assetType: SparkAssetType,
        title: String,
        description: String,
        versionName: String,
        downloadUrl: String,
        previewUrl: String?,
        packageName: String?,
        sha256: String?,
        signingCertSha256: String?,
        sizeBytes: Long
    ): Result<SparkMarketplaceAsset> = runCatching {
        check(isConfigured()) { "Spark backend is not configured" }
        val cleanTitle = title.trim()
        val cleanDesc = description.trim()
        val cleanUrl = downloadUrl.trim()
        val cleanPreview = previewUrl?.trim()?.ifBlank { null }
        val cleanSha = sha256?.trim()?.lowercase()?.ifBlank { null }
        val cleanCert = signingCertSha256?.trim()?.lowercase()?.ifBlank { null }
        require(cleanTitle.length in 2..100) { "Title must be 2–100 characters" }
        require(cleanDesc.length in 1..2000) { "Description is required (max 2000 chars)" }
        require(cleanUrl.startsWith("https://")) { "Download URL must start with https://" }
        if (cleanPreview != null) require(cleanPreview.startsWith("https://")) { "Preview URL must start with https://" }
        if (cleanSha != null) require(cleanSha.matches(Regex("^[a-f0-9]{64}$"))) { "SHA-256 must be 64 lowercase hex characters" }
        if (cleanCert != null) require(cleanCert.matches(Regex("^[a-f0-9]{64}$"))) { "Signing cert SHA-256 must be 64 hex characters" }
        if (assetType == SparkAssetType.APP) {
            require(!packageName.isNullOrBlank()) { "Package name is required for APK apps" }
            require(cleanSha != null && cleanCert != null) { "SHA-256 and signing certificate SHA-256 are required for APK apps" }
        }
        val payload = buildJsonObject {
            put("publisher_id", session.user.id)
            put("publisher_name", session.user.displayName.ifBlank { session.user.email.substringBefore('@') }.take(80))
            put("asset_type", assetType.id)
            put("title", cleanTitle)
            put("description", cleanDesc)
            put("version_name", versionName.trim().ifBlank { "1.0.0" }.take(40))
            put("download_url", cleanUrl)
            if (cleanPreview != null) put("preview_url", cleanPreview)
            if (!packageName.isNullOrBlank()) put("package_name", packageName.trim().take(160))
            if (cleanSha != null) put("sha256", cleanSha)
            if (cleanCert != null) put("signing_cert_sha256", cleanCert)
            put("size_bytes", sizeBytes.coerceAtLeast(0L))
            put("status", "pending_review")
            put("published", false)
            put("watermark_free", SparkEntitlementsState.isWatermarkFree())
        }.toString()
        val req = Request.Builder()
            .url("${base()}/rest/v1/marketplace_assets")
            .auth(session)
            .header("Prefer", "return=representation")
            .post(payload.toRequestBody(jsonType))
            .build()
        json.decodeFromString<List<SparkMarketplaceAsset>>(execute(req)).first()
    }

    /** Admin-only review action enforced server-side by `review_marketplace_asset()` SECURITY DEFINER RPC. */
    fun reviewAsset(session: SparkSession, assetId: String, approve: Boolean, note: String): Result<SparkMarketplaceAsset> = runCatching {
        check(isConfigured()) { "Spark backend is not configured" }
        val safeId = assetId.trim()
        require(uuidRegex.matches(safeId)) { "Invalid asset id" }
        val payload = buildJsonObject {
            put("p_asset_id", safeId)
            put("p_decision", if (approve) "approved" else "rejected")
            put("p_note", note.trim().take(1000))
        }.toString()
        val req = Request.Builder()
            .url("${base()}/rest/v1/rpc/review_marketplace_asset")
            .auth(session)
            .post(payload.toRequestBody(jsonType))
            .build()
        json.decodeFromString<SparkMarketplaceAsset>(execute(req))
    }

    fun deleteMySubmission(session: SparkSession, assetId: String): Result<Unit> = runCatching {
        val safeId = assetId.trim()
        require(uuidRegex.matches(safeId)) { "Invalid asset id" }
        val req = Request.Builder()
            .url("${base()}/rest/v1/marketplace_assets?id=eq.$safeId")
            .auth(session)
            .delete()
            .build()
        execute(req)
    }
}
