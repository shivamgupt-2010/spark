package ai.antigem.data.spark

import ai.antigem.BuildConfig
import ai.antigem.data.updater.AppUpdateManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Serializable
data class SparkPlan(
    val id: String,
    val name: String,
    @SerialName("price_inr_monthly") val priceInrMonthly: Int,
    val description: String
)

@Serializable
data class SparkAppListing(
    val id: String,
    @SerialName("package_name") val packageName: String,
    val name: String,
    val description: String,
    @SerialName("version_name") val versionName: String,
    @SerialName("version_code") val versionCode: Long,
    @SerialName("download_url") val downloadUrl: String,
    val sha256: String,
    @SerialName("signing_certificate_sha256") val signingCertificateSha256: String,
    @SerialName("size_bytes") val sizeBytes: Long,
    @SerialName("minimum_sdk") val minimumSdk: Int = 24,
    @SerialName("icon_url") val iconUrl: String? = null,
    val changelog: String = ""
)

@Serializable
data class SparkAccountUser(
    val id: String,
    val email: String,
    @SerialName("display_name") val displayName: String = "",
    val phone: String? = null,
    val role: String = "user"
)

@Serializable
data class SparkSession(
    @SerialName("access_token") val accessToken: String,
    @SerialName("refresh_token") val refreshToken: String,
    @SerialName("expires_at") val expiresAt: Long,
    val user: SparkAccountUser
)

@Serializable
private data class SparkUserDto(
    val id: String,
    val email: String = "",
    @SerialName("user_metadata") val userMetadata: SparkUserMetadataDto? = null
)

@Serializable
private data class SparkUserMetadataDto(
    @SerialName("display_name") val displayName: String = ""
)

@Serializable
private data class SparkProfileDto(
    val id: String,
    val email: String = "",
    @SerialName("display_name") val displayName: String = "",
    val phone: String? = null,
    val role: String = "user"
)

@Serializable
private data class SparkTokenResponse(
    @SerialName("access_token") val accessToken: String? = null,
    @SerialName("refresh_token") val refreshToken: String? = null,
    @SerialName("expires_in") val expiresIn: Long? = null,
    @SerialName("expires_at") val expiresAt: Long? = null,
    val user: SparkUserDto? = null
)

/** Public marketplace + Supabase auth client. All authorization is enforced by Supabase RLS. */
class SparkCatalogClient(
    private val endpoint: String = BuildConfig.SPARK_SUPABASE_URL,
    private val apiKey: String = BuildConfig.SPARK_SUPABASE_ANON_KEY,
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).build()
) {
    private val json = Json { ignoreUnknownKeys = true }

    fun isConfigured(): Boolean = endpoint.startsWith("https://") && apiKey.isNotBlank()

    private fun base(): String = endpoint.trimEnd('/')

    fun apps(): Result<List<SparkAppListing>> {
        if (!isConfigured()) return Result.failure(IllegalStateException("Spark App Store is not configured for this build"))
        return runCatching {
            val url = "${base()}/rest/v1/apps?select=*&published=eq.true&order=name.asc,version_code.desc"
            val request = Request.Builder().url(url)
                .header("apikey", apiKey)
                .header("Accept", "application/json")
                .header("User-Agent", "Spark/${BuildConfig.VERSION_NAME}").build()
            http.newCall(request).execute().use { response ->
                if (!response.isSuccessful) error(errorMessage(response.code, response.body?.string().orEmpty()))
                json.decodeFromString<List<SparkAppListing>>(response.body?.string().orEmpty())
            }
        }
    }

    fun plans(): Result<List<SparkPlan>> {
        if (!isConfigured()) return Result.failure(IllegalStateException("Spark App Store is not configured for this build"))
        return runCatching {
            val url = "${base()}/rest/v1/plans?select=id,name,price_inr_monthly,description&available=eq.true&order=sort_order.asc"
            val request = Request.Builder().url(url)
                .header("apikey", apiKey)
                .header("Accept", "application/json").build()
            http.newCall(request).execute().use { response ->
                if (!response.isSuccessful) error(errorMessage(response.code, response.body?.string().orEmpty()))
                json.decodeFromString<List<SparkPlan>>(response.body?.string().orEmpty())
            }
        }
    }

    fun signUp(email: String, password: String, displayName: String): Result<SparkSession> {
        val body = buildJsonObject {
            put("email", email)
            put("password", password)
            putJsonObject("data") { put("display_name", displayName) }
        }.toString()
        return authRequest("/auth/v1/signup", body)
    }

    fun signIn(email: String, password: String): Result<SparkSession> {
        val body = buildJsonObject {
            put("email", email)
            put("password", password)
        }.toString()
        return authRequest("/auth/v1/token?grant_type=password", body)
    }

    fun refresh(session: SparkSession): Result<SparkSession> {
        val body = buildJsonObject {
            put("refresh_token", session.refreshToken)
        }.toString()
        return runCatching {
            val request = Request.Builder().url(base() + "/auth/v1/token?grant_type=refresh_token")
                .header("apikey", apiKey).header("Content-Type", "application/json")
                .post(body.toRequestBody("application/json".toMediaType())).build()
            http.newCall(request).execute().use { response ->
                val text = response.body?.string().orEmpty()
                if (!response.isSuccessful) error(parseAuthError(text, response.code))
                val dto = json.decodeFromString<SparkTokenResponse>(text)
                val access = dto.accessToken ?: error("Could not refresh the session")
                val user = dto.user ?: error("Could not refresh the session")
                SparkSession(
                    accessToken = access,
                    refreshToken = dto.refreshToken ?: session.refreshToken,
                    expiresAt = dto.expiresAt ?: ((System.currentTimeMillis() / 1000L) + (dto.expiresIn ?: 3600L)),
                    user = SparkAccountUser(
                        id = user.id,
                        email = user.email,
                        displayName = user.userMetadata?.displayName ?: session.user.displayName,
                        phone = session.user.phone
                    )
                )
            }
        }
    }

    private fun authRequest(path: String, body: String): Result<SparkSession> = runCatching {
        if (!isConfigured()) error("Spark App Store is not configured for this build")
        val request = Request.Builder().url(base() + path)
            .header("apikey", apiKey)
            .header("Content-Type", "application/json")
            .header("Accept", "application/json")
            .post(body.toRequestBody("application/json".toMediaType())).build()
        http.newCall(request).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) error(parseAuthError(text, response.code))
            val dto = json.decodeFromString<SparkTokenResponse>(text)
            val user = dto.user ?: error("Account created, but no session was returned. Check Supabase email confirmation settings.")
            val access = dto.accessToken
                ?: error("Account created. Please sign in.")
            SparkSession(
                accessToken = access,
                refreshToken = dto.refreshToken.orEmpty(),
                expiresAt = dto.expiresAt ?: ((System.currentTimeMillis() / 1000L) + (dto.expiresIn ?: 3600L)),
                user = SparkAccountUser(
                    id = user.id,
                    email = user.email,
                    displayName = user.userMetadata?.displayName.orEmpty()
                )
            )
        }
    }

    fun fetchProfile(session: SparkSession): Result<SparkAccountUser> = runCatching {
        val url = "${base()}/rest/v1/profiles?select=id,email,display_name,phone,role&id=eq.${session.user.id.urlEncode()}"
        val request = Request.Builder().url(url)
            .header("apikey", apiKey)
            .header("Authorization", "Bearer ${session.accessToken}")
            .header("Accept", "application/json").build()
        http.newCall(request).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (response.code == 401) error("Session expired")
            if (!response.isSuccessful) error(errorMessage(response.code, text))
            val rows = json.decodeFromString<List<SparkProfileDto>>(text)
            val row = rows.firstOrNull()
            val user = if (row == null) {
                SparkAccountUser(session.user.id, session.user.email, session.user.displayName, null, "user")
            } else {
                SparkAccountUser(row.id, row.email, row.displayName, row.phone, row.role)
            }
            val admin = user.role == "admin"
            SparkEntitlementsState.update(
                SparkEntitlements(
                    userId = user.id,
                    role = user.role,
                    isAdmin = admin,
                    plan = if (admin) "admin_unlimited" else "spark_free",
                    shivAiPlusUnlocked = admin,
                    unlimitedUsage = admin,
                    watermarkFree = admin
                )
            )
            user
        }
    }

    fun updateProfile(session: SparkSession, displayName: String, phone: String?): Result<SparkAccountUser> = runCatching {
        val body = buildJsonObject {
            put("display_name", displayName)
            if (phone.isNullOrBlank()) put("phone", JsonNull) else put("phone", phone)
        }.toString()
        val url = "${base()}/rest/v1/profiles?id=eq.${session.user.id.urlEncode()}"
        val request = Request.Builder().url(url)
            .header("apikey", apiKey)
            .header("Authorization", "Bearer ${session.accessToken}")
            .header("Content-Type", "application/json")
            .header("Prefer", "return=representation")
            .patch(body.toRequestBody("application/json".toMediaType())).build()
        http.newCall(request).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (response.code == 401) error("Session expired")
            if (!response.isSuccessful) {
                val details = parseErrorMessage(text)
                error(
                    when (details.first) {
                        "23505" -> "This mobile number is already linked to another Spark account."
                        else -> details.second
                    }
                )
            }
            val rows = json.decodeFromString<List<SparkProfileDto>>(text)
            val row = rows.firstOrNull()
            if (row == null) {
                SparkAccountUser(session.user.id, session.user.email, displayName, phone)
            } else {
                SparkAccountUser(row.id, row.email, row.displayName, row.phone)
            }
        }
    }

    fun signOut(session: SparkSession) {
        runCatching {
            val request = Request.Builder().url(base() + "/auth/v1/logout")
                .header("apikey", apiKey)
                .header("Authorization", "Bearer ${session.accessToken}")
                .post("{}".toRequestBody("application/json".toMediaType())).build()
            http.newCall(request).execute().close()
        }
    }

    private fun parseAuthError(text: String, code: Int): String {
        val message = parseErrorMessage(text).second
        return when {
            message.contains("Invalid login credentials", ignoreCase = true) -> "Wrong email or password."
            message.contains("already registered", ignoreCase = true) -> "An account with this email already exists. Please sign in."
            message.contains("Password should", ignoreCase = true) -> message
            message.contains("rate limit", ignoreCase = true) -> "Too many attempts. Please try again in a minute."
            message.isNotBlank() -> message
            else -> "Request failed ($code)"
        }
    }

    private fun parseErrorMessage(text: String): Pair<String, String> = try {
        val obj = json.parseToJsonElement(text).jsonObject
        val code = obj["code"]?.jsonPrimitive?.content ?: ""
        val msg = obj["msg"]?.jsonPrimitive?.content
            ?: obj["error_description"]?.jsonPrimitive?.content
            ?: obj["message"]?.jsonPrimitive?.content
            ?: obj["error"]?.jsonPrimitive?.content
            ?: ""
        code to msg
    } catch (_: Exception) {
        "" to ""
    }

    private fun errorMessage(code: Int, text: String): String {
        val message = parseErrorMessage(text).second
        return if (message.isNotBlank()) message else "Request failed ($code)"
    }

    private fun String.jsonEscape(): String = buildString {
        for (ch in this@jsonEscape) {
            when (ch) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> append(ch)
            }
        }
    }

    private fun String.urlEncode(): String = java.net.URLEncoder.encode(this, "UTF-8")
}

/**
 * Hardware-backed session store using Android Keystore AES-256-GCM encryption.
 * Access & refresh tokens are never persisted in plaintext (migrates older plaintext entries automatically).
 */
class SparkAccountStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("spark_account", Context.MODE_PRIVATE)
    private val keyAlias = "spark_session_aes_key"

    private fun getOrCreateKey(): javax.crypto.SecretKey {
        val ks = java.security.KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(keyAlias, null) as? javax.crypto.SecretKey)?.let { return it }
        val gen = javax.crypto.KeyGenerator.getInstance(
            android.security.keystore.KeyProperties.KEY_ALGORITHM_AES,
            "AndroidKeyStore"
        )
        gen.init(
            android.security.keystore.KeyGenParameterSpec.Builder(
                keyAlias,
                android.security.keystore.KeyProperties.PURPOSE_ENCRYPT or
                    android.security.keystore.KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(android.security.keystore.KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(android.security.keystore.KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return gen.generateKey()
    }

    private fun encrypt(plain: String): String {
        val cipher = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(javax.crypto.Cipher.ENCRYPT_MODE, getOrCreateKey())
        val ct = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        val ivB64 = android.util.Base64.encodeToString(cipher.iv, android.util.Base64.NO_WRAP)
        val ctB64 = android.util.Base64.encodeToString(ct, android.util.Base64.NO_WRAP)
        return "$ivB64:$ctB64"
    }

    private fun decrypt(encoded: String): String? = runCatching {
        val parts = encoded.split(":", limit = 2)
        if (parts.size != 2) return null
        val iv = android.util.Base64.decode(parts[0], android.util.Base64.NO_WRAP)
        val ct = android.util.Base64.decode(parts[1], android.util.Base64.NO_WRAP)
        val cipher = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(javax.crypto.Cipher.DECRYPT_MODE, getOrCreateKey(), javax.crypto.spec.GCMParameterSpec(128, iv))
        String(cipher.doFinal(ct), Charsets.UTF_8)
    }.getOrNull()

    fun load(): SparkSession? {
        val encAccess = prefs.getString("enc_access_token", null)
        val encRefresh = prefs.getString("enc_refresh_token", null)
        val access: String
        val refresh: String
        if (encAccess != null && encRefresh != null) {
            access = decrypt(encAccess) ?: return null
            refresh = decrypt(encRefresh) ?: return null
        } else {
            // Migrate legacy plaintext tokens once, then wipe plaintext keys
            access = prefs.getString("access_token", null) ?: return null
            refresh = prefs.getString("refresh_token", null) ?: return null
            val id = prefs.getString("user_id", null) ?: return null
            val migrated = SparkSession(
                accessToken = access,
                refreshToken = refresh,
                expiresAt = prefs.getLong("expires_at", 0L),
                user = SparkAccountUser(
                    id = id,
                    email = prefs.getString("email", "").orEmpty(),
                    displayName = prefs.getString("display_name", "").orEmpty(),
                    phone = prefs.getString("phone", null)
                )
            )
            runCatching { save(migrated) }
            return migrated
        }
        val id = prefs.getString("user_id", null) ?: return null
        return SparkSession(
            accessToken = access,
            refreshToken = refresh,
            expiresAt = prefs.getLong("expires_at", 0L),
            user = SparkAccountUser(
                id = id,
                email = prefs.getString("email", "").orEmpty(),
                displayName = prefs.getString("display_name", "").orEmpty(),
                phone = prefs.getString("phone", null)
            )
        )
    }

    fun save(session: SparkSession) {
        // Fail closed: never persist session tokens in plaintext SharedPreferences.
        val encAccess = encrypt(session.accessToken)
        val encRefresh = encrypt(session.refreshToken)
        prefs.edit().apply {
            putString("enc_access_token", encAccess)
            putString("enc_refresh_token", encRefresh)
            remove("access_token")
            remove("refresh_token")
            putLong("expires_at", session.expiresAt)
            putString("user_id", session.user.id)
            putString("email", session.user.email)
            putString("display_name", session.user.displayName)
            putString("phone", session.user.phone)
        }.apply()
    }

    fun clear() {
        SparkEntitlementsState.clear()
        prefs.edit().clear().apply()
    }
}

/** Downloads an app only after validating transport, size, digest, package name and signing certificate. */
class SparkAppInstaller(
    context: Context,
    private val http: OkHttpClient = OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).build()
) {
    private val app = context.applicationContext

    suspend fun downloadAndInstall(listing: SparkAppListing, onProgress: (Float) -> Unit = {}): Result<Unit> = withContext(Dispatchers.IO) {
        if (!listing.downloadUrl.startsWith("https://") || listing.sizeBytes !in 1..2_000_000_000L ||
            !listing.sha256.matches(Regex("[a-f0-9]{64}")) ||
            !listing.signingCertificateSha256.matches(Regex("[a-f0-9]{64}"))) {
            return@withContext Result.failure(IllegalArgumentException("The marketplace listing is not valid"))
        }
        val temp = File.createTempFile("spark_app_", ".apk", app.cacheDir)
        try {
            http.newCall(Request.Builder().url(listing.downloadUrl).header("Accept", "application/vnd.android.package-archive").build())
                .execute().use { response ->
                    if (!response.isSuccessful) error("Download failed (${response.code})")
                    val body = response.body ?: error("Empty download")
                    if (body.contentLength() >= 0 && body.contentLength() != listing.sizeBytes) error("Download size does not match the listing")
                    val digest = MessageDigest.getInstance("SHA-256")
                    var total = 0L
                    body.byteStream().use { input -> temp.outputStream().use { output ->
                        val buffer = ByteArray(32 * 1024)
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            total += count
                            if (total > listing.sizeBytes) error("Download is larger than the listing")
                            digest.update(buffer, 0, count)
                            output.write(buffer, 0, count)
                            onProgress((total.toDouble() / listing.sizeBytes).toFloat().coerceIn(0f, 1f))
                        }
                    } }
                    if (total != listing.sizeBytes || digest.digest().toHex() != listing.sha256) error("APK checksum verification failed")
                }
            verifyPackageAndCertificate(temp, listing)
            if (!AppUpdateManager(app).installApk(temp)) error("Android did not start the installer")
            Result.success(Unit)
        } catch (e: Exception) {
            temp.delete()
            Result.failure(e)
        }
    }

    private fun verifyPackageAndCertificate(file: File, listing: SparkAppListing) {
        check(Build.VERSION.SDK_INT >= 28) { "Android 9 or newer is required to verify app signing certificates" }
        val info = app.packageManager.getPackageArchiveInfo(file.path, PackageManager.GET_SIGNING_CERTIFICATES)
            ?: error("The downloaded file is not a readable Android package")
        check(info.packageName == listing.packageName) { "Package name does not match the listing" }
        val signer = info.signingInfo?.apkContentsSigners?.firstOrNull() ?: error("Package has no signing certificate")
        check(MessageDigest.getInstance("SHA-256").digest(signer.toByteArray()).toHex() == listing.signingCertificateSha256) {
            "Package signing certificate does not match the listing"
        }
    }
}

private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it.toInt() and 0xff) }
