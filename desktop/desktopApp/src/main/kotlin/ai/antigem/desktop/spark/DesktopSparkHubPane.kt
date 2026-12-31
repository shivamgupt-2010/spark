package ai.antigem.desktop.spark

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/**
 * Native Compose Desktop UI for Spark Hub (`spark_hub_mcp`) and opt-in Desktop Automation (`desktop_automation_mcp`).
 */
@Composable
internal fun DesktopSparkHubPane() {
    val port by DesktopMcpServer.runningPort.collectAsState()
    val automationOn by DesktopAutomation.enabled.collectAsState()
    val bus by DesktopSparkHub.busMessages.collectAsState()

    var cfg by remember { mutableStateOf(DesktopSparkHub.loadConfig()) }
    var sbUrl by remember { mutableStateOf(cfg.supabaseUrl) }
    var sbKey by remember { mutableStateOf(cfg.supabaseAnonKey) }
    var token by remember { mutableStateOf(cfg.accessToken) }
    var userId by remember { mutableStateOf(cfg.userId) }
    var deviceName by remember { mutableStateOf(cfg.deviceName) }
    var status by remember { mutableStateOf("") }

    var fromAgent by remember { mutableStateOf("Spark Desktop") }
    var toAgent by remember { mutableStateOf("ShivAI") }
    var busBody by remember { mutableStateOf("") }

    // 1. Loopback MCP Server Card
    Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Spark Hub & Desktop MCP Server", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(
                if (port != null) "Running on loopback 127.0.0.1:$port (Bearer token in ~/.spark/mcp_token)"
                else "Stopped",
                style = MaterialTheme.typography.bodySmall,
                color = if (port != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
            )
            Text(
                "POST http://127.0.0.1:${port ?: 8870}/spark_hub (11 tools)\nPOST http://127.0.0.1:${port ?: 8870}/desktop_automation (10 tools)",
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (port == null) {
                    Button(onClick = { DesktopMcpServer.start() }) { Text("Start MCP Server") }
                } else {
                    OutlinedButton(onClick = { DesktopMcpServer.stop() }) { Text("Stop MCP Server") }
                }
            }
        }
    }

    // 2. Desktop Automation Card (OFF by default, opt-in)
    Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Column(Modifier.weight(1f)) {
                    Text("Desktop Automation (MCP)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(
                        "Allows AI agents to capture screenshots, move/click mouse, type text, press hotkeys, scroll, open HTTP/HTTPS URLs, and read/write clipboard (rate-limited at 60/min).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(checked = automationOn, onCheckedChange = { DesktopAutomation.setEnabled(it) })
            }
            if (automationOn) {
                Text(
                    "ACTIVE — Toggle off anytime as an instant emergency stop.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
        }
    }

    // 3. On-Device Agent Bus
    Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Agent-to-Agent Bus (${bus.size})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(fromAgent, { fromAgent = it }, label = { Text("From") }, singleLine = true, modifier = Modifier.weight(1f))
                OutlinedTextField(toAgent, { toAgent = it }, label = { Text("To") }, singleLine = true, modifier = Modifier.weight(1f))
            }
            OutlinedTextField(busBody, { busBody = it }, label = { Text("Handoff message") }, minLines = 2, modifier = Modifier.fillMaxWidth())
            Button(onClick = {
                DesktopSparkHub.sendBus(fromAgent, toAgent, "Desktop handoff", busBody)
                    .onSuccess { busBody = ""; status = "Sent to Agent Bus." }
                    .onFailure { status = it.message ?: "Failed" }
            }) { Text("Send on Bus") }
            bus.take(5).forEach { m ->
                Text("• ${m.fromAgent} → ${m.toAgent}: ${m.body.take(120)} [${m.status}]", style = MaterialTheme.typography.bodySmall)
            }
        }
    }

    // 4. Device-to-Device Sync & Spark ID A2A Connection
    Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Spark Account Sync & Spark ID (Supabase)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            OutlinedTextField(deviceName, { deviceName = it }, label = { Text("Desktop Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(sbUrl, { sbUrl = it }, label = { Text("Supabase HTTPS URL") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(sbKey, { sbKey = it }, label = { Text("Supabase Anon Key") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(userId, { userId = it }, label = { Text("User UUID") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(token, { token = it }, label = { Text("Session Access Token") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Button(onClick = {
                val updated = cfg.copy(
                    supabaseUrl = sbUrl.trim(),
                    supabaseAnonKey = sbKey.trim(),
                    accessToken = token.trim(),
                    userId = userId.trim(),
                    deviceName = deviceName.trim().ifBlank { "Spark Desktop" }
                )
                DesktopSparkHub.saveConfig(updated)
                cfg = updated
                status = "Saved Spark Hub configuration to ~/.spark/spark_hub_config.json (owner-only)."
            }) { Text("Save Connection") }
            if (status.isNotBlank()) {
                Text(status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            }
        }
    }
}
