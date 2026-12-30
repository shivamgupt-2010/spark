@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package ai.antigem.ui.spark

import ai.antigem.data.spark.SparkA2AContact
import ai.antigem.data.spark.SparkA2AMessage
import ai.antigem.data.spark.SparkAccountStore
import ai.antigem.data.spark.SparkAgentBus
import ai.antigem.data.spark.SparkAgentBusMessage
import ai.antigem.data.spark.SparkCatalogClient
import ai.antigem.data.spark.SparkConnectClient
import ai.antigem.data.spark.SparkDevice
import ai.antigem.data.spark.SparkDevicePrefs
import ai.antigem.data.spark.SparkSession
import ai.antigem.data.spark.SparkSyncEvent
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Send
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun SparkConnectScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val bus = remember { SparkAgentBus(context) }
    val store = remember { SparkAccountStore(context) }
    val catalog = remember { SparkCatalogClient() }
    val client = remember { SparkConnectClient() }
    val devicePrefs = remember { SparkDevicePrefs(context) }

    var tab by remember { mutableIntStateOf(0) } // 0=Agents, 1=Devices, 2=Friends
    var session by remember { mutableStateOf(store.load()) }
    var busy by remember { mutableStateOf(false) }
    var statusMsg by remember { mutableStateOf<String?>(null) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    // Tab 0: On-device Agent <-> Agent Bus
    var busMessages by remember { mutableStateOf(bus.list()) }
    var fromAgent by remember { mutableStateOf("ShivAI") }
    var toAgent by remember { mutableStateOf("Jarvis") }
    var taskTitle by remember { mutableStateOf("") }
    var busBody by remember { mutableStateOf("") }

    // Tab 1: Device <-> Device Sync
    var devices by remember { mutableStateOf<List<SparkDevice>>(emptyList()) }
    var syncEvents by remember { mutableStateOf<List<SparkSyncEvent>>(emptyList()) }
    var deviceName by remember { mutableStateOf(devicePrefs.defaultDeviceName()) }
    var syncNote by remember { mutableStateOf("") }

    // Tab 2: Assistant <-> Assistant (Spark ID)
    var contacts by remember { mutableStateOf<List<SparkA2AContact>>(emptyList()) }
    var a2aMessages by remember { mutableStateOf<List<SparkA2AMessage>>(emptyList()) }
    var friendPhone by remember { mutableStateOf("") }
    var friendName by remember { mutableStateOf("") }
    var selectedContact by remember { mutableStateOf<SparkA2AContact?>(null) }
    var a2aBody by remember { mutableStateOf("") }

    suspend fun activeSession(): SparkSession? {
        val cur = session ?: store.load() ?: return null
        val fresh = withContext(Dispatchers.IO) { ensureSparkSession(catalog, store, cur) }
        session = fresh
        return fresh
    }

    fun refreshCloud() {
        scope.launch {
            busy = true; errorMsg = null
            val active = activeSession()
            if (active == null) { busy = false; return@launch }
            withContext(Dispatchers.IO) {
                val dev = client.listDevices(active)
                val ev = client.pullSyncEvents(active, 0L)
                val ct = client.listContacts(active)
                val ms = client.listMessages(active)
                dev.onSuccess { devices = it }
                ev.onSuccess {
                    syncEvents = it.reversed()
                    it.maxOfOrNull(SparkSyncEvent::id)?.let(devicePrefs::setLastSyncSeq)
                }
                ct.onSuccess { list ->
                    contacts = list
                    if (selectedContact == null) selectedContact = list.firstOrNull { it.contactUserId != null }
                }
                ms.onSuccess { a2aMessages = it }
                listOfNotNull(dev.exceptionOrNull(), ev.exceptionOrNull(), ct.exceptionOrNull(), ms.exceptionOrNull())
                    .firstOrNull()?.message?.let { errorMsg = it }
            }
            busy = false
        }
    }

    LaunchedEffect(tab) {
        if (tab == 0) busMessages = bus.list()
        else if (session != null) refreshCloud()
    }

    val shape = RoundedCornerShape(20.dp)
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Spark Hub", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text(
                    "Agent-to-agent bus, multi-device sync, and assistant chat over your Spark ID.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        item {
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                val labels = listOf("Agents", "Devices", "Friends AI")
                labels.forEachIndexed { idx, label ->
                    SegmentedButton(
                        selected = tab == idx,
                        onClick = { tab = idx; statusMsg = null; errorMsg = null },
                        shape = SegmentedButtonDefaults.itemShape(index = idx, count = labels.size),
                        label = { Text(label) }
                    )
                }
            }
        }

        errorMsg?.let { err ->
            item {
                Surface(color = MaterialTheme.colorScheme.errorContainer, shape = shape, modifier = Modifier.fillMaxWidth()) {
                    Text(err, color = MaterialTheme.colorScheme.onErrorContainer, modifier = Modifier.padding(14.dp), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        statusMsg?.let { ok ->
            item {
                Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = shape, modifier = Modifier.fillMaxWidth()) {
                    Text(ok, color = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.padding(14.dp), style = MaterialTheme.typography.bodySmall)
                }
            }
        }

        when (tab) {
            // ---------------- Tab 0: On-Device Agent <-> Agent ----------------
            0 -> {
                item {
                    Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = shape, modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("AI Model Access Active · spark_hub_mcp", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onPrimaryContainer)
                            Text(
                                "Enable \"Spark Hub MCP\" in Settings → Agents → ShivAI → MCP to let AI models send handoffs, sync devices, and message friends' assistants securely (11 tools, consent & prompt-injection protected).",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }
                }
                item {
                    ElevatedCard(shape = shape, modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Icon(Icons.Outlined.Hub, null, tint = MaterialTheme.colorScheme.primary)
                                Text("On-device Agent Bus", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            }
                            Text("Send tasks or notes between agents on this device. Loop-guarded at ${SparkAgentBus.MAX_HOPS} hops.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("From", style = MaterialTheme.typography.labelMedium)
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                                listOf("ShivAI", "ShivAI Plus", "Jarvis").forEach { name ->
                                    FilterChip(selected = fromAgent == name, onClick = { fromAgent = name }, label = { Text(name) })
                                }
                            }
                            Text("To", style = MaterialTheme.typography.labelMedium)
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                                listOf("Jarvis", "Claude Code", "Codex").forEach { name ->
                                    FilterChip(selected = toAgent == name, onClick = { toAgent = name }, label = { Text(name) })
                                }
                            }
                            OutlinedTextField(value = taskTitle, onValueChange = { taskTitle = it }, label = { Text("Task title") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                            OutlinedTextField(value = busBody, onValueChange = { busBody = it }, label = { Text("Message / handoff context") }, minLines = 2, modifier = Modifier.fillMaxWidth())
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = {
                                    bus.send(fromAgent, toAgent, taskTitle, busBody)
                                        .onSuccess {
                                            busBody = ""; taskTitle = ""
                                            busMessages = bus.list()
                                            statusMsg = "Sent to $toAgent."
                                            errorMsg = null
                                        }
                                        .onFailure { errorMsg = it.message }
                                }) {
                                    Icon(Icons.Outlined.Send, null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Send handoff")
                                }
                                if (busMessages.isNotEmpty()) {
                                    TextButton(onClick = { bus.clear(); busMessages = emptyList() }) { Text("Clear log") }
                                }
                            }
                        }
                    }
                }
                if (busMessages.isEmpty()) {
                    item {
                        Text("No agent messages yet. Send a handoff above.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(4.dp))
                    }
                } else {
                    items(busMessages, key = SparkAgentBusMessage::id) { m ->
                        ElevatedCard(shape = shape, modifier = Modifier.fillMaxWidth()) {
                            Row(Modifier.padding(14.dp), verticalAlignment = Alignment.Top) {
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text("${m.fromAgent} → ${m.toAgent}", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                                    Text(m.taskTitle, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                    Text(m.body, style = MaterialTheme.typography.bodySmall)
                                    Text("Status: ${m.status} · Hop ${m.hopCount}/${SparkAgentBus.MAX_HOPS}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                if (m.status != "handled") {
                                    IconButton(onClick = { bus.markHandled(m.id); busMessages = bus.list() }) {
                                        Icon(Icons.Outlined.CheckCircle, "Mark handled")
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // ---------------- Tab 1: Device <-> Device Sync ----------------
            1 -> {
                if (session == null) {
                    item { SignInPromptCard() }
                } else {
                    item {
                        ElevatedCard(shape = shape, modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Icon(Icons.Outlined.Devices, null, tint = MaterialTheme.colorScheme.primary)
                                    Text("Pair & Sync Devices", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                    Spacer(Modifier.weight(1f))
                                    IconButton(onClick = { refreshCloud() }, enabled = !busy) { Icon(Icons.Outlined.Refresh, "Refresh") }
                                }
                                OutlinedTextField(value = deviceName, onValueChange = { deviceName = it }, label = { Text("This device name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                                Button(enabled = !busy, onClick = {
                                    scope.launch {
                                        busy = true; errorMsg = null
                                        val active = activeSession() ?: return@launch
                                        withContext(Dispatchers.IO) {
                                            client.registerDevice(active, devicePrefs.deviceId(), deviceName)
                                        }.onSuccess { d ->
                                            devicePrefs.setDeviceId(d.id)
                                            statusMsg = "Device registered & synced: ${d.deviceName}"
                                            refreshCloud()
                                        }.onFailure { errorMsg = it.message }
                                        busy = false
                                    }
                                }) {
                                    if (busy) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                                    else Icon(Icons.Outlined.Sync, null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Register / heartbeat")
                                }
                                OutlinedTextField(value = syncNote, onValueChange = { syncNote = it }, label = { Text("Push a sync note/task to all devices") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                                OutlinedButton(enabled = !busy && syncNote.isNotBlank(), onClick = {
                                    scope.launch {
                                        busy = true; errorMsg = null
                                        val active = activeSession() ?: return@launch
                                        withContext(Dispatchers.IO) {
                                            client.pushSyncEvent(active, devicePrefs.deviceId(), "note", java.util.UUID.randomUUID().toString(), mapOf("text" to syncNote.trim(), "from" to deviceName))
                                        }.onSuccess {
                                            syncNote = ""
                                            statusMsg = "Pushed to all your paired devices."
                                            refreshCloud()
                                        }.onFailure { errorMsg = it.message }
                                        busy = false
                                    }
                                }) { Text("Push sync event") }
                            }
                        }
                    }
                    item {
                        Text("Your paired devices (${devices.size})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    }
                    items(devices, key = SparkDevice::id) { d ->
                        ElevatedCard(shape = shape, modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(14.dp)) {
                                Text(d.deviceName, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                Text("${d.platform} · Last seen ${d.lastSeenAt.take(19).replace('T', ' ')}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                    item {
                        Text("Recent sync events (${syncEvents.size})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    }
                    items(syncEvents, key = SparkSyncEvent::id) { ev ->
                        ElevatedCard(shape = shape, modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(14.dp)) {
                                Text("#${ev.id} · ${ev.entityType}", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                                Text(ev.payload["text"] ?: ev.payload.toString(), style = MaterialTheme.typography.bodySmall)
                                Text(ev.createdAt.take(19).replace('T', ' '), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }

            // ---------------- Tab 2: Assistant <-> Assistant (Spark ID) ----------------
            2 -> {
                if (session == null) {
                    item { SignInPromptCard() }
                } else {
                    item {
                        Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = shape, modifier = Modifier.fillMaxWidth()) {
                            Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Outlined.Security, null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
                                Text("Remote assistant messages are isolated as data only — they never execute tools on your device.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSecondaryContainer)
                            }
                        }
                    }
                    item {
                        ElevatedCard(shape = shape, modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Icon(Icons.Outlined.PersonAdd, null, tint = MaterialTheme.colorScheme.primary)
                                    Text("Add friend by Spark ID (mobile number)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                    Spacer(Modifier.weight(1f))
                                    IconButton(onClick = { refreshCloud() }, enabled = !busy) { Icon(Icons.Outlined.Refresh, "Refresh") }
                                }
                                OutlinedTextField(
                                    value = friendPhone,
                                    onValueChange = { friendPhone = it },
                                    label = { Text("Friend mobile number (with country code)") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                OutlinedTextField(value = friendName, onValueChange = { friendName = it }, label = { Text("Label (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                                Button(enabled = !busy, onClick = {
                                    scope.launch {
                                        busy = true; errorMsg = null
                                        val active = activeSession() ?: return@launch
                                        withContext(Dispatchers.IO) {
                                            client.addContact(active, friendPhone, friendName)
                                        }.onSuccess { c ->
                                            friendPhone = ""; friendName = ""
                                            statusMsg = if (c.contactUserId != null) "Added ${c.contactName} (Spark account found!)" else "Saved ${c.contactPhone} (awaiting their Spark signup)."
                                            refreshCloud()
                                        }.onFailure { errorMsg = it.message }
                                        busy = false
                                    }
                                }) {
                                    Icon(Icons.Outlined.Add, null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Add contact")
                                }
                            }
                        }
                    }

                    if (contacts.isNotEmpty()) {
                        item {
                            Text("Contacts & consent policies", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        }
                        items(contacts, key = SparkA2AContact::id) { c ->
                            ElevatedCard(
                                shape = shape,
                                modifier = Modifier.fillMaxWidth(),
                                colors = if (selectedContact?.id == c.id) CardDefaults.elevatedCardColors(containerColor = MaterialTheme.colorScheme.primaryContainer) else CardDefaults.elevatedCardColors()
                            ) {
                                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Column(Modifier.weight(1f)) {
                                            Text(c.contactName.ifBlank { c.contactPhone }, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                            Text("Spark ID: ${c.contactPhone} · ${if (c.contactUserId != null) "Connected" else "Not on Spark yet"}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                        IconButton(onClick = {
                                            scope.launch {
                                                val active = activeSession() ?: return@launch
                                                withContext(Dispatchers.IO) { client.removeContact(active, c.id) }
                                                    .onSuccess { refreshCloud() }
                                            }
                                        }) { Icon(Icons.Outlined.Delete, "Remove") }
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        listOf("ask" to "Ask me", "auto" to "Auto", "blocked" to "Block").forEach { (p, label) ->
                                            FilterChip(
                                                selected = c.policy == p,
                                                onClick = {
                                                    scope.launch {
                                                        val active = activeSession() ?: return@launch
                                                        withContext(Dispatchers.IO) { client.updateContactPolicy(active, c.id, p) }
                                                            .onSuccess { refreshCloud() }
                                                    }
                                                },
                                                label = { Text(label) }
                                            )
                                        }
                                        if (c.contactUserId != null) {
                                            TextButton(onClick = { selectedContact = c }) { Text("Message") }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    val target = selectedContact
                    if (target != null && target.contactUserId != null) {
                        item {
                            ElevatedCard(shape = shape, modifier = Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text("Message ${target.contactName}'s Assistant", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                    OutlinedTextField(value = a2aBody, onValueChange = { a2aBody = it }, label = { Text("Ask their assistant…") }, minLines = 2, modifier = Modifier.fillMaxWidth())
                                    Button(enabled = !busy && a2aBody.isNotBlank(), onClick = {
                                        scope.launch {
                                            busy = true; errorMsg = null
                                            val active = activeSession() ?: return@launch
                                            withContext(Dispatchers.IO) {
                                                client.sendAssistantMessage(active, target.contactUserId, devicePrefs.deviceId(), "Spark Assistant", "Spark Assistant", a2aBody)
                                            }.onSuccess {
                                                a2aBody = ""
                                                statusMsg = "Sent to ${target.contactName}'s assistant."
                                                refreshCloud()
                                            }.onFailure { errorMsg = it.message }
                                            busy = false
                                        }
                                    }) {
                                        Icon(Icons.Outlined.Send, null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Send")
                                    }
                                }
                            }
                        }
                    }

                    if (a2aMessages.isNotEmpty()) {
                        item {
                            Text("Recent Assistant-to-Assistant messages", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        }
                        items(a2aMessages, key = SparkA2AMessage::id) { m ->
                            val mine = m.senderUserId == session?.user?.id
                            ElevatedCard(shape = shape, modifier = Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(if (mine) "You (${m.fromAgent}) → Friend (${m.toAgent})" else "Friend (${m.fromAgent}) → You (${m.toAgent})", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                                    Text(m.body, style = MaterialTheme.typography.bodySmall)
                                    Text(m.createdAt.take(19).replace('T', ' '), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SignInPromptCard() {
    ElevatedCard(shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Sign in required", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(
                "Sign in with your free Spark account in Settings → Extensions → Spark App Store to sync devices and chat with friends' assistants.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
