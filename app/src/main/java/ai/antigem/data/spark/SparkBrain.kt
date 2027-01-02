package ai.antigem.data.spark

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlin.math.exp
import kotlin.math.pow

/**
 * Spark "For You" Brain — 100% on-device, transparent, privacy-first personalization engine.
 *
 * Design invariants:
 * - Zero cloud tracking, zero dark patterns, zero silent/unauthorized external actions.
 * - All interest weights decay over time (14-day half-life) so shifting interests adapt fast.
 * - Users can inspect, pin, delete, pause, or reset every signal in one tap.
 * - Pre-prepared drafts are strictly safe, local, read-only suggestions requiring 1-tap approval.
 */
object SparkBrain {
    enum class Topic(val id: String, val label: String, val emoji: String, val keywords: List<String>) {
        CODING("coding", "Coding & Apps", "💻", listOf("code", "kotlin", "python", "react", "app", "apk", "bug", "api", "git", "build", "website", "sql", "gradle", "debug", "typescript", "node")),
        VIDEO_EDITING("video_editing", "Video & Reels", "🎬", listOf("video", "reel", "short", "edit", "beat", "caption", "lyric", "youtube", "ffmpeg", "transition", "render", "audio", "music", "cut")),
        ASSETS_3D("3d_assets", "3D Assets & Web", "🧊", listOf("3d", "blender", "mesh", "pbr", "texture", "shader", "three.js", "webgl", "rig", "gltf", "model", "scene")),
        AUTOMATION("automation", "Automation", "🤖", listOf("automate", "workflow", "routine", "cron", "schedule", "bot", "browser", "click", "script", "mcp", "pipeline", "task")),
        PERSONAL_ASSISTANT("personal_assistant", "Personal Assistant", "🧭", listOf("jarvis", "remind", "plan", "summary", "brief", "note", "calendar", "goal", "daily", "organize", "todo")),
        DESIGN_UI("design_ui", "Design & UI", "🎨", listOf("design", "ui", "ux", "logo", "theme", "color", "icon", "carousel", "layout", "banner", "thumbnail", "font")),
        RESEARCH_WRITING("research_writing", "Research & Writing", "✍️", listOf("blog", "seo", "post", "article", "caption", "research", "market", "launch", "copy", "script", "story", "essay")),
        AI_AGENTS("ai_agents", "Multi-Agent AI", "⚡", listOf("agent", "shivai", "claude", "codex", "deepseek", "prompt", "hub", "sync", "spark id", "a2a", "skill")),
        VOICE_HINGLISH("voice_hinglish", "Hindi & Voice", "🎙️", listOf("hindi", "hinglish", "voice", "whisper", "piper", "stt", "tts", "wake", "speak", "audio", "bhasha")),
        SECURITY_DEVOPS("security_devops", "Security & DevOps", "🔒", listOf("security", "auth", "rls", "encrypt", "keystore", "sha256", "token", "ssh", "server", "ci", "github", "docker"));

        companion object {
            fun fromId(id: String): Topic? = entries.firstOrNull { it.id == id }
        }
    }

    @Serializable
    data class TopicScore(
        val id: String,
        val weight: Double = 0.0,
        val pinned: Boolean = false,
        val hidden: Boolean = false,
        val lastTouchedMs: Long = System.currentTimeMillis(),
        val buckets: Map<String, Int> = emptyMap() // morning | afternoon | evening | night
    )

    @Serializable
    data class PreparedDraft(
        val id: String = UUID.randomUUID().toString(),
        val topicId: String,
        val title: String,
        val preview: String,
        val prompt: String,
        val actionLabel: String = "Use Prompt",
        val status: String = "ready", // ready | used | dismissed
        val isDiscovery: Boolean = false,
        val createdAtMs: Long = System.currentTimeMillis()
    )

    @Serializable
    data class SafeRoutine(
        val id: String,
        val title: String,
        val scheduleLabel: String,
        val description: String,
        val topicId: String,
        val enabled: Boolean = false
    )

    @Serializable
    data class Milestones(
        val promptsUsed: Int = 0,
        val draftsAccepted: Int = 0,
        val assetsExplored: Int = 0,
        val daysActive: Int = 1,
        val lastActiveDay: String = ""
    )

    @Serializable
    data class BrainState(
        val personalizationEnabled: Boolean = true,
        val scores: Map<String, TopicScore> = emptyMap(),
        val drafts: List<PreparedDraft> = emptyList(),
        val lastDropDay: String = "",
        val lastFocusTitle: String = "Explore Spark",
        val lastFocusTopicId: String = Topic.CODING.id,
        val lastFocusPrompt: String = "Help me plan my next project step inside Spark.",
        val routines: List<SafeRoutine> = defaultRoutines(),
        val milestones: Milestones = Milestones()
    )

    private const val HALF_LIFE_MS = 14.0 * 24.0 * 60.0 * 60.0 * 1000.0
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = false }
    private val lock = Any()
    private var appContext: Context? = null

    private val _state = MutableStateFlow(BrainState())
    val state: StateFlow<BrainState> = _state.asStateFlow()

    private fun brainFile(): File? = appContext?.let { File(it.filesDir, "spark_brain.json") }

    private fun todayKey(): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

    private fun timeBucket(): String {
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        return when (hour) {
            in 5..11 -> "morning"
            in 12..17 -> "afternoon"
            in 18..21 -> "evening"
            else -> "night"
        }
    }

    fun greetingForNow(): String = when (timeBucket()) {
        "morning" -> "Good morning"
        "afternoon" -> "Good afternoon"
        "evening" -> "Good evening"
        else -> "Working late"
    }

    private fun defaultRoutines(): List<SafeRoutine> = listOf(
        SafeRoutine(
            id = "morning_brief",
            title = "Morning Spark Brief Draft",
            scheduleLabel = "Daily · 8:00 AM (Local draft only)",
            description = "Prepares a 3-point plan matched to your top interests when you open Spark. Never sends messages or modifies files.",
            topicId = Topic.PERSONAL_ASSISTANT.id,
            enabled = false
        ),
        SafeRoutine(
            id = "evening_creator",
            title = "Creator Hook & Reel Idea Draft",
            scheduleLabel = "Daily · 7:30 PM (Local draft only)",
            description = "Stages 1 fresh Reel / content / 3D idea tailored to what you've been building.",
            topicId = Topic.VIDEO_EDITING.id,
            enabled = false
        ),
        SafeRoutine(
            id = "weekly_discovery",
            title = "Weekly New Skill Discovery",
            scheduleLabel = "Sundays (Local draft only)",
            description = "Surfaces 1 unexplored capability outside your usual bubble so you keep discovering.",
            topicId = Topic.AI_AGENTS.id,
            enabled = false
        )
    )

    @Synchronized
    fun init(context: Context) {
        if (appContext != null) return
        appContext = context.applicationContext
        val loaded = loadFromDisk()
        val updated = touchActiveDayAndMaybeRefreshDrop(loaded)
        _state.value = updated
        saveToDisk(updated)
    }

    private fun loadFromDisk(): BrainState {
        val f = brainFile() ?: return BrainState()
        if (!f.exists()) return seedInitialState()
        return runCatching {
            val s = json.decodeFromString<BrainState>(f.readText())
            if (s.routines.isEmpty()) s.copy(routines = defaultRoutines()) else s
        }.getOrElse { seedInitialState() }
    }

    private fun seedInitialState(): BrainState {
        val now = System.currentTimeMillis()
        val seeded = mapOf(
            Topic.CODING.id to TopicScore(Topic.CODING.id, weight = 0.65, lastTouchedMs = now),
            Topic.VIDEO_EDITING.id to TopicScore(Topic.VIDEO_EDITING.id, weight = 0.55, lastTouchedMs = now),
            Topic.AI_AGENTS.id to TopicScore(Topic.AI_AGENTS.id, weight = 0.50, lastTouchedMs = now)
        )
        return BrainState(scores = seeded, routines = defaultRoutines())
    }

    private fun saveToDisk(state: BrainState) {
        val f = brainFile() ?: return
        synchronized(lock) {
            runCatching {
                val tmp = File(f.parentFile, "${f.name}.tmp")
                tmp.writeText(json.encodeToString(state))
                if (!tmp.renameTo(f)) {
                    f.writeText(tmp.readText())
                    tmp.delete()
                }
            }
        }
    }

    private fun mutate(block: (BrainState) -> BrainState) {
        synchronized(lock) {
            val next = block(_state.value)
            _state.value = next
            saveToDisk(next)
        }
    }

    private fun decayedWeight(score: TopicScore, nowMs: Long = System.currentTimeMillis()): Double {
        if (score.hidden) return 0.0
        val age = (nowMs - score.lastTouchedMs).coerceAtLeast(0L).toDouble()
        val decay = 0.5.pow(age / HALF_LIFE_MS)
        val base = score.weight * decay
        return (if (score.pinned) base + 1.2 else base).coerceAtLeast(0.0)
    }

    /** Returns normalized 0..1 affinity scores sorted highest first (excluding hidden topics). */
    fun topInterests(limit: Int = 6, s: BrainState = _state.value): List<Pair<Topic, Double>> {
        val now = System.currentTimeMillis()
        val raw = Topic.entries.mapNotNull { topic ->
            val sc = s.scores[topic.id]
            if (sc?.hidden == true) return@mapNotNull null
            val w = if (sc == null) 0.05 else decayedWeight(sc, now)
            topic to w
        }
        val maxW = raw.maxOfOrNull { it.second }?.coerceAtLeast(0.1) ?: 1.0
        return raw.sortedByDescending { it.second }
            .take(limit)
            .map { (t, w) -> t to (w / maxW).coerceIn(0.0, 1.0) }
    }

    fun setPersonalizationEnabled(enabled: Boolean) = mutate { it.copy(personalizationEnabled = enabled) }

    fun togglePin(topicId: String) = mutate { cur ->
        val prev = cur.scores[topicId] ?: TopicScore(topicId, weight = 0.5)
        val next = prev.copy(pinned = !prev.pinned, hidden = false, lastTouchedMs = System.currentTimeMillis())
        cur.copy(scores = cur.scores + (topicId to next))
    }

    fun removeTopic(topicId: String) = mutate { cur ->
        val prev = cur.scores[topicId] ?: TopicScore(topicId)
        val next = prev.copy(weight = 0.0, pinned = false, hidden = true, lastTouchedMs = System.currentTimeMillis())
        cur.copy(
            scores = cur.scores + (topicId to next),
            drafts = cur.drafts.filterNot { it.topicId == topicId && it.status == "ready" }
        )
    }

    fun resetAll() = mutate {
        val fresh = seedInitialState().copy(personalizationEnabled = it.personalizationEnabled)
        touchActiveDayAndMaybeRefreshDrop(fresh, forceRefresh = true)
    }

    fun toggleRoutine(routineId: String, enabled: Boolean) = mutate { cur ->
        cur.copy(routines = cur.routines.map { r -> if (r.id == routineId) r.copy(enabled = enabled) else r })
    }

    /** Records an interest signal (positive = boost, negative = soften) with time-of-day tracking. */
    fun recordSignal(topicId: String, delta: Double, focusTitle: String? = null, focusPrompt: String? = null) {
        val topic = Topic.fromId(topicId) ?: return
        mutate { cur ->
            if (!cur.personalizationEnabled) return@mutate cur
            val now = System.currentTimeMillis()
            val prev = cur.scores[topic.id] ?: TopicScore(topic.id)
            val decayed = prev.weight * 0.5.pow((now - prev.lastTouchedMs).coerceAtLeast(0L).toDouble() / HALF_LIFE_MS)
            val newWeight = (decayed + delta).coerceIn(0.0, 5.0)
            val bucket = timeBucket()
            val nextBuckets = if (delta > 0) prev.buckets + (bucket to ((prev.buckets[bucket] ?: 0) + 1)) else prev.buckets
            val nextScore = prev.copy(
                weight = newWeight,
                hidden = if (delta > 0) false else prev.hidden,
                lastTouchedMs = now,
                buckets = nextBuckets
            )
            cur.copy(
                scores = cur.scores + (topic.id to nextScore),
                lastFocusTitle = focusTitle?.take(80) ?: cur.lastFocusTitle,
                lastFocusTopicId = if (delta > 0.2) topic.id else cur.lastFocusTopicId,
                lastFocusPrompt = focusPrompt?.take(400) ?: cur.lastFocusPrompt
            )
        }
    }

    /** Lightweight local keyword classifier — updates Interest Graph with zero API cost. */
    fun observeText(text: String) {
        if (text.isBlank() || !_state.value.personalizationEnabled) return
        val low = text.lowercase()
        val matched = Topic.entries.filter { t -> t.keywords.any { kw -> low.contains(kw) } }
        if (matched.isEmpty()) return
        matched.take(2).forEach { topic ->
            recordSignal(
                topicId = topic.id,
                delta = 0.25,
                focusTitle = text.trim().lineSequence().firstOrNull()?.take(60),
                focusPrompt = text.trim().take(300)
            )
        }
        mutate { cur ->
            cur.copy(milestones = cur.milestones.copy(promptsUsed = cur.milestones.promptsUsed + 1))
        }
    }

    fun markDraftUsed(draftId: String) = mutate { cur ->
        val draft = cur.drafts.firstOrNull { it.id == draftId } ?: return@mutate cur
        val prev = cur.scores[draft.topicId] ?: TopicScore(draft.topicId)
        val nextScore = prev.copy(weight = (prev.weight + 0.45).coerceAtMost(5.0), hidden = false, lastTouchedMs = System.currentTimeMillis())
        cur.copy(
            scores = cur.scores + (draft.topicId to nextScore),
            drafts = cur.drafts.map { if (it.id == draftId) it.copy(status = "used") else it },
            lastFocusTitle = draft.title,
            lastFocusTopicId = draft.topicId,
            lastFocusPrompt = draft.prompt,
            milestones = cur.milestones.copy(draftsAccepted = cur.milestones.draftsAccepted + 1)
        )
    }

    fun dismissDraft(draftId: String) = mutate { cur ->
        val draft = cur.drafts.firstOrNull { it.id == draftId } ?: return@mutate cur
        val prev = cur.scores[draft.topicId] ?: TopicScore(draft.topicId)
        val nextScore = prev.copy(weight = (prev.weight - 0.15).coerceAtLeast(0.0), lastTouchedMs = System.currentTimeMillis())
        cur.copy(
            scores = cur.scores + (draft.topicId to nextScore),
            drafts = cur.drafts.map { if (it.id == draftId) it.copy(status = "dismissed") else it }
        )
    }

    fun refreshPreparedDraftsNow() = mutate { cur ->
        touchActiveDayAndMaybeRefreshDrop(cur, forceRefresh = true)
    }

    private fun touchActiveDayAndMaybeRefreshDrop(cur: BrainState, forceRefresh: Boolean = false): BrainState {
        val today = todayKey()
        val days = if (cur.milestones.lastActiveDay != today && cur.milestones.lastActiveDay.isNotBlank()) {
            cur.milestones.daysActive + 1
        } else cur.milestones.daysActive
        val ms = cur.milestones.copy(daysActive = days, lastActiveDay = today)
        if (!forceRefresh && cur.lastDropDay == today && cur.drafts.any { it.status == "ready" }) {
            return cur.copy(milestones = ms)
        }
        val fresh = generateDraftsFor(cur)
        val keptOld = cur.drafts.filter { it.status == "used" }.take(10)
        return cur.copy(
            drafts = fresh + keptOld,
            lastDropDay = today,
            milestones = ms
        )
    }

    /** Generates 4 safe, read-only local drafts: 3 tailored to top interests + 1 Discovery slot. */
    private fun generateDraftsFor(cur: BrainState): List<PreparedDraft> {
        val ranked = topInterests(limit = Topic.entries.size, s = cur)
        val top3 = ranked.take(3).map { it.first }
        val discovery = ranked.drop(3).firstOrNull()?.first ?: Topic.ASSETS_3D
        val items = ArrayList<PreparedDraft>(4)
        top3.forEach { t -> items += draftTemplateFor(t, isDiscovery = false) }
        items += draftTemplateFor(discovery, isDiscovery = true)
        return items
    }

    private fun draftTemplateFor(topic: Topic, isDiscovery: Boolean): PreparedDraft = when (topic) {
        Topic.CODING -> PreparedDraft(
            topicId = topic.id,
            title = "Find & fix your biggest bottleneck",
            preview = "Ready-to-run audit prompt that scans your open project read-only, flags real bugs & performance wins, and drafts a fix plan before touching a line of code.",
            prompt = "Review my active project read-only and list the top 3 real bugs, security risks, or speedups with exact file paths. Don't edit anything until I approve.",
            isDiscovery = isDiscovery
        )
        Topic.VIDEO_EDITING -> PreparedDraft(
            topicId = topic.id,
            title = "30s beat-synced Reel blueprint",
            preview = "Pre-staged 9:16 Hinglish + English Reel structure (2s hook, crisp cuts, kinetic captions, CTA) ready for your next build showcase.",
            prompt = "Write a tight 30-second 9:16 Reel script (English + Hinglish hook options) with shot-by-shot beat-synced cuts for my latest project.",
            isDiscovery = isDiscovery
        )
        Topic.ASSETS_3D -> PreparedDraft(
            topicId = topic.id,
            title = "Interactive 3D hero scene concept",
            preview = "Draft prompt for a smooth scroll-linked 3D showcase with PBR textures, mobile-safe pixel ratio, and reduced-motion fallback.",
            prompt = "Design a clean interactive 3D scroll showcase concept for my app/product with PBR materials, smooth camera curve, and mobile fallback.",
            isDiscovery = isDiscovery
        )
        Topic.AUTOMATION -> PreparedDraft(
            topicId = topic.id,
            title = "Turn a daily chore into 1 command",
            preview = "Draft checklist to turn one repetitive browser, file, or desktop task into an approval-gated workflow you can trigger anytime.",
            prompt = "Help me turn my most repetitive daily task into a safe, approval-gated automation workflow inside Spark.",
            isDiscovery = isDiscovery
        )
        Topic.PERSONAL_ASSISTANT -> PreparedDraft(
            topicId = topic.id,
            title = "${greetingForNow()} priority brief",
            preview = "Crisp 3-priority focus brief organized by energy and deadline so you finish your highest-leverage work first.",
            prompt = "Create a crisp 3-priority focus brief for today based on my active Spark goals, keeping each step concrete and under 30 minutes.",
            isDiscovery = isDiscovery
        )
        Topic.DESIGN_UI -> PreparedDraft(
            topicId = topic.id,
            title = "Upgrade one screen's polish",
            preview = "Design review checklist for spacing, contrast, hierarchy, and empty states that instantly makes your UI feel flagship-grade.",
            prompt = "Critique my app's main screen UX and give me 3 high-impact polish upgrades (layout, typography, visual rhythm).",
            isDiscovery = isDiscovery
        )
        Topic.RESEARCH_WRITING -> PreparedDraft(
            topicId = topic.id,
            title = "Draft your next high-signal post",
            preview = "Outcome-first post outline (hook, story, proof, CTA) built in clear founder voice ready for X, LinkedIn, or blog.",
            prompt = "Draft an outcome-first launch post (X thread + LinkedIn version) explaining the real-world value of what I'm building right now.",
            isDiscovery = isDiscovery
        )
        Topic.AI_AGENTS -> PreparedDraft(
            topicId = topic.id,
            title = "Delegate with a 2-agent handoff",
            preview = "Ready-made Spark Hub handoff template: one agent builds/researches, the second reviews and turns the result into a clean brief.",
            prompt = "Design a safe 2-agent Spark Hub handoff workflow (builder → reviewer) for my current task, with explicit approval before external actions.",
            isDiscovery = isDiscovery
        )
        Topic.VOICE_HINGLISH -> PreparedDraft(
            topicId = topic.id,
            title = "Tune Jarvis for natural Hinglish",
            preview = "Quick script & wake-phrase tips to make offline Jarvis feel effortless during hands-free coding or walks.",
            prompt = "Help me write 5 concise Hinglish voice shortcuts and daily briefing templates for my hands-free Jarvis assistant.",
            isDiscovery = isDiscovery
        )
        Topic.SECURITY_DEVOPS -> PreparedDraft(
            topicId = topic.id,
            title = "Pre-ship security checklist",
            preview = "Read-only audit covering secrets, auth/RLS, UUID validation, HTTPS enforcement, and checksum verification before release.",
            prompt = "Run a read-only security checklist on my project covering secrets, auth/RLS, input validation, upload safety, and release integrity.",
            isDiscovery = isDiscovery
        )
    }

    /**
     * Instagram-style Marketplace ranking: 85% personalized interest affinity + 15% discovery slot
     * so users see what fits them immediately while still discovering fresh asset types.
     */
    fun rankAssets(assets: List<SparkMarketplaceAsset>): List<SparkMarketplaceAsset> {
        if (!_state.value.personalizationEnabled || assets.size <= 2) return assets
        val scoreMap = topInterests(limit = Topic.entries.size).toMap()
        val scored = assets.map { asset ->
            val blob = "${asset.title} ${asset.description} ${asset.assetType}".lowercase()
            var affinity = 0.0
            for ((topic, weight) in scoreMap) {
                if (topic.keywords.any { kw -> blob.contains(kw) }) affinity += weight
            }
            if (asset.assetType == "skill" || asset.assetType == "miniapp") affinity += 0.1
            asset to affinity
        }.sortedByDescending { it.second }

        val discoveryCount = (scored.size * 0.15).toInt().coerceAtLeast(1).coerceAtMost(scored.size / 3)
        val topPool = scored.dropLast(discoveryCount).map { it.first }
        val discoveryPool = scored.takeLast(discoveryCount).map { it.first }.reversed()
        val merged = ArrayList<SparkMarketplaceAsset>(assets.size)
        var dIdx = 0
        topPool.forEachIndexed { idx, item ->
            merged += item
            if ((idx + 1) % 5 == 0 && dIdx < discoveryPool.size) merged += discoveryPool[dIdx++]
        }
        while (dIdx < discoveryPool.size) merged += discoveryPool[dIdx++]
        return merged
    }

    /** Returns a compact summary suitable for AI agents (respecting user pause toggle). */
    fun summaryForAgent(): String {
        val cur = _state.value
        if (!cur.personalizationEnabled) return "Personalization is paused by the user."
        val top = topInterests(limit = 4, s = cur).joinToString(", ") { (t, w) -> "${t.label} (${(w * 100).toInt()}%)" }
        return "User's top Spark interests: $top. Time bucket: ${timeBucket()}."
    }

    /** Calm, real-output milestones (never dark patterns or guilt loops). */
    fun unlockedBadges(m: Milestones = _state.value.milestones): List<Pair<String, Boolean>> = listOf(
        "⚡ First Spark" to (m.daysActive >= 1),
        "🎯 Draft Driver (${m.draftsAccepted}/3)" to (m.draftsAccepted >= 3),
        "🚀 Momentum (${m.daysActive}/3 days)" to (m.daysActive >= 3),
        "🏆 Creator Flow (${m.promptsUsed}/10)" to (m.promptsUsed >= 10)
    )

    /** Safe exponential score formatting helper. */
    fun affinityPercent(weight: Double): Int = (weight * 100.0).toInt().coerceIn(0, 100)
}
