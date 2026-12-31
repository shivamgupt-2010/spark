package ai.antigem.ui.spark

import ai.antigem.data.spark.SparkAccountStore
import ai.antigem.data.spark.SparkAccountUser
import ai.antigem.data.spark.SparkAppInstaller
import ai.antigem.data.spark.SparkAppListing
import ai.antigem.data.spark.SparkCatalogClient
import ai.antigem.data.spark.SparkPlan
import ai.antigem.data.spark.SparkSession
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal suspend fun ensureSparkSession(
    catalog: SparkCatalogClient,
    store: SparkAccountStore,
    current: SparkSession
): SparkSession? {
    val now = System.currentTimeMillis() / 1000L
    if (current.expiresAt > now + 60L) return current
    val refreshed = withContext(Dispatchers.IO) { catalog.refresh(current) }.getOrNull()
    if (refreshed != null) {
        store.save(refreshed)
        return refreshed
    }
    return if (current.expiresAt > now) current else null
}

@Composable
internal fun SparkMarketplaceScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val catalog = remember { SparkCatalogClient() }
    val store = remember { SparkAccountStore(context) }
    val installer = remember { SparkAppInstaller(context) }

    var session by remember { mutableStateOf(store.load()) }
    var user by remember { mutableStateOf<SparkAccountUser?>(session?.user) }
    var plans by remember { mutableStateOf<List<SparkPlan>>(emptyList()) }
    var apps by remember { mutableStateOf<List<SparkAppListing>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var authBusy by remember { mutableStateOf(false) }
    var profileBusy by remember { mutableStateOf(false) }
    var installing by remember { mutableStateOf<String?>(null) }
    var progress by remember { mutableStateOf(0f) }
    var error by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableStateOf(0) }

    var signUpMode by remember { mutableStateOf(false) }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var displayName by remember { mutableStateOf(session?.user?.displayName.orEmpty()) }
    var phone by remember { mutableStateOf(session?.user?.phone.orEmpty()) }

    LaunchedEffect(reload) {
        loading = true
        withContext(Dispatchers.IO) { catalog.plans() }
            .onSuccess { plans = it }
            .onFailure { if (apps.isEmpty() && error == null) error = it.message }
        withContext(Dispatchers.IO) { catalog.apps() }
            .onSuccess { apps = it }
            .onFailure { if (error == null) error = it.message }
        loading = false
    }

    LaunchedEffect(Unit) {
        val current = session ?: return@LaunchedEffect
        val fresh = ensureSparkSession(catalog, store, current)
        if (fresh == null) {
            store.clear()
            session = null
            user = null
            return@LaunchedEffect
        }
        if (fresh !== current) session = fresh
        withContext(Dispatchers.IO) { catalog.fetchProfile(fresh) }
            .onSuccess { profile ->
                user = profile
                displayName = profile.displayName
                phone = profile.phone.orEmpty()
                val updated = fresh.copy(user = profile)
                store.save(updated)
                session = updated
            }
            .onFailure { if (it.message == "Session expired") { store.clear(); session = null; user = null } }
    }

    fun authenticate(creating: Boolean) {
        error = null
        notice = null
        val trimmedEmail = email.trim()
        if (!trimmedEmail.contains("@") || trimmedEmail.length < 5) {
            error = "Enter a valid email address."
            return
        }
        if (password.length < 6) {
            error = "Password must be at least 6 characters."
            return
        }
        if (creating && displayName.trim().isEmpty()) {
            error = "Enter your name to create an account."
            return
        }
        authBusy = true
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                if (creating) catalog.signUp(trimmedEmail, password, displayName.trim())
                else catalog.signIn(trimmedEmail, password)
            }
            result.onSuccess { created ->
                val merged = if (created.user.displayName.isBlank() && displayName.isNotBlank()) {
                    created.copy(user = created.user.copy(displayName = displayName.trim()))
                } else created
                store.save(merged)
                session = merged
                user = merged.user
                password = ""
                val profile = withContext(Dispatchers.IO) { catalog.fetchProfile(merged) }
                profile.onSuccess { p ->
                    user = p
                    displayName = p.displayName
                    phone = p.phone.orEmpty()
                    val saved = merged.copy(user = p)
                    store.save(saved)
                    session = saved
                    if (creating) notice = "Account created. Add your mobile number to be reachable by friends."
                }.onFailure {
                    if (creating) notice = "Account created. Add your mobile number below."
                }
            }.onFailure { error = it.message ?: if (creating) "Could not create the account" else "Could not sign in" }
            authBusy = false
        }
    }

    fun saveProfile() {
        val current = session ?: return
        error = null
        notice = null
        val cleanName = displayName.trim()
        if (cleanName.isEmpty()) {
            error = "Enter a display name."
            return
        }
        val digits = phone.filter { it.isDigit() }
        if (digits.isNotEmpty() && digits.length !in 7..15) {
            error = "Enter a valid mobile number with country code (7–15 digits)."
            return
        }
        profileBusy = true
        scope.launch {
            val active = ensureSparkSession(catalog, store, current)
            if (active == null) {
                error = "Session expired. Please sign in again."
                profileBusy = false
                return@launch
            }
            if (active !== current) session = active
            withContext(Dispatchers.IO) {
                catalog.updateProfile(active, cleanName, digits.ifEmpty { null })
            }.onSuccess { updated ->
                user = updated
                displayName = updated.displayName
                phone = updated.phone.orEmpty()
                val saved = active.copy(user = updated)
                store.save(saved)
                session = saved
                notice = "Profile saved."
            }.onFailure { failure ->
                if (failure.message == "Session expired") {
                    store.clear()
                    session = null
                    user = null
                }
                error = failure.message ?: "Could not save profile"
            }
            profileBusy = false
        }
    }

    fun signOut() {
        val current = session
        store.clear()
        session = null
        user = null
        phone = ""
        displayName = ""
        password = ""
        notice = "Signed out."
        error = null
        if (current != null) scope.launch(Dispatchers.IO) { catalog.signOut(current) }
    }

    fun install(item: SparkAppListing) {
        installing = item.id
        progress = 0f
        error = null
        notice = null
        scope.launch {
            val result = installer.downloadAndInstall(item) { progress = it }
            result.onSuccess {
                notice = "${item.name} downloaded and verified. Confirm the installation in Android's dialog."
            }.onFailure { error = it.message ?: "Installation failed" }
            installing = null
            progress = 0f
        }
    }

    val cardColors = CardDefaults.cardColors(
        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
    )

    LazyColumn(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Spark App Store", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                Text(
                    "Verified apps, your Spark account and plan — in one place.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        if (error != null || notice != null) {
            item {
                val isError = error != null
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = if (isError) MaterialTheme.colorScheme.errorContainer
                        else MaterialTheme.colorScheme.secondaryContainer
                    ),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Text(
                        text = error ?: notice.orEmpty(),
                        color = if (isError) MaterialTheme.colorScheme.onErrorContainer
                        else MaterialTheme.colorScheme.onSecondaryContainer,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
                    )
                }
            }
        }

        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = cardColors,
                shape = RoundedCornerShape(20.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
            ) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Account", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    val signedInUser = user
                    if (session == null || signedInUser == null) {
                        Text(
                            if (signUpMode) "Create your free Spark account." else "Sign in with your email to sync your profile and plan.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedTextField(
                            value = email,
                            onValueChange = { email = it },
                            label = { Text("Email") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = password,
                            onValueChange = { password = it },
                            label = { Text("Password") },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (signUpMode) {
                            OutlinedTextField(
                                value = displayName,
                                onValueChange = { displayName = it },
                                label = { Text("Your name") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        Button(
                            enabled = !authBusy,
                            onClick = { authenticate(signUpMode) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            if (authBusy) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                                Spacer(Modifier.size(8.dp))
                            }
                            Text(if (signUpMode) "Create account" else "Sign in")
                        }
                        TextButton(
                            enabled = !authBusy,
                            onClick = { signUpMode = !signUpMode; error = null; notice = null },
                            modifier = Modifier.align(Alignment.CenterHorizontally)
                        ) {
                            Text(if (signUpMode) "Already have an account? Sign in" else "New to Spark? Create an account")
                        }
                    } else {
                        Text(
                            signedInUser.displayName.ifBlank { "Spark user" },
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            signedInUser.email,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                        OutlinedTextField(
                            value = displayName,
                            onValueChange = { displayName = it },
                            label = { Text("Display name") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = phone,
                            onValueChange = { phone = it },
                            label = { Text("Mobile number") },
                            supportingText = { Text("Used as your Spark ID, like WhatsApp. Include your country code.") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Button(
                                enabled = !profileBusy,
                                onClick = { saveProfile() },
                                modifier = Modifier.weight(1f)
                            ) {
                                if (profileBusy) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp,
                                        color = MaterialTheme.colorScheme.onPrimary
                                    )
                                    Spacer(Modifier.size(8.dp))
                                }
                                Text("Save profile")
                            }
                            TextButton(enabled = !profileBusy, onClick = { signOut() }) { Text("Sign out") }
                        }
                    }
                }
            }
        }

        item {
            Text("Your plan", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        }

        if (plans.isEmpty()) {
            item {
                Card(modifier = Modifier.fillMaxWidth(), colors = cardColors, shape = RoundedCornerShape(20.dp)) {
                    Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Spark Free", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Free for everyone in V1. Paid plans (including Shiv Plus for extended credits) start from February 2027.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        } else {
            items(plans, key = SparkPlan::id) { plan ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = cardColors,
                    shape = RoundedCornerShape(20.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                ) {
                    Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(plan.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            Text(
                                if (plan.priceInrMonthly == 0) "Free" else "₹${plan.priceInrMonthly}/month",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Text(
                            plan.description,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (session != null) {
                            Text(
                                "Active on your account",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        } else {
                            Text(
                                "Sign in to activate",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Apps", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                TextButton(onClick = { reload++ }) { Text("Refresh") }
            }
        }

        if (loading && apps.isEmpty()) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                    horizontalArrangement = Arrangement.Center
                ) { CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp) }
            }
        } else if (apps.isEmpty()) {
            item {
                Card(modifier = Modifier.fillMaxWidth(), colors = cardColors, shape = RoundedCornerShape(20.dp)) {
                    Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("No apps published yet", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        Text(
                            "Verified Spark apps will appear here as soon as they are released.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        } else {
            items(apps, key = SparkAppListing::id) { item ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = cardColors,
                    shape = RoundedCornerShape(20.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                ) {
                    Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.Top
                        ) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(item.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                Text(
                                    "${item.packageName} · v${item.versionName}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text(
                                "${(item.sizeBytes / (1024 * 1024)).coerceAtLeast(1)} MB",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text(item.description, style = MaterialTheme.typography.bodyMedium)
                        if (item.changelog.isNotBlank()) {
                            Text(
                                item.changelog,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        OutlinedButton(
                            enabled = installing == null,
                            onClick = { install(item) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            if (installing == item.id) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                Spacer(Modifier.size(8.dp))
                                Text("Preparing…")
                            } else {
                                Icon(Icons.Outlined.CloudDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.size(8.dp))
                                Text("Install")
                            }
                        }
                        if (installing == item.id) {
                            LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                            Text(
                                "${(progress * 100).toInt()}% · Android will ask for installation confirmation",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        item {
            SparkAssetHubCard(session = session, onMessage = { msg -> notice = msg })
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    Icons.Outlined.Lock,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    "Every download is checked for size, SHA-256, package name and signing certificate before Android installs it.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
