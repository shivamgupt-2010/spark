package ai.antigem.ui.spark

import android.content.Intent
import android.net.Uri
import ai.antigem.data.spark.SparkAssetType
import ai.antigem.data.spark.SparkEntitlementsState
import ai.antigem.data.spark.SparkMarketplaceAsset
import ai.antigem.data.spark.SparkMarketplaceClient
import ai.antigem.data.spark.SparkSession
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AdminPanelSettings
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Publish
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Multi-asset Shiv Marketplace community catalog (Apps, Plugins, Skills, MCPs, Miniapps, Tools,
 * Agent Personas, Voice Packs, Videos) + Submission Queue + Server-Verified Admin Review Panel.
 */
@Composable
internal fun SparkAssetHubCard(
    session: SparkSession?,
    onMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val client = remember { SparkMarketplaceClient() }
    val entitlements by SparkEntitlementsState.current.collectAsState()
    val isAdmin = entitlements.isAdmin

    var activeTab by remember { mutableStateOf("browse") } // browse | submit | mine | review
    var selectedType by remember { mutableStateOf<String?>(null) }
    var reviewFilter by remember { mutableStateOf("pending_review") }
    var assets by remember { mutableStateOf<List<SparkMarketplaceAsset>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var reload by remember { mutableStateOf(0) }
    var reviewTarget by remember { mutableStateOf<SparkMarketplaceAsset?>(null) }
    var reviewNote by remember { mutableStateOf("") }
    var submitting by remember { mutableStateOf(false) }

    // Submission form state
    var subType by remember { mutableStateOf(SparkAssetType.SKILL) }
    var subTitle by remember { mutableStateOf("") }
    var subVersion by remember { mutableStateOf("1.0.0") }
    var subDesc by remember { mutableStateOf("") }
    var subUrl by remember { mutableStateOf("") }
    var subPreview by remember { mutableStateOf("") }
    var subPkg by remember { mutableStateOf("") }
    var subSha by remember { mutableStateOf("") }
    var subCert by remember { mutableStateOf("") }

    LaunchedEffect(activeTab, selectedType, reviewFilter, session?.accessToken, isAdmin, reload) {
        if (activeTab == "submit") return@LaunchedEffect
        loading = true
        val res = withContext(Dispatchers.IO) {
            when (activeTab) {
                "mine" -> session?.let { client.listMySubmissions(it) } ?: Result.success(emptyList())
                "review" -> if (isAdmin && session != null) client.listReviewQueue(session, reviewFilter) else Result.success(emptyList())
                else -> client.listApprovedAssets(session, selectedType).map { list ->
                    ai.antigem.data.spark.SparkBrain.rankAssets(list)
                }
            }
        }
        res.onSuccess { assets = it }
            .onFailure { err ->
                // Ignore cleanly if migration SQL isn't applied yet
                assets = emptyList()
                val msg = err.message.orEmpty()
                if (!msg.contains("404") && !msg.contains("does not exist")) onMessage(msg)
            }
        loading = false
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Shiv Marketplace Assets",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                if (isAdmin) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = MaterialTheme.colorScheme.primaryContainer
                    ) {
                        Row(
                            Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(Icons.Outlined.AdminPanelSettings, null, Modifier.size(14.dp))
                            Text("Admin", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            if (isAdmin) {
                Text(
                    "Admin Unlimited active · ShivAI Plus unlocked · Watermark-free exports enabled (verified by Supabase role).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
            } else {
                Text(
                    "Every published asset goes through Admin Review first. Spark Free exports carry a Made with Spark watermark.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // Tabs
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = activeTab == "browse", onClick = { activeTab = "browse" }, label = { Text("Browse") })
                FilterChip(selected = activeTab == "submit", onClick = { activeTab = "submit" }, label = { Text("Publish") })
                if (session != null) {
                    FilterChip(selected = activeTab == "mine", onClick = { activeTab = "mine" }, label = { Text("My Submissions") })
                }
                if (isAdmin) {
                    FilterChip(selected = activeTab == "review", onClick = { activeTab = "review" }, label = { Text("Admin Review") })
                }
            }

            when (activeTab) {
                "browse" -> {
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(selected = selectedType == null, onClick = { selectedType = null }, label = { Text("All") })
                        SparkAssetType.entries.forEach { t ->
                            FilterChip(selected = selectedType == t.id, onClick = { selectedType = t.id }, label = { Text(t.label) })
                        }
                    }
                    if (loading) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    else if (assets.isEmpty()) Text("No approved assets in this category yet.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    else assets.forEach { a ->
                        AssetRow(a, showStatus = false, isAdmin = false, onTest = {
                            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(a.previewUrl ?: a.downloadUrl))) }
                        })
                    }
                }

                "mine" -> {
                    if (loading) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    else if (assets.isEmpty()) Text("You haven't submitted any assets yet.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    else assets.forEach { a ->
                        AssetRow(a, showStatus = true, isAdmin = false, onTest = {
                            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(a.previewUrl ?: a.downloadUrl))) }
                        }, onDelete = if (a.status != "approved" && session != null) {
                            {
                                scope.launch {
                                    withContext(Dispatchers.IO) { client.deleteMySubmission(session, a.id) }
                                        .onSuccess { onMessage("Submission deleted."); reload++ }
                                        .onFailure { onMessage(it.message ?: "Delete failed") }
                                }
                            }
                        } else null)
                    }
                }

                "review" -> {
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("pending_review" to "Pending", "approved" to "Approved", "rejected" to "Declined").forEach { (k, lbl) ->
                            FilterChip(selected = reviewFilter == k, onClick = { reviewFilter = k }, label = { Text(lbl) })
                        }
                    }
                    if (loading) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    else if (assets.isEmpty()) Text("Queue is empty.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    else assets.forEach { a ->
                        AssetRow(
                            a,
                            showStatus = true,
                            isAdmin = true,
                            onTest = {
                                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(a.previewUrl ?: a.downloadUrl))) }
                            },
                            onReview = { reviewTarget = a; reviewNote = a.reviewNote }
                        )
                    }
                }

                "submit" -> {
                    if (session == null) {
                        Text("Sign in to your Spark account above to submit assets for Admin Review.", style = MaterialTheme.typography.bodySmall)
                    } else {
                        Text("Choose asset type:", style = MaterialTheme.typography.labelMedium)
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            SparkAssetType.entries.forEach { t ->
                                FilterChip(selected = subType == t, onClick = { subType = t }, label = { Text(t.label) })
                            }
                        }
                        OutlinedTextField(subTitle, { subTitle = it }, label = { Text("Title") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(subVersion, { subVersion = it }, label = { Text("Version (e.g. 1.0.0)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(subDesc, { subDesc = it }, label = { Text("Description") }, minLines = 2, maxLines = 4, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(subUrl, { subUrl = it }, label = { Text("HTTPS Download / Asset URL") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(subPreview, { subPreview = it }, label = { Text("HTTPS Preview URL (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        if (subType == SparkAssetType.APP) {
                            OutlinedTextField(subPkg, { subPkg = it }, label = { Text("Android Package Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                            OutlinedTextField(subSha, { subSha = it }, label = { Text("APK SHA-256 (64 hex)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                            OutlinedTextField(subCert, { subCert = it }, label = { Text("Signing Cert SHA-256 (64 hex)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        }
                        Button(
                            enabled = !submitting,
                            onClick = {
                                submitting = true
                                scope.launch {
                                    val res = withContext(Dispatchers.IO) {
                                        client.submitAsset(
                                            session = session,
                                            assetType = subType,
                                            title = subTitle,
                                            description = subDesc,
                                            versionName = subVersion,
                                            downloadUrl = subUrl,
                                            previewUrl = subPreview.ifBlank { null },
                                            packageName = subPkg.ifBlank { null },
                                            sha256 = subSha.ifBlank { null },
                                            signingCertSha256 = subCert.ifBlank { null },
                                            sizeBytes = 0L
                                        )
                                    }
                                    submitting = false
                                    res.onSuccess {
                                        subTitle = ""; subDesc = ""; subUrl = ""; subPreview = ""; subPkg = ""; subSha = ""; subCert = ""
                                        onMessage("Submitted! Your asset is now in Admin Review.")
                                        activeTab = "mine"
                                        reload++
                                    }.onFailure { onMessage(it.message ?: "Submission failed") }
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Outlined.Publish, null, Modifier.size(18.dp))
                            Spacer(Modifier.size(8.dp))
                            Text(if (submitting) "Submitting…" else "Submit for Admin Review")
                        }
                    }
                }
            }
        }
    }

    reviewTarget?.let { asset ->
        AlertDialog(
            onDismissRequest = { reviewTarget = null },
            title = { Text("Review: ${asset.title}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("${SparkAssetType.fromId(asset.assetType).label} · v${asset.versionName} · by ${asset.publisherName}", style = MaterialTheme.typography.labelMedium)
                    Text(asset.description, style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = {
                        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(asset.previewUrl ?: asset.downloadUrl))) }
                    }) {
                        Icon(Icons.Outlined.OpenInNew, null, Modifier.size(16.dp))
                        Spacer(Modifier.size(6.dp))
                        Text("Test Asset URL")
                    }
                    OutlinedTextField(
                        reviewNote,
                        { reviewNote = it },
                        label = { Text("Reviewer note (shown to publisher)") },
                        minLines = 2,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    val s = session ?: return@Button
                    scope.launch {
                        withContext(Dispatchers.IO) { client.reviewAsset(s, asset.id, approve = true, note = reviewNote) }
                            .onSuccess { onMessage("Approved & published '${asset.title}'!"); reviewTarget = null; reload++ }
                            .onFailure { onMessage(it.message ?: "Approve failed") }
                    }
                }) {
                    Icon(Icons.Outlined.CheckCircle, null, Modifier.size(16.dp))
                    Spacer(Modifier.size(4.dp))
                    Text("Approve")
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(onClick = {
                        val s = session ?: return@OutlinedButton
                        scope.launch {
                            withContext(Dispatchers.IO) { client.reviewAsset(s, asset.id, approve = false, note = reviewNote) }
                                .onSuccess { onMessage("Declined '${asset.title}'."); reviewTarget = null; reload++ }
                                .onFailure { onMessage(it.message ?: "Decline failed") }
                        }
                    }) {
                        Icon(Icons.Outlined.Close, null, Modifier.size(16.dp))
                        Spacer(Modifier.size(4.dp))
                        Text("Decline")
                    }
                    TextButton(onClick = { reviewTarget = null }) { Text("Cancel") }
                }
            }
        )
    }
}

@Composable
private fun AssetRow(
    asset: SparkMarketplaceAsset,
    showStatus: Boolean,
    isAdmin: Boolean,
    onTest: () -> Unit,
    onReview: (() -> Unit)? = null,
    onDelete: (() -> Unit)? = null
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.weight(1f)) {
                    Text(asset.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text("${SparkAssetType.fromId(asset.assetType).label} · v${asset.versionName}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (showStatus) {
                    Text(
                        asset.status.replace('_', ' ').uppercase(),
                        style = MaterialTheme.typography.labelSmall,
                        color = when (asset.status) {
                            "approved" -> MaterialTheme.colorScheme.primary
                            "rejected" -> MaterialTheme.colorScheme.error
                            else -> MaterialTheme.colorScheme.tertiary
                        }
                    )
                }
            }
            Text(asset.description, style = MaterialTheme.typography.bodySmall)
            if (asset.reviewNote.isNotBlank()) {
                Text("Reviewer note: ${asset.reviewNote}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = onTest) {
                    Icon(Icons.Outlined.OpenInNew, null, Modifier.size(16.dp))
                    Spacer(Modifier.size(4.dp))
                    Text(if (isAdmin) "Test Asset" else "Open")
                }
                if (onReview != null) TextButton(onClick = onReview) { Text("Accept / Decline") }
                if (onDelete != null) TextButton(onClick = onDelete) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            }
        }
    }
}
