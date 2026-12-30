package ai.antigem.domain.model

/** User-facing names for Shiv agents' curated OpenCode model tiers.
 *
 * The provider/model id is never changed: this is display-only branding so routing,
 * billing and provider compatibility continue to use the original OpenCode identity.
 */
object ShivModelBranding {
    fun displayName(provider: String, id: String, original: String): String {
        val value = "$provider/$id $original".lowercase()
        return when {
            value.contains("2-mini") || value.contains("2_mini") -> "ShivAI 2 Mini"
            value.contains("mini") -> "ShivAI Mini"
            value.contains("2-pro") || value.contains("2_pro") -> "ShivAI 2 Pro"
            value.contains("pro") -> "ShivAI Pro"
            value.contains("fast") || value.contains("flash") -> "ShivAI Fast"
            else -> original.ifBlank { id }
        }
    }
}
