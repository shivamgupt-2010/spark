package ai.antigem.ui.spark

import ai.antigem.data.spark.SparkBrain
import ai.antigem.data.spark.SparkBrain.Topic
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.ThumbDown
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/**
 * Spark "For You" & Spark Brain screen:
 * - Zero-wait Daily Spark Drop (3 personalized + 1 discovery card, safe read-only drafts)
 * - Resume Strip (continue where you left off)
 * - Creator Milestones (healthy progress badges)
 * - Opt-in Local Prep Routines (zero silent external actions)
 * - Transparent "Your Spark Brain" control panel (inspect, pin, remove, pause, reset)
 */
@Composable
internal fun SparkForYouScreen() {
    val context = LocalContext.current
    val state by SparkBrain.state.collectAsState()
    var activeTab by remember { mutableStateOf("for_you") } // for_you | drafts | routines | brain

    fun copyPrompt(label: String, prompt: String) {
        val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cb?.setPrimaryClip(ClipData.newPlainText("Spark Prompt", prompt))
        Toast.makeText(context, "Copied '$label' — paste in chat to run!", Toast.LENGTH_SHORT).show()
    }

    val readyDrafts = remember(state.drafts) { state.drafts.filter { it.status == "ready" } }
    val topInterests = remember(state) { SparkBrain.topInterests(limit = Topic.entries.size, s = state) }
    val badges = remember(state.milestones) { SparkBrain.unlockedBadges(state.milestones) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    "${SparkBrain.greetingForNow()} · For You",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    "100% on-device personalization. Zero silent actions — every prepared draft waits for your tap.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        item {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = activeTab == "for_you", onClick = { activeTab = "for_you" }, label = { Text("For You") })
                FilterChip(selected = activeTab == "drafts", onClick = { activeTab = "drafts" }, label = { Text("Drafts (${readyDrafts.size})") })
                FilterChip(selected = activeTab == "routines", onClick = { activeTab = "routines" }, label = { Text("Routines") })
                FilterChip(selected = activeTab == "brain", onClick = { activeTab = "brain" }, label = { Text("Spark Brain") })
            }
        }

        when (activeTab) {
            "for_you" -> {
                // Resume Strip
                item {
                    val focusTopic = Topic.fromId(state.lastFocusTopicId) ?: Topic.CODING
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f))
                    ) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("RESUME WHERE YOU LEFT OFF", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                            Text("${focusTopic.emoji} ${state.lastFocusTitle}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            OutlinedButton(onClick = { copyPrompt(state.lastFocusTitle, state.lastFocusPrompt) }) {
                                Icon(Icons.Outlined.ContentCopy, null, Modifier.size(16.dp))
                                Spacer(Modifier.size(6.dp))
                                Text("Copy Next Step")
                            }
                        }
                    }
                }

                // Daily Spark Drop header
                item {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Outlined.AutoAwesome, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                            Text("Daily Spark Drop", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        }
                        TextButton(onClick = { SparkBrain.refreshPreparedDraftsNow() }) {
                            Icon(Icons.Outlined.Refresh, null, Modifier.size(16.dp))
                            Spacer(Modifier.size(4.dp))
                            Text("Refresh")
                        }
                    }
                }

                if (readyDrafts.isEmpty()) {
                    item {
                        Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("All caught up for today!", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                Text("Tap Refresh anytime to stage a fresh set of safe local drafts.", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                } else {
                    items(readyDrafts, key = { it.id }) { draft ->
                        val topic = Topic.fromId(draft.topicId) ?: Topic.CODING
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(18.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                        ) {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        "${topic.emoji} ${topic.label}" + if (draft.isDiscovery) " · Discovery" else " · For You",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (draft.isDiscovery) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    IconButton(onClick = { SparkBrain.dismissDraft(draft.id) }, modifier = Modifier.size(28.dp)) {
                                        Icon(Icons.Outlined.Close, contentDescription = "Dismiss", modifier = Modifier.size(16.dp))
                                    }
                                }
                                Text(draft.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                Text(draft.preview, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Button(
                                        onClick = {
                                            SparkBrain.markDraftUsed(draft.id)
                                            copyPrompt(draft.title, draft.prompt)
                                        },
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(Icons.Outlined.ContentCopy, null, Modifier.size(16.dp))
                                        Spacer(Modifier.size(6.dp))
                                        Text(draft.actionLabel)
                                    }
                                    IconButton(onClick = {
                                        SparkBrain.recordSignal(draft.topicId, +0.6, draft.title, draft.prompt)
                                        Toast.makeText(context, "Boosted ${topic.label}", Toast.LENGTH_SHORT).show()
                                    }) { Icon(Icons.Outlined.ThumbUp, contentDescription = "More like this") }
                                    IconButton(onClick = {
                                        SparkBrain.recordSignal(draft.topicId, -0.4)
                                        SparkBrain.dismissDraft(draft.id)
                                        Toast.makeText(context, "Showing less ${topic.label}", Toast.LENGTH_SHORT).show()
                                    }) { Icon(Icons.Outlined.ThumbDown, contentDescription = "Less like this") }
                                }
                            }
                        }
                    }
                }

                // Creator Milestones (healthy real-output badges)
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
                    ) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Creator Milestones", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            Text(
                                "Real outputs shipped — Day ${state.milestones.daysActive} active · ${state.milestones.draftsAccepted} drafts used",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                badges.forEach { (label, unlocked) ->
                                    Surface(
                                        shape = RoundedCornerShape(999.dp),
                                        color = if (unlocked) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh
                                    ) {
                                        Text(
                                            label,
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = if (unlocked) FontWeight.Bold else FontWeight.Normal
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            "drafts" -> {
                item {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Prepared Drafts Inbox", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        OutlinedButton(onClick = { SparkBrain.refreshPreparedDraftsNow() }) { Text("Stage New Drafts") }
                    }
                }
                items(state.drafts.take(15), key = { it.id }) { draft ->
                    val topic = Topic.fromId(draft.topicId) ?: Topic.CODING
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow
                    ) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("${topic.emoji} ${draft.title}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                                Text(draft.status.uppercase(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Text(draft.prompt, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                TextButton(onClick = {
                                    SparkBrain.markDraftUsed(draft.id)
                                    copyPrompt(draft.title, draft.prompt)
                                }) { Text("Copy & Use") }
                                if (draft.status == "ready") {
                                    TextButton(onClick = { SparkBrain.dismissDraft(draft.id) }) { Text("Dismiss") }
                                }
                            }
                        }
                    }
                }
            }

            "routines" -> {
                item {
                    Text(
                        "Opt-in safe prep routines create local read-only drafts only — never send messages, change files, or spend credits without your approval.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                items(state.routines, key = { it.id }) { r ->
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
                    ) {
                        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(r.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                Text(r.scheduleLabel, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                                Text(r.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Switch(checked = r.enabled, onCheckedChange = { SparkBrain.toggleRoutine(r.id, it) })
                        }
                    }
                }
            }

            "brain" -> {
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
                    ) {
                        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                            Column(Modifier.weight(1f)) {
                                Text("Personalization Enabled", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                Text("Stored privately on this device. Never shared with advertisers.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Switch(checked = state.personalizationEnabled, onCheckedChange = { SparkBrain.setPersonalizationEnabled(it) })
                        }
                    }
                }

                items(topInterests, key = { it.first.id }) { (topic, ratio) ->
                    val score = state.scores[topic.id]
                    val pinned = score?.pinned == true
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
                    ) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text("${topic.emoji} ${topic.label}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                                Text("${SparkBrain.affinityPercent(ratio)}%", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                                IconButton(onClick = { SparkBrain.togglePin(topic.id) }, modifier = Modifier.size(32.dp)) {
                                    Icon(
                                        Icons.Outlined.PushPin,
                                        contentDescription = "Pin topic",
                                        tint = if (pinned) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                IconButton(onClick = { SparkBrain.removeTopic(topic.id) }, modifier = Modifier.size(32.dp)) {
                                    Icon(Icons.Outlined.DeleteOutline, contentDescription = "Remove topic", modifier = Modifier.size(18.dp))
                                }
                            }
                            LinearProgressIndicator(progress = { ratio.toFloat() }, modifier = Modifier.fillMaxWidth())
                            if (pinned) Text("Pinned to top", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }

                item {
                    Spacer(Modifier.height(4.dp))
                    OutlinedButton(onClick = {
                        SparkBrain.resetAll()
                        Toast.makeText(context, "Spark Brain reset.", Toast.LENGTH_SHORT).show()
                    }, modifier = Modifier.fillMaxWidth()) {
                        Text("Reset Spark Brain")
                    }
                }
            }
        }
    }
}
