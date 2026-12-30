package ai.antigem.data.spark

import ai.antigem.BuildConfig
import android.content.Context
import android.os.Build
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.util.UUID
import java.util.concurrent.TimeUnit

// ---------------------------------------------------------------------------
// 1. On-device Agent <-> Agent message bus (persisted locally, works offline)
// ---------------------------------------------------------------------------

@Serializable
data class SparkAgentBusMessage(
    val id: String = UUID.randomUUID().toString(),
    val fromAgent: String,
    val toAgent: String,
    val taskTitle: String,
    val body: String,
    val status: String = "pending", // pending, handled
    val hopCount: Int = 1,
    val createdAtMs: Long = System.currentTimeMillis()
)

class SparkAgentBus(private val context: Context) {
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = false }
    private val file: File get() = File(context.applicationContext.filesDir, "spark_agent_bus.json")
    private val lock = Any()

    companion object {
        const val MAX_HOPS = 10
        const val MAX_MESSAGES = 200
        val DEFAULT_AGENTS = listOf("ShivAI", "ShivAI Plus", "Claude Code", "Codex", "Jarvis", "Spark Assistant")
    }

    fun list(): List<SparkAgentBusMessage> = synchronized(lock) {
        if (!file.exists()) return emptyList()
        return runCatching {
            json.decodeFromString<List<SparkAgentBusMessage>>(file.readText())
        }.getOrDefault(emptyList()).sortedByDescending { it.createdAtMs }
    }

    private fun writeAtomic(items: List<SparkAgentBusMessage>) {
        val tmp = File(file.parentFile, "${file.name}.tmp")
        tmp.writeText(json.encodeToString(items))
        if (!tmp.renameTo(file)) {
            file.writeText(tmp.readText())
            tmp.delete()
        }
    }

    fun send(fromAgent: String, toAgent: String, taskTitle: String, body: String, hopCount: Int = 1): Result<SparkAgentBusMessage> = runCatching {
        require(fromAgent.isNotBlank() && toAgent.isNotBlank()) { "Choose sender and recipient agents" }
        require(body.isNotBlank()) { "Message cannot be empty" }
        require(hopCount <= MAX_HOPS) { "Loop guard: exceeded $MAX_HOPS agent hops" }
        val msg = SparkAgentBusMessage(
            fromAgent = fromAgent.trim().take(60),
            toAgent = toAgent.trim().take(60),
            taskTitle = taskTitle.trim().ifBlank { "Agent handoff" }.take(100),
            body = body.trim().take(4000),
            hopCount = hopCount
        )
        synchronized(lock) {
            val next = (listOf(msg) + list()).take(MAX_MESSAGES)
            writeAtomic(next)
        }
        msg
    }

    fun markHandled(id: String) = synchronized(lock) {
        val next = list().map { if (it.id == id) it.copy(status = "handled") else it }
        writeAtomic(next)
    }

    fun clear() = synchronized(lock) {
        if (file.exists()) file.delete()
    }
}

// ---------------------------------------------------------------------------
// 2. Supabase models for Device <-> Device Sync & Assistant <-> Assistant
// ---------------------------------------------------------------------------

@Serializable
data class SparkDevice(
    val id: String,
    @SerialName("user_id") val userId: String = "",
    @SerialName("device_name") val deviceName: String,
    val platform: String = "android",
    @SerialName("last_seen_at") val lastSeenAt: String = ""
)

@Serializable
data class SparkSyncEvent(
    val id: Long = 0,
    @SerialName("device_id") val deviceId: String? = null,
    @SerialName("entity_type") val entityType: String,
    @SerialName("entity_id") val entityId: String,
    val payload: Map<String, String> = emptyMap(),
    val deleted: Boolean = false,
    @SerialName("created_at") val createdAt: String = ""
)

@Serializable
data class SparkContactLookup(
    val id: String,
    @SerialName("display_name") val displayName: String = "",
    val phone: String = ""
)

@Serializable
data class SparkA2AContact(
    val id: String,
    @SerialName("owner_id") val ownerId: String = "",
    @SerialName("contact_user_id") val contactUserId: String? = null,
    @SerialName("contact_phone") val contactPhone: String,
    @SerialName("contact_name") val contactName: String = "",
    val policy: String = "ask", // ask | auto | blocked
    val status: String = "accepted",
    @SerialName("created_at") val createdAt: String = ""
)

@Serializable
data class SparkA2AMessage(
    val id: String,
    @SerialName("thread_id") val threadId: String = "",
    @SerialName("sender_user_id") val senderUserId: String,
    @SerialName("recipient_user_id") val recipientUserId: String,
    @SerialName("from_agent") val fromAgent: String = "Spark Assistant",
    @SerialName("to_agent") val toAgent: String = "Spark Assistant",
    val body: String,
    val status: String = "sent",
    @SerialName("created_at") val createdAt: String = ""
)

class SparkDevicePrefs(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("spark_connect", Context.MODE_PRIVATE)

    fun deviceId(): String? = prefs.getString("device_id", null)
    fun setDeviceId(id: String) { prefs.edit().putString("device_id", id).apply() }

    fun lastSyncSeq(): Long = prefs.getLong("last_sync_seq", 0L)
    fun setLastSyncSeq(seq: Long) { prefs.edit().putLong("last_sync_seq", seq).apply() }

    fun defaultDeviceName(): String {
        val mfr = Build.MANUFACTURER.orEmpty().replaceFirstChar { it.uppercase() }
        val model = Build.MODEL.orEmpty()
        return "$mfr $model".trim().ifBlank { "Android phone" }.take(60)
    }
}

class SparkConnectClient(
    private val endpoint: String = BuildConfig.SPARK_SUPABASE_URL,
    private val apiKey: String = BuildConfig.SPARK_SUPABASE_ANON_KEY,
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).build()
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val jsonType = "application/json".toMediaType()
    private val uuidRegex = Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$")
    private fun requireUuid(id: String): String {
        val clean = id.trim()
        require(uuidRegex.matches(clean)) { "Invalid identifier" }
        return clean
    }
    private fun base(): String = endpoint.trimEnd('/')
    fun isConfigured(): Boolean = endpoint.startsWith("https://") && apiKey.isNotBlank()

    private fun Request.Builder.auth(session: SparkSession): Request.Builder = this
        .header("apikey", apiKey)
        .header("Authorization", "Bearer ${session.accessToken}")
        .header("Accept", "application/json")

    private fun execute(req: Request): String = http.newCall(req).execute().use { res ->
        val body = res.body?.string().orEmpty()
        if (res.code == 401) error("Session expired — please sign in again.")
        if (!res.isSuccessful) error("Server error (${res.code}): ${body.take(180)}")
        body
    }

    // ---- Device <-> Device Sync ----

    fun registerDevice(session: SparkSession, existingId: String?, name: String): Result<SparkDevice> = runCatching {
        check(isConfigured()) { "Spark backend is not configured" }
        val cleanName = name.trim().ifBlank { "Spark Device" }.take(80)
        if (!existingId.isNullOrBlank()) {
            val safeId = requireUuid(existingId)
            val nowIso = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", java.util.Locale.US)
                .apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }.format(java.util.Date())
            val body = """{"device_name":${json.encodeToString(cleanName)},"last_seen_at":"$nowIso"}"""
            val req = Request.Builder().url("${base()}/rest/v1/spark_devices?id=eq.$safeId")
                .auth(session).header("Prefer", "return=representation")
                .patch(body.toRequestBody(jsonType)).build()
            val updated = json.decodeFromString<List<SparkDevice>>(execute(req))
            if (updated.isNotEmpty()) return@runCatching updated.first()
        }
        val body = """{"user_id":${json.encodeToString(session.user.id)},"device_name":${json.encodeToString(cleanName)},"platform":"android","capabilities":["chat","agents","spark-bus","sync"]}"""
        val req = Request.Builder().url("${base()}/rest/v1/spark_devices")
            .auth(session).header("Prefer", "return=representation")
            .post(body.toRequestBody(jsonType)).build()
        json.decodeFromString<List<SparkDevice>>(execute(req)).first()
    }

    fun listDevices(session: SparkSession): Result<List<SparkDevice>> = runCatching {
        val req = Request.Builder().url("${base()}/rest/v1/spark_devices?select=id,user_id,device_name,platform,last_seen_at&order=last_seen_at.desc")
            .auth(session).get().build()
        json.decodeFromString<List<SparkDevice>>(execute(req))
    }

    fun pushSyncEvent(
        session: SparkSession,
        deviceId: String?,
        entityType: String,
        entityId: String,
        payload: Map<String, String>
    ): Result<SparkSyncEvent> = runCatching {
        val devJson = if (deviceId.isNullOrBlank()) "null" else json.encodeToString(requireUuid(deviceId))
        val body = """{"user_id":${json.encodeToString(requireUuid(session.user.id))},"device_id":$devJson,"entity_type":${json.encodeToString(entityType)},"entity_id":${json.encodeToString(entityId)},"payload":${json.encodeToString(payload)}}"""
        val req = Request.Builder().url("${base()}/rest/v1/spark_sync_events")
            .auth(session).header("Prefer", "return=representation")
            .post(body.toRequestBody(jsonType)).build()
        json.decodeFromString<List<SparkSyncEvent>>(execute(req)).first()
    }

    fun pullSyncEvents(session: SparkSession, sinceSeq: Long): Result<List<SparkSyncEvent>> = runCatching {
        val req = Request.Builder().url("${base()}/rest/v1/spark_sync_events?select=id,device_id,entity_type,entity_id,payload,deleted,created_at&id=gt.$sinceSeq&order=id.asc&limit=50")
            .auth(session).get().build()
        json.decodeFromString<List<SparkSyncEvent>>(execute(req))
    }

    // ---- Assistant <-> Assistant (Spark ID = raw mobile number) ----

    fun lookupByPhone(session: SparkSession, rawPhone: String): Result<SparkContactLookup?> = runCatching {
        val digits = rawPhone.filter { it.isDigit() }
        require(digits.length in 7..15) { "Enter a valid mobile number (7–15 digits)" }
        val body = """{"lookup_phone":${json.encodeToString(digits)}}"""
        val req = Request.Builder().url("${base()}/rest/v1/rpc/lookup_spark_contact")
            .auth(session).post(body.toRequestBody(jsonType)).build()
        json.decodeFromString<List<SparkContactLookup>>(execute(req)).firstOrNull()
    }

    fun listContacts(session: SparkSession): Result<List<SparkA2AContact>> = runCatching {
        val req = Request.Builder().url("${base()}/rest/v1/spark_a2a_contacts?select=*&order=created_at.desc")
            .auth(session).get().build()
        json.decodeFromString<List<SparkA2AContact>>(execute(req))
    }

    fun addContact(session: SparkSession, rawPhone: String, fallbackName: String, policy: String = "ask"): Result<SparkA2AContact> = runCatching {
        val digits = rawPhone.filter { it.isDigit() }
        require(digits.length in 7..15) { "Enter a valid mobile number (7–15 digits)" }
        val found = lookupByPhone(session, digits).getOrNull()
        val contactUid = if (found == null) "null" else json.encodeToString(found.id)
        val name = found?.displayName?.ifBlank { fallbackName } ?: fallbackName.ifBlank { "Spark friend" }
        val body = """{"owner_id":${json.encodeToString(session.user.id)},"contact_user_id":$contactUid,"contact_phone":${json.encodeToString(digits)},"contact_name":${json.encodeToString(name.take(80))},"policy":${json.encodeToString(policy)}}"""
        val req = Request.Builder().url("${base()}/rest/v1/spark_a2a_contacts")
            .auth(session).header("Prefer", "return=representation,resolution=merge-duplicates")
            .post(body.toRequestBody(jsonType)).build()
        json.decodeFromString<List<SparkA2AContact>>(execute(req)).first()
    }

    fun updateContactPolicy(session: SparkSession, contactId: String, policy: String): Result<Unit> = runCatching {
        val safeId = requireUuid(contactId)
        require(policy in setOf("ask", "auto", "blocked")) { "Invalid policy" }
        val body = """{"policy":${json.encodeToString(policy)}}"""
        val req = Request.Builder().url("${base()}/rest/v1/spark_a2a_contacts?id=eq.$safeId")
            .auth(session).patch(body.toRequestBody(jsonType)).build()
        execute(req)
    }

    fun removeContact(session: SparkSession, contactId: String): Result<Unit> = runCatching {
        val safeId = requireUuid(contactId)
        val req = Request.Builder().url("${base()}/rest/v1/spark_a2a_contacts?id=eq.$safeId")
            .auth(session).delete().build()
        execute(req)
    }

    fun listMessages(session: SparkSession): Result<List<SparkA2AMessage>> = runCatching {
        val req = Request.Builder().url("${base()}/rest/v1/spark_a2a_messages?select=*&order=created_at.desc&limit=50")
            .auth(session).get().build()
        json.decodeFromString<List<SparkA2AMessage>>(execute(req))
    }

    fun sendAssistantMessage(
        session: SparkSession,
        recipientUserId: String,
        deviceId: String?,
        fromAgent: String,
        toAgent: String,
        bodyText: String
    ): Result<SparkA2AMessage> = runCatching {
        require(bodyText.isNotBlank()) { "Message cannot be empty" }
        val safeRecipient = requireUuid(recipientUserId)
        val devJson = if (deviceId.isNullOrBlank()) "null" else json.encodeToString(requireUuid(deviceId))
        val body = """{"sender_user_id":${json.encodeToString(requireUuid(session.user.id))},"recipient_user_id":${json.encodeToString(safeRecipient)},"sender_device_id":$devJson,"from_agent":${json.encodeToString(fromAgent.take(60))},"to_agent":${json.encodeToString(toAgent.take(60))},"body":${json.encodeToString(bodyText.trim().take(4000))}}"""
        val req = Request.Builder().url("${base()}/rest/v1/spark_a2a_messages")
            .auth(session).header("Prefer", "return=representation")
            .post(body.toRequestBody(jsonType)).build()
        json.decodeFromString<List<SparkA2AMessage>>(execute(req)).first()
    }
}
