package ai.antigem.data.spark

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Triggers the "Upgrade to Shiv Plus" quota dialog whenever ShivAI (OpenCode) reports a
 * free-usage / quota / rate-limit error. Paid plans start in February 2027.
 */
object SparkQuotaPrompt {
    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    @Volatile
    private var lastShownAtMs: Long = 0L
    private const val COOLDOWN_MS = 15_000L

    private val quotaPatterns = listOf(
        "free usage limit",
        "usage limit reached",
        "quota exceeded",
        "quota limit",
        "insufficient_quota",
        "rate limit",
        "rate-limit",
        "too many requests",
        "credits exhausted",
        "out of credits",
        "limit reached",
        "http 429",
        "status 429"
    )

    fun isQuotaError(text: String?): Boolean {
        if (text.isNullOrBlank()) return false
        val low = text.lowercase()
        return quotaPatterns.any { low.contains(it) }
    }

    fun triggerIfQuotaExceeded(errorText: String?) {
        if (SparkEntitlementsState.hasUnlimitedUsage()) return
        if (!isQuotaError(errorText)) return
        val now = System.currentTimeMillis()
        if (now - lastShownAtMs < COOLDOWN_MS) return
        lastShownAtMs = now
        _message.value = errorText?.trim()?.take(240).orEmpty()
    }

    fun dismiss() {
        _message.value = null
    }
}
