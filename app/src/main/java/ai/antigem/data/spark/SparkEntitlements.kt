package ai.antigem.data.spark

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Runtime entitlements verified strictly from Supabase `profiles.role` / `get_my_entitlements()`.
 *
 * Security invariant:
 * - Never trust a client-side email check or unencrypted local flag to unlock admin or paid features.
 * - Cleared immediately on sign-out or session expiry.
 */
data class SparkEntitlements(
    val userId: String = "",
    val role: String = "user",
    val isAdmin: Boolean = false,
    val plan: String = "spark_free",
    val shivAiPlusUnlocked: Boolean = false,
    val unlimitedUsage: Boolean = false,
    val watermarkFree: Boolean = false
) {
    companion object {
        val FREE = SparkEntitlements()
    }
}

object SparkEntitlementsState {
    private val _current = MutableStateFlow(SparkEntitlements.FREE)
    val current: StateFlow<SparkEntitlements> = _current.asStateFlow()

    fun isAdmin(): Boolean = _current.value.isAdmin
    fun isShivAiPlusUnlocked(): Boolean = _current.value.shivAiPlusUnlocked || _current.value.isAdmin
    fun hasUnlimitedUsage(): Boolean = _current.value.unlimitedUsage || _current.value.isAdmin
    fun isWatermarkFree(): Boolean = _current.value.watermarkFree || _current.value.isAdmin

    fun update(entitlements: SparkEntitlements) {
        _current.value = entitlements
    }

    fun clear() {
        _current.value = SparkEntitlements.FREE
    }
}
