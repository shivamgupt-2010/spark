package ai.antigem.domain.model

/** Display-only branding for Spark's curated ShivAI model tiers, provider names, and marketplace text.
 *
 * Provider/model IDs are never mutated so routing, API auth, and upstream compatibility stay intact.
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

    /** Rebrands upstream provider display labels (e.g. "OpenCode Go" -> "ShivAI Go"). */
    fun providerName(raw: String): String {
        val t = raw.trim()
        if (t.isEmpty()) return t
        return t
            .replace(Regex("""\bOpenCode Go\b""", RegexOption.IGNORE_CASE), "ShivAI Go")
            .replace(Regex("""\bOpenCode Zen\b""", RegexOption.IGNORE_CASE), "ShivAI Zen")
            .replace(Regex("""\bOpenCode\b""", RegexOption.IGNORE_CASE), "ShivAI")
            .replace(Regex("""\bAntigravity\b""", RegexOption.IGNORE_CASE), "ShivAI Plus")
    }

    /** Rebrands remote Shiv Marketplace catalog labels/descriptions client-side on display. */
    fun sanitizeMarketplaceText(raw: String): String {
        if (raw.isBlank()) return raw
        return raw
            .replace(Regex("""\bAntiGem mini apps\b""", RegexOption.IGNORE_CASE), "Spark · Shiv Marketplace")
            .replace(Regex("""\bAntiGem['’]s\b""", RegexOption.IGNORE_CASE), "Spark’s")
            .replace(Regex("""\bAntiGem\b""", RegexOption.IGNORE_CASE), "Spark")
            .replace(Regex("""\bAntigravity\b""", RegexOption.IGNORE_CASE), "ShivAI Plus")
            .replace(Regex("""\bOpenCode\b""", RegexOption.IGNORE_CASE), "ShivAI")
            .replace(Regex("""\bmini apps\b""", RegexOption.IGNORE_CASE), "Shiv Marketplace")
    }
}
