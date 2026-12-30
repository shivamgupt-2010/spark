package ai.antigem.ui.spark

import ai.antigem.data.spark.SparkQuotaPrompt
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/**
 * Shows whenever ShivAI (OpenCode) returns a quota / free-usage-limit error.
 * Prompts the user to upgrade to Shiv Plus for extended credits, noting paid plans start from February 2027.
 */
@Composable
internal fun SparkQuotaDialogHost(onOpenStore: () -> Unit = {}) {
    val quotaErr by SparkQuotaPrompt.message.collectAsState()
    val err = quotaErr ?: return

    AlertDialog(
        onDismissRequest = { SparkQuotaPrompt.dismiss() },
        icon = {
            Icon(
                Icons.Outlined.Bolt,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
        },
        title = {
            Text("Quota Limit Reached", fontWeight = FontWeight.Bold)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "Your free ShivAI usage limit has been reached. Upgrade to Shiv Plus for more use and extended credits.",
                    style = MaterialTheme.typography.bodyMedium
                )
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        "Paid plans start from February 2027.",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                    )
                }
                if (err.isNotBlank()) {
                    Text(
                        err,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                SparkQuotaPrompt.dismiss()
                onOpenStore()
            }) {
                Text("View Spark App Store")
            }
        },
        dismissButton = {
            TextButton(onClick = { SparkQuotaPrompt.dismiss() }) {
                Text("Got it")
            }
        }
    )
}
